package app.unichat.matrix;

import app.unichat.api.BridgeSignIn;
import app.unichat.login.BridgeLogin;
import app.unichat.model.Network;
import app.unichat.service.Handover;
import app.unichat.settings.Settings;
import app.unichat.support.Errors;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.time.Duration;
import java.util.function.Function;

/**
 * Telegram on every computer of the person's that runs it, each its own device, with no phone and nothing typed: a pass
 * every {@link #EVERY} (and every {@link TelegramAccept#POLL} while a computer of theirs asks here). Without Telegram
 * here, this computer asks one with it ({@link TelegramAsk}); with it, it lets in what another asks
 * ({@link TelegramAccept}), and reads the vault for that only while one of the other computers lacks Telegram. Signed
 * out here by the person ({@link #signedOutHere}), it never asks again until Telegram is signed in here by hand.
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

    TelegramHandoff(Function<Network, @Nullable BridgeLogin> logins, SharedSignIn.Preparer prepare, TelegramAsk ask, TelegramAccept accept,
                    Timer timer) {
        this.logins = logins;
        this.prepare = prepare;
        this.ask = ask;
        this.accept = accept;
        this.timer = timer;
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
    synchronized Duration pass() throws InterruptedException {
        Handover h = handover;
        BridgeLogin api = logins.apply(Network.TELEGRAM);
        if (h == null || api == null) return EVERY;
        String login = workingLogin(api);
        if (login != null) {
            Settings.get().set(OFF, null); // signed in here (by hand, or let in): asking may come again after a sign-out
            ask.signedInHere();
            boolean someoneLacksIt = h.others().get().stream().anyMatch(TelegramAsk::lacksTelegram);
            return someoneLacksIt && accept.step(h, api, login) ? TelegramAccept.POLL : EVERY;
        }
        if (Settings.get().getBool(OFF, false) || !ask.due(h)) return EVERY;
        if (ready(api)) ask.pass(h, api);
        return EVERY;
    }

    /** The bridge's working Telegram login here; null when none (or the bridge doesn't answer: it may not run yet). */
    private static @Nullable String workingLogin(BridgeLogin api) throws InterruptedException {
        try {
            for (BridgeSignIn.Account a : api.accounts()) {
                if (a.state() == null || !app.unichat.bridge.BridgeStates.NEEDS_LOGIN.contains(a.state())) return a.id();
            }
        } catch (IOException e) {
            // Not running: nothing signed in that it could say.
        }
        return null;
    }

    /** The Telegram bridge installed and started (it needs the person's Telegram keys, which the vault carries). */
    private boolean ready(BridgeLogin api) throws InterruptedException {
        try {
            prepare.prepare(Network.TELEGRAM);
            return workingLogin(api) == null;
        } catch (InterruptedException e) {
            throw e;
        } catch (Exception e) { // what the provisioner throws: tried again after a wait
            System.err.println("Telegram handoff: the bridge didn't start (" + e.getClass().getSimpleName() + ")");
            ask.later();
            return false;
        }
    }
}
