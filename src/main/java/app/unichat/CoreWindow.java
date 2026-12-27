package app.unichat;

import app.unichat.support.DataDir;
import app.unichat.wire.CoreLink;
import app.unichat.wire.RemoteCore;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Arrays;

/**
 * The window alone, asked for with {@value #ARGUMENT}: it speaks to a core running as its own program ({@code --core})
 * through the link that core left in the data folder, and keeps its own settings and log in {@code window} beside it,
 * so the two programs never write one file.
 */
final class CoreWindow {
    static final String ARGUMENT = "--window";
    /** The app's launcher of the window (the app's own), beside the core's ({@link CoreMain#LAUNCHER}). */
    static final String LAUNCHER = "Unichat";
    /** The core's data folder, where its link is; set only for a window alone. */
    static final String CORE_DIR = "unichat.coreDir";
    /** The window's own folder inside the core's: its settings, its log, and its lock while its program runs. */
    static final String FOLDER = "window";

    private CoreWindow() {}

    /** {@link #ARGUMENT} among the app's arguments: the core's folder kept, the window's own folder used from now on. */
    static void fromArguments(String[] args) {
        if (!Arrays.asList(args).contains(ARGUMENT)) return;
        Path core = DataDir.of(); // not Settings: its one instance would stay on the core's folder
        System.setProperty(CORE_DIR, core.toString());
        System.setProperty("unichat.dataDir", core.resolve(FOLDER).toString());
    }

    /** The core's folder when this is a window alone; null when the core runs in this program. */
    static @Nullable Path coreDir() {
        String dir = System.getProperty(CORE_DIR);
        return dir == null ? null : Path.of(dir);
    }

    /** The core's roles, through the wire, as the window's ({@link RemoteCore#use}); an {@link IOException} when none runs. */
    static RemoteCore connect(Path coreDir) throws IOException {
        if (!coreRuns(coreDir)) {
            CoreLink.forget(coreDir); // left by a core that died: its port may be anyone's now
            throw new IOException("No Unichat core is running for " + coreDir);
        }
        return RemoteCore.use(CoreLink.connect(coreDir, app.unichat.service.JavaWindowOpener.ID)); // its place is kept under it
    }

    /** Whether a core alone runs on {@code dir}: its link there, and the folder's lock held (a core that died holds none). */
    static boolean coreRuns(Path dir) {
        return java.nio.file.Files.exists(dir.resolve(CoreLink.FILE)) && OneInstance.held(dir);
    }
}
