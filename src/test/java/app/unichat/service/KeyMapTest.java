package app.unichat.service;

import app.unichat.api.KeyAction;
import app.unichat.api.KeyState;
import app.unichat.api.KeyState.Flag;
import app.unichat.api.KeyState.Zone;
import app.unichat.api.Keys;
import app.unichat.api.MemoryPreferences;
import app.unichat.api.Preferences;
import app.unichat.support.I18n;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

import static app.unichat.api.KeyAction.ACCOUNTS;
import static app.unichat.api.KeyAction.ADD_ACCOUNT;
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
import static app.unichat.api.KeyAction.FOLDERS;
import static app.unichat.api.KeyAction.INFO;
import static app.unichat.api.KeyAction.LOAD_OLDER;
import static app.unichat.api.KeyAction.LOG_OUT;
import static app.unichat.api.KeyAction.MESSAGE_MENU;
import static app.unichat.api.KeyAction.NEW_CHAT;
import static app.unichat.api.KeyAction.NEW_LINE;
import static app.unichat.api.KeyAction.NEXT_CHAT;
import static app.unichat.api.KeyAction.NEXT_UNREAD;
import static app.unichat.api.KeyAction.NEXT_WINDOW;
import static app.unichat.api.KeyAction.NEXT_ZONE;
import static app.unichat.api.KeyAction.NONE;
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
import static app.unichat.api.KeyAction.VIEW_ARCHIVED;
import static app.unichat.api.KeyAction.VIEW_FAVORITES;
import static app.unichat.api.KeyAction.VIEW_INBOX;
import static app.unichat.api.KeyAction.VIEW_LOW_PRIORITY;
import static app.unichat.api.KeyAction.VIEW_UNREAD;
import static app.unichat.api.KeyAction.ZOOM_IN;
import static app.unichat.api.KeyAction.ZOOM_OUT;
import static app.unichat.api.KeyAction.ZOOM_RESET;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Every key of every window, as the core decides it: what each does where the keyboard is, and how it's written. */
class KeyMapTest {
    @TempDir Path dir;

    private Preferences prefs;
    private KeyMap mac;

    @BeforeEach
    void start() {
        prefs = new MemoryPreferences(dir);
        mac = map(true);
    }

    private KeyMap map(boolean onMac) {
        return new KeyMap(onMac, () -> prefs);
    }

    private KeyAction on(String key, Zone zone, Flag... flags) {
        return mac.action(key, KeyState.of(zone, flags));
    }

