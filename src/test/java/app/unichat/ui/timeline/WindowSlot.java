package app.unichat.ui.timeline;

import app.unichat.Present;
import app.unichat.service.MockChatService;
import app.unichat.ui.PersonWindow;
import org.jspecify.annotations.Nullable;

/** The one window a pressing test opens, on the chat it names, closed in its clean-up. */
final class WindowSlot {
    private @Nullable PersonWindow opened;

    /** The window over {@code svc} with {@code chat} open. */
    PersonWindow open(MockChatService svc, String chat) throws InterruptedException {
        opened = PersonWindow.open(svc, chat);
        return Present.of(opened);
    }

    /** The window opened. */
    PersonWindow current() {
        return Present.of(opened);
    }

    void close() throws InterruptedException {
        PersonWindow w = opened;
        opened = null;
        if (w != null) w.close();
    }
}
