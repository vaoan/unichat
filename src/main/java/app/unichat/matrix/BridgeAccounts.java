package app.unichat.matrix;

import app.unichat.api.BridgeSignIn;

import app.unichat.login.BridgeLogin;
import app.unichat.model.Account;
import app.unichat.model.AccountStatus;
import app.unichat.model.Network;
import app.unichat.bridge.BridgePorts;
import app.unichat.bridge.BridgeStates;
import app.unichat.bridge.LoginsCache;
import app.unichat.service.ChatService.Listener;
import app.unichat.service.SignsInShared;
import app.unichat.settings.Settings;
import app.unichat.support.I18n;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static app.unichat.matrix.BridgeProtocol.BotChatLogin;
import static app.unichat.matrix.BridgeProtocol.Login;
import static app.unichat.matrix.BridgeProtocol.accountId;
import static app.unichat.matrix.BridgeProtocol.botCommand;
import static app.unichat.matrix.BridgeProtocol.inferFromBotChat;
import static app.unichat.matrix.BridgeProtocol.liveAccount;
import static app.unichat.matrix.BridgeProtocol.loginCommand;
import static app.unichat.matrix.BridgeProtocol.loginStatus;
import static app.unichat.matrix.BridgeProtocol.needsChatResync;
import static app.unichat.matrix.BridgeProtocol.parseDiscordPing;
import static app.unichat.matrix.BridgeProtocol.parseLogins;
import static app.unichat.matrix.BridgeProtocol.requireSuccess;
import static app.unichat.matrix.BridgeProtocol.startsLoginByItself;
import static app.unichat.matrix.BridgeProtocol.statusCommand;
import static app.unichat.matrix.MatrixClient.CLIENT;
import static app.unichat.support.Urls.enc;
import static app.unichat.matrix.MatrixLogin.userMessage;

/** The bridges and their accounts: what's available, logins, and connecting or disconnecting. */
final class BridgeAccounts {
    private final MatrixCore core;
    private final MatrixClient client;
    private final SyncProcessor proc;
    private final String userId;
    private final BotChat bots;
    private final DiscordServers discord;

    BridgeAccounts(MatrixCore core, BotChat bots, DiscordServers discord) {
        this.core = core;
        this.client = core.client;
        this.proc = core.proc;
        this.userId = core.userId;
        this.bots = bots;
        this.discord = discord;
        this.liveChanged = () -> core.fire(Listener::accountsChanged);
        this.shared = new SharedSignIn(this::bridgeLogin, this::prepareBridge, (n, c) -> bots.query(n, c, SharedSignIn.BOT_WAIT),
                SharedSignIn.BOT_WAIT, new RefusedValues(app.unichat.support.SharedSession.REFUSED),
                new SettingMap(app.unichat.support.SharedSession.REPLACED), java.time.InstantSource.system());
        shared.listen(SharedSignIn.told(this::loginFinished, liveChanged));
        shared.onForgotten(liveChanged);
    }

    /** Signs in by itself what the vault carries and this computer lacks. */
    private final SharedSignIn shared;

    SignsInShared sharedSignIn() {
        return shared;
    }

    private static final Pattern LOGIN_ID = Pattern.compile("(?m)^\\s*[*-]\\s*`([^`\\s]+)`");

    private static final long LOGINS_MAX_AGE_MS = 6L * 3600 * 1000;

    /** network -> known logins (empty list = bridge says not logged in); absent = unknown. */
    private final Map<Network, List<Login>> logins = new ConcurrentHashMap<>();

    private final Set<Network> refreshingLogins = ConcurrentHashMap.newKeySet();


    private final Map<Network, Boolean> bridgeAvailable = new ConcurrentHashMap<>();

    private volatile List<Account> lastAccounts = List.of();

    /** The bridges' live reports: accounts are re-read from them on every change (and every 30 s, see tick). */
    private @Nullable BridgeStates liveStates;

    private final Runnable liveChanged;

    void watchLiveStates() {
        BridgeProvisioner p = provisioner;
        liveStates = p == null ? null : p.states();
        if (liveStates != null) liveStates.addListener(liveChanged);
    }

    /** The bridges' live reports, while watched; null without a local server. */
    @Nullable BridgeStates liveStates() { return liveStates; }