    @Test
    void theWindowsKeysAreItsActions() {
        assertEquals(COMMAND_BAR, on("Shortcut+K", Zone.LIST));
        assertEquals(COMMAND_BAR, on("Shortcut+K", Zone.COMPOSER, Flag.CHAT_OPEN));
        assertEquals(NEW_CHAT, on("Shortcut+N", Zone.OTHER));
        assertEquals(SETTINGS, on("Shortcut+,", Zone.LIST));
        assertEquals(FOCUS_COMPOSER, on("Shortcut+L", Zone.LIST, Flag.CHAT_OPEN));
        assertEquals(NONE, on("Shortcut+L", Zone.LIST), "no chat, no box to go to");
        assertEquals(FOCUS_SEARCH, on("Shortcut+F", Zone.TIMELINE, Flag.CHAT_OPEN));
        assertEquals(PREVIOUS_CHAT, on("Alt+Up", Zone.LIST));
        assertEquals(NEXT_CHAT, on("Alt+Down", Zone.COMPOSER, Flag.CHAT_OPEN));
        assertEquals(PREVIOUS_UNREAD, on("Alt+Shift+Up", Zone.LIST));
        assertEquals(NEXT_UNREAD, on("Alt+Shift+Down", Zone.LIST));
        for (var k : List.of(List.of("Shortcut+E", ARCHIVE), List.of("Shortcut+Shift+U", TOGGLE_READ), List.of("Shortcut+Shift+I", INFO),
                List.of("Shortcut+I", AI_DRAFT), List.of("Shortcut+O", AI_FIX))) {
            assertEquals(k.get(1), on((String) k.get(0), Zone.LIST, Flag.CHAT_OPEN), k.get(0) + " with a chat");
            assertEquals(NONE, on((String) k.get(0), Zone.LIST), k.get(0) + " with none");
        }
        assertEquals(NEXT_ZONE, on("F6", Zone.RAIL));
        assertEquals(PREVIOUS_ZONE, on("Shift+F6", Zone.COMPOSER, Flag.CHAT_OPEN));
        for (String k : List.of("Shortcut++", "Shortcut+=", "Shortcut+Shift++", "Shortcut+Shift+=")) assertEquals(ZOOM_IN, on(k, Zone.LIST), k);
        for (String k : List.of("Shortcut+-", "Shortcut+Shift+-")) assertEquals(ZOOM_OUT, on(k, Zone.LIST), k);
        assertEquals(ZOOM_RESET, on("Shortcut+0", Zone.LIST));
        assertEquals(List.of(VIEW_INBOX, VIEW_UNREAD, VIEW_FAVORITES, VIEW_LOW_PRIORITY, NONE),
                List.of("1", "2", "3", "4", "5").stream().map(d -> on("Shortcut+" + d, Zone.LIST)).toList());
        assertEquals(PASTE_INTO_CHAT, on("Shortcut+V", Zone.LIST, Flag.CHAT_OPEN));
        assertEquals(NONE, on("Shortcut+V", Zone.COMPOSER, Flag.CHAT_OPEN), "a box pastes by itself");
        assertEquals(NONE, on("Shortcut+V", Zone.LIST, Flag.CHAT_OPEN, Flag.OVERLAY_OPEN));
    }

    @Test
    void typingGoesToTheComposerOnlyOutsideABox() {
        for (String k : List.of("A", "Shift+A", "1", "Shift+!", "Alt+A", "Alt+Shift+º")) {
            assertEquals(TYPE_INTO_COMPOSER, on(k, Zone.LIST, Flag.CHAT_OPEN, Flag.TYPES), k);
        }
        assertEquals(NONE, on("A", Zone.LIST, Flag.CHAT_OPEN), "a key that types nothing");
        assertEquals(TYPE_INTO_COMPOSER, on("A", Zone.TIMELINE, Flag.CHAT_OPEN, Flag.TYPES), "a letter the timeline doesn't take");
        for (String k : List.of("R", "T", "E", "P")) {
            assertNotEquals(TYPE_INTO_COMPOSER, on(k, Zone.TIMELINE, Flag.CHAT_OPEN, Flag.TYPES), k + " is the timeline's, never typed");
        }
        assertEquals(NONE, on("A", Zone.LIST, Flag.TYPES), "no chat open");
        assertEquals(NONE, on("A", Zone.LIST, Flag.CHAT_OPEN, Flag.OVERLAY_OPEN, Flag.TYPES), "something drawn over the window");
        for (Zone box : List.of(Zone.COMPOSER, Zone.SEARCH, Zone.TEXT)) {
            assertEquals(NONE, on("A", box, Flag.CHAT_OPEN, Flag.TYPES), box + " takes it itself");
        }
        for (String k : List.of("Shortcut+A", "Ctrl+A", "Meta+A")) assertEquals(NONE, on(k, Zone.LIST, Flag.CHAT_OPEN, Flag.TYPES), k);
    }

