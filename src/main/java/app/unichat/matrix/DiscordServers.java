package app.unichat.matrix;

import app.unichat.model.Account;
import app.unichat.model.AccountStatus;
import app.unichat.model.Network;
import app.unichat.service.BridgeAccess.DiscordGuild;
import app.unichat.service.ChatService.GroupOffer;
import app.unichat.service.SyncedServers;
import app.unichat.settings.Settings;
import org.jspecify.annotations.Nullable;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.function.Supplier;

import static app.unichat.matrix.BridgeProtocol.Login;
import static app.unichat.matrix.BridgeProtocol.offers;
import static app.unichat.matrix.BridgeProtocol.parseGuilds;
import static app.unichat.matrix.BridgeProtocol.requireSuccess;
import static app.unichat.matrix.MatrixLogin.userMessage;

/** Discord servers: which are bridged, offering the rest, and archived servers bringing nothing. */
final class DiscordServers {
    private final MatrixCore core;
    private final SyncProcessor proc;
    private final BotChat bots;
    private final Supplier<List<Account>> accounts;

    /** The person's choices of servers, kept for their other computers and theirs made here ({@link SyncedServers}). */
    private final SyncedServers synced;

    DiscordServers(MatrixCore core, BotChat bots, Supplier<List<Account>> accounts) {
        this(core, bots, accounts, Settings.get().dir().resolve(SyncedServers.FILE));
    }

    /** @param chosen where the servers turned on or off are kept ({@link SyncedServers}) */
    DiscordServers(MatrixCore core, BotChat bots, Supplier<List<Account>> accounts, java.nio.file.Path chosen) {
        this.core = core;
        this.proc = core.proc;
        this.bots = bots;
        this.accounts = accounts;
        this.synced = new SyncedServers(chosen, new SyncedServers.Bridge(this::account, this::listedGuilds,
                (id, on) -> setDiscordGuildBridged(id, on).handle((v, e) -> answered(e))));
    }

    /** Whether the bridge answered a choice from elsewhere ({@code e} null: done); a refusal is logged, then settled. */
    static boolean answered(@Nullable Throwable e) {
        if (e == null) return true;
        if (noAnswer(e)) return false;
        Throwable c = e instanceof CompletionException && e.getCause() != null ? e.getCause() : e;
        System.err.println("A Discord server chosen on another computer was refused by this bridge; left as it is: "
                + c.getClass().getSimpleName());
        return true;
    }

    /** Whether {@code e} is the bot saying nothing in time (tried again later), not an answer (done or refused). */
    static boolean noAnswer(Throwable e) {
        Throwable c = e instanceof CompletionException && e.getCause() != null ? e.getCause() : e;
        return c instanceof MatrixException m && BotChat.noReply(m);
    }

    /** The bridge's server list, failing when its answer isn't one ("You're not logged in", another command's late answer). */
    private CompletableFuture<List<DiscordGuild>> listedGuilds() {
        return core.call(() -> {
            String reply = bots.query(Network.DISCORD, "guilds status");
            if (!BridgeProtocol.guildStatus(reply)) throw new MatrixException(0, null, "Not the bridge's list of servers");
            return parseGuilds(reply);
        });
    }

    /** The servers chosen here and on the person's other computers, as the cloud carries them. */
    SyncedServers synced() { return synced; }

    /** The Discord account connected now, by the id naming its login ({@code BridgeProtocol.accountId}), or null. */
    private @Nullable String account() {
        String login = Network.DISCORD.protocolId() + ":";
        return accounts.get().stream().filter(a -> a.network() == Network.DISCORD && a.status() == AccountStatus.CONNECTED)
                .map(Account::id).filter(id -> id.startsWith(login) && id.length() > login.length()).findFirst().orElse(null);
    }

    /** Discord servers set to bring nothing (archived), so each is asked of the bridge once. */
    static final String PAUSED_GUILDS_KEY = "discord.guilds.paused";
    /** The command that brings a server, as people write (create-on-message), never everything. */
    private static final String BRIDGE = "guilds bridge ";

