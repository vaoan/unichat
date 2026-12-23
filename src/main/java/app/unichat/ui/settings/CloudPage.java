package app.unichat.ui.settings;

import app.unichat.api.CloudSync;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * The session's cloud as the Java window's own screens still reach it ("Recover from the cloud", what's missing here)
 * until they are the core's: Ajustes → Nube itself is the core's page ({@code service/pages/CloudPage}).
 */
public final class CloudPage {
    /** The app's sync, given when the window is built; null in a session without one (the demo). */
    private static @Nullable CloudSync cloud;

    private CloudPage() {}

    /** Told when the session's cloud is given or taken (any thread): a page open meanwhile follows the new one. */
    private static final List<Runnable> USED = new CopyOnWriteArrayList<>();

    public static void use(@Nullable CloudSync c) {
        cloud = c;
        for (Runnable r : USED) r.run();
    }

    /** {@code r} told each time {@link #use} is called, until {@link #removeUseListener}. */
    public static void addUseListener(Runnable r) {
        USED.add(r);
    }

    public static void removeUseListener(Runnable r) {
        USED.remove(r);
    }

    /** The session's cloud, null without one (the demo): what "Recuperar desde la nube" works with. */
    public static @Nullable CloudSync current() {
        return cloud;
    }
}
