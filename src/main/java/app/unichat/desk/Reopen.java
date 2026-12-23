package app.unichat.desk;

import app.unichat.support.Os;

import java.awt.Desktop;
import java.awt.desktop.AppReopenedListener;
import java.util.function.Predicate;

/**
 * macOS: Unichat opened again (Finder, Spotlight, the Dock) while only its core runs. LaunchServices hands the running
 * app (the same bundle) a reopen instead of starting a program, so the core opens its window. Only a check by hand shows
 * that the event arrives ({@code desk/CLAUDE.md}).
 */
public final class Reopen {
    private Reopen() {}

    /** On macOS, {@code open} runs (off AWT's thread) each time Unichat is opened again; elsewhere nothing. */
    public static boolean onMac(Runnable open) {
        return follow(Os.mac(), Reopen::desktop, () -> Thread.ofVirtual().name("reopen").start(open));
    }

    /** {@code open} given to {@code listen} on a Mac; whether it listens. */
    static boolean follow(boolean mac, Predicate<Runnable> listen, Runnable open) {
        return mac && listen.test(open);
    }

    /** {@code r} runs on each of the system's reopen events; false where AWT's Desktop has none (headless, unsupported). */
    static boolean desktop(Runnable r) {
        try {
            if (!Desktop.isDesktopSupported()) return false;
            Desktop d = Desktop.getDesktop();
            if (!d.isSupported(Desktop.Action.APP_EVENT_REOPENED)) return false;
            d.addAppEventListener((AppReopenedListener) e -> r.run());
            return true;
        } catch (RuntimeException e) {
            System.err.println("Unichat opened again won't open its window: " + e);
            return false;
        }
    }
}