    /** The Discord server id behind a server's space (not a category inside it, not the bridge's own folder), or null. */
    @Nullable String guildOf(String chatId) {
        MatrixRoom r = proc.room(chatId);
        if (r == null || !r.space || r.chat.network() != Network.DISCORD || r.bridgeChannelId == null || r.chat.personalSpace()) {
            return null;
        }
        for (String p : r.chat.spaceParents()) {
            MatrixRoom pr = proc.room(p);
            if (pr != null && pr.space && pr.chat.network() == Network.DISCORD && !pr.chat.personalSpace()) return null;
        }
        return r.bridgeChannelId;
    }

    /** The rooms as they stood when {@link #spaces} was worked out; guarded by the processor's lock. */
    private SyncProcessor.@Nullable Stamp spacesAt;
    private Map<String, String> spaces = Map.of();
    /** How many times the servers' rooms were worked out: a test's seam. */
    private final java.util.concurrent.atomic.AtomicInteger walks = new java.util.concurrent.atomic.AtomicInteger();

    int walks() { return walks.get(); }

    /**
     * Each room inside a Discord server (a channel, a category, a channel under a category, the server's own space) →
     * that server's space, however deep, through the rooms' parents and the spaces' children. A DM, a group DM and the
     * bridge's own folder are in none. Asked before every sync's request: worked out again only once a room changed
     * ({@link SyncProcessor#stamp}). Caller holds the processor's lock.
     */
    Map<String, String> serverSpaces() {
        SyncProcessor.Stamp now = proc.stamp();
        if (now.equals(spacesAt)) return spaces;
        walks.incrementAndGet();
        Map<String, Set<String>> parents = new HashMap<>();
        for (MatrixRoom r : proc.rooms()) {
            parents.computeIfAbsent(r.id, k -> new java.util.HashSet<>()).addAll(r.chat.spaceParents());
            if (r.space) for (String c : r.chat.spaceChildren()) parents.computeIfAbsent(c, k -> new java.util.HashSet<>()).add(r.id);
        }
        Map<String, String> out = new HashMap<>();
        for (MatrixRoom r : proc.rooms()) {
            String s = serverSpace(r.id, parents, new java.util.HashSet<>());
            if (s != null) out.put(r.id, s);
        }
        spaces = Map.copyOf(out);
        spacesAt = now;
        return spaces;
    }

    private @Nullable String serverSpace(String id, Map<String, Set<String>> parents, Set<String> seen) {
        if (!seen.add(id)) return null;
        if (guildOf(id) != null) return id;
        for (String p : parents.getOrDefault(id, Set.of())) {
            String s = serverSpace(p, parents, seen);
            if (s != null) return s;
        }
        return null;
    }

    static Set<String> pausedGuilds() {
        return Settings.get().getSet(PAUSED_GUILDS_KEY);
    }

    /** A pause (or resume) the bridge didn't take, waiting to be tried again. */
    private record PauseRetry(boolean paused, Retry retry) {}

    /** By guild id. */
    private final Map<String, PauseRetry> pauseRetries = new HashMap<>();

    /** Tries again the pauses and resumes that failed and whose time has come, as {@link ChatActions#applyMutes} does mute rules. */
    CompletableFuture<Void> retryGuildPauses(Instant now) {
        List<CompletableFuture<Void>> runs = new ArrayList<>();
        synchronized (pauseRetries) {
            for (var it = pauseRetries.entrySet().iterator(); it.hasNext(); ) {
                var e = it.next();
                if (!e.getValue().retry().due(now)) continue;
                it.remove();
                String guild = e.getKey();
                PauseRetry r = e.getValue();
                runs.add(CompletableFuture.runAsync(() -> setGuildPausedNow(guild, r.paused(), r.retry()), core.io));
            }
        }
        return CompletableFuture.allOf(runs.toArray(new CompletableFuture<?>[0]));
    }

