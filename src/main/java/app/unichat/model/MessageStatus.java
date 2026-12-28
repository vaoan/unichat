package app.unichat.model;

/** Delivery state of an outgoing message; incoming messages are always {@link #SENT}. */
public enum MessageStatus {
    SENDING, SENT, DELIVERED, READ, FAILED;

    /** Whether the server has it: not while mine has only its temporary id, nor waits to go again (sending, failed). */
    public boolean onServer() {
        return this != SENDING && this != FAILED;
    }
}
