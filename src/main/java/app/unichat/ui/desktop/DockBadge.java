package app.unichat.ui.desktop;

import java.awt.EventQueue;
import java.awt.Taskbar;

/**
 * The unread count on the window's Dock icon (macOS, while there is one) or taskbar button where the system draws one.
 * The core has no Dock icon ({@code apple.awt.UIElement}), so the window shows the core's count. AWT's own thread:
 * AWT called from the FX thread hung the app on macOS.
 */
public final class DockBadge {
    private DockBadge() {}

    /** Shows {@code count} on the badge, none for 0. Any thread. */
    public static void show(int count) {
        EventQueue.invokeLater(() -> {
            try {
                if (Taskbar.isTaskbarSupported() && Taskbar.getTaskbar().isSupported(Taskbar.Feature.ICON_BADGE_NUMBER)) {
                    Taskbar.getTaskbar().setIconBadge(count > 0 ? Integer.toString(count) : null);
                }
            } catch (RuntimeException ignored) {
                // The badge is cosmetic.
            }
        });
    }
}
