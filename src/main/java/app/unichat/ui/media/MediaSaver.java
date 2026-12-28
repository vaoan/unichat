package app.unichat.ui.media;

import app.unichat.service.MediaSource;
import app.unichat.model.Message;
import app.unichat.support.I18n;
import javafx.application.Platform;
import javafx.stage.FileChooser;
import javafx.stage.Window;
import org.jspecify.annotations.Nullable;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.function.BiFunction;
import java.util.function.Consumer;

/** "Guardar como…" for any received or sent media: photos, videos, audio, files and stickers. */
public final class MediaSaver {
    private MediaSaver() {}

    /** Where the person saves, offered {@code suggested} first; null: not saved. */
    static final BiFunction<@Nullable Window, String, @Nullable File> DIALOG = (owner, suggested) -> {
        FileChooser fc = new FileChooser();
        fc.setTitle(I18n.t("saver.title"));
        fc.setInitialFileName(suggested);
        return fc.showSaveDialog(owner);
    };
    private static volatile BiFunction<@Nullable Window, String, @Nullable File> choose = DIALOG;

    /** A test's own way to choose instead of the dialog ({@link #DIALOG} puts it back). */
    static void choosing(BiFunction<@Nullable Window, String, @Nullable File> how) {
        choose = how;
    }

    /** Asks where to save, offering the core's safe name for it (dated in its zone), then copies the downloaded file there. */
    public static void save(@Nullable Window owner, MediaSource svc, Message m, Consumer<String> toast) {
        save(owner, svc, m.mediaUrl(), svc.saveName(m), toast);
    }

    /** The same for a picture in a message's HTML (no message of its own): the core names it. */
    public static void savePicture(@Nullable Window owner, MediaSource svc, String url, Consumer<String> toast) {
        save(owner, svc, url, svc.pictureName(url), toast);
    }

    /** Saves the picture at {@code url} (an avatar: no message to name it after) under a name the person picks. */
    public static void save(@Nullable Window owner, MediaSource svc, @Nullable String url, String suggested, Consumer<String> toast) {
        File target = choose.apply(owner, suggested);
        if (target == null) return;
        var _ = svc.media(url, 0, 0).whenComplete((p, err) -> {
            String msg;
            try {
                if (err != null) throw err;
                Files.copy(p, target.toPath(), StandardCopyOption.REPLACE_EXISTING);
                msg = I18n.t("saver.saved", target.getName());
            } catch (Throwable e) { // NOPMD: ExceptionAsFlowControl, one failure path for a failed download and a failed copy
                msg = I18n.t("saver.failed");
            }
            String text = msg;
            Platform.runLater(() -> toast.accept(text));
        });
    }
}
