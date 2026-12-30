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
 * asked again after {@link Retry}'s wait). This computer becomes a Telegram device of its own: no session key travels.
 */
final class TelegramAsk {
    /** How long one ask stays open, answered or not. */
    static final Duration ASK_FOR = Duration.ofMinutes(5);
    /**
     * How long a token is good for from when it's written: Telegram's last about 30 s and the bridge renews each 3 s
     * before its end ({@code qrlogin.QRRenewBuffer}), so the other computer never accepts one about to go.
     */
    static final Duration TOKEN_LIFE = Duration.ofSeconds(25);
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
    /** Telegram asked for the account's password: the person signs in here by hand, nothing asks again this session. */
    private boolean passwordAsked;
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
        return !passwordAsked && (wait == null || wait.due(clock.instant())) && withTelegram(h.others().get()) != null;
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
                    retry = null;
                    ended(h, new SignInOutcome(Network.TELEGRAM, account, State.SIGNED_IN, null, name(api, step), from.name()));
                    return;
                }
                if ("user_input".equals(step.type())) { // the account's two-step password, which only the person knows
                    api.cancel(step);
                    withdraw(h);
                    passwordAsked = true;
                    ended(h, new SignInOutcome(Network.TELEGRAM, account, State.FAILED, SignInTexts.needsTelegramPassword(), null, from.name()));
                    return;
                }
                BridgeSignIn.Display shows = step.display();
                String url = shows == null ? null : shows.data();
                Instant now = clock.instant();
                if (url == null || !HandoffRequest.token(HandoffRequest.TELEGRAM, url) || !now.isBefore(until)) {
                    api.cancel(step);
                    quiet(h, account);
                    return;
                }
                h.box().post(new HandoffRequest(id, "", "", HandoffRequest.TELEGRAM, from.machine(), url, now.plus(TOKEN_LIFE), until));
                step = api.await(step);
            }
        } catch (InterruptedException e) {
            api.cancel(step);
            Thread.currentThread().interrupt();
            throw e;
        } catch (IOException | RuntimeException e) {
            api.cancel(step);
            throw e;
        }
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

    /** This computer's ask taken back; one left behind ends by itself at its {@code until}. */
    private static void withdraw(Handover h) {
        try {
            h.box().withdraw();
        } catch (IOException e) {
            System.err.println("Telegram from another computer: the ask stays until its end (" + e.getClass().getSimpleName() + ")");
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

    private static String account(Computer c) {
        Computer.Signed s = telegram(c);
        return s == null ? "" : s.account();
    }
}