    /** The session ends: no more live reports, and a sign-in from the vault under way stops. */
    void stop() {
        if (liveStates != null) liveStates.removeListener(liveChanged);
        shared.stop();
    }

    /** After a sync: tells the app only when the accounts really changed. */
    void publishIfChanged() {
        List<Account> acc = accounts();
        if (!acc.equals(lastAccounts)) {
            lastAccounts = acc;
            core.fire(Listener::accountsChanged);
        }
    }

    /** Probes every bridge bot's profile in parallel; a bot that exists means its bridge is installed. */
    void checkBridges() {
        List<CompletableFuture<Void>> probes = new ArrayList<>();
        for (Network n : Network.values()) {
            if (!n.isBridged()) continue;
            probes.add(CompletableFuture.runAsync(() -> {
                try {
                    client.get(CLIENT + "/profile/" + enc(bots.botId(n)));
                    bridgeAvailable.put(n, true);
                } catch (MatrixException e) {
                    bridgeAvailable.put(n, false);
                } catch (Exception e) {
                    // unknown (offline); retried on next start
                }
            }, core.io));
        }
        CompletableFuture.allOf(probes.toArray(CompletableFuture[]::new)).join();
        lastAccounts = accounts();
        core.fire(Listener::accountsChanged);
    }

    List<Network> availableNetworks() {
        List<Network> out = new ArrayList<>();
        Map<Network, Boolean> seen = new EnumMap<>(Network.class);
        synchronized (proc) {
            for (MatrixRoom r : proc.rooms()) if (r.chat.network().isBridged()) seen.put(r.chat.network(), true);
        }
        BridgeProvisioner p = provisioner;
        for (Network n : Network.values()) {
            if (!n.isBridged()) continue;
            boolean installable = p != null && p.provides(n);
            if (installable || Boolean.TRUE.equals(bridgeAvailable.get(n)) || seen.containsKey(n)) out.add(n);
        }
        return out;
    }

    private static Account accountOf(Network n, Login l) {
        String name = l.name();
        return new Account(accountId(n, l.id()), n, name == null || name.isBlank() ? l.id() : name,
                loginStatus(l.state()), l.state());
    }

    List<Account> accounts() {
        List<Account> out = new ArrayList<>();
        synchronized (proc) {
            // One pass over the rooms (thousands with big Discord servers), not one per network.
            Map<Network, Integer> portalCount = new EnumMap<>(Network.class);
            Map<Network, MatrixRoom> botRooms = new EnumMap<>(Network.class);
            for (MatrixRoom r : proc.rooms()) {
                if (r.invite) continue;
                if (r.chat.bridgeBot()) botRooms.put(r.chat.network(), r);
                else portalCount.merge(r.chat.network(), 1, Integer::sum);
            }
            BridgeProvisioner prov = provisioner;
            BridgeStates live = prov == null ? null : prov.states();
            long now = BridgeStates.now();
            for (Network n : Network.values()) {
                if (!n.isBridged()) continue;
                List<BridgeStates.State> reported = live == null ? List.of() : live.accounts(n.protocolId());
                List<Login> kept = logins.getOrDefault(n, List.of());
                // The bridge's own live report beats the logins kept, which beat what its bot chat says.
                if (!reported.isEmpty()) out.addAll(fromReport(n, reported, now));
                else if (!kept.isEmpty()) out.addAll(kept.stream().map(l -> accountOf(n, l)).toList());
                else fromBotChat(n, portalCount.getOrDefault(n, 0), botRooms.get(n)).ifPresent(out::add);
            }
        }
        return out;
    }

    /** {@code n}'s accounts as its bridge reports them live, named as the logins kept call them when it gives no name. */
    private List<Account> fromReport(Network n, List<BridgeStates.State> reported, long now) {
        List<Account> out = new ArrayList<>();
        for (BridgeStates.State st : reported) {
            String name = st.remoteName().isBlank() ? keptName(n, st.remoteId()) : st.remoteName();
            out.add(liveAccount(n, name.isBlank() ? st.remoteId() : name, st, now));
        }
        return out;
    }

