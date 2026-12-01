package app.unichat.matrix;

import app.unichat.bridge.SessionFields;
import app.unichat.login.BridgeLogin;
import app.unichat.model.Network;
import app.unichat.service.SignInOutcome;
import app.unichat.service.SignInOutcome.State;
import app.unichat.service.SignsInShared;
import app.unichat.support.SharedSession;
import app.unichat.support.Threads;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.FutureTask;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * Signs in by itself, through the bridge's normal login, each cookie/token account the vault carries and this computer
 * lacks ({@link SharedSession}, the table in {@code server/CLAUDE.md}): the same steps as by hand, the values submitted
 * from the vault. One sign-in at a time, on a thread of its own: the cloud's round hands them over and goes on.
 *
 * <p>The values are strangers' as far as this computer knows: each one is checked with {@link SessionFields#valid}
 * before anything is asked of a bridge, and only the fields a step asks for are submitted. A value is never logged,
 * thrown or shown: a bridge's message that repeats one has it taken out.
 */
final class SharedSignIn implements SignsInShared {
    /** Installs and starts a network's bridge when the local server provides it. */
    @FunctionalInterface
    interface Preparer {
        void prepare(Network n) throws Exception; // NOPMD: SignatureDeclareThrowsException, passes on what BridgeProvisioner throws
    }

    /** A command to a network's bridge bot, and its reply. */
    @FunctionalInterface
    interface BotQuery {
        String query(Network n, String command) throws IOException, InterruptedException;
    }

    /** How long legacy Discord's bot is given to answer a token: it connects to Discord first. */
    static final Duration BOT_WAIT = Duration.ofMinutes(1);

    private final Function<Network, @Nullable BridgeLogin> logins;
    private final Preparer prepare;
    private final BotQuery bot;
    private final Duration wait;
    /** One at a time; the thread ends when idle, so a session that ends leaves none behind. */
    private final ExecutorService one = new ThreadPoolExecutor(0, 1, 30, TimeUnit.SECONDS, new LinkedBlockingQueue<>(),
            Threads.daemon("shared-sign-in"));
    /** Account key → its latest outcome, in the order they came. */
    private final Map<String, SignInOutcome> latest = new LinkedHashMap<>();
    /** Account key → the hash of values the bridge refused: never tried again until they change. */
    private final Map<String, String> refused = new ConcurrentHashMap<>();
    private final List<Consumer<SignInOutcome>> listeners = new CopyOnWriteArrayList<>();

    /**
     * @param logins a network's login API, null when it has none (no local server)
     * @param wait   how long the Discord bot is given to answer the token
     */
    SharedSignIn(Function<Network, @Nullable BridgeLogin> logins, Preparer prepare, BotQuery bot, Duration wait) {
        this.logins = logins;
        this.prepare = prepare;
        this.bot = bot;
        this.wait = wait;
    }

    /** Signs in each of {@code sessions} missing here, after any already asked; completes with how each one ended. */
    @Override
    public CompletableFuture<List<SignInOutcome>> signIn(List<SharedSession> sessions) {
        List<SharedSession> copy = List.copyOf(sessions);
        return CompletableFuture.supplyAsync(() -> {
            List<SignInOutcome> done = new ArrayList<>();
            for (SharedSession s : copy) {
                if (Thread.currentThread().isInterrupted()) break;
                SignInOutcome o = one(s);
                if (o != null) done.add(o);
            }
            return done;
        }, one);
    }

    /** The latest outcome of each account tried in this session. */
    @Override
    public List<SignInOutcome> outcomes() {
        synchronized (latest) {
            return List.copyOf(latest.values());
        }
    }

    /** {@code l} hears each outcome as it happens, signing in included (on the sign-in's thread). */
    void listen(Consumer<SignInOutcome> l) {
        listeners.add(l);
    }

