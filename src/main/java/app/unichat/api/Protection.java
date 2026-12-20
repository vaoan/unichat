package app.unichat.api;

import org.jspecify.annotations.Nullable;

/**
 * Where the picture being protected is: what the bar shows.
 * @param stepKey while installing, the step's text key
 * @param fraction 0..1, or -1 when it can't tell
 * @param startedMs when the current phase started, for the time left
 */
public record Protection(Phase phase, @Nullable String file, @Nullable ProtectionLevel level, @Nullable String stepKey, double fraction,
                         long startedMs, @Nullable String error) {
    public enum Phase { IDLE, INSTALLING, PROTECTING, DONE, FAILED, CANCELLED }

    public static final Protection IDLE = new Protection(Phase.IDLE, null, null, null, 0, 0, null);

    public boolean busy() { return phase == Phase.INSTALLING || phase == Phase.PROTECTING; }
}
