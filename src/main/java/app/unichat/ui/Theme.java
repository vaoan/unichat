package app.unichat.ui;

import app.unichat.api.Preferences;
import app.unichat.api.Core;
import app.unichat.support.Numbers;
import app.unichat.support.Os;
import app.unichat.support.Processes;
import java.io.IOException;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import javafx.scene.Parent;
import javafx.scene.Scene;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/** Applies the stylesheet, light/dark palette, accent color and font scale to every app scene. */
public final class Theme {
    private Theme() {}

    private static final List<Scene> SCENES = new ArrayList<>();
    private static final String CSS = Objects.requireNonNull(Theme.class.getResource("/app/unichat/css/app.css")).toExternalForm();
    /** What the system says, asked once until {@link #applyAll}; null: not asked yet. */
    private static @Nullable Boolean systemDark;
    private static @Nullable Boolean systemContrast;
    private static @Nullable Boolean systemReducedMotion;

    /**
     * Styles {@code scene} and keeps it in step with theme changes while its window shows. A closed window keeps its
     * scene (its window never goes back to null), so the scene leaves the list when the window hides: before, every
     * photo viewer, video, toast and settings window ever opened stayed in memory with all it drew.
     */
    public static void register(Scene scene) {
        SCENES.add(scene);
        scene.getStylesheets().add(CSS);
        scene.windowProperty().addListener((o, a, w) -> {
            if (w == null) SCENES.remove(scene);
            else followShowing(w, scene);
        });
        javafx.stage.Window shown = scene.getWindow();
        if (shown != null) followShowing(shown, scene);
        apply(scene);
    }

    /** In the list while {@code w} shows; shown again (from the tray, say), it's styled anew. */
    private static void followShowing(javafx.stage.Window w, Scene scene) {
        w.addEventHandler(javafx.stage.WindowEvent.WINDOW_HIDDEN, e -> SCENES.remove(scene));
        w.addEventHandler(javafx.stage.WindowEvent.WINDOW_SHOWN, e -> {
            if (scene.getWindow() != w || SCENES.contains(scene)) return;
            SCENES.add(scene);
            apply(scene);
        });
    }

    /** How many scenes follow the theme now (tests). */
    static int registered() { return SCENES.size(); }

    public static void applyAll() {
        systemDark = null;
        systemContrast = null;
        systemReducedMotion = null;
        SCENES.forEach(Theme::apply);
    }

    public static boolean isDark() {
        return switch (Core.preferences().theme()) {
            case DARK -> true;
            case LIGHT -> false;
            case SYSTEM -> systemDark();
        };
    }

    public static boolean highContrast() {
        return switch (Core.preferences().highContrast()) {
            case ON -> true;
            case OFF -> false;
            case SYSTEM -> systemHighContrast();
        };
    }

    public static boolean reduceMotion() {
        return switch (Core.preferences().reduceMotion()) {
            case ON -> true;
            case OFF -> false;
            case SYSTEM -> systemReducedMotion();
        };
    }

    /** Extra line spacing for message text, in px, when "wider line spacing" is on. */
    public static double lineSpacing() {
        return Core.preferences().wideSpacing() ? Math.round(5 * Core.preferences().fontScale()) : 0;
    }

    private static void apply(Scene scene) {
        Parent root = scene.getRoot();
        if (root == null) return;
        Preferences s = Core.preferences();
        Nodes.style(root, "dark", isDark());
        Nodes.style(root, "contrast", highContrast());
        Nodes.style(root, "strong-focus", s.strongFocus());
        Nodes.style(root, "wide-spacing", s.wideSpacing());
        String accent = highContrast() ? accessibleAccent(s.accent()) : s.accent();
        String style = "-accent: " + accent + "; -fx-font-size: " + Math.round(13 * s.fontScale() * 10) / 10.0 + "px;";
        if (s.readableFont()) style += " -fx-font-family: \"Verdana\", \"Tahoma\", sans-serif;";
        root.setStyle(style);
        Icons.SCALE.set(s.fontScale());
    }

    /** WCAG contrast ratio between two #RRGGBB colors. */
    static double contrast(String a, String b) {
        double la = luminance(Objects.requireNonNull(rgb(a), "a #RRGGBB color"));
        double lb = luminance(Objects.requireNonNull(rgb(b), "a #RRGGBB color"));
        return (Math.max(la, lb) + 0.05) / (Math.min(la, lb) + 0.05);
    }

    /** {@code hex} ("#RRGGBB") as a number, or null when it isn't such a color. */
    private static @Nullable Integer rgb(String hex) {
        return hex.matches("#[0-9A-Fa-f]{6}") ? Numbers.intOf(hex.substring(1), 16) : null;
    }

