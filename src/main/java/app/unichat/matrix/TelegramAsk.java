package app.unichat.matrix;

import app.unichat.api.BridgeSignIn;
import app.unichat.api.Computer;
import app.unichat.login.BridgeLogin;
import app.unichat.model.Network;
import app.unichat.service.Handover;
import app.unichat.service.SignInOutcome;
import app.unichat.service.SignInOutcome.State;
import app.unichat.service.SignInTexts;
import app.unichat.settings.KeptSecrets;
import app.unichat.support.HandoffRequest;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.time.InstantSource;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

/**
 * A computer without Telegram asking one of the person's computers with it to let it in: its own bridge's QR login,
 * each token it shows (renewed every ~30 s) written to the vault for that computer ({@link HandoffRequest}), until it's
 * signed in, Telegram asks for the account's two-step password, or {@link #ASK_FOR} ends. The password is sent by
 * itself only when Telegram asks for it, and only the one kept in the vault ({@link KeptAnswers}); without one (or one
 * Telegram refused) the login is left at that step for the person ({@link Lines#password}), never cancelled. Every
 * other end says why, as a line and a notice, and is asked again after {@link Retry}'s wait. Signed in, it must be the
 * account the other computer's file names (its login id): another one (a token read from the vault and taken first by
 * someone else's Telegram) is signed out at once and told. This computer becomes a Telegram device of its own: no
 * session key travels. However an ask ends (the session's end too), its file goes before its login is cancelled, so
 * no token of it is left to accept. Each step is logged, never a token nor the password.
 */
final class TelegramAsk {
    /** How long one ask stays open, answered or not. */
    static final Duration ASK_FOR = Duration.ofMinutes(5);
    private static final String QR = "qr";

    /** Where the ask's line shows (Ajustes → Cuentas, with the vault's sign-ins). */
    interface Lines {
        void tell(SignInOutcome o);

        /** Its line goes: Telegram is signed in here. */
        void untell(Network n, String account);

        /** Telegram asks for the account's two-step password at {@code step} of this computer's login: the person types it there. */
        void password(BridgeSignIn.Step step);
    }

    /** Telegram's two-step password steps (asked, and asked again after a wrong one), as mautrix-telegram names them. */
    private static final String PASSWORD_STEP = "fi.mau.telegram.login.password";
    private static final String LOG = "Telegram from another computer: ";

    private final Lines lines;
    private final InstantSource clock;
    private final KeptAnswers kept;
    /** When the next ask may start after one that ended without a word; null: now. */
    private @Nullable Retry retry;
    /**
     * Telegram asked for the account's password (or a step Unichat can't answer), or let this computer into another
     * account: the person finishes it here, nothing asks again this session.
     */
    private boolean byHand;
    /** The account of the line shown now; null when none. */
    private @Nullable String shown;

    TelegramAsk(Lines lines, InstantSource clock, KeptAnswers kept) {
        this.lines = lines;
        this.clock = clock;
        this.kept = kept;
    }

    /**
     * One pass on a computer without Telegram: when one of {@code h}'s other computers has it working and it's time, an
     * ask through {@code api} from start to end (this blocks).
     */
    void pass(Handover h, BridgeLogin api) throws InterruptedException {
        Computer from = withTelegram(h.others().get());
        if (from == null || !due(h)) return;
        String account = account(from);
        boolean asking = false;
        try {
            if (api.flows().stream().noneMatch(f -> QR.equals(f.id()))) {
                System.err.println(LOG + "its bridge has no QR login");
                later();
                return;
            }
            asking = true;
            ask(h, api, from, account);
        } catch (VaultDidntAnswer e) {
            System.err.println(LOG + "the vault didn't answer (" + e.kind + ")");
            failed(h, from, account, SignInTexts.telegramVaultDidntAnswer(from.name()));
        } catch (java.io.InterruptedIOException e) {
            System.err.println(LOG + "stopped (" + e.getClass().getSimpleName() + ")"); // the session ends
        } catch (IOException | RuntimeException e) {
            System.err.println(LOG + "stopped (" + e.getClass().getSimpleName() + ")"); // never a token
            if (Thread.currentThread().isInterrupted()) return; // the session ends
            if (asking) failed(h, from, account, SignInTexts.telegramBridgeStopped(from.name()));
            else later();
        }
    }

    /** The vault didn't take this computer's ask: its cause is the vault's. */
    private static final class VaultDidntAnswer extends IOException {
        private static final long serialVersionUID = 1L;
        /** Its cause's kind, for the log (never its words: they could name a path). */
        final String kind;

        VaultDidntAnswer(IOException cause) {
            super(cause);
            kind = cause.getClass().getSimpleName();
        }
    }

    /** Whether an ask is due now: another computer has Telegram working, and no wait or password holds it back. */
    boolean due(Handover h) {
        Retry wait = retry;
        return !byHand && (wait == null || wait.due(clock.instant())) && withTelegram(h.others().get()) != null;
    }

    /** It couldn't start (the bridge didn't): asked again after a wait longer each time. */
    void later() {
        retry = Retry.after(retry, clock.instant());
    }