    /** What the service does on each outcome: the bridge's accounts read again once signed in, and the accounts changed. */
    static Consumer<SignInOutcome> told(Consumer<Network> finished, Runnable changed) {
        return o -> {
            if (o.state() == State.SIGNED_IN) finished.accept(o.network());
            changed.run();
        };
    }

    /** One account: its outcome, or null when it's none of this computer's to sign in (or already here). */
    private @Nullable SignInOutcome one(SharedSession s) {
        Network n = Network.fromProtocolId(s.bridge());
        if (n == null || s.gone() || s.fields().isEmpty() || !SessionFields.shared(s.bridge())) return null;
        String hash = s.valuesHash();
        if (refusedBefore(s.key(), hash)) return null;
        if (!s.fields().entrySet().stream().allMatch(e -> SessionFields.valid(s.bridge(), e.getKey(), e.getValue()))) {
            return refusedValues(s, n, hash, null);
        }
        try {
            prepare.prepare(n);
            return n == Network.DISCORD ? discord(s, n, hash) : throughBridge(s, n, hash);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        } catch (Exception e) {
            // Not the values' fault (the bridge didn't start, the network is down): tried again when they come again.
            System.err.println("Shared sign-in: " + s.bridge() + " couldn't go on (" + e.getClass().getSimpleName() + ")");
            return tell(new SignInOutcome(n, s.account(), State.FAILED, scrub(e.getMessage(), s)));
        }
    }

    private @Nullable SignInOutcome throughBridge(SharedSession s, Network n, String hash) throws IOException, InterruptedException {
        BridgeLogin api = logins.apply(n);
        if (api == null) return null;
        if (api.accounts().stream().anyMatch(a -> a.id().equals(s.account()))) return null;
        tell(new SignInOutcome(n, s.account(), State.SIGNING_IN, null));
        String flow = SessionFields.flow(s.bridge(), s.fields()).orElse(null);
        if (flow == null || api.flows().stream().noneMatch(f -> f.id().equals(flow))) return refusedValues(s, n, hash, null);
        BridgeLogin.Step step = api.start(flow);
        try {
            Map<String, String> values = valuesFor(step, s.fields());
            if (values == null) {
                api.cancel(step);
                return refusedValues(s, n, hash, null);
            }
            BridgeLogin.Step next = skipHistoryPin(api, s.bridge(), api.submit(step, values));
            if (next.isComplete()) return signedIn(s, n);
            // A step only the person can do (a QR, a code, X's PIN): never waited for here.
            api.cancel(next);
            return refusedValues(s, n, hash, next.instructions().isBlank() ? null : scrub(next.instructions(), s));
        } catch (BridgeLogin.BridgeLoginException e) {
            api.cancel(step);
            return refusedValues(s, n, hash, scrub(e.getMessage(), s));
        }
    }

    /**
     * The values {@code step} asks for, by its own field ids, taken from {@code fields}; null when it's not a step values
     * fill or one it requires isn't there (a new bridge version: signed in again by hand).
     */
    private static @Nullable Map<String, String> valuesFor(BridgeLogin.Step step, Map<String, String> fields) {
        Map<String, Boolean> asked = new LinkedHashMap<>();
        BridgeLogin.CookieParams cookies = step.cookies();
        if ("cookies".equals(step.type()) && cookies != null) {
            for (BridgeLogin.CookieField f : cookies.fields()) asked.put(f.id(), f.required());
        } else if ("user_input".equals(step.type())) {
            for (BridgeLogin.Field f : step.fields()) asked.put(f.id(), !f.optional());
        } else {
            return null;
        }
        Map<String, String> out = new LinkedHashMap<>();
        for (Map.Entry<String, Boolean> a : asked.entrySet()) {
            String v = a.getKey().equals(SessionFields.FLOW) ? null : fields.get(a.getKey());
            if (v != null) out.put(a.getKey(), v);
            else if (a.getValue()) return null;
        }
        return out.isEmpty() ? null : out;
    }

