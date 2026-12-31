package app.unichat.matrix;

import app.unichat.support.Threads;
import app.unichat.support.WakeWatch;
import app.unichat.login.BridgeLogin;
import app.unichat.model.Account;
import app.unichat.model.Chat;
import app.unichat.model.ConnectionState;
import app.unichat.model.Contact;
import app.unichat.model.MediaLibrary;
import app.unichat.model.Message;
import app.unichat.model.Network;
import app.unichat.model.VoiceNote;
import app.unichat.service.BridgeAccess;
import app.unichat.service.ChatFolders;
import app.unichat.service.ChatService;
import app.unichat.service.FolderActions;
import app.unichat.service.FolderForwarding;
import app.unichat.service.PreferencesFile;
import app.unichat.service.PreferencesFile.Flag;
import app.unichat.service.SpaceRule;
import app.unichat.settings.Settings;
import app.unichat.support.Backoff;
import app.unichat.support.Hashes;
import com.fasterxml.jackson.databind.JsonNode;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

import static app.unichat.matrix.BridgeProtocol.loginChanged;
import static app.unichat.matrix.MatrixClient.CLIENT;
import static app.unichat.support.Urls.enc;

/**
 * {@link ChatService} backed by a Matrix homeserver whose mautrix bridges provide the networks.
 * Model mutations happen under the {@link SyncProcessor} lock; listeners are called from background threads.
 * End-to-end encryption is not supported: bridges must be configured without encryption.
 */
