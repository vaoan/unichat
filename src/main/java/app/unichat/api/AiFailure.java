package app.unichat.api;

/** Said to the person as it is. */
public final class AiFailure extends Exception {
    private static final long serialVersionUID = 1L;

    public AiFailure(String message) {
        super(message);
    }

    public AiFailure(String message, Throwable cause) {
        super(message, cause);
    }
}

