package app.unichat.ui;

import app.unichat.api.Bars;
import app.unichat.api.Bars.TaskLine;
import app.unichat.support.Errors;
import app.unichat.ui.chats.ExploreBar;
import app.unichat.ui.chats.OlderChatsBar;
import app.unichat.ui.chats.RestBar;
import app.unichat.ui.timeline.CloakBar;
import app.unichat.ui.timeline.UploadBar;
import javafx.application.Platform;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * The window's task bars, each drawing the core's line of the same id ({@link Bars#tasks}): a bar the core says nothing
 * of hides. A button pressed is told to the core ({@link Bars#actOnTask}), what it refuses is said, and a chat's link
 * opens the chat through the core.
 */
final class TaskBars {
    private final Map<String, TaskBar> byId = new LinkedHashMap<>();

    /** {@code openChat}: a chat asked of the core; {@code say}: what the core refused, as a toast. */
    TaskBars(Bars bars, Consumer<String> openChat, Consumer<String> say) {
        byId.put(app.unichat.service.TaskLines.UPLOADS, new UploadBar());
        byId.put(app.unichat.service.TaskLines.EXPLORING, new ExploreBar());
        byId.put(app.unichat.service.TaskLines.WAKING, new RestBar());
        byId.put(app.unichat.service.TaskLines.PROTECTION, new CloakBar());
        byId.put(app.unichat.service.TaskLines.OLDER_CHATS, new OlderChatsBar());
        TaskBar.Hands hands = new TaskBar.Hands((task, action) -> {
            var _ = bars.actOnTask(task, action).exceptionally(err -> {
                Platform.runLater(() -> say.accept(Errors.message(err)));
                return null;
            });
        }, openChat);
        for (TaskBar b : byId.values()) {
            b.use(hands);
            b.show(null);
        }
    }

    /** The bar of the core's line {@code id}. */
    TaskBar bar(String id) {
        return java.util.Objects.requireNonNull(byId.get(id), id);
    }

    /** Draws {@code lines}: each on its bar, every other bar hidden. FX thread. */
    void draw(List<TaskLine> lines) {
        Map<String, TaskLine> said = new HashMap<>();
        for (TaskLine l : lines) said.put(l.id(), l);
        byId.forEach((id, bar) -> bar.show(said.get(id)));
    }
}
