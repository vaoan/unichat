package app.unichat.matrix;

import app.unichat.api.BridgeSignIn;
import app.unichat.login.BridgeLogin;
import app.unichat.model.Network;
import app.unichat.service.Handover;
import app.unichat.settings.Settings;
import app.unichat.support.Errors;
import app.unichat.support.HandoffBox;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.time.Duration;
import java.util.function.Function;

/**
 * Telegram on every computer of the person's that runs it, each its own device, with no phone and nothing typed: a pass
 * every {@link #EVERY} (and every {@link TelegramAccept#POLL} while a computer of theirs asks here). Without Telegram
 * here, this computer asks one with it ({@link TelegramAsk}); with it, it lets in what another asks
 * ({@link TelegramAccept}), and reads the asks only while another computer has one in the vault (one listing a minute).
 * Signed out here by the person ({@link #signedOutHere}), or this device ended from Telegram's own list (its login left
 * signed out), it never asks again until Telegram is signed in here by hand. Every pass runs on the timer's one thread.
 */
final class TelegramHandoff {
    /** How often a computer looks, when nothing is asked of it. */
    static final Duration EVERY = Duration.ofMinutes(1);
    /** Machine-only (a {@code cloud.} key): the person signed Telegram out here, so this computer never asks to be let in. */
    static final String OFF = "cloud.handoff.telegramOff";

    /** Runs a pass after a wait; the pass says how long until the next. */
    @FunctionalInterface
    interface Timer {
        void after(Duration wait, Runnable pass);
    }

    private final Function<Network, @Nullable BridgeLogin> logins;
    private final SharedSignIn.Preparer prepare;
    private final TelegramAsk ask;
    private final TelegramAccept accept;
    private final Timer timer;
    private volatile @Nullable Handover handover;
    /** Whether the last pass found an ask here and the bridge not answering, or the vault not answering: logged once each. */
    private boolean unanswered;
    private boolean vaultSilent;

    TelegramHandoff(Function<Network, @Nullable BridgeLogin> logins, SharedSignIn.Preparer prepare, TelegramAsk ask, TelegramAccept accept,
                    Timer timer) {
        this.logins = logins;
        this.prepare = prepare;
        this.ask = ask;
        this.accept = accept;
        this.timer = timer;
    }

    /**
     * Telegram signed in here by the person (their two-step password typed at the step left for them): the ask's line,
     * waiting for it, goes at once, on the passes' thread, not at the next pass.
     */
    void signedInByHand() {
        timer.after(Duration.ZERO, ask::signedInHere);
    }

    /** From now on, through {@code h}: the first pass at once. */
    void use(Handover h) {
        boolean first = handover == null;
        handover = h;
        if (first) timer.after(Duration.ZERO, this::run);
    }

    /** The person signed Telegram out here: this computer doesn't ask to be let in again. */
    static void signedOutHere() {
        Settings.get().set(OFF, "true");
    }

    private void run() {
        Duration next = EVERY;
        try {
            next = pass();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return; // the session ended
        } catch (RuntimeException e) {
            System.err.println("Telegram handoff: " + Errors.message(e)); // the next pass goes on
        }
        timer.after(next, this::run);
    }

    /** One pass; how long until the next. */
    Duration pass() throws InterruptedException {
        Handover h = handover;
        BridgeLogin api = logins.apply(Network.TELEGRAM);
        if (h == null || api == null) return EVERY;
        Here here = here(api);
        if (here.working() != null) {
            unanswered = false;
            Settings.get().clear(OFF); // signed in here (by hand, or let in): asking may come again after a sign-out
            ask.signedInHere();
            return anyAsked(h) && accept.step(h, api, here.working()) ? TelegramAccept.POLL : EVERY;
        }
        if (here.unreachable() && askedHere(h)) {
            // Its bridge restarting (the watchdog) as another computer asks: looked at again within the token's life.
            if (!unanswered) System.err.println("Telegram for another computer: an ask is open here but this computer's bridge doesn't answer: looked at again in seconds");
            unanswered = true;
            return TelegramAccept.POLL;
        }
        if (here.signedOut() && !Settings.get().getBool(OFF, false)) signedOutHere(); // ended from Telegram's list of devices
        if (Settings.get().getBool(OFF, false) || !ask.due(h)) return EVERY;
        if (ready(api)) ask.pass(h, api);
        return EVERY;
    }

    /**
     * Telegram's logins here: the working one's id (null: none), whether one is there but signed out, and whether the
     * bridge didn't answer at all.
     */
    private record Here(@Nullable String working, boolean signedOut, boolean unreachable) {}

    /** The bridge's Telegram logins here; none when it doesn't answer (it may not run yet, or be restarting). */
    private static Here here(BridgeLogin api) throws InterruptedException {
        boolean signedOut = false;
        try {
            for (BridgeSignIn.Account a : api.accounts()) {
                if (!SharedSignIn.loggedOut(a.state())) return new Here(a.id(), false, false);
                signedOut = true;
            }
        } catch (IOException e) {
            return new Here(null, false, true); // not running: nothing signed in that it could say
        }
        return new Here(null, signedOut, false);
    }

    /** Whether another computer has an ask in the vault; not when the vault doesn't answer (looked at again next pass, logged once). */
    private boolean anyAsked(Handover h) {
        try {
            boolean asked = h.box().anyAsked();
            vaultSilent = false;
            return asked;
        } catch (HandoffBox.NotNow e) {
            return false; // not open yet, or busy with a round: looked at next pass, nothing failed
        } catch (IOException e) {
            if (!vaultSilent) System.err.println("Telegram for another computer: the vault didn't answer (" + e.getClass().getSimpleName() + ")");
            vaultSilent = true;
            return false;
        }
    }

    /**
     * Whether another computer asks this one now (its bridge down meanwhile): an ask in the vault addressed here, followed
     * no longer than {@link TelegramAccept#AT_MOST} from when it was first seen (an ask whose own end is far off doesn't
     * keep the storage read every few seconds).
     */
    private boolean askedHere(Handover h) {
        try {
            return anyAsked(h) && accept.waiting(h.box().addressedHere());
        } catch (IOException e) {
            return false;
        }
    }

    /** The Telegram bridge installed and started (it needs the person's Telegram keys, which the vault carries). */
    private boolean ready(BridgeLogin api) throws InterruptedException {
        try {
            prepare.prepare(Network.TELEGRAM);
            return here(api).working() == null;
        } catch (InterruptedException e) {
            throw e;
        } catch (Exception e) { // what the provisioner throws: tried again after a wait
            System.err.println("Telegram handoff: the bridge didn't start (" + e.getClass().getSimpleName() + ")");
            ask.later();
            return false;
        }
    }
}