    /** Telegram is signed in here: no line of an ask stays, nothing waits. */
    void signedInHere() {
        String account = shown;
        if (account != null) lines.untell(Network.TELEGRAM, account);
        shown = null;
        retry = null;
    }

    private void ask(Handover h, BridgeLogin api, Computer from, String account) throws IOException, InterruptedException {
        tell(new SignInOutcome(Network.TELEGRAM, account, State.SIGNING_IN, null, null, from.name()));
        Instant until = clock.instant().plus(ASK_FOR);
        String id = UUID.randomUUID().toString();
        System.err.println(LOG + "asking " + from.name() + " to let this computer in");
        BridgeSignIn.Step step = api.start(QR);
        int posted = 0;
        try {
            while (true) {
                if (step.isComplete()) {
                    withdraw(h);
                    signedIn(h, api, step, from, account);
                    return;
                }
                if ("user_input".equals(step.type())) {
                    withdraw(h);
                    input(h, api, step, from, account);
                    return;
                }
                BridgeSignIn.Display shows = step.display();
                String url = shows == null ? null : shows.data();
                if (!clock.instant().isBefore(until)) {
                    System.err.println(LOG + from.name() + " didn't let it in within " + ASK_FOR.toMinutes() + " minutes (" + posted + " codes)");
                    cancelled(h, api, step, from, account, SignInTexts.telegramNoAnswer(from.name()));
                    return;
                }
                if (url == null || !HandoffRequest.token(HandoffRequest.TELEGRAM, url)) {
                    System.err.println(LOG + "its bridge showed no login code (" + step.type() + ")");
                    cancelled(h, api, step, from, account, SignInTexts.telegramNoCode(from.name()));
                    return;
                }
                post(h, new HandoffRequest(id, "", "", HandoffRequest.TELEGRAM, from.machine(), url, until));
                if (posted++ == 0) System.err.println(LOG + "its first login code is in the vault for " + from.name());
                step = api.await(step);
            }
        } catch (InterruptedException | IOException | RuntimeException e) {
            withdraw(h);
            BridgeSignIn.Step last = step;
            uninterrupted(() -> api.cancel(last));
            throw e;
        }
    }

    private static void post(Handover h, HandoffRequest ask) throws IOException {
        try {
            h.box().post(ask);
        } catch (java.io.InterruptedIOException e) {
            throw e; // the session ends
        } catch (IOException e) {
            throw new VaultDidntAnswer(e);
        }
    }

    /** The ask ended without its login: cancelled, and said why. */
    private void cancelled(Handover h, BridgeLogin api, BridgeSignIn.Step step, Computer from, String account, String why) {
        withdraw(h);
        uninterrupted(() -> api.cancel(step));
        failed(h, from, account, why);
    }

    /**
     * Telegram asks for something typed: its two-step password, answered with the one kept in the vault when there is one
     * that wasn't refused here, else left for the person at that step; any other step (none known) the person signs in
     * by hand. Nothing more is asked this session.
     */
    private void input(Handover h, BridgeLogin api, BridgeSignIn.Step step, Computer from, String account) throws InterruptedException {
        byHand = true;
        if (!passwordStep(step)) {
            System.err.println(LOG + "Telegram asked for a step this computer can't answer (" + step.stepId() + ")");
            uninterrupted(() -> api.cancel(step));
            ended(h, new SignInOutcome(Network.TELEGRAM, account, State.FAILED, SignInTexts.telegramCantFinish(), null, from.name()));
            return;
        }
        String want = telegramId(from);
        String password = want.isEmpty() ? null : kept.toSend(KeptSecrets.Kind.PASSWORD, HandoffRequest.TELEGRAM, want);
        if (password == null) {
            System.err.println(LOG + "Telegram asks for the account's two-step password, none kept: the person types it");
            leftForThePerson(h, step, from, account, SignInTexts.needsTelegramPassword());
            return;
        }
        System.err.println(LOG + "Telegram asks for the account's two-step password: the one kept in the vault is sent");
        BridgeSignIn.Step next;
        try {
            next = api.submit(step, passwordValues(step, password));
        } catch (BridgeSignIn.BridgeLoginException e) {
            System.err.println(LOG + "the two-step password wasn't taken (" + e.errcode() + ", " + (e.refused() ? "refused" : "the bridge's trouble") + ")");
            if (e.refused()) kept.refusedHere(KeptSecrets.Kind.PASSWORD, HandoffRequest.TELEGRAM, want, password);
            leftForThePerson(h, step, from, account, e.refused() ? SignInTexts.telegramPasswordRefused() : SignInTexts.needsTelegramPassword());
            return;
        } catch (IOException e) {
            System.err.println(LOG + "the two-step password couldn't be sent (" + e.getClass().getSimpleName() + ")");
            leftForThePerson(h, step, from, account, SignInTexts.needsTelegramPassword());
            return;
        }
        if (next.isComplete()) {
            signedIn(h, api, next, from, account);
            return;
        }
        if (passwordStep(next)) {
            System.err.println(LOG + "Telegram refused the two-step password kept in the vault: the person types it");
            kept.refusedHere(KeptSecrets.Kind.PASSWORD, HandoffRequest.TELEGRAM, want, password);
            leftForThePerson(h, next, from, account, SignInTexts.telegramPasswordRefused());
            return;
        }
        input(h, api, next, from, account);
    }

