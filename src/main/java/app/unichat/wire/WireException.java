package app.unichat.wire;

import java.io.Serial;

/** A failure of the core this side can't make as itself: its class's name and its words. */
public final class WireException extends RuntimeException {
    @Serial private static final long serialVersionUID = 1L;
    private final String type;

    public WireException(String type, String message) {
        super(type + ": " + message);
        this.type = type;
    }

    /** The core's class of the failure. */
    public String type() { return type; }
}
