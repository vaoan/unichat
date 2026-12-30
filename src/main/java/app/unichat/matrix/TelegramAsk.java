package app.unichat.matrix;

import app.unichat.api.BridgeSignIn;
import app.unichat.api.Computer;
import app.unichat.login.BridgeLogin;
import app.unichat.model.Network;
import app.unichat.service.Handover;
import app.unichat.service.SignInOutcome;
import app.unichat.service.SignInOutcome.State;
import app.unichat.service.SignInTexts;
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
 * signed in, Telegram asks for the account's password (told; signed in here by hand), or {@link #ASK_FOR} ends (quiet:
 * asked again after {@link Retry}'s wait). Signed in, it must be the account the other computer's file names (its login
 * id): another one (a token read from the vault and taken first by someone else's Telegram) is signed out at once and
 * told. This computer becomes a Telegram device of its own: no session key travels. However an ask ends (the session's
 * end too), its file goes before its login is cancelled, so no token of it is left to accept.
 */
final class TelegramAsk {
    /** How long one ask stays open, answered or not. */
    static final Duration ASK_FOR = Duration.ofMinutes(5);
    private static final String QR = "qr";

    /** Where the ask's line shows (Ajustes → Cuentas, with the vault's sign-ins). */
    interface Lines {
        void tell(SignInOutcome o);

        /** Its line goes: the ask ended quietly. */
        void untell(Network n, String account);
    }

    private final Lines lines;
    private final InstantSource clock;
    /** When the next ask may start after one that ended without a word; null: now. */
    private @Nullable Retry retry;
    /**
     * Telegram asked for the account's password, or let this computer into another account: the person signs in here by
     * hand, nothing asks again this session.
     */
    private boolean byHand;
    /** The account of the line shown now; null when none. */
    private @Nullable String shown;

    TelegramAsk(Lines lines, InstantSource clock) {
        this.lines = lines;
        this.clock = clock;
    }

    /**
     * One pass on a computer without Telegram: when one of {@code h}'s other computers has it working and it's time, an
     * ask through {@code api} from start to end (this blocks).
     */
    void pass(Handover h, BridgeLogin api) throws InterruptedException {
        Computer from = withTelegram(h.others().get());
        if (from == null || !due(h)) return;
        String account = account(from);
        try {
            if (api.flows().stream().anyMatch(f -> QR.equals(f.id()))) {
                ask(h, api, from, account);
                return;
            }
            System.err.println("Telegram from another computer: its bridge has no QR login");
            later();
        } catch (IOException | RuntimeException e) {
            System.err.println("Telegram from another computer: stopped (" + e.getClass().getSimpleName() + ")"); // never a token
            quiet(h, account);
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
        BridgeSignIn.Step step = api.start(QR);
        try {
            while (true) {
                if (step.isComplete()) {
                    withdraw(h);
                    signedIn(h, api, step, from, account);
                    return;
                }
                if ("user_input".equals(step.type())) { // the account's two-step password, which only the person knows
                    withdraw(h);
                    BridgeSignIn.Step asked = step;
                    uninterrupted(() -> api.cancel(asked));
                    byHand = true;
                    ended(h, new SignInOutcome(Network.TELEGRAM, account, State.FAILED, SignInTexts.needsTelegramPassword(), null, from.name()));
                    return;
                }
                BridgeSignIn.Display shows = step.display();
                String url = shows == null ? null : shows.data();
                Instant now = clock.instant();
                if (url == null || !HandoffRequest.token(HandoffRequest.TELEGRAM, url) || !now.isBefore(until)) {
                    quiet(h, account);
                    BridgeSignIn.Step last = step;
                    uninterrupted(() -> api.cancel(last));
                    return;
                }
                h.box().post(new HandoffRequest(id, "", "", HandoffRequest.TELEGRAM, from.machine(), url, until));
                step = api.await(step);
            }
        } catch (InterruptedException | IOException | RuntimeException e) {
            withdraw(h);
            BridgeSignIn.Step last = step;
            uninterrupted(() -> api.cancel(last));
            throw e;
        }
    }

    /** Signed in through {@code step}: told, when it's the account {@code from} has; signed out at once and told, when not. */
    private void signedIn(Handover h, BridgeLogin api, BridgeSignIn.Step step, Computer from, String account) throws InterruptedException {
        String got = step.userLoginId();
        String want = telegramId(from);
        if (!want.isEmpty() && want.equals(got)) {
            retry = null;
            ended(h, new SignInOutcome(Network.TELEGRAM, account, State.SIGNED_IN, null, name(api, step), from.name()));
            return;
        }
        System.err.println("Telegram from another computer: let into an account other than " + from.name() + "'s: signed out");
        if (got != null) {
            try {
                api.logout(got);
            } catch (IOException e) {
                System.err.println("Telegram from another computer: the other account's sign-out failed (" + e.getClass().getSimpleName() + ")");
            }
        }
        byHand = true;
        ended(h, new SignInOutcome(Network.TELEGRAM, account, State.FAILED, SignInTexts.telegramOtherAccount(from.name()), null, from.name()));
    }

    /** The ask ended without a word: its line and its file go, and it's asked again after a wait longer each time. */
    private void quiet(Handover h, String account) {
        withdraw(h);
        later();
        lines.untell(Network.TELEGRAM, account);
        shown = null;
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
                System.err.println("Telegram from another computer: the ask stays until its end (" + e.getClass().getSimpleName() + ")");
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
