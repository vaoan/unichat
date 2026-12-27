package app.unichat.service;

import app.unichat.api.Core;
import app.unichat.api.KeyAction;
import app.unichat.api.KeyBindings;
import app.unichat.api.KeyBindings.Binding;
import app.unichat.api.KeyState;
import app.unichat.api.KeyState.Flag;
import app.unichat.api.KeyState.Zone;
import app.unichat.api.Keys;
import app.unichat.api.Preferences;
import app.unichat.support.I18n;
import app.unichat.support.KeyNames;
import app.unichat.support.Os;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArraySet;
import java.util.function.Consumer;
import java.util.function.Supplier;

import static app.unichat.api.KeyAction.AI_DRAFT;
import static app.unichat.api.KeyAction.AI_FIX;
import static app.unichat.api.KeyAction.ARCHIVE;
import static app.unichat.api.KeyAction.BOLD;
import static app.unichat.api.KeyAction.BRING_FRONT;
import static app.unichat.api.KeyAction.CANCEL_MODE;
import static app.unichat.api.KeyAction.CLEAR_SEARCH;
import static app.unichat.api.KeyAction.CLOSE;
import static app.unichat.api.KeyAction.COMMAND_BAR;
import static app.unichat.api.KeyAction.COPY;
import static app.unichat.api.KeyAction.EDIT;
import static app.unichat.api.KeyAction.EDIT_LAST;
import static app.unichat.api.KeyAction.FOCUS_COMPOSER;
import static app.unichat.api.KeyAction.FOCUS_SEARCH;
import static app.unichat.api.KeyAction.INFO;
import static app.unichat.api.KeyAction.MESSAGE_MENU;
import static app.unichat.api.KeyAction.NEW_CHAT;
import static app.unichat.api.KeyAction.NEW_LINE;
import static app.unichat.api.KeyAction.NEXT_CHAT;
import static app.unichat.api.KeyAction.NEXT_UNREAD;
import static app.unichat.api.KeyAction.NEXT_WINDOW;
import static app.unichat.api.KeyAction.NEXT_ZONE;
import static app.unichat.api.KeyAction.PASTE_INTO_CHAT;
import static app.unichat.api.KeyAction.PLAY;
import static app.unichat.api.KeyAction.PREVIOUS_CHAT;
import static app.unichat.api.KeyAction.PREVIOUS_UNREAD;
import static app.unichat.api.KeyAction.PREVIOUS_WINDOW;
import static app.unichat.api.KeyAction.PREVIOUS_ZONE;
import static app.unichat.api.KeyAction.REPLY;
import static app.unichat.api.KeyAction.SELECT_LINE_DOWN;
import static app.unichat.api.KeyAction.SELECT_LINE_UP;
import static app.unichat.api.KeyAction.SELECT_TO_END;
import static app.unichat.api.KeyAction.SELECT_TO_START;
import static app.unichat.api.KeyAction.SEND;
import static app.unichat.api.KeyAction.SETTINGS;
import static app.unichat.api.KeyAction.STRIKE;
import static app.unichat.api.KeyAction.TOGGLE_READ;
import static app.unichat.api.KeyAction.TO_COMPOSER;
import static app.unichat.api.KeyAction.TRANSCRIBE;
import static app.unichat.api.KeyAction.TYPE_INTO_COMPOSER;
import static app.unichat.api.KeyAction.UNDERLINE;
import static app.unichat.api.KeyAction.VIEW_FAVORITES;
import static app.unichat.api.KeyAction.VIEW_INBOX;
import static app.unichat.api.KeyAction.VIEW_LOW_PRIORITY;
import static app.unichat.api.KeyAction.VIEW_UNREAD;
import static app.unichat.api.KeyAction.ZOOM_IN;
import static app.unichat.api.KeyAction.ZOOM_OUT;
import static app.unichat.api.KeyAction.ZOOM_RESET;

/**
 * Every window's keys ({@link Keys}): which action each key does where the keyboard is, tried in order (the first that
 * fits wins), how each action's keys are written, and Ajustes → Atajos drawn from the same list, so the table and the
 * keys never part. A plain character typed outside a box, with a chat open, goes to the message box. A window may keep
 * the {@link #bindings} and look keys up itself: it hears when Enter's setting changes them.
 */
