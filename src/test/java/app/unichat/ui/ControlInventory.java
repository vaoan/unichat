package app.unichat.ui;

import app.unichat.api.KeyAction;
import app.unichat.api.Timeline;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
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

    private static final Pattern SITE = Pattern.compile(
            "\\b(?:Icons\\.)?iconButton\\("
            + "|\\bRichText\\.link\\(|\\bEmojiPicker\\.button\\(|\\bsaveButton\\((?!Runnable )"
            + "|\\bnew (?:javafx\\.scene\\.control\\.)?(?:Button|ToggleButton|MenuButton|SplitMenuButton|CheckBox|RadioButton|Hyperlink|MenuItem|CheckMenuItem|RadioMenuItem|Menu|Slider)\\b(?!\\[)"
            + "|\\bChatMenus\\.item\\(|\\bChips\\.sticky\\("
            + "|\\bsetOn(?:MouseClicked|MousePressed|MouseReleased|ContextMenuRequested)\\("
            + "|addEvent(?:Handler|Filter)\\(MouseEvent\\.MOUSE_(?:CLICKED|PRESSED|RELEASED)");
    private static final Pattern TEXT_KEY = Pattern.compile("I18n\\.t\\(\"([^\"]+)\"");
    private static final Pattern ASSIGNED = Pattern.compile("(\\w+)\\s*=\\s*(?:new [\\w.]+|(?:Icons\\.)?iconButton|ChatMenus\\.item|Chips\\.sticky"
            + "|RichText\\.link|EmojiPicker\\.button|(?:VideoControls\\.)?saveButton)\\b");
    /**
     * A method or constructor's declaration (a class's own, or a nested class's at the next indent): what a control's key
     * is named under, so a control added elsewhere in the file never takes another's key. A statement isn't one: no
     * keyword first, no type before the name, no {@code =} or lambda.
     */
    private static final Pattern MEMBER = Pattern.compile("^(?: {4}| {8})(?!return\\b|if\\b|for\\b|while\\b|switch\\b|catch\\b|else\\b|try\\b"
            + "|do\\b|new\\b|throw\\b|super\\b|this\\b|case\\b|yield\\b)"
            + "(?:(?:public|protected|private|static|final|synchronized|abstract|default|native)\\s+)*"
            + "(?:(?:<[^>]+>\\s+)?[\\w.]+(?:<[^=]*?>)?(?:\\[\\])*\\s+(\\w+)|([A-Z]\\w*))\\s*\\(");
    private static final Pattern FIELD = Pattern.compile("^ {4}(?:private|public|protected|static|final)\\b.*=");
    private static final Pattern HANDLER = Pattern.compile("(?:(\\w+)\\.)?(setOn\\w+|addEvent(?:Handler|Filter))\\(");

    /**
     * What makes controls for others, each with why it isn't one: its callers are the controls (each its own entry), or it
     * is never pressed.
     */
    static final Map<String, String> NOT_CONTROLS = Map.of(
            "Icons.java:iconButton.site", "Icons.iconButton itself: each call is a control of its own",
            "Icons.java:iconButton.b", "Icons.iconButton's own button: each call is a control of its own",
            "emoji/EmojiPicker.java:button.b", "EmojiPicker.button itself: each call is a control of its own",
            "media/VideoControls.java:saveButton.video.save", "VideoControls.saveButton itself: each call is a control of its own",
            "timeline/RichText.java:link.h", "RichText.link itself: each call (a message's, a preview's, a profile's) is a control of its own",
            "Chips.java:sticky.b", "Chips.sticky itself: each call is a control of its own",
            "chats/ChatMenus.java:item.i", "ChatMenus.item itself: each call is a control of its own",
            "emoji/EmojiGrid.java:probe", "never shown: it measures how big an emoji's button is",
            "key:BRING_FRONT", "the macOS helper's system-wide hotkey, never a key the window gets (desk/NativeBarHotkeyTest)");

    /** Every control of the window, in the order of its files and lines. */
    static List<Control> all() {
        List<Control> out = new ArrayList<>(sites());
        for (KeyAction a : KeyAction.values()) if (a != KeyAction.NONE && !NOT_CONTROLS.containsKey("key:" + a.name())) out.add(new Control("key:" + a.name(), "api/KeyAction"));
        for (Timeline.Act a : Timeline.Act.values()) out.add(new Control("act:" + a.name(), "api/Timeline.Act"));
        return out;
    }

    /** The places in {@link #UI}'s code where a control is made, but {@link #NOT_CONTROLS}. */
    static List<Control> sites() {
        try (Stream<Path> files = Files.walk(UI)) {
            List<Control> out = new ArrayList<>();
            for (Path f : files.filter(p -> p.toString().endsWith(".java")).sorted().toList()) out.addAll(sites(f));
            return out;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static List<Control> sites(Path file) throws IOException {
        String name = UI.relativize(file).toString().replace('\\', '/');
        List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
        Map<String, Integer> seen = new HashMap<>();
        List<Control> out = new ArrayList<>();
        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i);
            String code = line.strip();
            if (code.startsWith("*") || code.startsWith("/*") || code.startsWith("//") || !SITE.matcher(line).find()) continue;
            String in = member(lines, i);
            String label = (in.isEmpty() ? "" : in + ".") + label(line);
            int n = seen.getOrDefault(label, 0) + 1;
            seen.put(label, n);
            String key = name + ":" + label + (n > 1 ? "#" + n : "");
            if (!NOT_CONTROLS.containsKey(key)) out.add(new Control(key, name + ":" + (i + 1)));
        }
        return out;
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
