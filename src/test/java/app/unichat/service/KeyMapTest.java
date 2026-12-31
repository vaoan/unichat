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
        assertEquals(KeyAction.COMMAND_BAR, on("Shortcut+K", Zone.LIST));
        assertEquals(KeyAction.COMMAND_BAR, on("Shortcut+K", Zone.COMPOSER, Flag.CHAT_OPEN));
        assertEquals(KeyAction.NEW_CHAT, on("Shortcut+N", Zone.OTHER));
        assertEquals(KeyAction.SETTINGS, on("Shortcut+,", Zone.LIST));
        assertEquals(KeyAction.FOCUS_COMPOSER, on("Shortcut+L", Zone.LIST, Flag.CHAT_OPEN));
        assertEquals(KeyAction.NONE, on("Shortcut+L", Zone.LIST), "no chat, no box to go to");
        assertEquals(KeyAction.FOCUS_SEARCH, on("Shortcut+F", Zone.TIMELINE, Flag.CHAT_OPEN));
        assertEquals(KeyAction.PREVIOUS_CHAT, on("Alt+Up", Zone.LIST));
        assertEquals(KeyAction.NEXT_CHAT, on("Alt+Down", Zone.COMPOSER, Flag.CHAT_OPEN));
        assertEquals(KeyAction.PREVIOUS_UNREAD, on("Alt+Shift+Up", Zone.LIST));
        assertEquals(KeyAction.NEXT_UNREAD, on("Alt+Shift+Down", Zone.LIST));
        for (var k : List.of(List.of("Shortcut+E", KeyAction.ARCHIVE), List.of("Shortcut+Shift+U", KeyAction.TOGGLE_READ), List.of("Shortcut+Shift+I", KeyAction.INFO),
                List.of("Shortcut+I", KeyAction.AI_DRAFT), List.of("Shortcut+O", KeyAction.AI_FIX))) {
            assertEquals(k.get(1), on((String) k.get(0), Zone.LIST, Flag.CHAT_OPEN), k.get(0) + " with a chat");
            assertEquals(KeyAction.NONE, on((String) k.get(0), Zone.LIST), k.get(0) + " with none");
        }
        assertEquals(KeyAction.NEXT_ZONE, on("F6", Zone.RAIL));
        assertEquals(KeyAction.PREVIOUS_ZONE, on("Shift+F6", Zone.COMPOSER, Flag.CHAT_OPEN));
        for (String k : List.of("Shortcut++", "Shortcut+=", "Shortcut+Shift++", "Shortcut+Shift+=")) assertEquals(KeyAction.ZOOM_IN, on(k, Zone.LIST), k);
        for (String k : List.of("Shortcut+-", "Shortcut+Shift+-")) assertEquals(KeyAction.ZOOM_OUT, on(k, Zone.LIST), k);
        assertEquals(KeyAction.ZOOM_RESET, on("Shortcut+0", Zone.LIST));
        assertEquals(List.of(KeyAction.VIEW_INBOX, KeyAction.VIEW_UNREAD, KeyAction.VIEW_FAVORITES, KeyAction.VIEW_LOW_PRIORITY, KeyAction.NONE),
                List.of("1", "2", "3", "4", "5").stream().map(d -> on("Shortcut+" + d, Zone.LIST)).toList());
        assertEquals(KeyAction.PASTE_INTO_CHAT, on("Shortcut+V", Zone.LIST, Flag.CHAT_OPEN));
        assertEquals(KeyAction.NONE, on("Shortcut+V", Zone.COMPOSER, Flag.CHAT_OPEN), "a box pastes by itself");
        assertEquals(KeyAction.NONE, on("Shortcut+V", Zone.LIST, Flag.CHAT_OPEN, Flag.OVERLAY_OPEN));
    }

    @Test
    void typingGoesToTheComposerOnlyOutsideABox() {
        for (String k : List.of("A", "Shift+A", "1", "Shift+!", "Alt+A", "Alt+Shift+º")) {
            assertEquals(KeyAction.TYPE_INTO_COMPOSER, on(k, Zone.LIST, Flag.CHAT_OPEN, Flag.TYPES), k);
        }
        assertEquals(KeyAction.NONE, on("A", Zone.LIST, Flag.CHAT_OPEN), "a key that types nothing");
        assertEquals(KeyAction.TYPE_INTO_COMPOSER, on("A", Zone.TIMELINE, Flag.CHAT_OPEN, Flag.TYPES), "a letter the timeline doesn't take");
        for (String k : List.of("R", "T", "E", "P")) {
            assertNotEquals(KeyAction.TYPE_INTO_COMPOSER, on(k, Zone.TIMELINE, Flag.CHAT_OPEN, Flag.TYPES), k + " is the timeline's, never typed");
        }
        assertEquals(KeyAction.NONE, on("A", Zone.LIST, Flag.TYPES), "no chat open");
        assertEquals(KeyAction.NONE, on("A", Zone.LIST, Flag.CHAT_OPEN, Flag.OVERLAY_OPEN, Flag.TYPES), "something drawn over the window");
        for (Zone box : List.of(Zone.COMPOSER, Zone.SEARCH, Zone.TEXT)) {
            assertEquals(KeyAction.NONE, on("A", box, Flag.CHAT_OPEN, Flag.TYPES), box + " takes it itself");
        }
        for (String k : List.of("Shortcut+A", "Ctrl+A", "Meta+A")) assertEquals(KeyAction.NONE, on(k, Zone.LIST, Flag.CHAT_OPEN, Flag.TYPES), k);
    }

    @Test
    void escClearsThenClosesThenGoesBack() {
        assertEquals(KeyAction.CLEAR_SEARCH, on("Esc", Zone.SEARCH, Flag.HAS_TEXT, Flag.OVERLAY_OPEN));
        assertEquals(KeyAction.CLOSE, on("Esc", Zone.SEARCH, Flag.OVERLAY_OPEN), "an empty search: Esc closes what it's in");
        assertEquals(KeyAction.NONE, on("Esc", Zone.SEARCH));
        assertEquals(KeyAction.CLOSE, on("Esc", Zone.TIMELINE, Flag.CHAT_OPEN, Flag.OVERLAY_OPEN));
        assertEquals(KeyAction.TO_COMPOSER, on("Esc", Zone.TIMELINE, Flag.CHAT_OPEN));
        assertEquals(KeyAction.CANCEL_MODE, on("Esc", Zone.COMPOSER, Flag.CHAT_OPEN, Flag.REPLYING));
        assertEquals(KeyAction.NONE, on("Esc", Zone.COMPOSER, Flag.CHAT_OPEN));
        assertEquals(KeyAction.CLEAR_SEARCH, on("Esc", Zone.SEARCH, Flag.HAS_TEXT), "a search with text, nothing over the window");
    }

    @Test
    void enterFollowsTheSetting() {
        prefs.setSendOnEnter(true);
        assertEquals(KeyAction.SEND, on("Enter", Zone.COMPOSER, Flag.CHAT_OPEN));
        assertEquals(KeyAction.SEND, on("Shortcut+Enter", Zone.COMPOSER, Flag.CHAT_OPEN), "⌘Enter sends either way, as the box always did (review)");
        for (String k : List.of("Shift+Enter", "Alt+Enter", "Shortcut+Shift+Enter", "Shortcut+Alt+Enter")) {
            assertEquals(KeyAction.NEW_LINE, on(k, Zone.COMPOSER, Flag.CHAT_OPEN), k); // Shift or Alt breaks the line, with ⌘ too
        }
        assertEquals("Enter", mac.keysOf(KeyAction.SEND));
        prefs.setSendOnEnter(false);
        for (String k : List.of("Shortcut+Enter", "Shortcut+Shift+Enter", "Shortcut+Alt+Enter")) {
            assertEquals(KeyAction.SEND, on(k, Zone.COMPOSER, Flag.CHAT_OPEN), k + ": ⌘ with anything sends (review)");
        }
        for (String k : List.of("Enter", "Shift+Enter", "Alt+Enter")) assertEquals(KeyAction.NEW_LINE, on(k, Zone.COMPOSER, Flag.CHAT_OPEN), k);
        assertEquals("⌘Enter", mac.keysOf(KeyAction.SEND));
        assertEquals(KeyAction.NONE, on("Enter", Zone.LIST, Flag.CHAT_OPEN), "only in the message box");
    }

    @Test
    void macOnlyKeysOnlyOnAMac() {
        KeyMap other = map(false);
        assertEquals(KeyAction.SELECT_TO_START, on("Shortcut+Shift+Up", Zone.COMPOSER, Flag.CHAT_OPEN));
        assertEquals(KeyAction.SELECT_TO_END, on("Shortcut+Shift+Down", Zone.COMPOSER, Flag.CHAT_OPEN));
        assertEquals(KeyAction.NONE, other.action("Shortcut+Shift+Up", KeyState.of(Zone.COMPOSER, Flag.CHAT_OPEN)));
        assertEquals(KeyAction.BRING_FRONT, on("Ctrl+Alt+U", Zone.OTHER));
        assertEquals(KeyAction.NONE, other.action("Ctrl+Alt+U", KeyState.of(Zone.OTHER)));
        assertEquals("", other.keysOf(KeyAction.BRING_FRONT));
        assertEquals("⌃⌥U", mac.keysOf(KeyAction.BRING_FRONT));
        assertEquals(other.table().size() + 1, mac.table().size(), "the Mac's one more row: bringing Unichat to the front");
    }

    @Test
    void theTimelinesKeys() {
        assertEquals(KeyAction.REPLY, on("R", Zone.TIMELINE, Flag.CHAT_OPEN));
        assertEquals(KeyAction.TRANSCRIBE, on("T", Zone.TIMELINE, Flag.CHAT_OPEN));
        assertEquals(KeyAction.EDIT, on("E", Zone.TIMELINE, Flag.CHAT_OPEN));
        assertEquals(KeyAction.PLAY, on("P", Zone.TIMELINE, Flag.CHAT_OPEN));
        for (String k : List.of("R", "T", "E", "P")) { // the timeline reads them with Shift too: it's the same key
            assertEquals(on(k, Zone.TIMELINE, Flag.CHAT_OPEN), on("Shift+" + k, Zone.TIMELINE, Flag.CHAT_OPEN, Flag.TYPES), "Shift+" + k);
        }
        assertEquals(KeyAction.COPY, on("Shortcut+C", Zone.TIMELINE, Flag.CHAT_OPEN));
        for (String k : List.of("Enter", "Space", "Menu")) assertEquals(KeyAction.MESSAGE_MENU, on(k, Zone.TIMELINE, Flag.CHAT_OPEN), k);
        assertEquals(KeyAction.TYPE_INTO_COMPOSER, on("R", Zone.LIST, Flag.CHAT_OPEN, Flag.TYPES), "R in the list is a letter");
        assertEquals(KeyAction.NONE, on("Shortcut+C", Zone.LIST, Flag.CHAT_OPEN));
    }

    @Test
    void pickingMessagesTakesSpaceAndEscAndLeavesTheMessagesKeysAndTypingAlone() {
        assertEquals(KeyAction.PICK, on("Space", Zone.TIMELINE, Flag.CHAT_OPEN, Flag.PICKING));
        assertEquals(KeyAction.PICK, on("Enter", Zone.TIMELINE, Flag.CHAT_OPEN, Flag.PICKING));
        assertEquals(KeyAction.PICK_RANGE, on("Shift+Space", Zone.TIMELINE, Flag.CHAT_OPEN, Flag.PICKING));
        assertEquals(KeyAction.END_PICKING, on("Esc", Zone.TIMELINE, Flag.CHAT_OPEN, Flag.PICKING));
        for (String k : List.of("R", "E", "T", "P", "Shortcut+C", "Menu")) {
            assertEquals(KeyAction.NONE, on(k, Zone.TIMELINE, Flag.CHAT_OPEN, Flag.PICKING), k + " acts on no message while picking");
        }
        assertEquals(KeyAction.NONE, on("1", Zone.TIMELINE, Flag.CHAT_OPEN, Flag.PICKING, Flag.TYPES), "nor types into the box");
        assertEquals(KeyAction.NONE, on("Shortcut+V", Zone.TIMELINE, Flag.CHAT_OPEN, Flag.PICKING), "nor pastes into it (review)");
        for (String k : List.of("PageUp", "Home", "Up")) assertEquals(KeyAction.TOWARDS_OLDER, on(k, Zone.TIMELINE, Flag.CHAT_OPEN, Flag.PICKING), k);
    }

    @Test
    void aChoiceASearchASheetAndTheVoiceBarHaveTheirKeys() {
        for (String k : List.of("Space", "Enter")) assertEquals(KeyAction.CHOOSE, on(k, Zone.CHOICE), k);
        assertEquals(List.of(KeyAction.MOVE_UP, KeyAction.MOVE_DOWN, KeyAction.MOVE_LEFT, KeyAction.MOVE_RIGHT),
                List.of("Up", "Down", "Left", "Right").stream().map(k -> on(k, Zone.CHOICE)).toList());
        assertEquals(KeyAction.TO_LIST, on("Down", Zone.SEARCH));
        assertEquals(KeyAction.CHOOSE, on("Enter", Zone.SEARCH, Flag.HAS_TEXT), "the first found");
        assertEquals(KeyAction.NONE, on("Enter", Zone.SEARCH), "nothing written: nothing found to choose");
        assertEquals(KeyAction.CHOOSE, on("Enter", Zone.SEARCH, Flag.LISTS_ALL), "but the first of a search that lists all (review)");
        assertEquals(KeyAction.SEND, on("Shortcut+Enter", Zone.SHEET));
        assertEquals(KeyAction.NONE, on("Enter", Zone.SHEET), "Enter alone chooses a chat");
        assertEquals(KeyAction.DISCARD, on("Esc", Zone.VOICE));
    }

    @Test
    void aPicturesViewerHasItsKeys() {
        assertEquals(KeyAction.CLOSE, on("Esc", Zone.VIEWER));
        assertEquals(KeyAction.FULL_SCREEN, on("F", Zone.VIEWER));
        assertEquals(KeyAction.PREVIOUS, on("Left", Zone.VIEWER));
        assertEquals(KeyAction.NEXT, on("Right", Zone.VIEWER));
        assertEquals(KeyAction.PAN_LEFT, on("Left", Zone.VIEWER, Flag.ZOOMED), "zoomed in, the arrows move the picture");
        assertEquals(KeyAction.PAN_RIGHT, on("Right", Zone.VIEWER, Flag.ZOOMED));
        assertEquals(KeyAction.NEXT, on("PageDown", Zone.VIEWER, Flag.ZOOMED), "Page Down always goes on");
        assertEquals(KeyAction.FIRST, on("Home", Zone.VIEWER));
        assertEquals(KeyAction.LAST, on("End", Zone.VIEWER));
        for (String k : List.of("+", "=")) assertEquals(KeyAction.PICTURE_BIGGER, on(k, Zone.VIEWER), k);
        assertEquals(KeyAction.PICTURE_SMALLER, on("-", Zone.VIEWER));
        assertEquals(KeyAction.FIT, on("0", Zone.VIEWER));
        assertEquals(KeyAction.ACTUAL_SIZE, on("1", Zone.VIEWER));
        assertEquals(KeyAction.ROTATE, on("Shift+R", Zone.VIEWER));
        assertEquals(KeyAction.NONE, on("R", Zone.LIST, Flag.CHAT_OPEN), "the viewer's keys are only the viewer's");
    }

    @Test
    void aVideosPlayerHasItsKeys() {
        assertEquals(KeyAction.CLOSE, on("Esc", Zone.VIDEO));
        assertEquals(KeyAction.PLAY_PAUSE, on("Space", Zone.VIDEO));
        assertEquals(KeyAction.NONE, on("Space", Zone.VIDEO, Flag.ON_BUTTON), "a focused button keeps Space");
        assertEquals(KeyAction.PLAY_PAUSE, on("K", Zone.VIDEO, Flag.ON_BUTTON));
        assertEquals(KeyAction.SEEK_BACK, on("Left", Zone.VIDEO));
        assertEquals(KeyAction.NONE, on("Left", Zone.VIDEO, Flag.ON_SLIDER), "a focused slider keeps the arrows");
        assertEquals(KeyAction.LOUDER, on("Up", Zone.VIDEO, Flag.ON_SLIDER), "a horizontal slider's ↑ only moves the focus: still louder");
        assertEquals(KeyAction.QUIETER, on("Down", Zone.VIDEO, Flag.ON_SLIDER));
        assertEquals(KeyAction.SEEK_FORWARD, on("Right", Zone.VIDEO, Flag.ON_BUTTON));
        assertEquals(List.of(KeyAction.LOUDER, KeyAction.QUIETER, KeyAction.SKIP_BACK, KeyAction.SKIP_FORWARD, KeyAction.MUTE, KeyAction.FULL_SCREEN),
                List.of("Up", "Down", "J", "L", "M", "F").stream().map(k -> on(k, Zone.VIDEO)).toList());
        assertEquals(KeyAction.FASTER, on(">", Zone.VIDEO)); // by what they type, on any keyboard (Shortcuts.typed)
        assertEquals(KeyAction.SLOWER, on("<", Zone.VIDEO));
        assertEquals(KeyAction.NONE, on("Shift+,", Zone.VIDEO), "a Spanish Shift+, types ; and slows nothing (review)");
        assertEquals(KeyAction.FRAME_NEXT, on(".", Zone.VIDEO));
        assertEquals(KeyAction.FRAME_PREVIOUS, on(",", Zone.VIDEO));
        assertEquals(KeyAction.TO_START, on("Home", Zone.VIDEO));
        assertEquals(KeyAction.TO_END, on("End", Zone.VIDEO));
        for (int d = 0; d <= 9; d++) {
            KeyAction seek = on(String.valueOf(d), Zone.VIDEO);
            assertEquals(d / 10.0, seek.seekPart(), 1e-9, "digit " + d + " goes that many tenths in, as the core says (review)");
        }
        assertEquals(-1, KeyAction.PLAY_PAUSE.seekPart(), 1e-9);
    }

    @Test
    void theComposersKeys() {
        assertEquals(KeyAction.SELECT_LINE_UP, on("Shift+Up", Zone.COMPOSER, Flag.CHAT_OPEN));
        assertEquals(KeyAction.SELECT_LINE_DOWN, on("Shift+Down", Zone.COMPOSER, Flag.CHAT_OPEN));
        assertEquals(KeyAction.EDIT_LAST, on("Up", Zone.COMPOSER, Flag.CHAT_OPEN));
        assertEquals(KeyAction.NONE, on("Up", Zone.COMPOSER, Flag.CHAT_OPEN, Flag.HAS_TEXT), "only from an empty box");
        assertEquals(KeyAction.BOLD, on("Shortcut+B", Zone.COMPOSER, Flag.CHAT_OPEN));
        assertEquals(KeyAction.UNDERLINE, on("Shortcut+U", Zone.COMPOSER, Flag.CHAT_OPEN));
        assertEquals(KeyAction.STRIKE, on("Shortcut+Shift+X", Zone.COMPOSER, Flag.CHAT_OPEN));
        assertEquals(KeyAction.NONE, on("Shortcut+B", Zone.LIST, Flag.CHAT_OPEN));
    }

    @Test
    void windowCyclingKeys() {
        for (String k : List.of("`", "<", ">", "º", "ª")) {
            assertEquals(KeyAction.NEXT_WINDOW, on("Shortcut+" + k, Zone.OTHER), k);
            assertEquals(KeyAction.PREVIOUS_WINDOW, on("Shortcut+Shift+" + k, Zone.TEXT), k);
        }
        assertEquals(KeyAction.NONE, on("Shortcut+Alt+`", Zone.OTHER));
    }

    @Test
    void keysOfSaysHowThisComputerWritesThem() {
        KeyMap other = map(false);
        assertEquals("⌘K", mac.keysOf(KeyAction.COMMAND_BAR));
        assertEquals("Ctrl+K", other.keysOf(KeyAction.COMMAND_BAR));
        assertEquals("⇧⌘U", mac.keysOf(KeyAction.TOGGLE_READ));
        assertEquals("Ctrl+Shift+U", other.keysOf(KeyAction.TOGGLE_READ));
        assertEquals("⌥↑", mac.keysOf(KeyAction.PREVIOUS_CHAT));
        assertEquals("Alt+↑", other.keysOf(KeyAction.PREVIOUS_CHAT));
        assertEquals("⌘+", mac.keysOf(KeyAction.ZOOM_IN));
        assertEquals("Ctrl+−", other.keysOf(KeyAction.ZOOM_OUT));
        assertEquals("Esc", mac.keysOf(KeyAction.CLOSE));
        assertEquals("", mac.keysOf(KeyAction.NONE));
        assertEquals("", mac.keysOf(KeyAction.ACCOUNTS), "a command with no key");
    }

    @Test
    void everyActionButTheCommandsHasAKey() {
        Set<KeyAction> keyless = EnumSet.of(KeyAction.NONE, KeyAction.TYPE_INTO_COMPOSER, KeyAction.VIEW_ARCHIVED,
                KeyAction.FOLDERS, KeyAction.ACCOUNTS, KeyAction.ADD_ACCOUNT, KeyAction.LOG_OUT, KeyAction.LOAD_OLDER);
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
        assertEquals(mac.keysOf(KeyAction.COMMAND_BAR), rows.getFirst().keys());
        assertEquals(I18n.t("settings.shortcuts.searchChats"), rows.getFirst().what());
        assertTrue(rows.stream().noneMatch(r -> r.what().contains("❤️ 👍")), "no key reacts: the quick reactions are the menu's");
        assertTrue(rows.stream().anyMatch(r -> r.keys().equals(mac.keysOf(KeyAction.ZOOM_IN) + " / " + mac.keysOf(KeyAction.ZOOM_OUT) + " / " + mac.keysOf(KeyAction.ZOOM_RESET))));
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
        assertEquals(KeyAction.SEND, kept.action("Enter", KeyState.of(Zone.COMPOSER, Flag.CHAT_OPEN)), "what was kept is as it was");
        assertEquals(KeyAction.NEW_LINE, mac.bindings().action("Enter", KeyState.of(Zone.COMPOSER, Flag.CHAT_OPEN)), "asked again: the new one");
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

    @Test
    void anActionsKeysAreAllWrittenInThePersonsLanguage() {
        java.util.Locale was = I18n.locale();
        try {
            I18n.use("es");
            assertEquals("Enter o Espacio o Menú", mac.allKeysOf(KeyAction.MESSAGE_MENU), "the review: Space and Menu read in Spanish");
            assertEquals("Inicio", mac.keysOf(KeyAction.FIRST));
            I18n.use("en");
            assertEquals("Enter or Space or Menu", mac.allKeysOf(KeyAction.MESSAGE_MENU));
            assertEquals("", mac.allKeysOf(KeyAction.NONE));
        } finally {
            I18n.use(was.toLanguageTag());
        }
    }

    @Test
    void preferencesSetSinceAreFollowedFromTheNextQuestion() {
        java.util.concurrent.atomic.AtomicInteger told = new java.util.concurrent.atomic.AtomicInteger();
        Runnable heard = told::incrementAndGet;
        mac.addChangeListener(heard);
        Preferences first = prefs;
        prefs = new MemoryPreferences(dir.resolve("others"));
        assertEquals("Enter", mac.keysOf(KeyAction.SEND));
        assertEquals(1, told.get(), "others set: the windows told, their Enter may differ (review)");
        first.setSendOnEnter(false);
        assertEquals(1, told.get(), "the ones left aren't heard");
        prefs.setSendOnEnter(false);
        assertEquals(2, told.get(), "the ones read are");
        mac.removeChangeListener(heard);
    }

    @Test
    void preferencesGoneNeverFailTheKeys() {
        Runnable heard = () -> { };
        Preferences memory = new MemoryPreferences(dir);
        Preferences gone = (Preferences) java.lang.reflect.Proxy.newProxyInstance(Thread.currentThread().getContextClassLoader(),
                new Class<?>[] {Preferences.class}, (proxy, method, args) -> {
                    if ("removeListener".equals(method.getName())) throw new IllegalStateException("closed"); // a remote core gone
                    return method.invoke(memory, args);
                });
        java.util.concurrent.atomic.AtomicReference<Preferences> read = new java.util.concurrent.atomic.AtomicReference<>(gone);
        KeyMap keys = new KeyMap(true, read::get);
        keys.addChangeListener(heard);
        read.set(new MemoryPreferences(dir.resolve("others")));
        assertEquals("Enter", keys.keysOf(KeyAction.SEND), "the ones left can't be let go: the keys are still answered (the full run)");
        assertEquals(KeyAction.SEND, keys.action("Enter", KeyState.of(Zone.COMPOSER, Flag.CHAT_OPEN)));
        keys.removeChangeListener(heard);
    }
}
