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


/**
 * Every window's keys ({@link Keys}): which action each key does where the keyboard is, tried in order (the first that
 * fits wins), how each action's keys are written, and Ajustes → Atajos drawn from the same list, so the table and the
 * keys never part. A plain character typed outside a box, with a chat open, goes to the message box. A window may keep
 * the {@link #bindings} and look keys up itself: it hears when Enter's setting changes them.
 */
public final class KeyMap implements Keys {
    private static final String SENDS_WITHOUT_ENTER = SHORTCUT + "Enter";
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

    /** A message's key in the timeline: with a chat, and not while picking messages (Space and Esc are the picking's then). */
    private static Binding message(KeyAction a, String... keys) {
        return new Binding(List.of(keys), a, TIMELINE, A_CHAT, EnumSet.of(Flag.PICKING));
    }

    private static String shortcut(String key) { return SHORTCUT + key; }

    /** Every key that doesn't follow a setting, in the order they're tried. */
    private static List<Binding> fixed(boolean mac) {
        List<Binding> b = new ArrayList<>();
        // Esc: a search's text first, then what's over the window, then the zone's own.
        b.add(new Binding(List.of("Esc"), KeyAction.CLEAR_SEARCH, EnumSet.of(Zone.SEARCH), EnumSet.of(Flag.HAS_TEXT), NO_FLAGS));
        b.add(new Binding(List.of("Esc"), KeyAction.CLOSE, ANY, EnumSet.of(Flag.OVERLAY_OPEN), NO_FLAGS));
        b.add(message(KeyAction.TO_COMPOSER, "Esc"));
        b.add(new Binding(List.of("Esc"), KeyAction.CANCEL_MODE, COMPOSER, EnumSet.of(Flag.CHAT_OPEN, Flag.REPLYING), NO_FLAGS));
        b.add(on(KeyAction.COMMAND_BAR, shortcut("K")));
        b.add(on(KeyAction.NEW_CHAT, shortcut("N")));
        b.add(on(KeyAction.SETTINGS, shortcut(",")));
        b.add(withChat(KeyAction.FOCUS_COMPOSER, shortcut("L")));
        b.add(on(KeyAction.FOCUS_SEARCH, shortcut("F")));
        b.add(on(KeyAction.PREVIOUS_CHAT, "Alt+Up"));
        b.add(on(KeyAction.NEXT_CHAT, "Alt+Down"));
        b.add(on(KeyAction.PREVIOUS_UNREAD, "Alt+Shift+Up"));
        b.add(on(KeyAction.NEXT_UNREAD, "Alt+Shift+Down"));
        b.add(withChat(KeyAction.ARCHIVE, shortcut("E")));
        b.add(withChat(KeyAction.TOGGLE_READ, shortcut("Shift+U")));
        b.add(withChat(KeyAction.INFO, shortcut("Shift+I")));
        b.add(withChat(KeyAction.AI_DRAFT, shortcut("I")));
        b.add(withChat(KeyAction.AI_FIX, shortcut("O")));
        b.add(on(KeyAction.NEXT_ZONE, "F6"));
        b.add(on(KeyAction.PREVIOUS_ZONE, "Shift+F6"));
        b.add(on(KeyAction.ZOOM_IN, shortcut("+"), shortcut("="), shortcut("Shift++"), shortcut("Shift+=")));
        b.add(on(KeyAction.ZOOM_OUT, shortcut("-"), shortcut("Shift+-")));
        b.add(on(KeyAction.ZOOM_RESET, shortcut("0")));
        b.add(on(KeyAction.VIEW_INBOX, shortcut("1")));
        b.add(on(KeyAction.VIEW_UNREAD, shortcut("2")));
        b.add(on(KeyAction.VIEW_FAVORITES, shortcut("3")));
        b.add(on(KeyAction.VIEW_LOW_PRIORITY, shortcut("4")));
        b.add(new Binding(List.of(shortcut("V")), KeyAction.PASTE_INTO_CHAT, OUTSIDE_BOXES, A_CHAT, EnumSet.of(Flag.OVERLAY_OPEN, Flag.PICKING)));
        b.add(on(KeyAction.NEXT_WINDOW, WINDOW_KEYS.stream().map(KeyMap::shortcut).toArray(String[]::new)));
        b.add(on(KeyAction.PREVIOUS_WINDOW, WINDOW_KEYS.stream().map(k -> shortcut("Shift+" + k)).toArray(String[]::new)));
        if (mac) b.add(on(KeyAction.BRING_FRONT, "Ctrl+Alt+U"));
        // A message in the timeline (what each allows is the message's own rule).
        b.add(message(KeyAction.REPLY, "R", "Shift+R"));
        b.add(message(KeyAction.TRANSCRIBE, "T", "Shift+T"));
        b.add(message(KeyAction.EDIT, "E", "Shift+E"));
        b.add(message(KeyAction.PLAY, "P", "Shift+P"));
        b.add(message(KeyAction.COPY, shortcut("C")));
        b.add(message(KeyAction.MESSAGE_MENU, "Enter", "Space", "Menu"));
        // The message box.
        b.add(in(COMPOSER, KeyAction.SELECT_LINE_UP, "Shift+Up"));
        b.add(in(COMPOSER, KeyAction.SELECT_LINE_DOWN, "Shift+Down"));
        if (mac) {
            b.add(in(COMPOSER, KeyAction.SELECT_TO_START, shortcut("Shift+Up")));
            b.add(in(COMPOSER, KeyAction.SELECT_TO_END, shortcut("Shift+Down")));
        }
        b.add(new Binding(List.of("Up"), KeyAction.EDIT_LAST, COMPOSER, A_CHAT, EnumSet.of(Flag.HAS_TEXT)));
        b.add(in(COMPOSER, KeyAction.BOLD, shortcut("B")));
        b.add(in(COMPOSER, KeyAction.UNDERLINE, shortcut("U")));
        b.add(in(COMPOSER, KeyAction.STRIKE, shortcut("Shift+X")));
        // Last: a character typed where no box takes it goes to the message box (not while picking messages).
        b.add(new Binding(List.of(KeyBindings.ANY_PLAIN), KeyAction.TYPE_INTO_COMPOSER, OUTSIDE_BOXES, EnumSet.of(Flag.CHAT_OPEN, Flag.TYPES),
                EnumSet.of(Flag.OVERLAY_OPEN, Flag.PICKING)));
        return List.copyOf(b);
    }

