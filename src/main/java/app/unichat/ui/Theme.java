package app.unichat.ui;

import app.unichat.api.Appearance;
import app.unichat.api.Preferences;
import app.unichat.api.Core;
import app.unichat.support.Numbers;
import app.unichat.support.SystemLook;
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
        javafx.stage.Window window = scene.getWindow();
        if (window != null) followShowing(window, scene);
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

    /**
     * What the window draws with, as the core said it last ({@link Appearance.Look}): drawing reads it here, never the
     * core (a slow core froze the window on a badge's setting, 2026-12-30). Null until one is applied: then the
     * preferences are read (a test building one pane, with no window following the core's look).
     */
    private static volatile @Nullable Styles shown;

    /** The parts of the core's look the window draws with. */
    private record Styles(Preferences.Theme theme, Preferences.Mode contrast, boolean systemContrast, Preferences.Mode motion,
                          boolean systemMotion, String accent, double scale, boolean strongFocus, boolean wideSpacing,
                          boolean readableFont, boolean networkBadges, boolean alwaysShowActions, boolean compactList) {
        static Styles of(Appearance.Look l) {
            return new Styles(l.theme(), l.highContrast(), l.systemHighContrast(), l.reduceMotion(), l.systemReducedMotion(), l.accent(),
                    l.textScale(), l.strongFocus(), l.wideSpacing(), l.readableFont(), l.networkBadges(), l.alwaysShowActions(),
                    l.compactList());
        }

        static Styles of(Preferences p) {
            return new Styles(p.theme(), p.highContrast(), SystemLook.highContrast(), p.reduceMotion(), SystemLook.reducedMotion(), p.accent(),
                    p.fontScale(), p.strongFocus(), p.wideSpacing(), p.readableFont(), p.showNetworkBadges(), p.alwaysShowMessageActions(),
                    p.compactList());
        }
    }

    private static Styles styles() {
        Styles s = shown;
        return s != null ? s : Styles.of(Core.preferences());
    }

    /** Every scene styled again from the preferences as they are now (starting, and tests). */
    public static void applyAll() {
        SystemLook.askAgain(); // what the system says, asked once until the next applyAll
        shown = Styles.of(Core.preferences());
        SCENES.forEach(Theme::apply);
    }

    /** Every scene styled again as the core's look {@code l} says; drawing reads it from now on. UI thread. */
    public static void applyAll(Appearance.Look l) {
        SystemLook.askAgain();
        shown = Styles.of(l);
        SCENES.forEach(Theme::apply);
    }

    /**
     * Every scene styled again as held (a new root put in a scene: the main view, once made), the core asked nothing:
     * styling it from the preferences there undid the core's look the view had just applied, and waited on the core.
     */
    public static void restyle() {
        SCENES.forEach(Theme::apply);
    }

    /** Back to reading the preferences, until a look is applied again (each test starts so). */
    public static void forget() { shown = null; }

    public static boolean isDark() {
        return switch (styles().theme()) {
            case DARK -> true;
            case LIGHT -> false;
            case SYSTEM -> systemDark();
        };
    }

    public static boolean highContrast() {
        Styles s = styles();
        return switch (s.contrast()) {
            case ON -> true;
            case OFF -> false;
            case SYSTEM -> s.systemContrast();
        };
    }

    public static boolean reduceMotion() {
        Styles s = styles();
        return switch (s.motion()) {
            case ON -> true;
            case OFF -> false;
            case SYSTEM -> s.systemMotion();
        };
    }

    /** Whether a chat's picture carries its network's badge (Ajustes → Apariencia). */
    public static boolean networkBadges() { return styles().networkBadges(); }

    /** The text's size, 1 being the usual (Ajustes → Accesibilidad). */
    public static double textScale() { return styles().scale(); }

    /** Whether the chat lists' rows are drawn compact (Ajustes → Apariencia). */
    public static boolean compactList() { return styles().compactList(); }

    /** Whether a message's buttons show without the pointer over it (Ajustes → Apariencia). */
    public static boolean alwaysShowActions() { return styles().alwaysShowActions(); }

    /** Extra line spacing for message text, in px, when "wider line spacing" is on. */
    public static double lineSpacing() {
        Styles s = styles();
        return s.wideSpacing() ? Math.round(5 * s.scale()) : 0;
    }

    private static void apply(Scene scene) {
        Parent root = scene.getRoot();
        if (root == null) return;
        Styles s = styles();
        Nodes.style(root, "dark", isDark());
        Nodes.style(root, "contrast", highContrast());
        Nodes.style(root, "strong-focus", s.strongFocus());
        Nodes.style(root, "wide-spacing", s.wideSpacing());
        String accent = highContrast() ? accessibleAccent(s.accent()) : s.accent();
        String style = "-accent: " + accent + "; -fx-font-size: " + Math.round(13 * s.scale() * 10) / 10.0 + "px;";
        if (s.readableFont()) style += " -fx-font-family: \"Verdana\", \"Tahoma\", sans-serif;";
        root.setStyle(style);
        Icons.SCALE.set(s.scale());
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

    /** Windows high-contrast theme / macOS "Aumentar contraste" ({@link SystemLook}). */
    public static boolean systemHighContrast() { return SystemLook.highContrast(); }

    /** Windows "Mostrar animaciones" off / macOS "Reducir movimiento" ({@link SystemLook}). */
    public static boolean systemReducedMotion() { return SystemLook.reducedMotion(); }

    /** The system's dark mode ({@link SystemLook}). */
    static boolean systemDark() { return SystemLook.dark(); }
}