    /** Whether {@code step} is Telegram asking for the account's two-step password (again, after a wrong one). */
    static boolean passwordStep(BridgeSignIn.Step step) {
        return "user_input".equals(step.type()) && (step.stepId().equals(PASSWORD_STEP) || step.stepId().equals(PASSWORD_STEP + ".incorrect"));
    }

    /** The values of Telegram's password step: its password field (by its own id), nothing else. */
    private static java.util.Map<String, String> passwordValues(BridgeSignIn.Step step, String password) {
        String field = step.fields().stream().filter(f -> "password".equals(f.type())).map(BridgeSignIn.Field::id).findFirst().orElse(PASSWORD_STEP);
        return java.util.Map.of(field, password);
    }

    /**
     * The login stays at {@code step} for the person to type the password: its line waits for it (at the list's foot, as
     * X's PIN) and says why ({@code why}).
     */
    private void leftForThePerson(Handover h, BridgeSignIn.Step step, Computer from, String account, String why) {
        lines.password(step);
        ended(h, new SignInOutcome(Network.TELEGRAM, account, State.NEEDS_PASSWORD, why, null, from.name()));
    }

    /** Signed in through {@code step}: told, when it's the account {@code from} has; signed out at once and told, when not. */
    private void signedIn(Handover h, BridgeLogin api, BridgeSignIn.Step step, Computer from, String account) throws InterruptedException {
        String got = step.userLoginId();
        String want = telegramId(from);
        if (!want.isEmpty() && want.equals(got)) {
            retry = null;
            System.err.println(LOG + from.name() + " let this computer in");
            ended(h, new SignInOutcome(Network.TELEGRAM, account, State.SIGNED_IN, null, name(api, step), from.name()));
            return;
        }
        System.err.println(LOG + "let into an account other than " + from.name() + "'s: signed out");
        if (got != null) {
            try {
                api.logout(got);
            } catch (IOException e) {
                System.err.println(LOG + "the other account's sign-out failed (" + e.getClass().getSimpleName() + ")");
            }
        }
        byHand = true;
        ended(h, new SignInOutcome(Network.TELEGRAM, account, State.FAILED, SignInTexts.telegramOtherAccount(from.name()), null, from.name()));
    }

    /** The ask ended without a login: its file goes, it says why, and it's asked again after a wait longer each time. */
    private void failed(Handover h, Computer from, String account, String why) {
        withdraw(h);
        later();
        ended(h, new SignInOutcome(Network.TELEGRAM, account, State.FAILED, why, null, from.name()));
    }

    private void tell(SignInOutcome o) {
        shown = o.account();
        lines.tell(o);
    }

    private void ended(Handover h, SignInOutcome o) {
        tell(o);
        h.ended().accept(o);
    }

    /**
     * This computer's ask taken back, the session's end too (its interrupt held off meanwhile); one left behind ends by
     * itself at its {@code until}.
     */
    private static void withdraw(Handover h) {
        uninterrupted(() -> {
            try {
                h.box().withdraw();
            } catch (IOException e) {
                System.err.println(LOG + "the ask stays until its end (" + e.getClass().getSimpleName() + ")");
            }
        });
    }

    /** {@code r} run as if the thread weren't interrupted (the session ending), which it is again after. */
    private static void uninterrupted(Runnable r) {
        boolean ending = Thread.interrupted();
        try {
            r.run();
        } finally {
            if (ending) Thread.currentThread().interrupt();
        }
    }

    /** The account's name as the bridge gives it once signed in; null when it doesn't. */
    private static @Nullable String name(BridgeLogin api, BridgeSignIn.Step complete) throws InterruptedException {
        try {
            for (BridgeSignIn.Account a : api.accounts()) if (a.id().equals(complete.userLoginId())) return a.name();
        } catch (IOException e) {
            // The account's label stands in for its name.
        }
        return null;
    }

    /** The person's computer seen last with Telegram working; null when none has it. */
    static @Nullable Computer withTelegram(List<Computer> others) {
        return others.stream().filter(c -> telegram(c) != null).max(Comparator.comparing(Computer::seen)).orElse(null);
    }

    /** Whether {@code c} lacks a working Telegram: one this computer may be asked in by. */
    static boolean lacksTelegram(Computer c) {
        return telegram(c) == null;
    }

    private static Computer.@Nullable Signed telegram(Computer c) {
        return c.signed().stream().filter(s -> HandoffRequest.TELEGRAM.equals(s.network()) && s.working()).findFirst().orElse(null);
    }

    /** The login id of {@code c}'s Telegram as its file says it; "" when it doesn't. */
    private static String telegramId(Computer c) {
        Computer.Signed s = telegram(c);
        String id = s == null ? null : s.id();
        return id == null ? "" : id;
    }

    private static String account(Computer c) {
        Computer.Signed s = telegram(c);
        return s == null ? "" : s.account();
    }
}