    /** Never throws: a failure is logged and tried again later; {@code failedBefore} is null for a first try. */
    private void setGuildPausedNow(String guildId, boolean paused, @Nullable Retry failedBefore) {
        if (!BridgeProtocol.guildId(guildId)) {
            System.err.println("Discord server pause skipped: not a server's id");
            return;
        }
        try {
            String reply = bots.query(Network.DISCORD, "guilds bridging-mode " + guildId + " " + (paused ? "nothing" : "create-on-message"));
            if (!reply.startsWith("Set guild bridging mode")) throw new MatrixException(0, null, reply);
            if (paused) Settings.get().addToSet(PAUSED_GUILDS_KEY, guildId);
            else Settings.get().removeFromSet(PAUSED_GUILDS_KEY, guildId);
        } catch (Exception e) { // NOPMD: ExceptionAsFlowControl, one failure path for a refusal and an error: both retried
            if (e instanceof InterruptedException) Thread.currentThread().interrupt(); // NOPMD: AvoidInstanceofChecksInCatchClause, the same handling; an interrupt is kept
            System.err.println("Discord server " + (paused ? "pause" : "resume") + " failed, will retry: " + e);
            synchronized (pauseRetries) {
                // A newer choice made meanwhile stays the one to retry.
                pauseRetries.putIfAbsent(guildId, new PauseRetry(paused, Retry.after(failedBefore, Instant.now())));
            }
        }
    }

    /** What follows Discord being connected: servers set as the archive says ({@link ArchivedServers}). */
    private volatile Runnable whenConnected = () -> { };

    void onConnected(Runnable r) { whenConnected = r; }

    /** With Discord connected, servers archived earlier (or elsewhere) stop bringing anything too. */
    void maybePauseArchivedGuilds(Network n, List<Login> known) {
        if (n != Network.DISCORD || known.stream().noneMatch(l -> "CONNECTED".equals(l.state()))) return;
        var _ = synced.apply(); // what another computer chose, now that this bridge can do it
        if (core.initialSyncDone) whenConnected.run();
    }

    boolean connected() {
        return accounts.get().stream().anyMatch(a -> a.network() == Network.DISCORD && a.status() == AccountStatus.CONNECTED);
    }

    /**
     * Of the servers in {@code paused} (guild id → whether it should bring nothing), those to be set to {@code to} at the
     * bridge: not already so, nor waiting to be tried again so. None while Discord isn't connected: its bot can't answer.
     */
    List<String> toSet(Map<String, Boolean> paused, boolean to) {
        if (!connected()) return List.of();
        Set<String> done = pausedGuilds();
        List<String> out = new ArrayList<>();
        synchronized (pauseRetries) {
            for (var e : paused.entrySet()) {
                if (e.getValue() != to || done.contains(e.getKey()) == to) continue;
                PauseRetry r = pauseRetries.get(e.getKey());
                if (r == null || r.paused() != to) out.add(e.getKey());
            }
        }
        return out;
    }

    /**
     * An archived server brings nothing (no messages, no attachments filling the disk) while its rooms rest; woken or
     * brought back, it brings messages again, creating channels as people write. On the caller's thread, which waits
     * for the bot's answer; never throws (a refusal is tried again).
     */
    void setGuildPaused(String guildId, boolean paused) {
        synchronized (pauseRetries) {
            pauseRetries.remove(guildId); // the latest choice is the one that's tried again
        }
        setGuildPausedNow(guildId, paused, null);
    }

    /** Made on first use: it reaches back to these servers. Guarded by this. */
    private @Nullable DiscordUpkeep upkeep;

    /** What keeps the servers as the person wants them at the bridge ({@link DiscordUpkeep}), the session's one. */
    synchronized DiscordUpkeep upkeep() {
        DiscordUpkeep u = upkeep;
        if (u == null) {
            u = new DiscordUpkeep(core, this, bots, app.unichat.support.Threads.one("discord-upkeep"));
            upkeep = u;
        }
        return u;
    }

    /** Each server's space → how many rooms it has, for the {@link #serverSpaces} it was counted from. Guarded by proc. */
    private Map<String, Integer> roomCounts = Map.of();
    private @Nullable Map<String, String> countedFrom;

