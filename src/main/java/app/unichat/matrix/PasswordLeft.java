package app.unichat.matrix;

import app.unichat.api.BridgeSignIn;
import app.unichat.service.SignInOutcome;
import app.unichat.service.SignInOutcome.State;
import app.unichat.support.I18n;
import org.jspecify.annotations.Nullable;

import java.time.Duration;
import java.time.Instant;
import java.time.InstantSource;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Telegram's login left for the person at its two-step password ({@code TelegramAsk}): handed to Telegram's sign-in
 * once, while the bridge keeps the login ({@link #LEFT_FOR}); past that, or once the sign-in it was handed to let it go
 * (cancelled, lost: {@link #gone}), a line waiting for the password says what its button does now, the sign-in started
 * again and its code asked again.
 */
final class PasswordLeft {
    /** How long a login step left for the person is offered: mautrix-telegram ends a login 10 minutes after it began. */
    static final Duration LEFT_FOR = Duration.ofMinutes(10);

    private record Left(BridgeSignIn.Step step, Instant at) {}

    private final InstantSource clock;
    private final AtomicReference<@Nullable Left> left = new AtomicReference<>();
    /** When Telegram last asked for the password of a login left for the person; null when none was. */
    private volatile @Nullable Instant asked;
    /** Whether the sign-in it was handed to let it go: nothing is left to resume. */
    private volatile boolean over;

    PasswordLeft(InstantSource clock) {
        this.clock = clock;
    }

    /** {@code step} left for the person now. */
    void left(BridgeSignIn.Step step) {
        Instant at = clock.instant();
        asked = at;
        over = false;
        left.set(new Left(step, at));
    }

    /** The step left, once (cancelled, a wrong password or closed, the next sign-in starts afresh); null when none or over. */
    BridgeSignIn.@Nullable Step take() {
        Left l = left.getAndSet(null);
        return l != null && clock.instant().isBefore(l.at().plus(LEFT_FOR)) ? l.step() : null;
    }

    /** The sign-in the step was handed to let it go (cancelled, or the bridge no longer had it). */
    void gone() {
        left.set(null);
        over = true;
    }

    /** {@code o} as it stands now: waiting for Telegram's password with its login over, it says the sign-in starts over. */
    SignInOutcome asItStands(SignInOutcome o) {
        Instant at = asked;
        if (o.state() != State.NEEDS_PASSWORD || at == null || (!over && clock.instant().isBefore(at.plus(LEFT_FOR)))) return o;
        return new SignInOutcome(o.network(), o.account(), o.state(), I18n.t("telegramHandoff.passwordStartsOver"), o.name(), o.from());
    }
}