    /**
     * Enter in the message box: it sends or breaks the line as Ajustes says, Shift or Alt does the other, and ⌘ (Ctrl)
     * always sends: alone when Enter sends (with Shift or Alt it breaks the line), with anything when Enter breaks it.
     */
    private List<Binding> enter() {
        boolean sends = prefs.get().sendOnEnter();
        return sends
                ? List.of(in(COMPOSER, KeyAction.SEND, "Enter", shortcut("Enter")), // ⌘Enter sends either way
                        in(COMPOSER, KeyAction.NEW_LINE, "Shift+Enter", "Alt+Enter", shortcut("Shift+Enter"), shortcut("Alt+Enter")))
                : List.of(in(COMPOSER, KeyAction.SEND, SENDS_WITHOUT_ENTER, shortcut("Shift+Enter"), shortcut("Alt+Enter")), // ⌘ with anything sends
                        in(COMPOSER, KeyAction.NEW_LINE, "Enter", "Shift+Enter", "Alt+Enter"));
    }

    /** The text size's keys (bigger / smaller / back to normal), as the shortcuts' table writes them. */
    @Override
    public String zoomKeys() {
        return keys(" / ", KeyAction.ZOOM_IN, KeyAction.ZOOM_OUT, KeyAction.ZOOM_RESET);
    }

    /** What sends while Enter starts a new line ("⌘Enter"), whatever the setting is now. */
    @Override
    public String sendsWithoutEnter() {
        return KeyNames.shown(SENDS_WITHOUT_ENTER, mac);
    }

    private List<Binding> all() {
        List<Binding> all = new ArrayList<>(fixed.subList(0, fixed.size() - 1));
        all.addAll(enter());
        all.addAll(PartKeys.BINDINGS); // the parts with keys of their own (picking messages, a viewer, a player…), after the box's
        all.add(fixed.getLast());
        return all;
    }

    @Override
    public KeyBindings bindings() {
        follow();
        return new KeyBindings(all());
    }