    /** The name the logins kept give {@code n}'s account {@code remoteId}, blank when none does. */
    private String keptName(Network n, String remoteId) {
        List<Login> kept = logins.get(n);
        if (kept == null) return "";
        return kept.stream().filter(l -> l.id().equals(remoteId) && l.name() != null).map(Login::name).reduce((a, b) -> b).orElse("");
    }

    /** What {@code n}'s bot chat and portals tell of its account, when it has either (known logins don't depend on rooms). */
    private java.util.Optional<Account> fromBotChat(Network n, int portals, @Nullable MatrixRoom botRoom) {
        if (portals == 0 && botRoom == null) return java.util.Optional.empty();
        BotChatLogin login = inferFromBotChat(botRoom == null ? List.of() : botRoom.timeline, portals, n.displayName());
        String detail = login.status() == AccountStatus.CONNECTED ? I18n.n("account.chats", portals) : I18n.t("account.loginFromBot");
        AccountStatus status = logins.get(n) != null && portals == 0 ? AccountStatus.NEEDS_LOGIN : login.status();
        return java.util.Optional.of(new Account(n, login.label(), status, detail));
    }

    @Nullable BridgeLogin bridgeLogin(Network n) {
        BridgeProvisioner p = provisioner;
        String url = p == null ? null : p.provisioningUrl(n);
        return url == null ? null : new BridgeLogin(url, core.accessToken, userId);
    }

    void prepareBridge(Network n) throws Exception { // NOPMD: SignatureDeclareThrowsException, passes on what the provisioner throws
        BridgeProvisioner p = provisioner;
        if (p != null) p.ensure(n);
    }

    void loginFinished(Network n) {
        refreshLogins(n);
    }

    static volatile @Nullable BridgeProvisioner provisioner; // NOPMD: MutableStaticState, a seam tests swap

    /** The provisioner set when it's asked, not when this is made (the local server sets it after the session starts). */
    static BridgeProvisioner live() {
        return new BridgeProvisioner() {
            @Override
            public void ensure(Network network) throws Exception {
                BridgeProvisioner p = provisioner;
                if (p != null) p.ensure(network);
            }

            @Override
            public void reconfigure(Network network, java.util.function.Consumer<String> progress) throws Exception {
                BridgeProvisioner p = provisioner;
                if (p == null) throw new IOException(I18n.t("server.bridgeNotInUse", network.displayName()));
                p.reconfigure(network, progress);
            }
        };
    }

    /**
     * A new account on {@code n} has its own older chats: when its login ids aren't the ones "Load older chats" last saw
     * (kept in the settings, so a different account after a restart counts too), what was kept as done goes. The same
     * ids, a first sight of them, or a logout keep it.
     */
    static void forgetOlderChatsOnNewLogin(Network n, List<Login> now, java.util.function.Function<String, @Nullable String> get,
                                           java.util.function.BiConsumer<String, @Nullable String> set) {
        if (now.isEmpty()) return;
        String ids = String.join(",", now.stream().map(Login::id).sorted().distinct().toList());
        String key = OlderChatSteps.loginKey(n);
        String was = get.apply(key);
        if (ids.equals(was)) return;
        if (was != null) for (String k : OlderChatSteps.keptPerLogin(n)) set.accept(k, null);
        set.accept(key, ids);
    }

    /** The networks with an account signed in (or signing in), for "Load older chats". */
    Set<Network> withLogins() {
        Set<Network> out = java.util.EnumSet.noneOf(Network.class);
        for (Account a : accounts()) {
            if (a.status() != AccountStatus.NEEDS_LOGIN && a.status() != AccountStatus.NOT_AVAILABLE) out.add(a.network());
        }
        return out;
    }

    /** A "Load older chats" command to {@code n}'s bot: its reply, or a TimeoutException when none came in time. */
    String olderChatsCommand(Network n, String command, java.time.Duration patience) throws IOException, InterruptedException,
            java.util.concurrent.TimeoutException {
        if (bots.find(n) == null) throw new IOException(I18n.t("server.bridgeNotInUse", n.displayName()));
        String reply = bots.ask(n, command, patience);
        if (reply == null) throw new java.util.concurrent.TimeoutException(n.protocolId() + " " + command + ": no reply");
        return reply;
    }

