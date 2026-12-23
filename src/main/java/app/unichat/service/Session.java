package app.unichat.service;

import app.unichat.api.CloudSync;
import app.unichat.model.Chat;
import org.jspecify.annotations.Nullable;

import java.util.concurrent.CompletableFuture;

/**
 * A signed-in session as the core runs it, whether a window shows it or not: its cloud, what it tells a window, and its
 * end. The core starts it; a window, in the same process or another, only watches it ({@link #onShown}) and ends it.
 */
public interface Session {
    /** What a window shows of the session, each nothing until a window shows it. Any thread. */
    interface Shown {
        /** Chats saving what they receive: {@code done} of {@code total}. */
        default void downloads(int done, int total) { /* not shown */ }

        default void downloadsDone(int saved, Chat chat) { /* not shown */ }

        default void downloadFailed(String what, Chat chat, @Nullable String messageId, String why) { /* not shown */ }

        /**
         * Never told any more: settings from another computer reach every window in its look ({@code api/Appearance}).
         * Kept while the contract's major stays, so a window built for it still finds it.
         */
        default void settingsSynced() { /* not told */ }

        /** The cloud's status changed ({@link CloudSync#status}). */
        default void cloudChanged() { /* not shown */ }

        /** A line for the window's toast. */
        default void toast(String line) { /* not shown */ }

        /** A desktop notice about an account signing in from what the vault carries. */
        default void signInNotice(String title, String body, SignInOutcome.State state) { /* not shown */ }
    }

    /** The session's cloud; null when it has none (the demo). */
    @Nullable CloudSync cloud();

    /** What the session tells from now on; another replaces it, null takes it away. */
    void onShown(@Nullable Shown shown);

    /** Signs out: the cloud stops, the service signs out and stops, the session's settings are cleared. */
    CompletableFuture<Void> logout();

    /** Stops what runs (the cloud, the service), signed in still: the app is quitting. */
    void stop();
}