public final class KeyMap implements Keys {
    private static final String SENDS_WITHOUT_ENTER = Keys.SHORTCUT + "Enter";
    private static final Set<Zone> ANY = EnumSet.allOf(Zone.class);
    /** Where a key isn't text being typed: outside every box. */
    private static final Set<Zone> OUTSIDE_BOXES = EnumSet.of(Zone.RAIL, Zone.LIST, Zone.TIMELINE, Zone.PANEL, Zone.OTHER);
    private static final Set<Zone> TIMELINE = EnumSet.of(Zone.TIMELINE);
    private static final Set<Zone> COMPOSER = EnumSet.of(Zone.COMPOSER);
    private static final Set<Flag> NO_FLAGS = EnumSet.noneOf(Flag.class);
    private static final Set<Flag> A_CHAT = EnumSet.of(Flag.CHAT_OPEN);
    /** The characters macOS puts ⌘` on, on the keyboards Unichat's people use (US, Spanish). */
    private static final List<String> WINDOW_KEYS = List.of("`", "<", ">", "º", "ª");
    /** The core's keys, for this computer and the person's settings (after the constants it is made of). */
    public static final KeyMap ROLE = new KeyMap(Os.mac(), Core::preferences);

    /** The setting the keys follow: Enter sends, or breaks the line. */
    static final String ENTER_SENDS = "compose.sendOnEnter";

    private final boolean mac;
    private final Supplier<Preferences> prefs;
    private final List<Binding> fixed;
    private final Set<Runnable> listeners = new CopyOnWriteArraySet<>(); // a set: one given again (a page repeating a callback) is kept once
    /** The preferences followed while a window listens, and what hears them (one instance: removed as added). */
    private @Nullable Preferences followed; // guarded by this
    @SuppressWarnings("UnnecessaryLambda") // one instance: the preferences take away what they were given
    private final Consumer<@Nullable String> onPreference = key -> {
        if (key == null || ENTER_SENDS.equals(key)) listeners.forEach(Runnable::run);
    };

    /** The keys of a Mac or not ({@code mac}), Enter following {@code prefs}' "Enter sends". */
    public KeyMap(boolean mac, Supplier<Preferences> prefs) {
        this.mac = mac;
        this.prefs = prefs;
        this.fixed = fixed(mac);
    }

    private static Binding on(KeyAction a, String... keys) { return new Binding(List.of(keys), a, ANY, NO_FLAGS, NO_FLAGS); }

    private static Binding withChat(KeyAction a, String... keys) { return new Binding(List.of(keys), a, ANY, A_CHAT, NO_FLAGS); }

    private static Binding in(Set<Zone> zones, KeyAction a, String... keys) { return new Binding(List.of(keys), a, zones, A_CHAT, NO_FLAGS); }

    private static String shortcut(String key) { return SHORTCUT + key; }

