package app.unichat.ui.media;

import app.unichat.api.Timeline;
import app.unichat.model.Message;
import app.unichat.service.ChatReader;
import app.unichat.service.MediaSource;
import app.unichat.service.Viewing;
import javafx.stage.Window;
import org.jspecify.annotations.Nullable;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/** The photo viewer opened on a message, stepping through its chat's pictures ({@link Viewing#pictures}). */
final class Gallery {
    private Gallery() {
    }

    /**
     * Opens {@code m} in the viewer, stepping through the pictures the core says ({@link Timeline#gallery}) when there's
     * a {@code timeline} and {@code svc} can list them; just {@code m} otherwise.
     */
    static void open(Window owner, MediaSource svc, @Nullable Timeline timeline, Message m, Consumer<String> toast) {
        List<Message> all = List.of(m);
        int at = 0;
        String chatId = m.chatId();
        if (timeline != null && chatId != null && svc instanceof ChatReader r) {
            Map<String, Message> byId = new HashMap<>();
            for (Message x : r.messages(chatId)) byId.put(x.id(), x);
            List<Message> steps = timeline.gallery(chatId, m.id()).stream().map(byId::get).filter(java.util.Objects::nonNull).toList();
            int i = Viewing.indexOf(steps, m);
            if (i >= 0) {
                all = steps;
                at = i;
            }
        }
        List<MediaViewer.Item> items = all.stream().map(p -> new MediaViewer.Item(
                p.fileName() == null ? app.unichat.support.I18n.t("media.image") : p.fileName(),
                () -> svc.media(p.mediaUrl(), 0, 0),
                () -> MediaSaver.save(owner, svc, p, toast))).toList();
        MediaViewer.show(owner, items, at);
    }
}