    /** Meta's encrypted-history PIN, when it asks: submitted empty to skip it, as the person would. */
    private static BridgeLogin.Step skipHistoryPin(BridgeLogin api, String bridge, BridgeLogin.Step next) throws IOException, InterruptedException {
        SessionFields.FollowUp f = SessionFields.followUp(bridge).orElse(null);
        if (f == null || f.typedByThePerson() || !"user_input".equals(next.type()) || !f.stepId().equals(next.stepId())) return next;
        return api.submit(next, Map.of(f.fieldId(), ""));
    }

    /** Legacy Discord: no login API, its bot's {@code login-token} command, unless it's signed in already. */
    private @Nullable SignInOutcome discord(SharedSession s, Network n, String hash) throws IOException, InterruptedException {
        if (!BridgeProtocol.parseDiscordPing(bot.query(n, BridgeProtocol.statusCommand(n))).isEmpty()) return null;
        tell(new SignInOutcome(n, s.account(), State.SIGNING_IN, null));
        String token = s.fields().get("token");
        if (token == null) return refusedValues(s, n, hash, null);
        FutureTask<String> ask = new FutureTask<>(() -> bot.query(n, "login-token user " + token));
        Thread asking = Thread.ofVirtual().name("shared-sign-in-discord").start(ask);
        String reply;
        try {
            reply = ask.get(wait.toNanos(), TimeUnit.NANOSECONDS);
        } catch (TimeoutException e) {
            // The token was sent (an interrupt never stops a send that started): only the wait for its reply ends.
            asking.interrupt();
            System.err.println("Shared sign-in: discord's bot didn't answer in time");
            return tell(new SignInOutcome(n, s.account(), State.FAILED, null));
        } catch (ExecutionException e) {
            Throwable cause = e.getCause() == null ? e : e.getCause();
            System.err.println("Shared sign-in: discord couldn't go on (" + cause.getClass().getSimpleName() + ")");
            return tell(new SignInOutcome(n, s.account(), State.FAILED, scrub(cause.getMessage(), s)));
        }
        if (reply.toLowerCase(Locale.ROOT).contains("successfully logged in")) return signedIn(s, n);
        return refusedValues(s, n, hash, scrub(reply, s));
    }

    /** Whether {@code key}'s values with {@code hash} were refused already (compared in constant time: a hash of secrets). */
    private boolean refusedBefore(String key, String hash) {
        String was = refused.get(key);
        return was != null && java.security.MessageDigest.isEqual(was.getBytes(java.nio.charset.StandardCharsets.UTF_8),
                hash.getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    private SignInOutcome signedIn(SharedSession s, Network n) {
        refused.remove(s.key());
        return tell(new SignInOutcome(n, s.account(), State.SIGNED_IN, null));
    }

    /** The values didn't sign in: shown as "sign in again", and not tried again until they change. */
    private SignInOutcome refusedValues(SharedSession s, Network n, String hash, @Nullable String why) {
        refused.put(s.key(), hash);
        System.err.println("Shared sign-in: " + s.bridge() + " refused its values");
        return tell(new SignInOutcome(n, s.account(), State.FAILED, why));
    }

    private SignInOutcome tell(SignInOutcome o) {
        synchronized (latest) {
            latest.put(o.network().protocolId() + "/" + o.account(), o);
        }
        for (Consumer<SignInOutcome> l : listeners) l.accept(o);
        return o;
    }

    /** {@code text} with every value of {@code s} in it taken out; null when there's no text. */
    static @Nullable String scrub(@Nullable String text, SharedSession s) {
        if (text == null || text.isBlank()) return null;
        String out = text;
        for (Map.Entry<String, String> e : s.fields().entrySet()) {
            if (!e.getKey().equals(SessionFields.FLOW) && !e.getValue().isEmpty()) out = out.replace(e.getValue(), "…");
        }
        return out;
    }
}
