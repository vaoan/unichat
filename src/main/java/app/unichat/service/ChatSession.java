package app.unichat.service;

import app.unichat.model.ConnectionState;
import java.util.concurrent.CompletableFuture;

/** Starting and stopping, who you are, and hearing about changes. */
public interface ChatSession {
    void addListener(ChatService.Listener listener);
    void removeListener(ChatService.Listener listener);
    /** Starts syncing. Safe to call once; data appears through listener callbacks. */
    void start();

    /** The made-up chats of the demo, not a person's account: a window asks this, as it can't see the class. */
    default boolean demo() { return false; }

    /** Loading older chats, when this session can: null otherwise. A window asks, as it can't see the class. */
    default @org.jspecify.annotations.Nullable OlderChats olderChats() { return this instanceof OlderChats o ? o : null; }

    /** The session's bridges (signing in through them, shared sign-ins), when it has them: null otherwise. */
    default @org.jspecify.annotations.Nullable BridgeAccess bridgeAccess() { return this instanceof BridgeAccess b ? b : null; }
    /** Stops background work and saves what's pending, waiting for the disk (app exit, end of a session). Does not log out. */
    void stop();
    /** Ends the session on the server and forgets stored credentials. */
    CompletableFuture<Void> logout();
    ConnectionState connectionState();
    String myUserId();
    String myDisplayName();
}