    private static double luminance(int rgb) {
        double[] c = {(rgb >> 16) & 255, (rgb >> 8) & 255, rgb & 255};
        for (int i = 0; i < 3; i++) {
            double v = c[i] / 255.0;
            c[i] = v <= 0.03928 ? v / 12.92 : Math.pow((v + 0.055) / 1.055, 2.4);
        }
        return 0.2126 * c[0] + 0.7152 * c[1] + 0.0722 * c[2];
    }

    /**
     * Darkens {@code hex} until white text on it reaches 4.5:1 (WCAG AA). A setting that isn't a #RRGGBB color (the
     * settings file written by hand) is given back as it is: JavaFX ignores it and the accent stays the stylesheet's.
     */
    static String accessibleAccent(String hex) {
        Integer color = rgb(hex);
        if (color == null) return hex;
        int rgb = color;
        int r = (rgb >> 16) & 255;
        int g = (rgb >> 8) & 255;
        int b = rgb & 255;
        String cur = hex;
        for (int i = 0; i < 40 && contrast(cur, "#FFFFFF") < 4.5; i++) {
            r = (int) (r * 0.93);
            g = (int) (g * 0.93);
            b = (int) (b * 0.93);
            cur = String.format(Locale.ROOT, "#%02X%02X%02X", r, g, b);
        }
        return cur;
    }

    /** Windows high-contrast theme / macOS "Aumentar contraste". */
    @SuppressFBWarnings(value = "LI_LAZY_INIT_STATIC", justification = "on the FX thread only, like the rest of Theme")
    public static boolean systemHighContrast() {
        if (systemContrast != null) return systemContrast;
        try {
            if (Os.windows()) {
                String out = run("reg", "query", "HKCU\\Control Panel\\Accessibility\\HighContrast", "/v", "Flags");
                java.util.regex.Matcher m = java.util.regex.Pattern.compile("REG_SZ\\s+(\\d+)").matcher(out);
                systemContrast = m.find() && (Integer.parseInt(m.group(1)) & 1) == 1;
            } else if (Os.mac()) {
                systemContrast = run("defaults", "read", "com.apple.universalaccess", "increaseContrast").trim().equals("1");
            } else {
                systemContrast = run("gsettings", "get", "org.gnome.desktop.a11y.interface", "high-contrast").contains("true");
            }
        } catch (Exception e) {
            systemContrast = false;
        }
        return systemContrast;
    }

    /** Windows "Mostrar animaciones" off / macOS "Reducir movimiento". */
    @SuppressFBWarnings(value = "LI_LAZY_INIT_STATIC", justification = "on the FX thread only, like the rest of Theme")
    public static boolean systemReducedMotion() {
        if (systemReducedMotion != null) return systemReducedMotion;
        try {
            if (Os.windows()) {
                String out = run("reg", "query", "HKCU\\Control Panel\\Desktop\\WindowMetrics", "/v", "MinAnimate");
                systemReducedMotion = out.matches("(?s).*REG_SZ\\s+0\\b.*");
            } else if (Os.mac()) {
                systemReducedMotion = run("defaults", "read", "com.apple.universalaccess", "reduceMotion").trim().equals("1");
            } else {
                systemReducedMotion = run("gsettings", "get", "org.gnome.desktop.interface", "enable-animations").contains("false");
            }
        } catch (Exception e) {
            systemReducedMotion = false;
        }
        return systemReducedMotion;
    }

    /** Reads the OS appearance once per {@link #applyAll()}: Windows registry / macOS defaults / GTK theme. */
    @SuppressFBWarnings(value = {"IMPROPER_UNICODE", "LI_LAZY_INIT_STATIC"}, justification = "macOS's own defaults output; it only picks dark or light; on the FX thread only, like the rest of Theme")
    static boolean systemDark() {
        if (systemDark != null) return systemDark;
        try {
            if (Os.windows()) {
                String out = run("reg", "query", "HKCU\\Software\\Microsoft\\Windows\\CurrentVersion\\Themes\\Personalize",
                        "/v", "AppsUseLightTheme");
                systemDark = out.contains("0x0");
            } else if (Os.mac()) {
                systemDark = run("defaults", "read", "-g", "AppleInterfaceStyle").trim().equalsIgnoreCase("dark");
            } else {
                systemDark = run("gsettings", "get", "org.gnome.desktop.interface", "color-scheme").contains("dark");
            }
        } catch (Exception e) {
            systemDark = false;
        }
        return systemDark;
    }

    private static String run(String... cmd) throws IOException, InterruptedException {
        return Processes.capture(List.of(cmd), 3).out();
    }
}
