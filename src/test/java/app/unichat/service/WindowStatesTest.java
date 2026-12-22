package app.unichat.service;

import app.unichat.api.WindowState;
import app.unichat.api.WindowState.Place;
import app.unichat.api.WindowState.View;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Each window's place and every chat's draft live in the core: a window closed and opened again finds them as they were. */
class WindowStatesTest {
    @TempDir Path dir;
    /** Every keeper a test made: each is waited for before the folder goes. */
    private final List<WindowStates> made = new ArrayList<>();

    private WindowStates states() {
        WindowStates s = new WindowStates(dir.resolve("windows.json"));
        made.add(s);
        return s;
    }

    @org.junit.jupiter.api.AfterEach
    void written() {
        made.forEach(WindowStates::flush);
    }

    /** A window draws the lists it offers as the core names them, in the person's language (tests run in Spanish). */
    @Test
    void everyListComesWithItsName() {
        List<WindowState.Named> views = states().of("a").views();
        assertEquals(List.of(View.values()), views.stream().map(WindowState.Named::view).toList());
        assertEquals(app.unichat.support.I18n.t("chatList.title.unread"), views.get(1).name());
        assertTrue(views.stream().noneMatch(v -> v.name().contains("chatList.")), views.toString());
    }

    /** Every tab ever opened is a window of its own: only the places of the latest ones are kept, never all for good. */
    @Test
    void onlyTheLatestWindowsPlacesAreKept() {
        WindowStates s = states();
        s.of("oldest").open("!one");
        for (int i = 0; i < WindowStates.PLACES_KEPT; i++) s.of("w" + i).open("!two");
        assertEquals(Place.START, s.of("oldest").place(), "the one used longest ago went");
        assertEquals("!two", s.of("w0").place().chatId(), "the latest are kept");
        s.of("w0").show(View.UNREAD); // used again: it's among the latest now
        s.of("newest").open("!one");
        assertEquals(View.UNREAD, s.of("w0").place().view());
        assertEquals(Place.START, s.of("w1").place(), "the next longest ago went instead");
    }

    @Test
    void twoWindowsKeepTheirOwnPlace() {
        WindowStates s = states();
        s.of("a").open("!one");
        s.of("b").open("!two");
        s.of("b").show(View.UNREAD);
        assertEquals("!one", s.of("a").place().chatId());
        assertEquals(View.INBOX, s.of("a").place().view());
        assertEquals(new Place(View.UNREAD, "", "!two", ""), s.of("b").place());
    }

    @Test
    void aPlaceOutlivesTheWindowsReconnect() {
        WindowStates s = states();
        s.of("a").open("!one");
        s.of("a").search("ana");
        s.of("a").sideTab("media");
        s.gone("a");
        assertEquals(new Place(View.INBOX, "ana", "!one", "media"), s.of("a").place());
    }

    @Test
    void aDraftIsTheChatsInEveryWindow() {
        WindowStates s = states();
        s.of("a").setDraft("!one", "hola, ¿cómo");
        assertEquals("hola, ¿cómo", s.of("b").draft("!one"));
        assertEquals("", s.of("b").draft("!two"));
        s.of("b").setDraft("!one", "");
        assertEquals("", s.of("a").draft("!one"), "an empty draft is none");
    }

    @Test
    void draftsAndPlacesSurviveACoreRestart() {
        WindowStates s = states();
        s.of("java").open("!one");
        s.of("java").show(View.ARCHIVED);
        s.of("web").setDraft("!two", "mañana voy");
        s.flush();
        WindowStates again = states();
        assertEquals(new Place(View.ARCHIVED, "", "!one", ""), again.of("java").place());
        assertEquals("mañana voy", again.of("java").draft("!two"));
    }

    @Test
    void aPlaceChangeIsHeardOnlyByItsWindow() {
        WindowStates s = states();
        List<Place> heardByA = new ArrayList<>();
        List<Place> heardByB = new ArrayList<>();
        s.of("a").onPlace(heardByA::add);
        s.of("b").onPlace(heardByB::add);
        s.of("a").open("!one");
        assertEquals(List.of(new Place(View.INBOX, "", "!one", "")), heardByA);
        assertEquals(List.of(), heardByB);
        s.of("a").onPlace(null);
        s.of("a").open("!two");
        assertEquals(1, heardByA.size(), "no longer heard");
    }

    @Test
    void anUnknownChatIdIsKeptAsIsAndEmptiedWhenTheChatIsGone() {
        WindowStates s = states();
        s.of("a").open("!not-yet-synced");
        s.of("a").setDraft("!not-yet-synced", "algo");
        assertEquals("!not-yet-synced", s.of("a").place().chatId(), "kept: the chat may arrive with the next sync");
        s.chatGone("!not-yet-synced");
        assertNull(s.of("a").place().chatId());
        assertEquals("", s.of("a").draft("!not-yet-synced"));
    }

    @Test
    void aFileThatDoesntReadStartsEmpty() throws java.io.IOException {
        java.nio.file.Files.writeString(dir.resolve("windows.json"), "{not json");
        assertEquals(new Place(View.INBOX, "", null, ""), states().of("a").place());
    }

    @Test
    void theWindowThatHadTheFocusLastIsKnown() {
        WindowStates s = states();
        s.of("a").canNotify(true);
        s.of("a").focus(true);
        s.of("b").focus(true);
        s.of("b").focus(false);
        assertEquals("b", s.focusedLast());
        WindowState a = s.of("a");
        assertTrue(s.canNotify("a"));
        assertFalse(s.canNotify("b"));
        a.focus(true);
        assertEquals("a", s.focusedLast());
    }

    /** Where the person was reading each chat is the core's: written to the file, read back, and gone with its chat. */
    @Test
    void theScrollIsKept() {
        WindowStates s = states();
        assertEquals("", s.of("java").scrolled("!one"), "nothing kept: the bottom");
        s.of("java").scrolledTo("!one", "$m12");
        s.of("java").scrolledTo("!two", "$m3");
        s.of("java").scrolledTo("!two", ""); // back at the bottom
        s.flush();
        WindowStates again = states();
        assertEquals("$m12", again.of("java").scrolled("!one"));
        assertEquals("", again.of("java").scrolled("!two"));
        again.chatGone("!one");
        assertEquals("", again.of("java").scrolled("!one"), "a chat gone takes its place with it");
    }

    /** Tests build windows on a keeper of their own that never touches a file, nor shares a place with another test. */
    @Test
    void inMemoryNeverWrites() throws java.io.IOException {
        Path file = dir.resolve("windows.json");
        WindowStates s = WindowStates.inMemory();
        s.of("test").open("!one");
        s.of("test").setDraft("!one", "hola");
        s.of("test").scrolledTo("!one", "$m1");
        s.flush();
        assertFalse(java.nio.file.Files.exists(file));
        assertEquals("hola", s.of("test").draft("!one"));
        assertEquals("$m1", s.of("test").scrolled("!one"));
        assertEquals(Place.START, WindowStates.inMemory().of("test").place(), "each its own");
        try (var files = java.nio.file.Files.list(dir)) {
            assertEquals(0, files.count(), "nothing written anywhere it could be seen");
        }
    }
}
