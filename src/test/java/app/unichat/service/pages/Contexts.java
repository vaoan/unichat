package app.unichat.service.pages;

import app.unichat.service.MockChatService;
import app.unichat.service.WindowStates;
import app.unichat.support.ManualLater;

import java.time.Clock;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

/** Contexts for drawing a page in a test: a demo service, a window of its own, timers run by hand. */
final class Contexts {
    private Contexts() {}

    /** Toasts said to the window of the last context made. */
    static final List<String> TOASTS = new ArrayList<>();

    static Context plain() {
        return telling(() -> { });
    }

    /** A context of {@code svc} and its {@code session}, whose page runs {@code changed} when what it shows changes on its own. */
    static Context of(app.unichat.service.ChatService svc, app.unichat.service.@org.jspecify.annotations.Nullable Session session,
                      Runnable changed) {
        TOASTS.clear();
        return new Context(svc, "w", WindowStates.inMemory().of("w"), TOASTS::add, session,
                new ManualLater(), Clock.system(ZoneId.systemDefault()), new Steps(), changed, true);
    }

    /** A context whose page runs {@code changed} when what it shows changes on its own. */
    static Context telling(Runnable changed) {
        TOASTS.clear();
        return new Context(new MockChatService(), "w", WindowStates.inMemory().of("w"), TOASTS::add, null,
                new ManualLater(), Clock.system(ZoneId.systemDefault()), new Steps(), changed, true);
    }
}
