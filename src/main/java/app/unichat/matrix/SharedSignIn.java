package app.unichat.matrix;

import app.unichat.api.BridgeSignIn;

import app.unichat.bridge.BridgeStates;
import app.unichat.bridge.SessionFields;
import app.unichat.login.BridgeLogin;
import app.unichat.model.Network;
import app.unichat.service.SignInOutcome;
import app.unichat.service.SignInOutcome.State;
import app.unichat.service.SignsInShared;
import app.unichat.settings.KeptSecrets;
import app.unichat.support.SharedSession;
import app.unichat.support.Threads;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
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
    /** X Chat's PIN: four digits, nothing else ever reaches the bridge. */
    private static final java.util.regex.Pattern PIN = java.util.regex.Pattern.compile("[0-9]{4}");
    /**
     * Legacy Discord's bot refusing the token itself, as opposed to any other trouble: its exact replies, read in
     * mautrix-discord v0.7.7 and again in v0.7.8 (github.com/mautrix/discord, commands.go {@code fnLoginToken}, the
     * same in both): "Invalid token" when it doesn't decode, and "Error connecting to Discord: %v" where Discord closed
     * the gateway with 4004 (Authentication failed), which its discordgo (beeper/discordgo 8051e14a4471, v0.7.8's
     * 254c365ffed5, both over coder/websocket v1.8.14) words "failed to get reader: received close frame: status =
     * StatusCode(4004) and reason = …". Any other reply (another close code, a network error) is tried again.
     */
    private static final java.util.regex.Pattern TOKEN_REFUSED =
            java.util.regex.Pattern.compile("(?m)^Invalid token$|^Error connecting to Discord: .*\\bstatus = StatusCode\\(4004\\)");
    /** What bridgev2 answers for a login process it no longer has (expired, or the bridge started again). */
    private static final String LOGIN_GONE = "M_NOT_FOUND";

    /**
     * A login signed in up to a PIN only the person knows, waiting for it.
     *
     * @param hash the vault values' hash, kept so a cancel remembers them as refused
     */
    private record Waiting(BridgeLogin api, BridgeSignIn.Step step, SharedSession session, Network network,
                           SessionFields.FollowUp pin, String hash) {
        Waiting at(BridgeSignIn.Step now) {
            return new Waiting(api, now, session, network, pin, hash);
        }
    }

    private final Function<Network, @Nullable BridgeLogin> logins;
    private final Preparer prepare;
    private final BotQuery bot;
    private final Duration wait;
    private final RefusedValues kept;
    private final SettingMap replaced;
    /** The kept PINs and Telegram passwords ({@link KeptAnswers}): from the vault, never one refused here. */
    private final KeptAnswers answers;
    private final java.time.InstantSource clock;
    /**
     * Account key and values' hash → when a sign-in that failed for a reason not the values' goes again (1 minute,
     * doubling to an hour): the cloud hands the entries every round, and the bridge isn't readied each time.
     */
    private final Map<String, Retry> retries = new ConcurrentHashMap<>();
    /** One at a time; the thread ends when idle, so a session that ends leaves none behind. */
    private final ExecutorService one = new ThreadPoolExecutor(0, 1, 30, TimeUnit.SECONDS, new LinkedBlockingQueue<>(),
            Threads.daemon("shared-sign-in"));
    /** Account key → its latest outcome, in the order they came. */
    private final Map<String, SignInOutcome> latest = new LinkedHashMap<>();
    /**
     * Account key → the hash of values signed in or found here in this session: the cloud hands the vault's entries again
     * each round (so a failure that wasn't the values' is tried again), and these are never asked of a bridge again.
     */
    private final Map<String, String> settled = new ConcurrentHashMap<>();
    /** Account key → its login waiting for the person's PIN. */
    private final Map<String, Waiting> waiting = new ConcurrentHashMap<>();
    private final List<Consumer<SignInOutcome>> listeners = new CopyOnWriteArrayList<>();
    /**
     * The hash of the session this computer holds ({@link SessionFields#identity}) by account key, as {@link #here} last
     * gave it: unknown for an account not in it.
     */
    private volatile Map<String, String> ownSessions = Map.of();
    /**
     * Working values here are replaced by the vault's at most once in this long per account: two computers whose sites
     * renew the session itself would otherwise take each other's in turn, a login each round.
     */
    static final Duration REPLACE_EVERY = Duration.ofHours(24);
    /**
     * Account keys whose working values here are being replaced by the vault's: only their success is shown (they work
     * meanwhile), a failure or refusal is quiet and its retry waits.
     */
    private final Set<String> replacing = ConcurrentHashMap.newKeySet();
    /** Told when a line goes (an ask for Telegram that ended quietly): the accounts are drawn again. */
    private final List<Runnable> forgotten = new CopyOnWriteArrayList<>();
    /** Telegram's passes ({@link TelegramHandoff}); its thread starts with the first one. */
    private final java.util.concurrent.ScheduledExecutorService handoffTimer = Threads.oneTimer("telegram-handoff");
    /** Telegram, let in from another computer of the person's or letting one in. */
    private final TelegramHandoff telegram;
    /** How long a login step left for the person is offered ({@link PasswordLeft#LEFT_FOR}). */
    static final Duration LEFT_FOR = PasswordLeft.LEFT_FOR;
    /** Telegram's login left for the person at its two-step password. */
    private final PasswordLeft passwordLeft;

    /**
     * @param logins a network's login API, null when it has none (no local server)
     * @param wait   how long the Discord bot is given to answer the token
     * @param kept     the values the bridges refused, kept across launches: never tried again until they change
     * @param replaced when each account's working values here were last replaced by the vault's, kept across launches
     * @param clock  when a failure is tried again
     */
    SharedSignIn(Function<Network, @Nullable BridgeLogin> logins, Preparer prepare, BotQuery bot, Duration wait, RefusedValues kept, SettingMap replaced,
                 java.time.InstantSource clock) {
        this.kept = kept;
        this.replaced = replaced;
        this.clock = clock;
        this.answers = new KeptAnswers(clock);
        this.passwordLeft = new PasswordLeft(clock);
        this.logins = logins;
        this.prepare = prepare;
        this.bot = bot;
        this.wait = wait;
        TelegramAsk.Lines lines = new TelegramAsk.Lines() {
            @Override public void tell(SignInOutcome o) { SharedSignIn.this.tell(o); }

            @Override public void untell(Network n, String account) { forget(key(n, account)); }

            @Override public void password(BridgeSignIn.Step step) { waitForPassword(step); }
        };
        this.telegram = new TelegramHandoff(logins, prepare, new TelegramAsk(lines, clock, answers), new TelegramAccept(clock), (after, pass) -> {
            try {
                var _ = handoffTimer.schedule(pass, after.toMillis(), TimeUnit.MILLISECONDS);
            } catch (java.util.concurrent.RejectedExecutionException e) {
                // The session ended: no more passes.
            }
        });
    }

    /**
     * {@code step} left for the person; once the bridge's login is over ({@link #LEFT_FOR}) the line waiting for it says
     * what its button does now: the sign-in starts again, its code asked again ({@link #retell}).
     */
    private void waitForPassword(BridgeSignIn.Step step) {
        passwordLeft.left(step);
        try {
            var _ = handoffTimer.schedule(this::retell, LEFT_FOR.toMillis(), TimeUnit.MILLISECONDS);
        } catch (java.util.concurrent.RejectedExecutionException e) {
            // The session ended: no line to tell.
        }
    }

    /** A line waiting for Telegram's password whose login is over: told again, saying the sign-in starts over. */
    void retell() {
        for (SignInOutcome o : outcomes()) {
            SignInOutcome was;
            synchronized (latest) {
                was = latest.get(key(o.network(), o.account()));
            }
            if (was != null && !was.equals(o)) tell(o);
        }
    }

    @Override
    public void handOver(app.unichat.service.Handover h) {
        telegram.use(h);
    }

    @Override
    public BridgeSignIn.@Nullable Step leftAt(Network n) {
        return n == Network.TELEGRAM ? passwordLeft.take() : null;
    }

    @Override
    public void leftGone(Network n) {
        if (n != Network.TELEGRAM) return;
        passwordLeft.gone();
        retell();
    }

    @Override
    public void answered(Network n, BridgeSignIn.Step asked, Map<String, String> values, BridgeSignIn.Step next) {
        if (n != Network.TELEGRAM || !next.isComplete()) return;
        telegram.signedInByHand(); // a line waiting for the password goes
        String id = next.userLoginId();
        if (id == null || !TelegramAsk.passwordStep(asked)) return;
        asked.fields().stream().filter(f -> "password".equals(f.type())).map(f -> values.get(f.id())).filter(java.util.Objects::nonNull)
                .findFirst().ifPresent(p -> answers.took(KeptSecrets.Kind.PASSWORD, app.unichat.support.HandoffRequest.TELEGRAM, id, p));
    }

    /** {@code r} runs when a line goes. */
    void onForgotten(Runnable r) {
        forgotten.add(r);
    }

    /** {@code key}'s line goes, and whoever draws them hears it. */
    private void forget(String key) {
        SignInOutcome was;
        synchronized (latest) {
            was = latest.remove(key);
        }
        if (was != null) forgotten.forEach(Runnable::run);
    }

    @Override
    public void here(List<SharedSession> mine) {
        Map<String, String> sessions = new java.util.HashMap<>();
        for (SharedSession s : mine) {
            String id = identityHash(s);
            if (id != null) sessions.put(s.key(), id);
        }
        ownSessions = Map.copyOf(sessions);
    }

    /** The hash of the secret that says which session {@code s} is; null when it holds none. */
    private static @Nullable String identityHash(SharedSession s) {
        String id = SessionFields.identity(s.bridge(), s.fields());
        return id == null ? null : app.unichat.support.Hashes.sha256(s.bridge() + ":" + id);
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

    @Override
    public void carried(Set<String> keys) {
        retries.keySet().removeIf(tried -> !keys.contains(accountOf(tried)));
    }

    /** The latest outcome of each account tried in this session. */
    @Override
    public List<SignInOutcome> outcomes() {
        synchronized (latest) {
            return latest.values().stream().map(passwordLeft::asItStands).toList();
        }
    }

    @Override
    public CompletableFuture<SignInOutcome> submitPin(Network network, String account, String pin) {
        return onItsThread(() -> pinNow(network, account, pin), network, account);
    }

    @Override
    public CompletableFuture<SignInOutcome> cancelPin(Network network, String account) {
        return onItsThread(() -> {
            Waiting w = waiting.remove(key(network, account));
            if (w == null) return lastOr(network, account);
            w.api().cancel(w.step());
            return refusedValues(w.session(), network, w.hash(), null);
        }, network, account);
    }

    /** {@code work} on the sign-ins' thread; after {@link #stop} (the session ended) it fails without running. */
    private CompletableFuture<SignInOutcome> onItsThread(java.util.function.Supplier<SignInOutcome> work, Network n, String account) {
        try {
            return CompletableFuture.supplyAsync(work, one);
        } catch (java.util.concurrent.RejectedExecutionException e) {
            return CompletableFuture.completedFuture(new SignInOutcome(n, account, State.FAILED, app.unichat.support.I18n.t("sharedSignIn.stopped")));
        }
    }

    /** The session ends: the sign-in under way stops (its line says it failed), the rest never start. */
    void stop() {
        one.shutdownNow();
        handoffTimer.shutdownNow();
    }

    /**
     * The bridge's logins on {@code n} as just read: an account it lists as working, shown failed or waiting for its PIN
     * here (signed in by hand meanwhile), is shown signed in, with the name the bridge gives it.
     */
    void signedInHere(Network n, List<BridgeProtocol.Login> here) {
        for (BridgeProtocol.Login l : here) {
            if (loggedOut(l.state())) continue;
            String key = key(n, l.id());
            SignInOutcome was;
            synchronized (latest) {
                was = latest.get(key);
            }
            // Shown failed and signed in meanwhile: its failure's wait goes. One never shown (working values here the
            // vault's didn't replace) keeps waiting, or each round would try it at once.
            if (was == null || was.state() == State.SIGNED_IN || was.state() == State.SIGNING_IN) continue;
            retries.keySet().removeIf(t -> accountOf(t).equals(key));
            waiting.remove(key);
            tell(new SignInOutcome(n, l.id(), State.SIGNED_IN, null, l.name()));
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

    /**
     * One account: its outcome, or null when it's none of this computer's to sign in (or already here, or waiting, or a
     * failure whose next try isn't due). A failure that isn't the values' waits longer each time.
     */
    private @Nullable SignInOutcome one(SharedSession s) {
        Network n = Network.fromProtocolId(s.bridge());
        if (n == null || s.gone() || s.fields().isEmpty() || !SessionFields.shared(s.bridge())) return null;
        String hash = s.valuesHash();
        if (RefusedValues.same(settled.get(s.key()), hash) || kept.refused(s.key(), hash) || waiting.containsKey(s.key())) return null;
        String tried = tried(s.key(), hash);
        retries.keySet().removeIf(t -> accountOf(t).equals(s.key()) && !t.equals(tried)); // its values changed: the old ones' wait goes
        Retry due = retries.get(tried);
        if (due != null && !due.due(clock.instant())) return null;
        SignInOutcome o = attempt(s, n, hash);
        boolean wasReplacing = replacing.remove(s.key());
        if (o != null && o.state() == State.SIGNED_IN) System.err.println("Shared sign-in: " + s.bridge() + " signed in with the vault's session");
        if (o != null && o.state() == State.FAILED && !kept.refused(s.key(), hash)) retryLater(s.key(), hash);
        else if (o != null) retries.remove(tried);
        if (wasReplacing && o != null && o.state() == State.FAILED) {
            System.err.println("Shared sign-in: " + s.bridge() + " kept its own values, the vault's didn't go in");
            return null;
        }
        return o;
    }

    /** The key of a failure's wait: the account's key and its values' hash. */
    private static String tried(String key, String hash) {
        return key + "\n" + hash;
    }

    /** The account's key of a failure's wait. */
    private static String accountOf(String tried) {
        return tried.substring(0, tried.lastIndexOf('\n'));
    }

    /** A failure that isn't the values': tried again after a wait longer each time. */
    private void retryLater(String key, String hash) {
        retries.compute(tried(key, hash), (t, due) -> Retry.after(due, clock.instant()));
    }

    /** Signed in (here, by hand or by itself): no failure of it waits any more. */
    private void settle(String key, String hash) {
        settled.put(key, hash);
        retries.keySet().removeIf(t -> accountOf(t).equals(key));
    }

    private @Nullable SignInOutcome attempt(SharedSession s, Network n, String hash) {
        if (!s.fields().entrySet().stream().allMatch(e -> SessionFields.valid(s.bridge(), e.getKey(), e.getValue()))) {
            return refusedValues(s, n, hash, null);
        }
        try {
            prepare.prepare(n);
            return n == Network.DISCORD ? discord(s, n, hash) : throughBridge(s, n, hash);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return endedMidWay(s, n);
        } catch (Exception e) {
            // Not the values' fault (the bridge didn't start, the network is down): tried again when they come again.
            System.err.println("Shared sign-in: " + s.bridge() + " couldn't go on (" + e.getClass().getSimpleName()
                    + whyText(cleaned(e.getMessage(), s)) + ")");
            return tell(new SignInOutcome(n, s.account(), State.FAILED, cleaned(e.getMessage(), s)));
        }
    }

    /** Stopped mid-way: a line that said "signing in" says it failed, never stays so. */
    private @Nullable SignInOutcome endedMidWay(SharedSession s, Network n) {
        SignInOutcome was;
        synchronized (latest) {
            was = latest.get(s.key());
        }
        return was != null && was.state() == State.SIGNING_IN
                ? tell(new SignInOutcome(n, s.account(), State.FAILED, app.unichat.support.I18n.t("sharedSignIn.stopped"))) : null;
    }

    private @Nullable SignInOutcome throughBridge(SharedSession s, Network n, String hash) throws IOException, InterruptedException {
        BridgeLogin api = logins.apply(n);
        if (api == null) return null;
        boolean signedIn = api.accounts().stream().anyMatch(a -> a.id().equals(s.account()) && !loggedOut(a.state()));
        if (signedIn && keptHere(s)) return hereAlready(s, hash);
        signingIn(s, n);
        return fromStart(api, s, n, hash, null);
    }

    /**
     * The bridge's login from its start with the vault's values; {@code pin}, when the person already typed it (a PIN
     * step that expired), goes to the new PIN step.
     */
    private SignInOutcome fromStart(BridgeLogin api, SharedSession s, Network n, String hash, @Nullable String pin)
            throws IOException, InterruptedException {
        @Nullable String pinGiven = pin != null ? pin : keptPin(s); // typed now, or once on one of the person's computers
        String flow = SessionFields.flow(s.bridge(), s.fields()).orElse(null);
        if (flow == null || api.flows().stream().noneMatch(f -> f.id().equals(flow))) return refusedValues(s, n, hash, null);
        BridgeSignIn.Step step = api.start(flow);
        try {
            Map<String, String> values = valuesFor(step, s.fields());
            if (values == null) {
                api.cancel(step);
                return refusedValues(s, n, hash, null);
            }
            BridgeSignIn.Step next = skipHistoryPin(api, s.bridge(), api.submit(step, values));
            SessionFields.FollowUp asked = personsPin(s.bridge(), next);
            if (asked != null) {
                Waiting w = new Waiting(api, next, s, n, asked, hash);
                if (pinGiven != null) return pinTo(w, pinGiven, false);
                waiting.put(s.key(), w);
                return tell(new SignInOutcome(n, s.account(), State.NEEDS_PIN, null));
            }
            return after(api, s, n, hash, next, null);
        } catch (InterruptedException e) {
            api.cancel(step); // the exception cleared the interrupt: the started login is cancelled, then it goes on
            Thread.currentThread().interrupt();
            throw e;
        } catch (BridgeSignIn.BridgeLoginException e) {
            api.cancel(step);
            if (!e.refused()) throw e; // the bridge's own trouble (a 5xx): tried again, never kept as refused
            String why = scrub(e.getMessage(), s);
            return refusedValues(s, n, hash, why == null || pinGiven == null ? why : scrub(why, pinGiven));
        } catch (IOException e) {
            api.cancel(step);
            throw e;
        }
    }

    /**
     * The step after everything was submitted ({@code pin}: the person's, when it was): signed in, or one only the person
     * can do (cancelled, never waited for), the bridge's words without a value or the PIN.
     */
    private SignInOutcome after(BridgeLogin api, SharedSession s, Network n, String hash, BridgeSignIn.Step next, @Nullable String pin)
            throws IOException, InterruptedException {
        if (next.isComplete()) return signedIn(api, s, n, next);
        api.cancel(next);
        String why = scrub(next.instructions(), s);
        return refusedValues(s, n, hash, why == null || pin == null ? why : scrub(why, pin));
    }

    /** The PIN step {@code next} is, when it's the one only the person can fill (X Chat's); null otherwise. */
    private static SessionFields.@Nullable FollowUp personsPin(String bridge, BridgeSignIn.Step next) {
        SessionFields.FollowUp f = SessionFields.followUp(bridge).orElse(null);
        return f != null && f.typedByThePerson() && "user_input".equals(next.type()) && f.stepId().equals(next.stepId()) ? f : null;
    }

    private SignInOutcome pinNow(Network n, String account, String pin) {
        String key = key(n, account);
        Waiting w = waiting.get(key);
        if (w == null) return lastOr(n, account);
        if (!PIN.matcher(pin).matches()) {
            return tell(new SignInOutcome(n, account, State.NEEDS_PIN, app.unichat.support.I18n.t("sharedSignIn.pinShape")));
        }
        try {
            return pinTo(w, pin, true);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            waiting.remove(key);
            return tell(new SignInOutcome(n, account, State.FAILED, app.unichat.support.I18n.t("sharedSignIn.stopped")));
        } catch (IOException | RuntimeException e) {
            System.err.println("Shared sign-in: " + w.session().bridge() + "'s PIN couldn't be sent (" + e.getClass().getSimpleName() + ")");
            String why = scrub(scrub(e.getMessage(), w.session()), pin);
            // The bridge didn't answer: the login still waits, the person can try again.
            if (waiting.containsKey(key)) return tell(new SignInOutcome(n, account, State.NEEDS_PIN, why));
            // The login its PIN started again failed (a 5xx): nothing waits now; tried again as any failure not the values'.
            retryLater(w.session().key(), w.hash());
            return tell(new SignInOutcome(n, account, State.FAILED, why));
        }
    }

    /**
     * {@code pin} to {@code w}'s step. Refused, the login waits for another; a step the bridge no longer has starts
     * again from the vault's values when {@code mayStartAgain} (once).
     */
    private SignInOutcome pinTo(Waiting w, String pin, boolean mayStartAgain) throws IOException, InterruptedException {
        SharedSession s = w.session();
        Network n = w.network();
        BridgeSignIn.Step next;
        try {
            next = w.api().submit(w.step(), Map.of(w.pin().fieldId(), pin));
        } catch (BridgeSignIn.BridgeLoginException e) {
            if (LOGIN_GONE.equals(e.errcode())) {
                waiting.remove(s.key());
                if (mayStartAgain) return fromStart(w.api(), s, n, w.hash(), pin);
                return tell(new SignInOutcome(n, s.account(), State.FAILED, app.unichat.support.I18n.t("sharedSignIn.loginGone")));
            }
            waiting.put(s.key(), w);
            if (e.refused()) forgetPin(s, pin); // a 5xx is the bridge's trouble, not the PIN's
            return tell(new SignInOutcome(n, s.account(), State.NEEDS_PIN, scrub(scrub(e.getMessage(), s), pin)));
        }
        if (personsPin(s.bridge(), next) != null) { // asked again: the PIN wasn't the one
            waiting.put(s.key(), w.at(next));
            forgetPin(s, pin);
            return tell(new SignInOutcome(n, s.account(), State.NEEDS_PIN, scrub(scrub(next.instructions(), s), pin)));
        }
        waiting.remove(s.key());
        SignInOutcome done = after(w.api(), s, n, w.hash(), next, pin);
        if (done.state() == State.SIGNED_IN) keepPin(s, pin);
        return done;
    }

    /** The PIN kept for {@code s}'s account (from the vault), null when none or one refused here before. */
    private @Nullable String keptPin(SharedSession s) {
        return answers.toSend(KeptSecrets.Kind.PIN, s.bridge(), s.account());
    }

    /** {@code pin}, which its network took, kept with the vault's secrets: the person's other computers sign in with it. */
    private void keepPin(SharedSession s, String pin) {
        answers.took(KeptSecrets.Kind.PIN, s.bridge(), s.account(), pin);
    }

    /** A PIN its network refused is never submitted by itself again ({@link KeptAnswers#refused}). */
    private void forgetPin(SharedSession s, String pin) {
        answers.refused(KeptSecrets.Kind.PIN, s.bridge(), s.account(), pin);
    }

    /** {@code text} without {@code s}'s values nor its kept PIN. */
    private static @Nullable String cleaned(@Nullable String text, SharedSession s) {
        String pin = KeptSecrets.get(KeptSecrets.Kind.PIN, s.bridge(), s.account());
        String out = scrub(text, s);
        return out == null || pin == null ? out : scrub(out, pin);
    }

    /**
     * The values {@code step} asks for, by its own field ids, taken from {@code fields}; null when it's not a step values
     * fill or one it requires isn't there (a new bridge version: signed in again by hand).
     */
    private static @Nullable Map<String, String> valuesFor(BridgeSignIn.Step step, Map<String, String> fields) {
        Map<String, Boolean> asked = new LinkedHashMap<>();
        BridgeSignIn.CookieParams cookies = step.cookies();
        if ("cookies".equals(step.type()) && cookies != null) {
            for (BridgeSignIn.CookieField f : cookies.fields()) asked.put(f.id(), f.required());
        } else if ("user_input".equals(step.type())) {
            for (BridgeSignIn.Field f : step.fields()) asked.put(f.id(), !f.optional());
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
    private static BridgeSignIn.Step skipHistoryPin(BridgeLogin api, String bridge, BridgeSignIn.Step next) throws IOException, InterruptedException {
        SessionFields.FollowUp f = SessionFields.followUp(bridge).orElse(null);
        if (f == null || f.typedByThePerson() || !"user_input".equals(next.type()) || !f.stepId().equals(next.stepId())) return next;
        return api.submit(next, Map.of(f.fieldId(), ""));
    }

    /** Legacy Discord: no login API, its bot's {@code login-token} command, unless it's signed in already. */
    private @Nullable SignInOutcome discord(SharedSession s, Network n, String hash) throws IOException, InterruptedException {
        if (!BridgeProtocol.parseDiscordPing(bot.query(n, BridgeProtocol.statusCommand(n))).isEmpty() && keptHere(s)) {
            return hereAlready(s, hash);
        }
        signingIn(s, n);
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
            return tell(new SignInOutcome(n, s.account(), State.FAILED, app.unichat.support.I18n.t("sharedSignIn.botNoAnswer")));
        } catch (InterruptedException e) {
            asking.interrupt();
            throw e;
        } catch (ExecutionException e) {
            Throwable cause = e.getCause() == null ? e : e.getCause();
            System.err.println("Shared sign-in: discord couldn't go on (" + why(cause, s) + ")");
            return tell(new SignInOutcome(n, s.account(), State.FAILED, scrub(cause.getMessage(), s)));
        }
        if (reply.toLowerCase(Locale.ROOT).contains("successfully logged in")) {
            kept.forget(s.key());
            settle(s.key(), hash);
            return tell(new SignInOutcome(n, s.account(), State.SIGNED_IN, null, BridgeProtocol.loggedInAs(reply)));
        }
        if (TOKEN_REFUSED.matcher(reply).find()) return refusedValues(s, n, hash, scrub(reply, s));
        // Any other answer (Discord unreachable, the bridge's own trouble): tried again, never kept as refused.
        System.err.println("Shared sign-in: discord's bot didn't sign in (not a refusal of the token)");
        return tell(new SignInOutcome(n, s.account(), State.FAILED, scrub(reply, s)));
    }

    /** "Signing in" told, unless its line says it failed: a failure tried again stays so until it ends otherwise. */
    private void signingIn(SharedSession s, Network n) {
        SignInOutcome was;
        synchronized (latest) {
            was = latest.get(s.key());
        }
        if (was == null || was.state() != State.FAILED) tell(new SignInOutcome(n, s.account(), State.SIGNING_IN, null));
    }

    /**
     * A login its bridge still lists but logged out (its state): not signed in here. Meta refused the session it had
     * (another computer's newer one is the vault's) and the login stayed, its cookies gone: the vault's values go in.
     */
    static boolean loggedOut(@Nullable String state) {
        return state != null && BridgeStates.NEEDS_LOGIN.contains(state);
    }

    /**
     * Signed in here with another session than the vault's: every computer uses the vault's, so it's submitted (the
     * bridge keeps the login and replaces its values). A session not known here, or holding no identity, isn't other.
     */
    private boolean otherSessionHere(SharedSession s) {
        String mine = ownSessions.get(s.key());
        String vaults = identityHash(s);
        return mine != null && vaults != null && !mine.equals(vaults);
    }

    /**
     * Signed in here: kept, unless with another session than the vault's (not only a renewed CSRF token or page id),
     * which then goes in its place ({@link #replacing}), once per {@link #REPLACE_EVERY} at most.
     */
    private boolean keptHere(SharedSession s) {
        if (!otherSessionHere(s)) return true;
        Instant now = clock.instant();
        Instant last = lastReplaced(s.key());
        if (last != null && now.isBefore(last.plus(REPLACE_EVERY))) return true;
        replaced.put(s.key(), now.toString());
        replacing.add(s.key());
        return false;
    }

    /** When {@code key}'s working values here were last replaced by the vault's, by this launch or an earlier one. */
    private @Nullable Instant lastReplaced(String key) {
        String at = replaced.get(key);
        try {
            return at == null ? null : Instant.parse(at);
        } catch (java.time.format.DateTimeParseException e) {
            return null; // not a time: as if never replaced
        }
    }

    /** Signed in here already (by hand, or on an earlier launch): left alone, and not asked again for these values. */
    private @Nullable SignInOutcome hereAlready(SharedSession s, String hash) {
        settle(s.key(), hash);
        return null;
    }

    /** Signed in: named as the bridge's whoami calls it, when it does. */
    private SignInOutcome signedIn(BridgeLogin api, SharedSession s, Network n, BridgeSignIn.Step complete) throws InterruptedException {
        kept.forget(s.key());
        settle(s.key(), s.valuesHash());
        String id = complete.userLoginId() != null ? complete.userLoginId() : s.account();
        String name = null;
        try {
            for (BridgeSignIn.Account a : api.accounts()) if (a.id().equals(id)) name = a.name();
        } catch (IOException e) {
            // Its id stands in for its name.
        }
        return tell(new SignInOutcome(n, s.account(), State.SIGNED_IN, null, name));
    }

    /** The values didn't sign in: shown as "sign in again", and not tried again until they change. */
    private SignInOutcome refusedValues(SharedSession s, Network n, String hash, @Nullable String why) {
        kept.refuse(s.key(), hash);
        System.err.println("Shared sign-in: " + s.bridge() + " refused its values");
        return tell(new SignInOutcome(n, s.account(), State.FAILED, why == null ? app.unichat.support.I18n.t("sharedSignIn.refused") : why));
    }

    /** What an account's line says now; failed when it has none (nothing waits for it). */
    private SignInOutcome lastOr(Network n, String account) {
        SignInOutcome was;
        synchronized (latest) {
            was = latest.get(key(n, account));
        }
        return was != null && was.state() != State.NEEDS_PIN ? was
                : tell(new SignInOutcome(n, account, State.FAILED, app.unichat.support.I18n.t("sharedSignIn.nothingWaits")));
    }

    private static String key(Network n, String account) {
        return n.protocolId() + "/" + account;
    }

    private SignInOutcome tell(SignInOutcome o) {
        if (o.state() != State.SIGNED_IN && o.state() != State.NEEDS_PIN && replacing.contains(key(o.network(), o.account()))) return o;
        synchronized (latest) {
            latest.put(key(o.network(), o.account()), o);
        }
        for (Consumer<SignInOutcome> l : listeners) l.accept(o);
        return o;
    }

    /** {@code text} with every value of {@code s} in it taken out; null when there's no text. */
    static @Nullable String scrub(@Nullable String text, SharedSession s) {
        if (text == null || text.isBlank()) return null;
        String out = text;
        for (Map.Entry<String, String> e : s.fields().entrySet()) {
            if (e.getKey().equals(SessionFields.FLOW) || e.getValue().isEmpty()) continue;
            for (String form : forms(e.getValue())) out = out.replace(form, "…");
        }
        return out;
    }

    /**
     * What stopped a sign-in, for the log: its kind and its message on one line with every value of {@code s} taken out
     * (a bridge that didn't answer its ping said only "MatrixException").
     */
    static String why(Throwable e, SharedSession s) {
        return e.getClass().getSimpleName() + whyText(scrub(e.getMessage(), s));
    }

    private static String whyText(@Nullable String message) {
        return message == null ? "" : ": " + message.replaceAll("\\p{Cntrl}+", " ");
    }

    /**
     * The forms a bridge may repeat {@code value} in, longest first: as stored, URL-decoded and URL-encoded (cookies travel
     * both ways) and quoted as Go's %q quotes it.
     */
    private static List<String> forms(String value) {
        Set<String> forms = new java.util.TreeSet<>(java.util.Comparator.comparingInt(String::length).reversed()
                .thenComparing(java.util.Comparator.naturalOrder()));
        forms.add(value);
        forms.add(java.net.URLEncoder.encode(value, java.nio.charset.StandardCharsets.UTF_8));
        forms.add(value.replace("\\", "\\\\").replace("\"", "\\\""));
        try {
            forms.add(java.net.URLDecoder.decode(value, java.nio.charset.StandardCharsets.UTF_8));
        } catch (IllegalArgumentException notEncoded) {
            // A "%" that starts no escape: the value has no decoded form.
        }
        forms.remove("");
        return List.copyOf(forms);
    }

    /** {@code text} with the PIN taken out. */
    private static @Nullable String scrub(@Nullable String text, String pin) {
        return text == null ? null : text.replace(pin, "…");
    }
}
