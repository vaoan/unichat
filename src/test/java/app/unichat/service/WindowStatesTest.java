package app.unichat.service;

import app.unichat.api.WindowState;
import app.unichat.api.WindowState.Place;
import app.unichat.api.WindowState.Sheet;
import app.unichat.api.WindowState.View;
import app.unichat.model.Network;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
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
        assertEquals(Place.START.withView(View.UNREAD).withChat("!two"), s.of("b").place());
    }

    @Test
    void aPlaceOutlivesTheWindowsReconnect() {
        WindowStates s = states();
        s.of("a").open("!one");
        s.of("a").search("ana");
        s.of("a").sideTab("media");
        s.gone("a");
        assertEquals(Place.START.withSearch("ana").withChat("!one").withSideTab("media"), s.of("a").place());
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
        assertEquals(Place.START.withView(View.ARCHIVED).withChat("!one"), again.of("java").place());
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
        assertEquals(List.of(Place.START.withChat("!one")), heardByA);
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
        assertEquals(Place.START, states().of("a").place());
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

    /** The list's whole place is the core's: the network and account shown, the server open and the sheet over it. */
    @Test
    void theListsWholePlaceIsKept() {
        WindowStates s = states();
        WindowState w = s.of("java");
        w.showNetwork(Network.TELEGRAM, "a2");
        w.openSpace("s");
        w.showSheet(new Sheet(Sheet.Kind.OLDER_CHATS, Network.TELEGRAM, ""));
        Place kept = w.place();
        assertEquals(Network.TELEGRAM, kept.network());
        assertEquals("a2", kept.accountId());
        assertEquals("s", kept.spaceId());
        assertEquals(new Sheet(Sheet.Kind.OLDER_CHATS, Network.TELEGRAM, ""), kept.sheet());
        s.flush();
        assertEquals(kept, states().of("java").place(), "read back as it was");
        w.closeSheet();
        assertEquals(Sheet.NONE, w.place().sheet());
    }

    /** A {@code windows.json} written before the list was the core's reads with the list at its start. */
    @Test
    void aFileFromBeforeReadsWithTheListAtItsStart() throws java.io.IOException {
        java.nio.file.Files.writeString(dir.resolve("windows.json"), """
                {"places": {"java": {"view": "ARCHIVED", "search": "ana", "chatId": "!one", "sideTab": "media"}}}
                """);
        Place p = states().of("java").place();
        assertEquals(Place.START.withView(View.ARCHIVED).withSearch("ana").withChat("!one").withSideTab("media"), p);
        assertNull(p.network());
        assertNull(p.accountId());
        assertNull(p.folderId());
        assertNull(p.spaceId());
        assertEquals(Sheet.NONE, p.sheet());
    }

    /** Going to a list leaves the server and folder open; choosing a network leaves the archive and the folders. */
    @Test
    void navigationLeavesTheServerAndTheArchive() {
        WindowState w = states().of("a");
        w.openSpace("s");
        w.show(View.INBOX);
        assertNull(w.place().spaceId(), "the inbox again, out of the server");
        w.show(View.ARCHIVED);
        w.showNetwork(Network.DISCORD, null);
        assertEquals(View.INBOX, w.place().view(), "the archive is a place of its own");
        assertEquals(Network.DISCORD, w.place().network());
        w.show(View.FOLDERS);
        w.openFolder("f");
        assertEquals("f", w.place().folderId());
        w.showNetwork(Network.DISCORD, null);
        assertEquals(View.INBOX, w.place().view());
        assertNull(w.place().folderId());
    }

    /** Choosing a network keeps the list chosen (Favorites, Low priority, Unread) with its account. */
    @Test
    void choosingANetworkKeepsTheChosenList() {
        WindowState w = states().of("a");
        for (View v : List.of(View.FAVORITES, View.LOW_PRIORITY, View.UNREAD)) {
            w.show(v);
            w.showNetwork(Network.TELEGRAM, "telegram:1");
            assertEquals(v, w.place().view());
            assertEquals("telegram:1", w.place().accountId());
        }
    }

    /**
     * The folders show every network, unsearched; a folder opened is among them; a search covers every list, so it
     * leaves the folders and the server; going back from a folder keeps the folders.
     */
    @Test
    void theFoldersAndASearchFollowTheListsRules() {
        WindowState w = states().of("a");
        w.showNetwork(Network.TELEGRAM, "a2");
        w.search("ana");
        w.show(View.FOLDERS);
        assertEquals(Place.START.withView(View.FOLDERS), w.place(), "every network, unsearched");
        w.show(View.ARCHIVED);
        w.openFolder("f");
        w.openSpace("s");
        assertEquals(Place.START.withView(View.FOLDERS).withFolder("f").withSpace("s"), w.place(), "a folder opened is the folders'");
        w.openFolder(null);
        assertEquals(Place.START.withView(View.FOLDERS), w.place(), "back to the folders' names");
        w.openFolder("f");
        w.search("ana");
        assertEquals(Place.START.withSearch("ana"), w.place(), "a search leaves the folders");
        w.openSpace("s");
        w.search("");
        assertEquals("s", w.place().spaceId(), "an empty search moves nothing");
        w.search("b");
        assertNull(w.place().spaceId(), "a search leaves the server");
    }

    /** The core hears every window's moves and knows which windows are there, until each is gone. */
    @Test
    void everyPresentWindowsPlaceIsHeard() {
        WindowStates s = states();
        List<String> heard = new ArrayList<>();
        s.addPlaceListener((window, place) -> heard.add(window + " " + place.view()));
        List<String> focus = new ArrayList<>();
        s.addFocusListener((window, focused) -> focus.add(window + " " + focused));
        s.of("w").show(View.UNREAD);
        s.of("w").show(View.ARCHIVED);
        s.of("w").focus(true);
        assertEquals(List.of("w UNREAD", "w ARCHIVED"), heard);
        assertEquals(List.of("w true"), focus);
        assertEquals(java.util.Set.of("w"), s.present());
        s.gone("w");
        assertEquals(java.util.Set.of(), s.present());
    }

    /**
     * Two moves at once, on two threads: the first's tell is late (its listeners are slow), the second is told first.
     * A window must never be told the older place last, or it draws a sheet the core has closed.
     */
    @Test
    void aWindowIsNeverToldAnOlderPlaceAfterANewerOne() throws Exception {
        WindowStates states = WindowStates.inMemory();
        WindowState w = states.of("w");
        List<WindowState.Place> told = new java.util.concurrent.CopyOnWriteArrayList<>();
        java.util.concurrent.CountDownLatch newerTold = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.CountDownLatch slowTelling = new java.util.concurrent.CountDownLatch(1);
        Thread[] closer = new Thread[1];
        w.onPlace(p -> {
            if (p.sheet().kind() == WindowState.Sheet.Kind.NEW_CHAT && slowTelling.getCount() > 0) {
                slowTelling.countDown();
                // Late: until the newer one is told (the race), or the closer ended, leaving it to this thread to tell.
                while (newerTold.getCount() > 0 && !ended(closer[0])) Thread.onSpinWait();
            } else if (p.sheet().kind() == WindowState.Sheet.Kind.NONE) {
                newerTold.countDown();
            }
            told.add(p);
        });
        java.util.concurrent.CompletableFuture<Void> opening = java.util.concurrent.CompletableFuture.runAsync(
                () -> w.showSheet(new WindowState.Sheet(WindowState.Sheet.Kind.NEW_CHAT, null, "")));
        slowTelling.await();
        Thread close = new Thread(w::closeSheet);
        closer[0] = close;
        close.start();
        opening.get();
        close.join(); // lesson-ok: test-future-join, a Thread
        assertEquals(w.place(), told.getLast(), "the last told is the place as it is: " + told);
    }

    private static boolean ended(@org.jspecify.annotations.Nullable Thread t) {
        return t != null && t.getState() == Thread.State.TERMINATED;
    }

    /** A window shown a gone chat in two windows, the first's listener failing: the second is still told, and after. */
    @Test
    void oneWindowsListenerFailingLeavesTheOthersToldWhenAChatGoes() {
        WindowStates states = WindowStates.inMemory();
        WindowState a = states.of("a");
        WindowState b = states.of("b");
        a.open("!x:demo");
        b.open("!x:demo");
        List<WindowState.Place> toldB = new java.util.concurrent.CopyOnWriteArrayList<>();
        List<String> core = new java.util.concurrent.CopyOnWriteArrayList<>();
        states.addPlaceListener((window, p) -> core.add(window));
        a.onPlace(p -> { throw new IllegalStateException("a window's listener failed"); });
        b.onPlace(toldB::add);
        assertThrows(IllegalStateException.class, () -> states.chatGone("!x:demo"));
        assertEquals(List.of(b.place()), toldB, "b heard the chat go");
        assertTrue(core.containsAll(List.of("a", "b")), "and the core's parts heard both, a's too: " + core);
        b.show(WindowState.View.UNREAD);
        assertEquals(b.place(), toldB.getLast(), "and b is told after");
    }

    /** A listener that moves its own window again is told that after the place it is being told. */
    @Test
    void aListenerMovingItsWindowAgainIsToldThatAfter() {
        WindowStates states = WindowStates.inMemory();
        WindowState w = states.of("w");
        List<WindowState.Place> told = new java.util.concurrent.CopyOnWriteArrayList<>();
        w.onPlace(p -> {
            told.add(p);
            if (p.view() == WindowState.View.UNREAD) w.show(WindowState.View.INBOX); // the window says it can't show it
        });
        w.show(WindowState.View.UNREAD);
        assertEquals(List.of(WindowState.View.UNREAD, WindowState.View.INBOX), told.stream().map(WindowState.Place::view).toList());
    }

    /** A chat going while its window is being told elsewhere: told after, by the one telling it. */
    @Test
    void aChatGoingWhileItsWindowIsToldIsToldAfter() {
        WindowStates states = WindowStates.inMemory();
        WindowState w = states.of("w");
        w.open("!x:demo");
        List<WindowState.Place> told = new java.util.concurrent.CopyOnWriteArrayList<>();
        w.onPlace(p -> {
            if (p.view() == WindowState.View.UNREAD && told.isEmpty()) states.chatGone("!x:demo"); // while this is told
            told.add(p);
        });
        w.show(WindowState.View.UNREAD);
        assertEquals(2, told.size(), "both: " + told);
        assertEquals(w.place(), told.getLast());
        assertNull(told.getLast().chatId(), "the chat went last");
    }

    /** What another computer left, and where each chat is read as every computer knows it, outlive a restart. */
    @Test
    void placesThatCameAndThoseCarriedAreKeptAcrossARestart() {
        Path file = dir.resolve("windows.json");
        WindowStates s = new WindowStates(file);
        assertTrue(s.placeCame("telegram:1", null, "\"newest\"", "!one", "$m3"));
        s.flush();
        WindowStates again = new WindowStates(file);
        assertEquals("\"newest\"", again.placeByKey("telegram:1"));
        assertEquals("$m3", again.of("java").scrolled("!one"));
        assertEquals("$m3", again.of("java").openedAt("!one"), "and where the next window opening it starts");
        List<String> told = new ArrayList<>();
        again.onScrolled((chat, at) -> told.add(chat));
        again.of("java").scrolledTo("!one", "$m3");
        assertEquals(List.of(), told, "and that it's still the other computer's");
    }

    /** Read here first, where another computer left it is no longer where it opens: what the person read here is theirs. */
    @Test
    void aPlaceThatCameGoesOnceTheChatIsReadHere() {
        WindowStates s = states();
        assertTrue(s.placeCame("telegram:1", null, "\"newest\"", "!one", "$m3"));
        s.of("java").scrolledTo("!one", "$m5");
        assertEquals("", s.of("java").openedAt("!one"));
        assertEquals("$m5", s.of("java").scrolled("!one"));
    }

    /** Taken in only where the round found it: one the person left meanwhile is never overwritten. */
    @Test
    void aPlaceTheRoundDidntReadIsNeverOverwritten() {
        WindowStates s = states();
        s.placeByKey("telegram:1", "\"newest\"");
        assertFalse(s.placeCame("telegram:1", null, "{\"at\":1}", "!one", "$m3"));
        assertEquals("\"newest\"", s.placeByKey("telegram:1"));
        assertEquals("", s.of("java").openedAt("!one"));
        assertTrue(s.placeCame("telegram:1", "\"newest\"", "{\"at\":1}", "!one", "$m3"));
        assertEquals("$m3", s.of("java").openedAt("!one"));
    }

    /** Left where another computer's place was found, it's still that computer's: only one the person moved to is told. */
    @Test
    void onlyAPlaceThePersonMovedToIsTold() {
        WindowStates s = states();
        List<String> told = new ArrayList<>();
        s.onScrolled((chat, at) -> told.add(chat + " " + at));
        assertTrue(s.placeCame("telegram:1", null, "{\"at\":1}", "!one", "$m3"));
        s.of("java").scrolledTo("!one", "$m3"); // opened there, left unread further
        assertEquals(List.of(), told, "found here, not the person's: never sent back as this computer's");
        s.of("java").scrolledTo("!one", "$m4");
        s.of("java").scrolledTo("!one", "$m4");
        assertEquals(List.of("!one $m4", "!one $m4"), told, "the person's, each time");
    }

    /** The one hearing scrolls gone (its session's cloud stopped) leaves; one that took its place since stays. */
    @Test
    void aScrollListenerGoneLeavesButNeverTheOneAfterIt() {
        WindowStates s = states();
        List<String> told = new ArrayList<>();
        java.util.function.BiConsumer<String, String> first = (chat, at) -> told.add("first " + at);
        java.util.function.BiConsumer<String, String> next = (chat, at) -> told.add("next " + at);
        s.onScrolled(first);
        s.onScrolled(next);
        s.scrolledGone(first);
        assertTrue(s.placeCame("telegram:1", null, "{\"at\":1}", "!one", "$m3"));
        s.of("java").scrolledTo("!one", "$m4");
        assertEquals(List.of("next $m4"), told, "the session after it still hears");
        s.scrolledGone(next);
        s.of("java").scrolledTo("!one", "$m5");
        assertEquals(List.of("next $m4"), told, "nobody hears once it left");
    }

    /** One coming while a window tells where the chat is read waits: what the person did goes up instead. */
    @Test
    void aPlaceComingWhileOneIsToldIsNotTaken() {
        WindowStates s = states();
        List<Boolean> taken = new ArrayList<>();
        s.onScrolled((chat, at) -> {
            taken.add(s.placeCame("telegram:1", null, "\"newest\"", chat, ""));
            s.placeByKey("telegram:1", "{\"at\":5}"); // what the person left, told
        });
        s.of("java").scrolledTo("!one", "$m4");
        assertEquals(List.of(false), taken);
        assertEquals("$m4", s.of("java").scrolled("!one"));
        assertEquals("{\"at\":5}", s.placeByKey("telegram:1"));
    }

    /** A chat gone while its place was told takes nothing that came meanwhile with it. */
    @Test
    void aPlaceThatCameForAChatGoneWhileToldIsDropped() {
        WindowStates s = states();
        s.onScrolled((chat, at) -> {
            s.placeCame("telegram:1", null, "{\"at\":9}", chat, "$m9");
            s.chatGone(chat);
        });
        s.of("java").scrolledTo("!one", "$m4");
        assertNull(s.placeByKey("telegram:1"));
        assertEquals("", s.of("java").scrolled("!one"));
        assertEquals("", s.of("java").openedAt("!one"));
    }

    /** A tell that changed nothing kept (the place already told) leaves the other computer's, the later, taken after it. */
    @Test
    void aPlaceComingWhileTheSameOneIsToldAgainIsTakenOnceTold() {
        WindowStates s = states();
        s.placeByKey("telegram:1", "{\"at\":5}");
        List<Boolean> taken = new ArrayList<>();
        s.onScrolled((chat, at) -> {
            taken.add(s.placeCame("telegram:1", "{\"at\":5}", "{\"at\":9}", chat, "$m9"));
            s.placeByKey("telegram:1", "{\"at\":5}"); // the same again: nothing changes
        });
        s.of("java").scrolledTo("!one", "$m4");
        assertEquals(List.of(false), taken, "not while told");
        assertEquals("{\"at\":9}", s.placeByKey("telegram:1"), "then: never this computer's older one sent over it");
        assertEquals("$m9", s.of("java").scrolled("!one"));
    }

    /** A chat left: its place by key goes (the account's stays for the other computers). */
    @Test
    void placesOfChatsNotHereGo() {
        WindowStates s = states();
        s.placeByKey("telegram:1", "\"newest\"");
        s.placeByKey("telegram:2", "\"newest\"");
        assertTrue(s.placesOnlyOf(java.util.Set.of("telegram:1")));
        assertEquals(java.util.Map.of("telegram:1", "\"newest\""), s.placesByKey());
        assertFalse(s.placesOnlyOf(java.util.Set.of("telegram:1")));
    }
}