    @Test
    void escClearsThenClosesThenGoesBack() {
        assertEquals(CLEAR_SEARCH, on("Esc", Zone.SEARCH, Flag.HAS_TEXT, Flag.OVERLAY_OPEN));
        assertEquals(CLOSE, on("Esc", Zone.SEARCH, Flag.OVERLAY_OPEN), "an empty search: Esc closes what it's in");
        assertEquals(NONE, on("Esc", Zone.SEARCH));
        assertEquals(CLOSE, on("Esc", Zone.TIMELINE, Flag.CHAT_OPEN, Flag.OVERLAY_OPEN));
        assertEquals(TO_COMPOSER, on("Esc", Zone.TIMELINE, Flag.CHAT_OPEN));
        assertEquals(CANCEL_MODE, on("Esc", Zone.COMPOSER, Flag.CHAT_OPEN, Flag.REPLYING));
        assertEquals(NONE, on("Esc", Zone.COMPOSER, Flag.CHAT_OPEN));
        assertEquals(CLEAR_SEARCH, on("Esc", Zone.SEARCH, Flag.HAS_TEXT), "a search with text, nothing over the window");
    }

    @Test
    void enterFollowsTheSetting() {
        prefs.setSendOnEnter(true);
        assertEquals(SEND, on("Enter", Zone.COMPOSER, Flag.CHAT_OPEN));
        for (String k : List.of("Shift+Enter", "Alt+Enter", "Shortcut+Enter")) assertEquals(NEW_LINE, on(k, Zone.COMPOSER, Flag.CHAT_OPEN), k);
        assertEquals("Enter", mac.keysOf(SEND));
        prefs.setSendOnEnter(false);
        assertEquals(SEND, on("Shortcut+Enter", Zone.COMPOSER, Flag.CHAT_OPEN));
        for (String k : List.of("Enter", "Shift+Enter", "Alt+Enter")) assertEquals(NEW_LINE, on(k, Zone.COMPOSER, Flag.CHAT_OPEN), k);
        assertEquals("⌘Enter", mac.keysOf(SEND));
        assertEquals(NONE, on("Enter", Zone.LIST, Flag.CHAT_OPEN), "only in the message box");
    }

    @Test
    void macOnlyKeysOnlyOnAMac() {
        KeyMap other = map(false);
        assertEquals(SELECT_TO_START, on("Shortcut+Shift+Up", Zone.COMPOSER, Flag.CHAT_OPEN));
        assertEquals(SELECT_TO_END, on("Shortcut+Shift+Down", Zone.COMPOSER, Flag.CHAT_OPEN));
        assertEquals(NONE, other.action("Shortcut+Shift+Up", KeyState.of(Zone.COMPOSER, Flag.CHAT_OPEN)));
        assertEquals(BRING_FRONT, on("Ctrl+Alt+U", Zone.OTHER));
        assertEquals(NONE, other.action("Ctrl+Alt+U", KeyState.of(Zone.OTHER)));
        assertEquals("", other.keysOf(BRING_FRONT));
        assertEquals("⌃⌥U", mac.keysOf(BRING_FRONT));
        assertEquals(other.table().size() + 1, mac.table().size(), "the Mac's one more row: bringing Unichat to the front");
    }

    @Test
    void theTimelinesKeys() {
        assertEquals(REPLY, on("R", Zone.TIMELINE, Flag.CHAT_OPEN));
        assertEquals(TRANSCRIBE, on("T", Zone.TIMELINE, Flag.CHAT_OPEN));
        assertEquals(EDIT, on("E", Zone.TIMELINE, Flag.CHAT_OPEN));
        assertEquals(PLAY, on("P", Zone.TIMELINE, Flag.CHAT_OPEN));
        for (String k : List.of("R", "T", "E", "P")) { // the timeline reads them with Shift too: it's the same key
            assertEquals(on(k, Zone.TIMELINE, Flag.CHAT_OPEN), on("Shift+" + k, Zone.TIMELINE, Flag.CHAT_OPEN, Flag.TYPES), "Shift+" + k);
        }
        assertEquals(COPY, on("Shortcut+C", Zone.TIMELINE, Flag.CHAT_OPEN));
        for (String k : List.of("Enter", "Space", "Menu")) assertEquals(MESSAGE_MENU, on(k, Zone.TIMELINE, Flag.CHAT_OPEN), k);
        assertEquals(TYPE_INTO_COMPOSER, on("R", Zone.LIST, Flag.CHAT_OPEN, Flag.TYPES), "R in the list is a letter");
        assertEquals(NONE, on("Shortcut+C", Zone.LIST, Flag.CHAT_OPEN));
    }

