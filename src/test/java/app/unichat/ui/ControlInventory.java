package app.unichat.ui;

import app.unichat.Present;
import app.unichat.api.KeyAction;
import app.unichat.api.Timeline;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Every control a person can press in the Java window, read from its source: each place a button, a tick, a link, a menu
 * item or a click, press or right-click handler is made in {@code ui}, each key the core binds ({@link KeyAction}) and each
 * item a message's menu can offer ({@link Timeline.Act}). A control drawn from the core's list (a settings item, a menu
 * of the core's) is the one place that draws it.
 */
final class ControlInventory {
    private ControlInventory() {}

    /** Where the window's code is, from the project's folder (where Maven runs the tests). */
    static final Path UI = Path.of("src/main/java/app/unichat/ui");

    /** One control: its key, and where it's made (for the message that names it). */
    record Control(String key, String where) {}

    /** The kinds of control a person presses, drags, ticks or picks from. */
    private static final String KINDS = "Button|ToggleButton|MenuButton|SplitMenuButton|CheckBox|RadioButton|Hyperlink|MenuItem"
            + "|CheckMenuItem|RadioMenuItem|CustomMenuItem|Menu|Slider|ComboBox|ChoiceBox|Spinner";
    /** A control made: JavaFX's by its full name or as imported (the window's own Spinner, a picture's, isn't one). */
    private static final Pattern NEW = Pattern.compile("\\bnew (javafx\\.scene\\.control\\.)?(" + KINDS + ")\\b(?!\\[)");
    private static final Pattern IMPORTED = Pattern.compile("^import javafx\\.scene\\.control\\.(\\w+|\\*);");
    /** A press, click, right-click, drag, drop, wheel or hover a node answers, or a list's choice. */
    private static final Pattern HANDLED = Pattern.compile(
            "\\bsetOn(?:MouseClicked|MousePressed|MouseReleased|MouseDragged|MouseEntered|ContextMenuRequested|DragDropped|Scroll)\\("
            + "|addEvent(?:Handler|Filter)\\((?:MouseEvent\\.MOUSE_(?:CLICKED|PRESSED|RELEASED|DRAGGED|ENTERED)|ScrollEvent\\.SCROLL"
            + "|DragEvent\\.DRAG_DROPPED)\\b"
            + "|\\bhoverProperty\\(\\)\\.addListener\\(|getSelectionModel\\(\\)\\.selected(?:Item|Index)Property\\(\\)\\.addListener\\(");
    /** A method that makes a control and gives it back: each call of it is the control, not what it does inside. */
    private static final Pattern FACTORY = Pattern.compile("^\\s+(?:(?:public|protected|private|static|final)\\s+)*"
            + "(?:javafx\\.scene\\.control\\.)?(" + KINDS + ")\\s+(\\w+)\\(([^)]*)");
    /** A text field: Enter in it is a control too ({@code setOnAction}). */
    private static final Pattern INPUT = Pattern.compile("\\b(?:TextField|PasswordField|TextArea)\\s+(\\w+)\\s*[=;]");
    /** What a factory's call is kept under ({@code addAccount = railButton(…)}): the text before the call. */
    private static final Pattern KEPT = Pattern.compile("(\\w+)\\s*=\\s*$");
    private static final Pattern ACTION = Pattern.compile("\\b(\\w+)\\.setOnAction\\(");
    private static final Pattern TEXT_KEY = Pattern.compile("I18n\\.t\\(\"([^\"]+)\"");
    private static final Pattern ASSIGNED = Pattern.compile("(\\w+)\\s*=\\s*new [\\w.]+\\b");
    /**
     * A method or constructor's declaration (a class's own, or a nested class's at the next indent): what a control's key
     * is named under, so a control added elsewhere in the file never takes another's key. A statement isn't one: no
     * keyword first, no type before the name, no {@code =} or lambda.
     */
    private static final Pattern MEMBER = member();
    private static final Pattern FIELD = Pattern.compile("^ {4}(?:private|public|protected|static|final)\\b.*=");
    private static final Pattern HANDLER = Pattern.compile("(?:(\\w+)\\.)?(setOn\\w+|addEvent(?:Handler|Filter)|hoverProperty|getSelectionModel)\\(");

    /**
     * What looks like a control and isn't, each with why: it is never pressed. (A factory's own control isn't one either,
     * by itself: each call of the factory is.)
     */
    static final Map<String, String> NOT_CONTROLS = Map.of(
            "emoji/EmojiGrid.java:probe", "never shown: it measures how big an emoji's button is",
            "key:BRING_FRONT", "the macOS helper's system-wide hotkey, never a key the window gets (desk/NativeBarHotkeyTest)");

    @SuppressFBWarnings(value = "REDOS", justification = "reads the repo's own sources, a line at a time; never text from outside")
    private static Pattern member() {
        return Pattern.compile("^(?: {4}| {8})(?!return\\b|if\\b|for\\b|while\\b|switch\\b|catch\\b|else\\b|try\\b"
                + "|do\\b|new\\b|throw\\b|super\\b|this\\b|case\\b|yield\\b)"
                + "(?:(?:public|protected|private|static|final|synchronized|abstract|default|native)\\s+)*"
                + "(?:(?:<[^>]+>\\s+)?[\\w.]+(?:<[^=]*?>)?(?:\\[\\])*\\s+(\\w+)|([A-Z]\\w*))\\s*\\(");
    }

    /** Every control of the window, in the order of its files and lines. */
    static List<Control> all() {
        List<Control> out = new ArrayList<>(sites());
        for (KeyAction a : KeyAction.values()) if (a != KeyAction.NONE && !NOT_CONTROLS.containsKey("key:" + a.name())) out.add(new Control("key:" + a.name(), "api/KeyAction"));
        for (Timeline.Act a : Timeline.Act.values()) out.add(new Control("act:" + a.name(), "api/Timeline.Act"));
        return out;
    }

    /** One method that makes a control of {@code kind} for its callers: {@code owner.name(…)}. */
    record Factory(String file, String owner, String name, String kind) {}

    /** The places in {@link #UI}'s code where a control is made, but {@link #NOT_CONTROLS}. */
    static List<Control> sites() {
        Map<String, List<String>> sources = new TreeMap<>();
        try (Stream<Path> files = Files.walk(UI)) {
            for (Path f : files.filter(p -> p.toString().endsWith(".java")).toList()) {
                sources.put(UI.relativize(f).toString().replace('\\', '/'), Files.readAllLines(f, StandardCharsets.UTF_8));
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        List<Factory> factories = factories(sources);
        List<Control> out = new ArrayList<>();
        sources.forEach((name, lines) -> out.addAll(sites(name, lines, factories)));
        return out;
    }

    /**
     * Every method that makes a control and hands it back, but an override (its class's own way to draw the base's
     * control: what it makes is the control) and a wrapper that takes one in.
     */
    static List<Factory> factories(Map<String, List<String>> sources) {
        List<Factory> out = new ArrayList<>();
        sources.forEach((name, lines) -> {
            String owner = name.substring(name.lastIndexOf('/') + 1, name.length() - ".java".length());
            for (int i = 0; i < lines.size(); i++) {
                Matcher m = FACTORY.matcher(lines.get(i));
                boolean override = i > 0 && lines.get(i - 1).strip().equals("@Override");
                if (m.find() && !override && !m.group(3).strip().startsWith(m.group(1) + " ")) out.add(new Factory(name, owner, m.group(2), m.group(1)));
            }
        });
        return out;
    }

    static List<Control> sites(String name, List<String> lines, List<Factory> factories) {
        FileScan scan = new FileScan(name, lines, factories);
        Map<String, Integer> seen = new HashMap<>();
        List<Control> out = new ArrayList<>();
        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i);
            String code = line.strip();
            if (code.startsWith("*") || code.startsWith("/*") || code.startsWith("//") || FACTORY.matcher(line).find()) continue;
            String in = member(lines, i);
            @Nullable String label = scan.label(line, in);
            if (label == null) continue;
            String named = in.isEmpty() ? label : in + "." + label;
            int n = seen.merge(named, 1, Integer::sum);
            String key = name + ":" + named + (n > 1 ? "#" + n : "");
            if (!NOT_CONTROLS.containsKey(key)) out.add(new Control(key, name + ":" + (i + 1)));
        }
        return out;
    }

    /** What one file's lines are read with: the factories it may call, its text fields, what it imports of JavaFX's controls. */
    private static final class FileScan {
        private final List<Factory> own;
        private final Map<String, Factory> called = new HashMap<>();
        private final Pattern call;
        private final Set<String> inputs = new HashSet<>();
        private final Set<String> imported = new HashSet<>();

        FileScan(String name, List<String> lines, List<Factory> factories) {
            own = factories.stream().filter(f -> f.file().equals(name)).toList();
            StringBuilder calls = new StringBuilder("(?!)");
            for (Factory f : factories) calls.append(callOf(f, f.file().equals(name)));
            call = Pattern.compile(calls.toString());
            for (String l : lines) {
                for (Matcher m = INPUT.matcher(l); m.find();) inputs.add(m.group(1));
                Matcher m = IMPORTED.matcher(l);
                if (m.find()) imported.add(m.group(1));
            }
        }

        /** {@code f}'s call as this file writes it, or the method handed on ({@code this::place}): one alternative of {@link #call}. */
        private String callOf(Factory f, boolean here) {
            String name = here ? f.name() : f.owner() + "." + f.name();
            String ref = (here ? "this" : f.owner()) + "::" + f.name();
            called.put(name, f);
            called.put(ref, f);
            return (here ? "|(?<![\\w.:])" : "|\\b") + Pattern.quote(name) + "(?=\\()|\\b" + Pattern.quote(ref) + "\\b";
        }

        /** What names the control {@code line} makes (in method {@code in}), or null when it makes none. */
        @Nullable String label(String line, String in) {
            @Nullable Factory making = own.stream().filter(f -> f.name().equals(in)).findFirst().orElse(null);
            @Nullable String factory = factoryCalled(line, making);
            Matcher action = ACTION.matcher(line);
            boolean site = makesOne(line, making) || factory != null || HANDLED.matcher(line).find()
                    || (action.find() && inputs.contains(action.group(1)));
            if (!site) return null;
            String label = ControlInventory.label(line);
            return factory != null && label.equals("site") ? factory : label;
        }

        /** Whether {@code line} makes a JavaFX control of its own: not the one a factory makes and hands back (its callers'). */
        private boolean makesOne(String line, @Nullable Factory making) {
            for (Matcher m = NEW.matcher(line); m.find();) {
                boolean javafx = m.group(1) != null || imported.contains(m.group(2)) || imported.contains("*");
                if (javafx && (making == null || !making.kind().equals(m.group(2)))) return true;
            }
            return false;
        }

        /** The factory {@code line} calls for a control, by the name it's kept under if any; null when it calls none. */
        private @Nullable String factoryCalled(String line, @Nullable Factory making) {
            @Nullable String factory = null;
            for (Matcher m = call.matcher(line); m.find();) {
                Factory f = Present.of(called.get(m.group()));
                if (making != null && f.kind().equals(making.kind())) continue; // a factory building on another
                Matcher kept = KEPT.matcher(line.substring(0, m.start()));
                factory = kept.find() ? kept.group(1) : f.name();
            }
            return factory;
        }
    }

    /** The method or constructor line {@code i} is in ("" for a field's own initializer). */
    static String member(List<String> lines, int i) {
        if (FIELD.matcher(lines.get(i)).find()) return "";
        for (int j = i; j >= 0; j--) {
            String l = lines.get(j);
            Matcher m = MEMBER.matcher(l);
            String code = l.strip();
            if (m.find() && !l.contains("->") && !l.substring(0, l.indexOf('(')).contains("=")
                    && !code.startsWith("*") && !code.startsWith("/") && !code.startsWith("@")) {
                return m.group(1) != null ? m.group(1) : m.group(2);
            }
        }
        return "";
    }

    /** What names a control on its line: its text's key, the name it's kept under, or the handler it sets. */
    static String label(String line) {
        Matcher m = TEXT_KEY.matcher(line);
        if (m.find()) return m.group(1);
        m = ASSIGNED.matcher(line);
        if (m.find()) return m.group(1);
        m = HANDLER.matcher(line);
        if (m.find()) return (m.group(1) != null ? m.group(1) + "." : "") + m.group(2);
        return "site";
    }
}
