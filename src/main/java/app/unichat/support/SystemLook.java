package app.unichat.support;

import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What the computer says about how apps should look: dark, more contrast, less motion (Windows' registry, macOS'
 * defaults, GNOME's gsettings). Each is asked once until {@link #askAgain}; a probe that fails says no.
 */
public final class SystemLook {
    /** Runs a command and gives its output. */
    @FunctionalInterface
    public interface Probe {
        String run(List<String> cmd) throws IOException, InterruptedException;
    }

    private static final Pattern CONTRAST_FLAGS = Pattern.compile("REG_SZ\\s+(\\d+)");
    private static volatile Probe probe = cmd -> Processes.capture(cmd, 3).out(); // a seam tests swap
    private static volatile @Nullable Boolean dark;
    private static volatile @Nullable Boolean contrast;
    private static volatile @Nullable Boolean motion;

    private SystemLook() {}

    /** Asks the computer through {@code p} from now (tests), and forgets what it said. */
    public static void probe(Probe p) {
        probe = p;
        askAgain();
    }

    /** Forgets what the computer said: the next question asks it again. */
    public static void askAgain() {
        dark = null;
        contrast = null;
        motion = null;
    }

    /** Whether the computer is in dark mode. */
    @SuppressFBWarnings(value = "IMPROPER_UNICODE", justification = "macOS's own defaults output; it only picks dark or light")
    public static boolean dark() {
        Boolean known = dark;
        if (known != null) return known;
        boolean now = asked(() -> {
            if (Os.windows()) return run("reg", "query", "HKCU\\Software\\Microsoft\\Windows\\CurrentVersion\\Themes\\Personalize",
                    "/v", "AppsUseLightTheme").contains("0x0");
            if (Os.mac()) return "dark".equals(run("defaults", "read", "-g", "AppleInterfaceStyle").trim().toLowerCase(Locale.ROOT));
            return run("gsettings", "get", "org.gnome.desktop.interface", "color-scheme").contains("dark");
        });
        dark = now;
        return now;
    }

    /** Windows' high-contrast theme, macOS' "Increase contrast", GNOME's high contrast. */
    public static boolean highContrast() {
        Boolean known = contrast;
        if (known != null) return known;
        boolean now = asked(() -> {
            if (Os.windows()) {
                return contrastOn(run("reg", "query", "HKCU\\Control Panel\\Accessibility\\HighContrast", "/v", "Flags"));
            }
            if (Os.mac()) return "1".equals(run("defaults", "read", "com.apple.universalaccess", "increaseContrast").trim());
            return run("gsettings", "get", "org.gnome.desktop.a11y.interface", "high-contrast").contains("true");
        });
        contrast = now;
        return now;
    }

    /** Whether Windows' high-contrast flags, as {@code reg query} prints them, have it on; a number too big for one is no. */
    static boolean contrastOn(String regQuery) {
        Matcher m = CONTRAST_FLAGS.matcher(regQuery);
        Integer flags = m.find() ? Numbers.intOf(m.group(1)) : null;
        return flags != null && (flags & 1) == 1;
    }

    /** Windows' animations off, macOS' "Reduce motion", GNOME's animations off. */
    public static boolean reducedMotion() {
        Boolean known = motion;
        if (known != null) return known;
        boolean now = asked(() -> {
            if (Os.windows()) return run("reg", "query", "HKCU\\Control Panel\\Desktop\\WindowMetrics", "/v", "MinAnimate")
                    .matches("(?s).*REG_SZ\\s+0\\b.*");
            if (Os.mac()) return "1".equals(run("defaults", "read", "com.apple.universalaccess", "reduceMotion").trim());
            return run("gsettings", "get", "org.gnome.desktop.interface", "enable-animations").contains("false");
        });
        motion = now;
        return now;
    }

    @FunctionalInterface
    private interface Question {
        boolean ask() throws IOException, InterruptedException;
    }

    private static boolean asked(Question q) {
        try {
            return q.ask();
        } catch (IOException | RuntimeException e) {
            return false; // no answer is no
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    private static String run(String... cmd) throws IOException, InterruptedException {
        return probe.run(List.of(cmd));
    }
}