    @Test
    void theComposersKeys() {
        assertEquals(SELECT_LINE_UP, on("Shift+Up", Zone.COMPOSER, Flag.CHAT_OPEN));
        assertEquals(SELECT_LINE_DOWN, on("Shift+Down", Zone.COMPOSER, Flag.CHAT_OPEN));
        assertEquals(EDIT_LAST, on("Up", Zone.COMPOSER, Flag.CHAT_OPEN));
        assertEquals(NONE, on("Up", Zone.COMPOSER, Flag.CHAT_OPEN, Flag.HAS_TEXT), "only from an empty box");
        assertEquals(BOLD, on("Shortcut+B", Zone.COMPOSER, Flag.CHAT_OPEN));
        assertEquals(UNDERLINE, on("Shortcut+U", Zone.COMPOSER, Flag.CHAT_OPEN));
        assertEquals(STRIKE, on("Shortcut+Shift+X", Zone.COMPOSER, Flag.CHAT_OPEN));
        assertEquals(NONE, on("Shortcut+B", Zone.LIST, Flag.CHAT_OPEN));
    }

    @Test
    void windowCyclingKeys() {
        for (String k : List.of("`", "<", ">", "º", "ª")) {
            assertEquals(NEXT_WINDOW, on("Shortcut+" + k, Zone.OTHER), k);
            assertEquals(PREVIOUS_WINDOW, on("Shortcut+Shift+" + k, Zone.TEXT), k);
        }
        assertEquals(NONE, on("Shortcut+Alt+`", Zone.OTHER));
    }

    @Test
    void keysOfSaysHowThisComputerWritesThem() {
        KeyMap other = map(false);
        assertEquals("⌘K", mac.keysOf(COMMAND_BAR));
        assertEquals("Ctrl+K", other.keysOf(COMMAND_BAR));
        assertEquals("⇧⌘U", mac.keysOf(TOGGLE_READ));
        assertEquals("Ctrl+Shift+U", other.keysOf(TOGGLE_READ));
        assertEquals("⌥↑", mac.keysOf(PREVIOUS_CHAT));
        assertEquals("Alt+↑", other.keysOf(PREVIOUS_CHAT));
        assertEquals("⌘+", mac.keysOf(ZOOM_IN));
        assertEquals("Ctrl+−", other.keysOf(ZOOM_OUT));
        assertEquals("Esc", mac.keysOf(CLOSE));
        assertEquals("", mac.keysOf(NONE));
        assertEquals("", mac.keysOf(ACCOUNTS), "a command with no key");
    }

    @Test
    void everyActionButTheCommandsHasAKey() {
        Set<KeyAction> keyless = EnumSet.of(NONE, TYPE_INTO_COMPOSER, VIEW_ARCHIVED, FOLDERS, ACCOUNTS, ADD_ACCOUNT, LOG_OUT, LOAD_OLDER);
        for (KeyAction a : KeyAction.values()) {
            assertEquals(!keyless.contains(a), !mac.keysOf(a).isEmpty(), a.name());
        }
    }

