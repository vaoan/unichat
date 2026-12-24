package app.unichat.ui.settings;

import app.unichat.api.WindowRoles;
import app.unichat.service.ChatService;
import app.unichat.service.WindowSide;
import app.unichat.service.WindowStates;

/** A test window's roles: the core's for {@code svc}, its place in memory only, under an id of its own. */
public final class WindowOfItsOwn {
    private WindowOfItsOwn() {}

    public static WindowRoles of(ChatService svc) {
        String window = "test-" + java.util.UUID.randomUUID();
        return WindowSide.roles(svc, window).withPlace(WindowStates.inMemory().of(window));
    }
}
