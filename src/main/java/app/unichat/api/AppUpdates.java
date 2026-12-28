package app.unichat.api;

import org.jspecify.annotations.Nullable;

import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

/** Whether a newer Unichat is out: the bar at the foot of the chats and Ajustes → Acerca de. */
@CoreOnly
public interface AppUpdates {
    /** Nothing pending, nothing to ask: until the app sets the real one, and in tests. */
    AppUpdates NONE = new AppUpdates() {
        @Override public @Nullable Release pending() { return null; }
        @Override public void dismiss(Release r) { /* nothing shown */ }
        @Override public CompletableFuture<UpdateCheck> checkNow() {
            return CompletableFuture.completedFuture(new UpdateCheck(UpdateCheck.Outcome.FAILED, null));
        }
        @Override public void settingChanged() { /* nothing to look at */ }
        @Override public void addListener(Consumer<@Nullable Release> l) { /* never changes */ }
        @Override public void removeListener(Consumer<@Nullable Release> l) { /* never changes */ }
    };

    /** The newer version to tell the person about, unless dismissed or checks are off; null otherwise. */
    @Nullable Release pending();

    /** "Not now" for {@code r}: it isn't offered again, a later version will be. */
    void dismiss(Release r);

    /** Asks now, whatever the setting and the last time (the person pressed the button). */
    CompletableFuture<UpdateCheck> checkNow();

    /** After the setting changed: hide what's shown when turned off, look now when turned on. */
    void settingChanged();

    /** Hears the release to tell the person about, or null when there's none any more; on any thread. */
    void addListener(Consumer<@Nullable Release> l);

    void removeListener(Consumer<@Nullable Release> l);
}