    /** Every key that doesn't follow a setting, in the order they're tried. */
    private static List<Binding> fixed(boolean mac) {
        List<Binding> b = new ArrayList<>();
        // Esc: a search's text first, then what's over the window, then the zone's own.
        b.add(new Binding(List.of("Esc"), CLEAR_SEARCH, EnumSet.of(Zone.SEARCH), EnumSet.of(Flag.HAS_TEXT), NO_FLAGS));
        b.add(new Binding(List.of("Esc"), CLOSE, ANY, EnumSet.of(Flag.OVERLAY_OPEN), NO_FLAGS));
        b.add(in(TIMELINE, TO_COMPOSER, "Esc"));
        b.add(new Binding(List.of("Esc"), CANCEL_MODE, COMPOSER, EnumSet.of(Flag.CHAT_OPEN, Flag.REPLYING), NO_FLAGS));
        b.add(on(COMMAND_BAR, shortcut("K")));
        b.add(on(NEW_CHAT, shortcut("N")));
        b.add(on(SETTINGS, shortcut(",")));
        b.add(withChat(FOCUS_COMPOSER, shortcut("L")));
        b.add(on(FOCUS_SEARCH, shortcut("F")));
        b.add(on(PREVIOUS_CHAT, "Alt+Up"));
        b.add(on(NEXT_CHAT, "Alt+Down"));
        b.add(on(PREVIOUS_UNREAD, "Alt+Shift+Up"));
        b.add(on(NEXT_UNREAD, "Alt+Shift+Down"));
        b.add(withChat(ARCHIVE, shortcut("E")));
        b.add(withChat(TOGGLE_READ, shortcut("Shift+U")));
        b.add(withChat(INFO, shortcut("Shift+I")));
        b.add(withChat(AI_DRAFT, shortcut("I")));
        b.add(withChat(AI_FIX, shortcut("O")));
        b.add(on(NEXT_ZONE, "F6"));
        b.add(on(PREVIOUS_ZONE, "Shift+F6"));
        b.add(on(ZOOM_IN, shortcut("+"), shortcut("="), shortcut("Shift++"), shortcut("Shift+=")));
        b.add(on(ZOOM_OUT, shortcut("-"), shortcut("Shift+-")));
        b.add(on(ZOOM_RESET, shortcut("0")));
        b.add(on(VIEW_INBOX, shortcut("1")));
        b.add(on(VIEW_UNREAD, shortcut("2")));
        b.add(on(VIEW_FAVORITES, shortcut("3")));
        b.add(on(VIEW_LOW_PRIORITY, shortcut("4")));
        b.add(new Binding(List.of(shortcut("V")), PASTE_INTO_CHAT, OUTSIDE_BOXES, A_CHAT, EnumSet.of(Flag.OVERLAY_OPEN)));
        b.add(on(NEXT_WINDOW, WINDOW_KEYS.stream().map(KeyMap::shortcut).toArray(String[]::new)));
        b.add(on(PREVIOUS_WINDOW, WINDOW_KEYS.stream().map(k -> shortcut("Shift+" + k)).toArray(String[]::new)));
        if (mac) b.add(on(BRING_FRONT, "Ctrl+Alt+U"));
        // A message in the timeline (what each allows is the message's own rule).
        b.add(in(TIMELINE, REPLY, "R", "Shift+R"));
        b.add(in(TIMELINE, TRANSCRIBE, "T", "Shift+T"));
        b.add(in(TIMELINE, EDIT, "E", "Shift+E"));
        b.add(in(TIMELINE, PLAY, "P", "Shift+P"));
        b.add(in(TIMELINE, COPY, shortcut("C")));
        b.add(in(TIMELINE, MESSAGE_MENU, "Enter", "Space", "Menu"));
        // The message box.
        b.add(in(COMPOSER, SELECT_LINE_UP, "Shift+Up"));
        b.add(in(COMPOSER, SELECT_LINE_DOWN, "Shift+Down"));
        if (mac) {
            b.add(in(COMPOSER, SELECT_TO_START, shortcut("Shift+Up")));
            b.add(in(COMPOSER, SELECT_TO_END, shortcut("Shift+Down")));
        }
        b.add(new Binding(List.of("Up"), EDIT_LAST, COMPOSER, A_CHAT, EnumSet.of(Flag.HAS_TEXT)));
        b.add(in(COMPOSER, BOLD, shortcut("B")));
        b.add(in(COMPOSER, UNDERLINE, shortcut("U")));
        b.add(in(COMPOSER, STRIKE, shortcut("Shift+X")));
        // Last: a character typed where no box takes it goes to the message box.
        b.add(new Binding(List.of(KeyBindings.ANY_PLAIN), TYPE_INTO_COMPOSER, OUTSIDE_BOXES, EnumSet.of(Flag.CHAT_OPEN, Flag.TYPES),
                EnumSet.of(Flag.OVERLAY_OPEN)));
        return List.copyOf(b);
    }

    /** Enter in the message box: it sends or breaks the line as Ajustes says, and with a modifier does the other. */
    private List<Binding> enter() {
        boolean sends = prefs.get().sendOnEnter();
        return sends
                ? List.of(in(COMPOSER, SEND, "Enter"), in(COMPOSER, NEW_LINE, "Shift+Enter", "Alt+Enter", shortcut("Enter")))
                : List.of(in(COMPOSER, SEND, SENDS_WITHOUT_ENTER), in(COMPOSER, NEW_LINE, "Enter", "Shift+Enter", "Alt+Enter"));
    }

    /** The text size's keys (bigger / smaller / back to normal), as the shortcuts' table writes them. */
    public String zoomKeys() {
        return keys(" / ", ZOOM_IN, ZOOM_OUT, ZOOM_RESET);
    }