    /**
     * Every Discord server here (its space), whether it's archived and how many rooms it has here, however deep; counted
     * again only once the rooms changed ({@link #serverSpaces}).
     */
    List<DiscordRemovals.Server> servers() {
        synchronized (proc) {
            Map<String, String> inServers = serverSpaces();
            if (inServers != countedFrom) {
                Map<String, Integer> rooms = new HashMap<>();
                for (String space : inServers.values()) rooms.merge(space, 1, Integer::sum);
                roomCounts = rooms;
                countedFrom = inServers;
            }
            List<DiscordRemovals.Server> out = new ArrayList<>();
            roomCounts.forEach((space, count) -> {
                MatrixRoom r = proc.room(space);
                String guild = guildOf(space);
                if (r != null && guild != null) out.add(new DiscordRemovals.Server(guild, space, r.chat.archived(), count));
            });
            return out;
        }
    }

    /**
     * Server {@code guildId}'s rooms went at the bridge: the list as it was no longer holds. It stays marked paused, so
     * its space, until it leaves, sends no pause for a server the bridge no longer has; added again, it's unmarked.
     */
    void forgetGuild(String guildId) {
        guildCache = null;
    }

    /** The bridge's guild list, asked at most every few minutes (each ask is a message in the bot chat). */
    private volatile @Nullable List<DiscordGuild> guildCache;

    private volatile long guildCacheAt;

    private static final long GUILD_CACHE_MS = 10 * 60_000;

    /** Discord guild ids whose space is already in Unichat. */
    private Set<String> localGuildIds() {
        Set<String> out = new java.util.HashSet<>();
        synchronized (proc) {
            for (MatrixRoom r : proc.rooms()) {
                if (r.space && r.chat.network() == Network.DISCORD && r.bridgeChannelId != null) out.add(r.bridgeChannelId);
            }
        }
        return out;
    }

    CompletableFuture<List<DiscordGuild>> discordGuilds() {
        return core.call(() -> parseGuilds(bots.query(Network.DISCORD, "guilds status")));
    }

    CompletableFuture<Void> setDiscordGuildBridged(String guildId, boolean bridged) {
        return changeBridging(bridged ? BRIDGE : "guilds unbridge ", guildId, 20);
    }

    /** Discord servers you're in that aren't bridged yet: the Grupos view offers them. */
    CompletableFuture<List<GroupOffer>> groupOffers(Network network) {
        if (network != Network.DISCORD || accounts.get().stream().noneMatch(a -> a.network() == Network.DISCORD
                && a.status() == AccountStatus.CONNECTED)) {
            return CompletableFuture.completedFuture(List.of());
        }
        List<DiscordGuild> cached = guildCache;
        if (cached != null && System.currentTimeMillis() - guildCacheAt < GUILD_CACHE_MS) {
            return CompletableFuture.completedFuture(offers(cached, localGuildIds()));
        }
        return discordGuilds().thenApply(gs -> {
            guildCache = gs;
            guildCacheAt = System.currentTimeMillis();
            return offers(gs, localGuildIds());
        });
    }

    /**
     * Brings a Discord server in: messages as they come, a channel's room made with its first message
     * ({@code create-on-message}), never {@code --entire}, which made a room for every channel at once, nearly all empty.
     */
    CompletableFuture<Void> addGroup(String offerId) {
        return changeBridging(BRIDGE, offerId, 60);
    }

    /**
     * A guilds command ({@code command} then the server's id) that changes what's bridged, so the cached list no longer
     * holds; it answers "Successfully…", and any other answer is the failure's message. An id that isn't one is refused.
     */
    private CompletableFuture<Void> changeBridging(String command, String guildId, int seconds) {
        if (!BridgeProtocol.guildId(guildId)) {
            return CompletableFuture.failedFuture(new MatrixException(0, null, "Not a Discord server's id"));
        }
        return CompletableFuture.runAsync(() -> {
            try {
                requireSuccess(bots.query(Network.DISCORD, command + guildId, java.time.Duration.ofSeconds(seconds)));
                guildCache = null;
                synced.chosen(guildId, command.equals(BRIDGE)); // the person's choice, for their other computers
                // Brought (again) as people write: if it's archived, it's paused anew (one removed stayed marked paused).
                if (command.equals(BRIDGE)) Settings.get().removeFromSet(PAUSED_GUILDS_KEY, guildId);
            } catch (MatrixException e) {
                throw new CompletionException(e);
            } catch (Exception e) {
                throw new CompletionException(new MatrixException(userMessage(e), e));
            }
        }, core.io);
    }
}
