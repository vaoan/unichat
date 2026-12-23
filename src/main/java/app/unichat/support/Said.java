package app.unichat.support;

import org.jspecify.annotations.Nullable;

/**
 * A failure whose message is already what the person reads, in their language: every window shows it as it is (the
 * wire carries the message), and its cause is only for the log ({@link Errors#shown} stops here).
 */
public final class Said extends Exception implements Errors.Told {
    @java.io.Serial
    private static final long serialVersionUID = 1L;

    public Said(String text) {
        super(text);
    }

    public Said(String text, @Nullable Throwable cause) {
        super(text, cause);
    }
}