    @Test
    void everyRowOfTheTableIsAKeyTheMapHas() {
        List<Keys.Row> rows = mac.table();
        List<String> mouseOrList = List.of(I18n.t("settings.shortcuts.doubleClickKeys"), I18n.t("settings.shortcuts.walkKeys"));
        Set<String> shown = new java.util.HashSet<>();
        for (KeyAction a : KeyAction.values()) if (!mac.keysOf(a).isEmpty()) shown.add(mac.keysOf(a));
        for (Keys.Row r : rows) {
            if (mouseOrList.contains(r.keys())) continue;
            assertTrue(shown.stream().anyMatch(r.keys()::contains), "a row with a key the map has: " + r);
        }
        assertEquals(mac.keysOf(COMMAND_BAR), rows.getFirst().keys());
        assertEquals(I18n.t("settings.shortcuts.searchChats"), rows.getFirst().what());
        assertTrue(rows.stream().noneMatch(r -> r.what().contains("❤️ 👍")), "no key reacts: the quick reactions are the menu's");
        assertTrue(rows.stream().anyMatch(r -> r.keys().equals(mac.keysOf(ZOOM_IN) + " / " + mac.keysOf(ZOOM_OUT) + " / " + mac.keysOf(ZOOM_RESET))));
    }

    @Test
    void theMapIsDataAWindowKeepsAndItSaysWhenEnterChanges() {
        prefs.setSendOnEnter(true);
        app.unichat.api.KeyBindings kept = mac.bindings();
        for (String k : List.of("Shortcut+K", "Esc", "R", "A", "Enter", "Shortcut+Shift+Up")) {
            for (KeyState s : List.of(KeyState.of(Zone.TIMELINE, Flag.CHAT_OPEN, Flag.TYPES), KeyState.of(Zone.COMPOSER, Flag.CHAT_OPEN),
                    KeyState.of(Zone.SEARCH, Flag.HAS_TEXT), KeyState.of(Zone.LIST, Flag.CHAT_OPEN, Flag.TYPES))) {
                assertEquals(mac.action(k, s), kept.action(k, s), k + " in " + s);
            }
        }
        java.util.concurrent.atomic.AtomicInteger told = new java.util.concurrent.atomic.AtomicInteger();
        Runnable heard = told::incrementAndGet;
        mac.addChangeListener(heard);
        prefs.setFontScale(1.2);
        assertEquals(0, told.get(), "another setting changes no key");
        prefs.setSendOnEnter(false);
        assertEquals(1, told.get(), "Enter's does");
        assertEquals(SEND, kept.action("Enter", KeyState.of(Zone.COMPOSER, Flag.CHAT_OPEN)), "what was kept is as it was");
        assertEquals(NEW_LINE, mac.bindings().action("Enter", KeyState.of(Zone.COMPOSER, Flag.CHAT_OPEN)), "asked again: the new one");
        mac.removeChangeListener(heard);
        prefs.setSendOnEnter(!prefs.sendOnEnter());
        assertEquals(1, told.get(), "a listener taken away hears nothing");
    }

    @Test
    void aListenerAddedTwiceIsKeptOnceSoAPageCannotPileThemUp() {
        java.util.concurrent.atomic.AtomicInteger told = new java.util.concurrent.atomic.AtomicInteger();
        Runnable heard = told::incrementAndGet;
        for (int i = 0; i < 1000; i++) mac.addChangeListener(heard);
        prefs.setSendOnEnter(!prefs.sendOnEnter());
        assertEquals(1, told.get(), "the same listener hears a change once");
        mac.removeChangeListener(heard);
        prefs.setSendOnEnter(!prefs.sendOnEnter());
        assertEquals(1, told.get(), "taken away once, it's gone");
    }

    @Test
    void whatTheCoreServesCannotBeChangedByWhoReadsIt() {
        app.unichat.api.KeyBindings.Binding first = mac.bindings().bindings().get(0);
        org.junit.jupiter.api.Assertions.assertThrows(UnsupportedOperationException.class, () -> first.zones().add(Zone.RAIL));
        org.junit.jupiter.api.Assertions.assertThrows(UnsupportedOperationException.class, () -> first.needs().add(Flag.TYPES));
        org.junit.jupiter.api.Assertions.assertThrows(UnsupportedOperationException.class, () -> first.refuses().add(Flag.TYPES));
        org.junit.jupiter.api.Assertions.assertThrows(UnsupportedOperationException.class, () -> first.keys().add("Q"));
    }
}