    CompletableFuture<String> connectNetwork(Network network) {
        if (!network.isBridged()) return CompletableFuture.failedFuture(new MatrixException(0, null, I18n.t("error.networkUnsupported")));
        return CompletableFuture.supplyAsync(() -> {
            try {
                BridgeProvisioner p = provisioner;
                if (p != null) {
                    try {
                        p.ensure(network);
                    } catch (MatrixException e) {
                        throw e;
                    } catch (Exception e) {
                        throw new MatrixException(e.getMessage() != null ? e.getMessage() : e.toString(), e);
                    }
                }
                String roomId = bots.room(network);
                if (startsLoginByItself(network)) bots.send(roomId, botCommand(network, loginCommand(network)));
                waitForRoom(roomId);
                return roomId;
            } catch (MatrixException e) {
                throw e;
            } catch (Exception e) {
                throw new CompletionException(new MatrixException(userMessage(e), e));
            }
        }, core.io);
    }

    CompletableFuture<Void> disconnectNetwork(Network network) {
        return core.run(() -> {
            String roomId = bots.find(network);
            if (roomId == null) return;
            String reply = bots.ask(network, "list-logins");
            List<String> ids = new ArrayList<>();
            if (reply != null) {
                Matcher m = LOGIN_ID.matcher(reply);
                while (m.find()) ids.add(m.group(1));
            }
            if (ids.isEmpty()) bots.send(roomId, botCommand(network, "logout"));
            for (String id : ids) bots.send(roomId, botCommand(network, "logout " + id));
            Thread.sleep(1500);
            afterLogout(provisioner, network, refreshLoginsNow(network));
        });
    }

    CompletableFuture<Void> disconnectAccount(Account account) {
        String prefix = account.network().protocolId() + ":";
        if (!account.id().startsWith(prefix)) return disconnectNetwork(account.network());
        String loginId = account.id().substring(prefix.length());
        return core.run(() -> {
            String roomId = bots.find(account.network());
            if (roomId == null) return;
            bots.send(roomId, botCommand(account.network(), "logout " + loginId));
            Thread.sleep(1500);
            afterLogout(provisioner, account.network(), refreshLoginsNow(account.network()));
        });
    }

    CompletableFuture<Void> cancelLogin(Network network, String botChatId) {
        return core.run(() -> bots.send(botChatId, botCommand(network, "cancel")));
    }

    void refreshLogins(Network n) {
        if (!refreshingLogins.add(n)) return;
        core.io.execute(() -> {
            try {
                Thread.sleep(1000);
                refreshLoginsNow(n);
            } catch (Exception e) {
                System.err.println("list-logins failed for " + n + ": " + e);
            } finally {
                refreshingLogins.remove(n);
            }
        });
    }

    /**
     * Sends {@code list-logins} to the bridge bot and caches the answer (also in Settings, to skip it next start).
     * Returns the logins the bridge answered with, or null when it gave no answer.
     */
    private @Nullable List<Login> refreshLoginsNow(Network n) throws IOException, InterruptedException {
        List<Login> parsed;
        BridgeLogin api = bridgeLogin(n);
        if (api != null) {
            // The bridge's own API (local server): no bot chat needed, and it carries each account's state.
            parsed = new ArrayList<>();
            for (BridgeSignIn.Account a : api.accounts()) parsed.add(new Login(a.id(), a.name(), a.state()));
        } else {
            String reply = bots.ask(n, statusCommand(n));
            if (reply == null) return null;
            parsed = n == Network.DISCORD ? parseDiscordPing(reply) : parseLogins(reply);
        }
        logins.put(n, parsed);
        shared.signedInHere(n, parsed); // signed in by hand after the vault's values failed: its line says so
        forgetOlderChatsOnNewLogin(n, parsed, Settings.get()::getString, Settings.get()::set);
        maybeResyncChats(n, parsed);
        discord.maybePauseArchivedGuilds(n, parsed);
        Settings.get().set(LoginsCache.key(n.protocolId()), LoginsCache.format(System.currentTimeMillis(),
                parsed.stream().map(l -> new LoginsCache.Row(l.id(), l.name(), l.state())).toList()));
        loginsCachedAt.put(n, System.currentTimeMillis());
        lastAccounts = accounts();
        core.fire(Listener::accountsChanged);
        return parsed;
    }

