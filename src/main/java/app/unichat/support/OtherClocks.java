package app.unichat.support;

import java.time.Duration;
import java.time.Instant;

/** The person's other computers' clocks, as a time they set reaches this one (the cloud's stamps, a message's time). */
public final class OtherClocks {
    /**
     * How far ahead of this computer's clock another computer's may be. Further is a time no clock gives (planted, or a
     * clock gone wrong), left out: it would win over every change for good.
     */
    public static final Duration AHEAD = Duration.ofDays(1);

    private OtherClocks() {}

    /** The latest time another computer may give now. */
    public static Instant latest() {
        return Instant.now().plus(AHEAD);
    }
}