    /**
     * While windows listen, the preferences heard are the ones read: others set since ({@code Core.use}) are followed
     * from the next question on, and the windows told, as their Enter may differ. The ones left may be a core already
     * gone (a remote one, its connection closed): letting them go never fails the question.
     */
    private void follow() {
        Preferences now = prefs.get();
        boolean moved;
        synchronized (this) {
            Preferences was = followed;
            moved = was != null && was != now;
            if (was != null && moved) {
                BarChanges.quietly("The keys", () -> was.removeListener(onPreference));
                followed = now;
                now.addListener(onPreference);
            }
        }
        if (moved) listeners.forEach(Runnable::run);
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
        List<String> keys = bindings().keysOf(action);
        return keys.isEmpty() ? "" : KeyNames.shown(keys.getFirst(), mac);
    }

    @Override
    public String allKeysOf(KeyAction action) {
        return String.join(I18n.t("keys.or"), bindings().keysOf(action).stream().map(k -> KeyNames.shown(k, mac)).toList());
    }

    private String keys(String between, KeyAction... actions) {
        List<String> shown = new ArrayList<>();
        for (KeyAction a : actions) shown.add(keysOf(a));
        return String.join(between, shown);
    }

    @Override
    public List<Row> table() {
        List<Row> t = new ArrayList<>();
        row(t, keysOf(KeyAction.COMMAND_BAR), "searchChats");
        row(t, keysOf(KeyAction.NEW_CHAT), "newChat");
        row(t, keysOf(KeyAction.FOCUS_SEARCH), "search");
        row(t, keysOf(KeyAction.FOCUS_COMPOSER), "composer");
        row(t, keys(" / ", KeyAction.NEXT_ZONE, KeyAction.PREVIOUS_ZONE), "jumpZones");
        row(t, I18n.t("settings.shortcuts.walkKeys"), "walk");
        row(t, I18n.t("settings.shortcuts.inMessages", keys(" · ", KeyAction.REPLY, KeyAction.EDIT, KeyAction.MESSAGE_MENU)), "actions");
        row(t, I18n.t("settings.shortcuts.inMessages", keys(" · ", KeyAction.TRANSCRIBE, KeyAction.PLAY, KeyAction.COPY)), "moreActions");
        row(t, zoomKeys(), "zoom");
        row(t, keys(" / ", KeyAction.PREVIOUS_CHAT, KeyAction.NEXT_CHAT), "prevNext");
        row(t, keys(" / ", KeyAction.PREVIOUS_UNREAD, KeyAction.NEXT_UNREAD), "prevNextUnread");
        row(t, keysOf(KeyAction.ARCHIVE), "archive");
        row(t, keysOf(KeyAction.TOGGLE_READ), "markRead");
        row(t, keys(" … ", KeyAction.VIEW_INBOX, KeyAction.VIEW_LOW_PRIORITY), "filters");
        row(t, keysOf(KeyAction.INFO), "info");
        row(t, keysOf(KeyAction.SETTINGS), "settings");
        row(t, keysOf(KeyAction.AI_DRAFT), "aiDraft");
        row(t, keysOf(KeyAction.AI_FIX), "aiFix");
        row(t, I18n.t("settings.shortcuts.inTextBox", keys(" / ", KeyAction.SEND, KeyAction.NEW_LINE)), "send");
        row(t, I18n.t("settings.shortcuts.inTextBox", keys(" / ", KeyAction.BOLD, KeyAction.UNDERLINE, KeyAction.STRIKE)), "formats");
        row(t, I18n.t("settings.shortcuts.inTextBox", keys(" / ", KeyAction.SELECT_LINE_UP, KeyAction.SELECT_LINE_DOWN)), "select");
        row(t, I18n.t("settings.shortcuts.editLastKeys", keysOf(KeyAction.EDIT_LAST)), "editLast");
        row(t, keysOf(KeyAction.CANCEL_MODE), "cancel");
        row(t, keysOf(KeyAction.CLEAR_SEARCH), "clearSearch");
        row(t, keysOf(KeyAction.NEXT_WINDOW), "windows");
        row(t, I18n.t("settings.shortcuts.doubleClickKeys"), "doubleClick");
        if (mac) row(t, keysOf(KeyAction.BRING_FRONT), "bringFront");
        return List.copyOf(t);
    }

    private static void row(List<Row> t, String keys, String what) {
        t.add(new Row(keys, I18n.t("settings.shortcuts." + what)));
    }
}
