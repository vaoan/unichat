package app.unichat.api;

import java.io.IOException;

/** The bridges of the server Unichat runs on this computer. */
@CoreOnly
public interface LocalBridges {
    /** No local server: until the app sets the real one, and in tests. */
    LocalBridges NONE = new LocalBridges() {
        @Override public boolean available() { return false; }
        @Override public void restartBridge(String bridge) { /* nothing runs */ }
    };

    /** Whether this computer runs Unichat's own server. */
    boolean available();

    /**
     * Starts {@code bridge} again with its new settings, when it's in use; blocking, off the UI thread.
     * @throws app.unichat.support.BridgeRefused refused before anything stopped, with a message in the person's words
     */
    void restartBridge(String bridge) throws IOException, InterruptedException;
}