    /**
     * After the person logged out and the bridge answered with the logins left ({@code answer}, null when it didn't
     * answer): none left, so its bridge stops. Never from a refresh alone, which can come back empty mid-sign-in.
     */
    static void afterLogout(@Nullable BridgeProvisioner p, Network n, @Nullable List<Login> answer) {
        if (n == Network.TELEGRAM && answer != null && answer.isEmpty()) TelegramHandoff.signedOutHere(); // the person's choice: never asked in again
        if (p != null && answer != null && answer.isEmpty()) p.loggedOut(n);
    }

    private final Map<Network, Long> loginsCachedAt = new ConcurrentHashMap<>();

    /** Cached {@code list-logins} answers, read at start so accounts show before the first sync finishes. */
    void loadCachedLogins() {
        for (Network n : Network.values()) {
            if (!n.isBridged()) continue;
            LoginsCache.Cached cached = LoginsCache.parse(Settings.get().getString(LoginsCache.key(n.protocolId())));
            if (cached == null) continue;
            logins.put(n, new ArrayList<>(cached.rows().stream().map(r -> new Login(r.id(), r.name(), r.state())).toList()));
            loginsCachedAt.put(n, cached.at());
        }
    }

    /** After the first sync: re-check networks with no cache, no logins, or a cache over 6 h old. */
    void refreshStaleLogins() {
        for (Network n : Network.values()) {
            if (!n.isBridged()) continue;
            List<Login> known = logins.get(n);
            // Cached logins skip refreshLoginsNow, which also checks this; logins made through the bridge API
            // have no bot chat, so this comes before that check.
            if (known != null && !known.isEmpty()) {
                maybeResyncChats(n, known);
                discord.maybePauseArchivedGuilds(n, known);
            }
            if (bots.find(n) == null) continue;
            long ts = loginsCachedAt.getOrDefault(n, 0L);
            // An empty cache ("not logged in") is always re-checked: a login may have happened since.
            if (known == null || known.isEmpty() || System.currentTimeMillis() - ts > LOGINS_MAX_AGE_MS) refreshLogins(n);
        }
    }

    /**
     * Asks the bridge to go through your chat list again ({@code sync-chats}): Telegram only does it once, at
     * login, so chats beyond the old limit never arrive otherwise. Completes with the bridge's answer.
     */
    CompletableFuture<String> syncChats(Network n) {
        if (n != Network.TELEGRAM) return CompletableFuture.failedFuture(new UnsupportedOperationException("syncChats"));
        return core.call(() -> {
            String reply = bots.query(n, "sync-chats", java.time.Duration.ofMinutes(10));
            requireSuccess(reply);
            Settings.get().set("telegram.chatSyncLimit", Integer.toString(BridgePorts.TELEGRAM_CREATE_LIMIT));
            return reply;
        });
    }

    /** Once per limit raise, after Telegram's login is confirmed (in the background; failures retry next start). */
    private void maybeResyncChats(Network n, List<Login> parsed) {
        if (n != Network.TELEGRAM || parsed.isEmpty() || provisioner == null) return;
        if (!needsChatResync(Settings.get().getString("telegram.chatSyncLimit"), BridgePorts.TELEGRAM_CREATE_LIMIT)) return;
        if (!resyncStarted.add(n)) return;
        resyncAttempt(n, 1);
    }

    /** Right after start the server and bridges are still settling: wait a bit, and retry a failed attempt. */
    private void resyncAttempt(Network n, int attempt) {
        CompletableFuture.delayedExecutor(attempt == 1 ? 20 : 45, java.util.concurrent.TimeUnit.SECONDS, core.io).execute(() -> {
            var _ = syncChats(n).whenComplete((r, err) -> {
                if (err == null) return;
                Throwable root = err;
                while (root.getCause() != null) root = root.getCause();
                System.err.println("Telegram chat resync attempt " + attempt + " failed: " + root.getClass().getSimpleName()
                        + ": " + root.getMessage());
                if (attempt < 3) resyncAttempt(n, attempt + 1);
            });
        });
    }

    private final Set<Network> resyncStarted = ConcurrentHashMap.newKeySet();

    private void waitForRoom(String roomId) throws InterruptedException {
        for (int i = 0; i < 20 && core.chat(roomId) == null; i++) Thread.sleep(250);
    }
}
