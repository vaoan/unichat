package app.unichat.ui.emoji;

import app.unichat.api.Picks;
import app.unichat.model.MediaLibrary;
import app.unichat.service.ChatService;
import app.unichat.service.WindowViews;

import java.nio.file.Path;

/** For tests: a window's picks over {@code svc}, its library in a file of the test's own. */
public final class TestPicks { // NOPMD: TestClassWithoutTestCases, a helper for tests, not one
    private TestPicks() {}

    /** The picks of a window of {@code svc}'s, its library kept in {@code file}. */
    public static Picks of(ChatService svc, Path file) {
        return of(svc, new MediaLibrary(file));
    }

    /** A window's picks over a demo of its own, its library in a new temporary file. */
    public static Picks fresh() {
        try {
            return of(new app.unichat.service.MockChatService(), java.nio.file.Files.createTempDirectory("picks").resolve("media-library.json"));
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    /** The same over {@code library}. */
    public static Picks of(ChatService svc, MediaLibrary library) {
        return of(svc, library, t -> { });
    }

    /** The same, what the core says to the window going to {@code toasts}. */
    public static Picks of(ChatService svc, MediaLibrary library, java.util.function.Consumer<String> toasts) {
        WindowViews views = WindowViews.ofItsOwn(svc);
        views.composing().picking().useLibrary(library);
        String window = "test-" + java.util.UUID.randomUUID();
        views.bars(window).onToast(t -> toasts.accept(t.text()));
        return views.composing().picks(window);
    }
}