    /** What sends while Enter starts a new line ("⌘Enter"), whatever the setting is now. */
    public String sendsWithoutEnter() {
        return KeyNames.shown(SENDS_WITHOUT_ENTER, mac);
    }

    private List<Binding> all() {
        List<Binding> all = new ArrayList<>(fixed.subList(0, fixed.size() - 1));
        all.addAll(enter());
        all.add(fixed.getLast());
        return all;
    }

    @Override
    public KeyBindings bindings() {
        return new KeyBindings(all());
    }

    @Override
    public KeyAction action(String key, KeyState state) {
        return bindings().action(key, state);
    }

    @Override
    public void addChangeListener(Runnable l) {
        listeners.add(l);
        synchronized (this) {
            if (followed == null) {
                followed = prefs.get();
                followed.addListener(onPreference);
            }
        }
    }

    @Override
    public void removeChangeListener(Runnable l) {
        listeners.remove(l);
        synchronized (this) {
            if (listeners.isEmpty() && followed != null) {
                followed.removeListener(onPreference);
                followed = null;
            }
        }
    }

    @Override
    public String keysOf(KeyAction action) {
        for (Binding b : all()) {
            if (b.action() == action && !b.keys().contains(KeyBindings.ANY_PLAIN)) return KeyNames.shown(b.keys().getFirst(), mac);
        }
        return "";
    }

    private String keys(String between, KeyAction... actions) {
        List<String> shown = new ArrayList<>();
        for (KeyAction a : actions) shown.add(keysOf(a));
        return String.join(between, shown);
    }

    @Override
    public List<Row> table() {
        List<Row> t = new ArrayList<>();
        row(t, keysOf(COMMAND_BAR), "searchChats");
        row(t, keysOf(NEW_CHAT), "newChat");
        row(t, keysOf(FOCUS_SEARCH), "search");
        row(t, keysOf(FOCUS_COMPOSER), "composer");
        row(t, keys(" / ", NEXT_ZONE, PREVIOUS_ZONE), "jumpZones");
        row(t, I18n.t("settings.shortcuts.walkKeys"), "walk");
        row(t, I18n.t("settings.shortcuts.inMessages", keys(" · ", REPLY, EDIT, MESSAGE_MENU)), "actions");
        row(t, I18n.t("settings.shortcuts.inMessages", keys(" · ", TRANSCRIBE, PLAY, COPY)), "moreActions");
        row(t, zoomKeys(), "zoom");
        row(t, keys(" / ", PREVIOUS_CHAT, NEXT_CHAT), "prevNext");
        row(t, keys(" / ", PREVIOUS_UNREAD, NEXT_UNREAD), "prevNextUnread");
        row(t, keysOf(ARCHIVE), "archive");
        row(t, keysOf(TOGGLE_READ), "markRead");
        row(t, keys(" … ", VIEW_INBOX, VIEW_LOW_PRIORITY), "filters");
        row(t, keysOf(INFO), "info");
        row(t, keysOf(SETTINGS), "settings");
        row(t, keysOf(AI_DRAFT), "aiDraft");
        row(t, keysOf(AI_FIX), "aiFix");
        row(t, I18n.t("settings.shortcuts.inTextBox", keys(" / ", SEND, NEW_LINE)), "send");
        row(t, I18n.t("settings.shortcuts.inTextBox", keys(" / ", BOLD, UNDERLINE, STRIKE)), "formats");
        row(t, I18n.t("settings.shortcuts.inTextBox", keys(" / ", SELECT_LINE_UP, SELECT_LINE_DOWN)), "select");
        row(t, I18n.t("settings.shortcuts.editLastKeys", keysOf(EDIT_LAST)), "editLast");
        row(t, keysOf(CANCEL_MODE), "cancel");
        row(t, keysOf(CLEAR_SEARCH), "clearSearch");
        row(t, keysOf(NEXT_WINDOW), "windows");
        row(t, I18n.t("settings.shortcuts.doubleClickKeys"), "doubleClick");
        if (mac) row(t, keysOf(BRING_FRONT), "bringFront");
        return List.copyOf(t);
    }

    private static void row(List<Row> t, String keys, String what) {
        t.add(new Row(keys, I18n.t("settings.shortcuts." + what)));
    }
}
