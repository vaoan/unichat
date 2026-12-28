package app.unichat.ui.media;

import app.unichat.model.Message;
import app.unichat.model.MessageType;
import app.unichat.service.MediaSource;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** "Guardar como…" offers the name the core gives (a message's, a picture's in HTML), never one of the window's. */
class MediaSaverTest {
    private final java.util.function.BiFunction<javafx.stage.@Nullable Window, String, java.io.@Nullable File> real = MediaSaver.choose;
    private final List<String> offered = new CopyOnWriteArrayList<>();

    /** The core's names, which no window would make up. */
    private final MediaSource core = new MediaSource() {
        @Override public CompletableFuture<Path> media(@Nullable String url, int width, int height) { return CompletableFuture.completedFuture(Path.of("x")); }
        @Override public String saveName(Message m) { return "core-" + m.id() + ".jpg"; }
        @Override public String pictureName(String url) { return "core-picture.png"; }
    };

    @AfterEach
    void putBack() {
        MediaSaver.choose = real;
    }

    @Test
    void itOffersTheCoresNames() {
        MediaSaver.choose = (owner, suggested) -> {
            offered.add(suggested);
            return null; // not saved
        };
        Message m = new Message("$1", "!c", "@a", "Ana", false, Instant.EPOCH);
        m.setType(MessageType.IMAGE);
        m.setMediaUrl("mxc://s/p");
        MediaSaver.save(null, core, m, t -> { });
        MediaSaver.savePicture(null, core, "https://x.example/p", t -> { });
        assertEquals(List.of("core-$1.jpg", "core-picture.png"), offered);
    }
}