@SuppressWarnings({"PMD.TooManyMethods", "PMD.ExcessivePublicCount"}) // ChatService's and BridgeAccess's whole interfaces
public final class MatrixChatService implements ChatService, BridgeAccess, FolderForwarding, LoadsOlderChats,
        app.unichat.service.KeptCopies, app.unichat.service.KeptChoices {
    private static final String HISTORY_FILTER = "{\"lazy_load_members\":true}";
    private final MatrixClient client;
    private final String userId;
    private final String serverName;
    private final SyncProcessor proc;
    private final NotifyGate notifyGate = new NotifyGate();
    /** Chats already seen in an earlier sync of this run (see SpaceRule.toInherit). */
    private final Set<String> knownChats = new java.util.HashSet<>();
    private final ScheduledExecutorService timer = Executors.newSingleThreadScheduledExecutor(Threads.daemon("matrix-timer"));
    private final Map<String, CompletableFuture<Boolean>> historyInFlight = new ConcurrentHashMap<>();
    private volatile ConnectionState state = ConnectionState.CONNECTING;
    private volatile @Nullable String nextBatch;
    /** Set under the lock in start(); wake() and dropLongPoll() read it without it. */
    private volatile @Nullable Thread syncThread;
    /** The computer just woke: the open long poll is dropped and the next sync answers at once ({@link #wake}). */
    private volatile boolean woke;
    /** From starting or waking until the first answer: a refused connection then is the server still starting, not "offline". */
    private volatile boolean reconnecting = true;
    private final Runnable onWake = this::wake;

    private final MatrixCore core;
    private final SyncCache cache;
    private final MediaDownloader media;
    private final MessageSender sender;
    private final ChatActions chatActions;
    private final app.unichat.service.LeftChats leftChats;
    private final BridgeAccounts bridges;
    private final ContactActions contacts;
    private final StickerPackActions stickerPacks;
    private final DiscordServers discord;
    private final SyncFilter syncFilter;
    private final ArchiveRest rest;
    private final Profiles profiles;
    private final Invites invites;
    private final FetchedMessages fetched;
    private volatile OlderChatLoader olderChats;

    private final String serverIdentity;
    private final PreferencesFile prefs;
    private final ChatFolders folders;

    public MatrixChatService(String homeserver, String userId, String accessToken) {
        this(homeserver, userId, accessToken, new PreferencesFile(Settings.get().dir().resolve("preferences.json"),
                Settings.get().dir().resolve("server-seen.json")), Settings.get().deviceId());
    }

    MatrixChatService(String homeserver, String userId, String accessToken, PreferencesFile prefs, @Nullable String deviceId) {
        this.serverIdentity = serverIdentity(homeserver, deviceId, userId);
        this.prefs = prefs;
        this.client = new MatrixClient(homeserver, accessToken);
        this.userId = userId;
        this.serverName = app.unichat.model.MatrixIds.server(userId);
        this.proc = new SyncProcessor(userId);
        proc.setPreferences(prefs);
        this.core = new MatrixCore(client, proc, userId, serverName, accessToken);
        this.folders = new FolderActions(prefs, () -> core.fire(Listener::chatsChanged));
        // The key distinguishes this sign-in's cache from earlier sessions of the same user.
        this.cache = new SyncCache(proc, serverName, userId, Hashes.sha256(accessToken).substring(0, 8));
        this.media = new MediaDownloader(client, core.io);
        this.sender = new MessageSender(core, media);
        var bots = new BotChat(core, sender);
        this.discord = new DiscordServers(core, bots, this::accounts);
        this.bridges = new BridgeAccounts(core, bots, discord);
        this.syncFilter = new SyncFilter(client, userId);
        this.rest = new ArchiveRest(core, syncFilter, discord, this::caughtUp, () -> nextBatch);
        rest.onWake(this::dropLongPoll);
        Runnable archivedChanged = () -> {
            var _ = rest.archivedChanged();
            discord.upkeep().tick();
        };
        discord.onConnected(archivedChanged);
        this.chatActions = new ChatActions(core, this, discord, prefs, archivedChanged);
        this.leftChats = new app.unichat.service.LeftChats(this, Settings.get().dir().resolve(app.unichat.service.LeftChats.FILE), chatActions::leaveChat);
        this.contacts = new ContactActions(core);
        this.stickerPacks = new StickerPackActions(core, this::accounts);
        this.profiles = new Profiles(core);
        this.invites = new Invites(core);
        this.fetched = new FetchedMessages(core);
        this.olderChats = OlderChatLoader.of(bridges, this::roomIdsOf, chatActions::markReadHere, this::newestOf, core.io);
    }

    // ---------------------------------------------------------------- folders

    @Override public ChatFolders folderActions() { return folders; }

    // ---------------------------------------------------------------- session

    // ---------------------------------------------------------------- lifecycle

    @Override
    public synchronized void start() {
        if (core.running) return;
        core.running = true;
        prefs.useServer(serverIdentity);
        bridges.loadCachedLogins();
        rest.start();
        syncThread = new Thread(this::syncLoop, "matrix-sync");
        syncThread.setDaemon(true);
        syncThread.start();
        WakeWatch.onWake(onWake);
        core.io.execute(profiles::loadMine);
        core.io.execute(bridges::checkBridges);
        var _ = timer.scheduleWithFixedDelay(chatActions::checkReminders, 10, 10, TimeUnit.SECONDS);
        var _ = timer.scheduleWithFixedDelay(chatActions::endUnsaidTyping, 10, 10, TimeUnit.SECONDS);
        bridges.watchLiveStates();
        sender.again().follow(bridges.liveStates(), id -> {
            Chat c = core.chat(id);
            return c == null ? null : c.network().protocolId();
        });
        sender.again().seesCopies(id -> {
            Chat c = core.chat(id);
            return c == null || SendAgain.copiesComeBack(c.network(), c.group());
        });
    }

    @Override
    public void stop() {
        synchronized (this) {
            bridges.stop();
            sender.again().unfollow();
            WakeWatch.removeListener(onWake);
            rest.stop();
            discord.upkeep().stop();
            olderChats.cancel(); // a load of this session never runs next to the next session's
            media.stop(); // a favourite's copy tried again never goes through this session's client
            core.running = false;
            if (syncThread != null) syncThread.interrupt();
            timer.shutdownNow();
        }
        prefs.flush();
    }

    @Override
    public CompletableFuture<Void> logout() {
        return CompletableFuture.runAsync(() -> {
            stop();
            try {
                client.post(CLIENT + "/logout", null);
            } catch (Exception e) {
                System.err.println("Matrix logout failed: " + e);
            }
            Settings.get().clearSession();
            cache.dropDownload();
            try {
                Files.deleteIfExists(cache.file());
            } catch (IOException ignored) {
                // best effort
            }
            setState(ConnectionState.LOGGED_OUT);
        }, core.io);
    }

    // ---------------------------------------------------------------- sync loop

    /** Shows the cached snapshot right away; the network sync then only fetches what changed since. */
    private boolean loadSyncCache() {
        return cache.replay((token, r) -> {
            nextBatch = token;
            dispatch(r, false);
        });
    }

    /** Replaces the snapshot with a fresh full sync, in the background, so catch-ups stay small. */
    private void refreshSyncCache() {
        core.io.execute(() -> {
            try {
                Thread.sleep(30_000);
                if (!core.running) return;
                String path = CLIENT + "/sync?filter=" + enc(SyncFilter.BASE) + "&timeout=0";
                cache.refresh(client, path);
            } catch (Exception e) {
                System.err.println("Sync cache refresh failed: " + e);
            }
        });
    }

    /**
     * After sleeping, the long poll that was open waits out its timeout on a dead connection: drop it and catch up at
     * once, showing "Conectando…" until the answer is in.
     */
    void wake() {
        Thread t = syncThread;
        if (!core.running || t == null || !core.initialSyncDone) return;
        woke = true;
        reconnecting = true;
        setState(ConnectionState.CONNECTING);
        t.interrupt();
    }

    private void syncLoop() {
        setState(ConnectionState.CONNECTING);
        boolean catchUp = loadSyncCache();
        // Nothing ends the sync but stopping: after waking (2026-11-13) the heap ran out in this thread, it ended, and
        // "Conectando…" stayed for good with nothing arriving. It goes on from where it was (nextBatch).
        while (core.running) {
            try {
                syncRounds(catchUp);
            } catch (Throwable t) {
                survived(t);
            }
            catchUp = false;
        }
    }

    /** After an error the loop didn't expect: said if there's memory to say it, then a pause before going on. */
    private void survived(Throwable t) {
        try {
            System.err.println("Matrix sync survived " + t);
            setState(ConnectionState.CONNECTING);
            pause.pause(1000);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Throwable again) {
            // out of memory still: the next round tries
        }
    }

    private void syncRounds(boolean catchUpFirst) {
        boolean catchUp = catchUpFirst; // false from the first rejected token on
        int failures = 0;
        boolean quick = false;
        while (core.running) {
            try {
                String since = nextBatch;
                boolean initial = since == null;
                if (initial) setState(ConnectionState.SYNCING);
                int timeout = pollTimeout(initial, catchUp, quick);
                synchronized (pollLock) {
                    longPolling = timeout > 0; // before the filter is read: a change from here on drops this poll
                }
                String filterParam = syncFilter.forRequest(initial);
                SyncParts resp;
                try {
                    resp = poll(filterParam, timeout, since, catchUp);
                } catch (MatrixException e) {
                    Refusal what = refused(e, filterParam, catchUp);
                    if (what == Refusal.FAIL) throw e;
                    if (what == Refusal.FULL_SYNC) catchUp = false;
                    continue;
                } finally {
                    dropped = pollEnded();
                }
                // Missed messages during the catch-up don't notify, like the initial sync.
                boolean live = core.initialSyncDone && !catchUp;
                SyncProcessor.Result r;
                try (resp) { // a whole sync's download goes once taken in
                    if (!core.running) return;
                    forgotJustNow = false;
                    r = take(resp, initial, catchUp, live);
                }
                boolean firstRound = !core.initialSyncDone;
                catchUp = false;
                quick = false;
                reconnecting = false;
                core.initialSyncDone = true;
                failures = 0;
                setState(ConnectionState.ONLINE);
                dispatch(r, live && !firstRound);
                if (firstRound) chatActions.checkReminders();
            } catch (MatrixException e) { // NOPMD: ExceptionAsFlowControl, one failure path for every refusal of a round
                if (loggedOut(e)) return;
                failures = backoff(++failures, e);
            } catch (InterruptedIOException e) {
                if (!core.running) return;
                if (wokenUp()) {
                    quick = true;
                    continue;
                }
                if (dropped) continue; // the filter changed: the next request has it
                failures = backoff(++failures, e);
            } catch (Exception e) {
                failures = backoff(++failures, e);
            }
        }
    }

    /**
     * One /sync request: the first or a catch-up may take minutes to answer. A whole one (no {@code since}) is the
     * whole account's, tens of MB: it goes to disk as it arrives and is read a room at a time, never a tree.
     */
    private SyncParts poll(String filterParam, int timeout, @Nullable String since, boolean catchUp) throws IOException {
        String path = CLIENT + "/sync?filter=" + enc(filterParam) + "&timeout=" + timeout
                + (since == null ? "" : "&since=" + enc(since));
        if (since == null) return cache.download(client, path, Duration.ofMinutes(3));
        return SyncParts.of(client.request("GET", path, null, Duration.ofSeconds(catchUp ? 180 : 75)));
    }

    /** How long this round's request may wait for news: 0 to come back at once. */
    private int pollTimeout(boolean initial, boolean catchUp, boolean quick) {
        // Between two rounds: what rests changes, and a part of a catch-up comes in (ArchiveRest).
        boolean more = !initial && !catchUp && core.initialSyncDone && rest.beforeRequest();
        // A catch-up (from the cached token, after waking, or of woken rooms) must return at once, not long-poll for 30 s.
        return initial || catchUp || quick || more ? 0 : 30000;
    }

    /** The session refused for good (its token unknown): logged out, and the sync ends. */
    private boolean loggedOut(MatrixException e) {
        if (!"M_UNKNOWN_TOKEN".equals(e.errcode())) return false;
        core.running = false;
        Settings.get().clearSession();
        setState(ConnectionState.LOGGED_OUT);
        return true;
    }

    /** The poll was cut short by a wake-up (its interrupt spent here): the next round goes at once. */
    private boolean wokenUp() {
        if (!woke) return false;
        woke = false;
        var _ = Thread.interrupted();
        return true;
    }

    /** What a refused sync request leads to: the filter posted again, a full sync, or the backoff. */
    private enum Refusal { FILTER_AGAIN, FULL_SYNC, FAIL }

    private Refusal refused(MatrixException e, String filterParam, boolean catchUp) {
        if (!filterParam.equals(SyncFilter.BASE) && SyncFilter.unknown(e)) {
            rest.filterForgotten(filterParam); // the server's database was wiped: post it again
            // Once at once; a fresh id refused too waits its turn (the backoff), never a loop of posts.
            if (!forgotJustNow) {
                forgotJustNow = true;
                return Refusal.FILTER_AGAIN;
            }
        }
        if (catchUp && sinceRejected(e)) {
            // The cached token was rejected (expired/purged): fall back to a full sync. A busy or
            // restarting server (429, 5xx) goes to the backoff instead, keeping the cache.
            nextBatch = null;
            synchronized (proc) {
                proc.forgetServerValues();
            }
            return Refusal.FULL_SYNC;
        }
        return Refusal.FAIL;
    }

    /** A sync's answer taken in: the model, the quiet rules, the next token and the cache. */
    private SyncProcessor.Result take(SyncParts resp, boolean initial, boolean catchUp, boolean live) {
        SyncProcessor.Result r;
        synchronized (proc) {
            r = proc.process(resp, live);
        }
        applySpaceRules();
        nextBatch = resp.nextBatch();
        if (initial) cache.keepDownload(); // bot chats blanked with what the model now knows of them
        else if (catchUp) refreshSyncCache();
        return r;
    }

    private final Object pollLock = new Object();
    /** The sync thread is in (or about to start) a long poll; guarded by {@link #pollLock}. */
    private boolean longPolling;
    /** A long poll was dropped for a new filter, its interrupt not yet spent; guarded by {@link #pollLock}. */
    private boolean refiltered;
    /** A filter id the server didn't know was forgotten, and no request has worked since (sync thread only). */
    private boolean forgotJustNow;
    /** The last request ended so (sync thread only). */
    private boolean dropped;

    /** The sync's filter changed ({@link ArchiveRest}): a long poll open with the one before is dropped, and the next has it. */
    private void dropLongPoll() {
        synchronized (pollLock) {
            Thread t = syncThread;
            if (!longPolling || t == null) return;
            refiltered = true;
            t.interrupt();
        }
    }

    /** A request ended: true when it was a long poll dropped for a new filter, whose interrupt is spent here. */
    private boolean pollEnded() {
        synchronized (pollLock) {
            longPolling = false;
            if (!refiltered) return false;
            refiltered = false;
            Thread.interrupted();
            return true;
        }
    }

    /** The server's answer says the {@code since} token itself is no good (not that it's busy, down or rate limiting). */
    static boolean sinceRejected(MatrixException e) {
        return (e.status() == 400 || e.status() == 404) && !"M_UNKNOWN_TOKEN".equals(e.errcode());
    }

    /** What follows from a sync the server answered: see {@link SpaceRule}, and the mute rules the file asks for. */
    void applySpaceRules() {
        List<String> inArchivedServer;
        List<String> inMutedServer;
        synchronized (proc) {
            List<Chat> now = proc.rooms().stream().map(x -> x.chat).toList();
            inArchivedServer = SpaceRule.toInherit(knownChats, now, Chat::archived);
            inMutedServer = SpaceRule.toInherit(knownChats, now, Chat::muted);
            for (Chat c : now) knownChats.add(c.id());
        }
        // A channel that arrived in an archived or muted server follows it, like its siblings.
        chatActions.followServer(inArchivedServer, Flag.ARCHIVED);
        chatActions.followServer(inMutedServer, Flag.MUTED);
        chatActions.applyMutes();
        discord.upkeep().tick();
    }

    /**
     * Which server's answers these are, for {@link PreferencesFile#useServer}. The URL alone isn't enough: the local
     * server is always at the same one, wiped or not. A new login has a new device, and forgetting then is the safe side.
     */
    static String serverIdentity(String homeserver, @Nullable String deviceId, String userId) {
        return homeserver + "|" + (deviceId == null || deviceId.isBlank() ? userId : deviceId);
    }

    /** Retries (1 + 2 + 4 + 8 + 16 s) shown as "Connecting…" after starting or waking, before "No connection". */
    static final int STILL_CONNECTING = 5;

    /** How a retry waits its turn: {@link Thread#sleep} (interrupted by waking); tests that only care about the order skip it. */
    @FunctionalInterface
    interface Pause { void pause(long millis) throws InterruptedException; }

    private volatile Pause pause = Thread::sleep;

    void pauseRetriesWith(Pause p) { pause = p; }

    private int backoff(int failures, Exception e) {
        if (!core.running) return failures;
        System.err.println("Matrix sync failed (" + failures + "): " + e);
        // The local server takes a few seconds to start, and the network a moment to come back after waking.
        setState(reconnecting && failures <= STILL_CONNECTING ? ConnectionState.CONNECTING : ConnectionState.OFFLINE);
        try {
            pause.pause(Backoff.delay(Duration.ofSeconds(1), Duration.ofSeconds(30), failures).toMillis());
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
        }
        return failures;
    }

    private void dispatch(SyncProcessor.Result r, boolean notify) {
        sender.heard(r);
        if (r.chatsChanged) core.fire(Listener::chatsChanged);
        for (String id : r.messagesChanged) core.fire(l -> l.messagesChanged(id));
        if (r.chatsChanged || !r.messagesChanged.isEmpty()) olderChats.arrivals().roomsChanged();
        // Read elsewhere (the phone, another client): nothing up to there is news any more.
        r.readByMe.forEach(notifyGate::seen);
        chatActions.typingHeard(r.typingHeard);
        if (!notify) {
            // Initial sync or catch-up: everything there is counts as seen, so it can't be announced later.
            synchronized (proc) {
                for (MatrixRoom room : proc.rooms()) notifyGate.seen(room.id, room.chat.lastActivity());
            }
        }
        if (notify) {
            Instant now = Instant.now();
            for (Message m : r.newMessages) {
                // History a bridge backfills or resends arrives as new events: only what's really new is announced.
                if (!notifyGate.isNew(m, now)) continue;
                Chat c = chat(m.chatId());
                if (c != null && !c.muted() && !c.bridgeBot()) core.fire(l -> l.incomingMessage(c, m));
            }
        }
        for (String roomId : r.invites) invites.join(roomId);
        if (notify) {
            for (Message m : r.newMessages) {
                Chat c = chat(m.chatId());
                if (c != null && c.bridgeBot() && loginChanged(m.body())) bridges.refreshLogins(c.network());
            }
        } else {
            bridges.refreshStaleLogins();
        }
        profiles.fetchMissing();
        bridges.publishIfChanged();
    }

    /**
     * A catch-up of woken rooms came in: shown, and only those rooms' messages count as seen (they're old news). Every
     * other chat's notifications stay as the live sync decides.
     */
    private void caughtUp(SyncProcessor.Result r, java.util.Collection<String> rooms) {
        sender.heard(r);
        if (r.chatsChanged) core.fire(Listener::chatsChanged);
        for (String id : r.messagesChanged) core.fire(l -> l.messagesChanged(id));
        r.readByMe.forEach(notifyGate::seen);
        synchronized (proc) {
            for (String id : rooms) {
                MatrixRoom room = proc.room(id);
                if (room != null) notifyGate.seen(id, room.chat.lastActivity());
            }
        }
        profiles.fetchMissing();
    }

    private void setState(ConnectionState s) {
        if (state == s) return;
        state = s;
        core.fire(l -> l.connectionChanged(s));
    }

    // ---------------------------------------------------------------- queries

    @Override public ConnectionState connectionState() { return state; }
    @Override public String myUserId() { return userId; }
    @Override public String myDisplayName() { return profiles.myName(); }

    @Override
    public List<Chat> chats() {
        synchronized (proc) {
            List<Chat> out = new ArrayList<>();
            for (MatrixRoom r : proc.rooms()) out.add(r.chat);
            return out;
        }
    }

    @Override
    public List<Message> messages(String chatId) {
        synchronized (proc) {
            MatrixRoom r = proc.room(chatId);
            return r == null ? List.of() : new ArrayList<>(r.timeline);
        }
    }

    /** By the room's own index: never a copy of its timeline. */
    @Override
    public @Nullable Message loaded(String chatId, String id) {
        synchronized (proc) {
            MatrixRoom r = proc.room(chatId);
            return r == null ? null : r.byId.get(id);
        }
    }

    /** Asked once per message (the answer is kept: a reply shows on every redraw). */
    @Override
    public CompletableFuture<@Nullable Message> message(String chatId, String messageId) { return fetched.message(chatId, messageId); }

    @Override
    public boolean hasOlder(String chatId) {
        synchronized (proc) {
            MatrixRoom r = proc.room(chatId);
            return r != null && r.hasOlder();
        }
    }

    @Override
    public CompletableFuture<Boolean> loadOlder(String chatId) {
        CompletableFuture<Boolean> f = new CompletableFuture<>();
        CompletableFuture<Boolean> prev = historyInFlight.putIfAbsent(chatId, f);
        if (prev != null) return prev;
        core.io.execute(() -> {
            try {
                String from;
                synchronized (proc) {
                    MatrixRoom r = proc.room(chatId);
                    from = r == null ? null : r.prevBatch;
                }
                if (from == null) {
                    f.complete(false);
                    return;
                }
                JsonNode resp = client.get(CLIENT + "/rooms/" + enc(chatId) + "/messages?dir=b&limit=30&from="
                        + enc(from) + "&filter=" + enc(HISTORY_FILTER));
                SyncProcessor.Result r;
                synchronized (proc) {
                    r = proc.processHistory(chatId, resp);
                }
                dispatch(r, false);
                f.complete(r.hasMore);
            } catch (Exception e) {
                f.completeExceptionally(e);
            } finally {
                historyInFlight.remove(chatId, f);
            }
        });
        return f;
    }

    // ---------------------------------------------------------------- older chats

    /** The ids of {@code n}'s rooms now, its bridge bot's left out. */
    Set<String> roomIdsOf(Network n) {
        Set<String> out = new java.util.HashSet<>();
        synchronized (proc) {
            for (MatrixRoom r : proc.rooms()) if (r.chat.network() == n && !r.chat.bridgeBot()) out.add(r.id);
        }
        return out;
    }

    /** A room's newest message time, null when it has none yet. */
    private @Nullable Instant newestOf(String chatId) {
        Chat c = chat(chatId);
        return c == null || c.lastActivity().equals(Instant.EPOCH) ? null : c.lastActivity();
    }

    /** Tests run it with fakes. */
    void useOlderChats(OlderChatLoader loader) { olderChats = loader; }

    @Override public OlderChatLoader olderChatLoader() { return olderChats; }

    // ---------------------------------------------------------------- the parts

    Path syncCacheFile() { return cache.file(); }
    SyncProcessor processor() { return proc; }
    MatrixCore core() { return core; }
    ChatActions actions() { return chatActions; }
    MessageSender sender() { return sender; }
    MediaDownloader media() { return media; }

    public static void setBridgeProvisioner(@Nullable BridgeProvisioner p) { BridgeAccounts.provisioner = p; }

    @Override public void addListener(Listener listener) { core.listeners.add(listener); }
    @Override public void removeListener(Listener listener) { core.listeners.remove(listener); }
    @Override public @Nullable Chat chat(String chatId) { return core.chat(chatId); }
    @Override public void keepCached(java.util.Collection<String> urls) { media.keep(urls); }
    @Override public void keepSaved(java.util.Collection<String> urls) { media.save(urls); }
    @Override public boolean hasCopy(String url) { return media.hasCopy(url); }
    @Override public void copiesArrived(Set<String> names) { media.copiesArrived(names); }
    @Override public void addCopiesListener(Runnable r) { media.addCopiesListener(r); }
    @Override public void removeCopiesListener(Runnable r) { media.removeCopiesListener(r); }
    @Override public CompletableFuture<Path> preview(String url) { return media.preview(url); }
    @Override public CompletableFuture<Path> media(@Nullable String url, int width, int height) { return media.media(url, width, height); }
    @Override public CompletableFuture<Path> media(@Nullable String url, int width, int height, java.util.function.DoubleConsumer progress) {
        return media.media(url, width, height, progress);
    }
    @Override public CompletableFuture<Path> sticker(@Nullable String url, java.util.function.DoubleConsumer progress) {
        return media.sticker(url, progress);
    }
    @Override public boolean gone(Throwable error) { return MediaDownloader.gone(error); }
    @Override public CompletableFuture<java.util.Optional<app.unichat.model.LinkMedia>> linkMedia(String url) { return media.linkMedia(url); }
    @Override public CompletableFuture<java.util.Optional<app.unichat.model.LinkPreview>> linkPreview(String url) { return media.linkPreview(url); }

    @Override public CompletableFuture<Void> sendText(String chatId, String text, @Nullable String replyToId) { return sender.sendText(chatId, text, replyToId); }
    @Override public CompletableFuture<Void> sendSticker(String chatId, MediaLibrary.Item item, @Nullable String replyToId) { return sender.sendSticker(chatId, item, replyToId); }
    @Override public CompletableFuture<Void> forward(String chatId, Message message, boolean gifs) {
        return sender.forward(chatId, app.unichat.service.Forwarding.own(this, message), gifs);
    }
    @Override public CompletableFuture<Void> sendVoice(String chatId, VoiceNote note, @Nullable String replyToId) { return sender.sendVoice(chatId, note, replyToId); }
    @Override public CompletableFuture<Void> sendFile(String chatId, Path file, @Nullable String replyToId, app.unichat.service.SendAs as,
                                                      java.util.function.DoubleConsumer progress) {
        return sender.sendFile(chatId, file, replyToId, as, progress);
    }
    @Override public CompletableFuture<Void> sendQueuedFile(String chatId, Path file, @Nullable String replyToId, app.unichat.service.SendAs as,
                                                            java.util.function.DoubleConsumer progress) {
        return sender.sendFile(chatId, file, replyToId, as, progress, false);
    }
    @Override public CompletableFuture<Void> sendGif(String chatId, Path file, String mime, int width, int height, @Nullable String replyToId) { return sender.sendGif(chatId, file, mime, width, height, replyToId); }
    @Override public CompletableFuture<Void> editMessage(String chatId, String messageId, String newText) { return sender.editMessage(chatId, messageId, newText); }
    @Override public CompletableFuture<Void> deleteMessage(String chatId, String messageId) { return sender.deleteMessage(chatId, messageId); }
    @Override public CompletableFuture<Void> toggleReaction(String chatId, String messageId, String emoji) { return sender.toggleReaction(chatId, messageId, emoji); }
    @Override public void sendTyping(String chatId, boolean typing) { sender.sendTyping(chatId, typing); }
    @Override public void markRead(String chatId) { chatActions.markRead(chatId); }
    @Override public CompletableFuture<Boolean> markReadUpTo(String chatId, String messageId) { return chatActions.markReadUpTo(chatId, messageId); }

    /** A chat "Load older chats" brought, marked read here only: never a public receipt (the bridge would pass it on). */
    void markLoadedRead(String chatId) { chatActions.markReadHere(chatId); }
    @Override public CompletableFuture<Void> setMarkedUnread(String chatId, boolean unread) { return chatActions.setMarkedUnread(chatId, unread); }
    @Override public CompletableFuture<Void> setFavorite(String chatId, boolean favorite) { return chatActions.setFavorite(chatId, favorite); }
    @Override public CompletableFuture<Void> setLowPriority(String chatId, boolean lowPriority) { return chatActions.setLowPriority(chatId, lowPriority); }
    @Override public CompletableFuture<Void> setAutoSave(String chatId, boolean mine, Set<app.unichat.model.SaveKind> kinds) {
        return chatActions.setAutoSave(chatId, mine, kinds);
    }
    @Override public Set<app.unichat.model.SaveKind> autoSaves(String chatId, boolean mine) { return chatActions.autoSaves(chatId, mine); }
    @Override public boolean textsChosen(String chatId) { return chatActions.textsChosen(chatId); }
    @Override public CompletableFuture<Void> setMediaHidden(String chatId, boolean hidden) { return chatActions.setMediaHidden(chatId, hidden); }
    @Override public byte[] preferencesJson() { return prefs.json(); }

    @Override public boolean adoptPreferences(byte[] json) {
        synchronized (proc) {
            if (!prefs.replace(json)) return false;
            proc.settlePreferences();
        }
        core.fire(Listener::chatsChanged);
        return true;
    }
    /**
     * The cloud's first round of the session is in (or there's no cloud): the choices are as the person's other
     * computers left them, so what's archived here can be acted on (an archived Discord server's rooms removed).
     */
    public void preferencesSettled() {
        if (core.preferencesSettled) return;
        core.preferencesSettled = true;
        discord.upkeep().tick();
    }
    @Override public boolean mediaHidden(String chatId) { return chatActions.mediaHidden(chatId); }
    @Override public CompletableFuture<Void> setArchived(String chatId, boolean archived) { return chatActions.setArchived(chatId, archived); }
    @Override public void setArchiveOpen(boolean open) { var _ = rest.setArchiveOpen(open); }
    @Override public void archivedChatOpened(String chatId) { var _ = rest.archivedChatOpened(chatId); }
    @Override public void setOpenChat(String chatId) { var _ = rest.setOpenChat(chatId); }
    @Override public @Nullable Waking waking() { return rest.waking(); }
    @Override public void addWakingListener(Runnable l) { rest.addListener(l); }
    @Override public void removeWakingListener(Runnable l) { rest.removeListener(l); }
    @Override public CompletableFuture<Void> setPinned(String chatId, boolean pinned) { return chatActions.setPinned(chatId, pinned); }
    @Override public CompletableFuture<Void> setMuted(String chatId, boolean muted) { return chatActions.setMuted(chatId, muted); }
    @Override public CompletableFuture<Void> setReminder(String chatId, @Nullable Instant at) { return chatActions.setReminder(chatId, at); }
    @Override public CompletableFuture<Void> joinChat(String roomId) { return chatActions.joinChat(roomId); }
    @Override public CompletableFuture<Map<String, String>> spaceNames(String spaceId) { return chatActions.spaceNames(spaceId); }
    @Override public CompletableFuture<Void> leaveChat(String chatId) { return leftChats.leave(chatId); }
    @Override public app.unichat.service.LeftChats leftChats() { return leftChats; }
    @Override public app.unichat.service.SyncedServers discordServers() { return discord.synced(); }
    @Override public List<Network> availableNetworks() { return bridges.availableNetworks(); }
    @Override public List<Account> accounts() { return bridges.accounts(); }
    @Override public @Nullable BridgeLogin bridgeLogin(Network n) { return bridges.bridgeLogin(n); }
    @Override public void prepareBridge(Network n) throws Exception { bridges.prepareBridge(n); }
    @Override public void loginFinished(Network n) { bridges.loginFinished(n); }
    @Override public app.unichat.service.SignsInShared sharedSignIn() { return bridges.sharedSignIn(); }
    @Override public CompletableFuture<String> connectNetwork(Network network) { return bridges.connectNetwork(network); }
    @Override public CompletableFuture<Void> disconnectNetwork(Network network) { return bridges.disconnectNetwork(network); }
    @Override public CompletableFuture<Void> disconnectAccount(Account account) { return bridges.disconnectAccount(account); }
    @Override public CompletableFuture<Void> cancelLogin(Network network, String botChatId) { return bridges.cancelLogin(network, botChatId); }
    @Override public CompletableFuture<String> syncChats(Network n) { return bridges.syncChats(n); }
    @Override public CompletableFuture<ContactSupport> contactSupport(Account a) { return contacts.contactSupport(a); }
    @Override public CompletableFuture<List<Contact>> contacts(Account a) { return contacts.contacts(a); }
    @Override public CompletableFuture<List<Contact>> searchContacts(Account a, String query) { return contacts.searchContacts(a, query); }
    @Override public CompletableFuture<@Nullable Contact> resolveContact(Account a, String identifier) { return contacts.resolveContact(a, identifier); }
    @Override public CompletableFuture<String> openDm(Account a, Contact contact) { return contacts.openDm(a, contact); }
    @Override public CompletableFuture<List<app.unichat.model.StickerPack.Ref>> stickerPacks() { return stickerPacks.packs(); }
    @Override public CompletableFuture<app.unichat.model.StickerPack> stickerPack(String url) { return stickerPacks.pack(url); }
    @Override public CompletableFuture<app.unichat.model.StickerPack> freshStickerPack(String url) { return stickerPacks.freshPack(url); }
    @Override public app.unichat.service.DiscordArchive discordArchive() { return discord.upkeep().removals(); }
    @Override public CompletableFuture<List<DiscordGuild>> discordGuilds() { return discord.discordGuilds(); }
    @Override public CompletableFuture<Void> setDiscordGuildBridged(String guildId, boolean bridged) { return discord.setDiscordGuildBridged(guildId, bridged); }
    @Override public CompletableFuture<List<GroupOffer>> groupOffers(Network network) { return discord.groupOffers(network); }
    @Override public CompletableFuture<Void> addGroup(Network network, String offerId) {
        return network == Network.DISCORD ? discord.addGroup(offerId) : ChatService.super.addGroup(network, offerId);
    }
}
