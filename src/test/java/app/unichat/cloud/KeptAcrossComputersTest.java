package app.unichat.cloud;

import app.unichat.CloudKept;
import app.unichat.Present;
import app.unichat.assist.WritingStyle;
import app.unichat.model.ConnectionState;
import app.unichat.model.MediaLibrary;
import app.unichat.model.MediaLibrary.Item;
import app.unichat.model.MediaLibrary.Kind;
import app.unichat.service.MockChatService;
import app.unichat.api.WindowState;
import app.unichat.service.WindowStates;
import app.unichat.settings.Settings;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * What else each computer keeps reaches the other, merged: every chat's draft (by the chat's key, its room is another
 * there), which chats are marked unread, and the media library's favourites, recents and reactions. A removal on one
 * (a draft sent, a chat read, a favourite taken away) goes to the other; a chat not on a computer says nothing.
 */
class KeptAcrossComputersTest {
    private static final String MAC = "0ac3d8a5-67fb-4ff0-961d-aa7c9beb8d65";
    private static final String PC = "e5e73dd8-169c-4545-b39b-1e4f92a489b0";

    @TempDir Path dir;
    private Map<String, String> portableWere;
    private Map<String, String> keysWere;

    @BeforeEach
    void keep() {
        portableWere = Settings.get().portable();
        keysWere = VaultComputer.kept();
    }

    @AfterEach
    void putBack() {
        Settings.get().replacePortable(portableWere, k -> false);
        keysWere.forEach(Settings.get()::set);
    }

    /** One computer of the person's: its own chats (the demo's, the same keys on both), drafts, style and library. */
    private final class Side {
        final OnlineDemo svc;
        final WindowStates windows = WindowStates.inMemory();
        final WindowState window = windows.of("w");
        final MediaLibrary library;
        /** Its favourites' own copies ({@code matrix.SavedMedia} keeps them there). */
        final Path copies;
        final VaultComputer computer;
        /** The demo's chats as they came, the same on both: their order in the list changes as they're used. */
        final List<String> chats;

        Side(FakeDav cloud, String machine) throws java.io.IOException {
            this(cloud, machine, true);
        }

        /** {@code online}: whether its chats are in (false: started again, its server not there yet). */
        Side(FakeDav cloud, String machine, boolean online) throws java.io.IOException {
            svc = new OnlineDemo(online);
            library = new MediaLibrary(dir.resolve(machine + "-library.json"));
            copies = dir.resolve(machine + "-media-library");
            chats = svc.chats().stream().map(app.unichat.model.Chat::id).toList();
            computer = new VaultComputer(cloud, dir, machine, false,
                CloudKept.of(svc, windows, WritingStyle.in(dir.resolve(machine + "-style")), library, copies));
        }

        void round() throws InterruptedException, java.util.concurrent.ExecutionException {
            assertNull(computer.round().error());
        }

        String chat(int i) {
            return chats.get(i);
        }
    }

    /** The demo's chats, online at once (a demo starts connecting). */
    private static final class OnlineDemo extends MockChatService {
        private final boolean online;

        OnlineDemo(boolean online) {
            this.online = online;
        }

        @Override public ConnectionState connectionState() { return online ? ConnectionState.ONLINE : ConnectionState.CONNECTING; }
    }

    private static Item sticker(String id) {
        var info = com.fasterxml.jackson.databind.node.JsonNodeFactory.instance.objectNode();
        info.putObject("fi.mau.bridged_sticker").put("id", id);
        return new Item(Kind.STICKER, "mxc://localhost/" + id, "image/webp", 64, 64, info);
    }

    @Test
    void eachComputersDraftReachesTheOtherAndASentOneGoes() throws Exception {
        try (FakeDav cloud = new FakeDav("u", "p")) {
            Side mac = new Side(cloud, MAC);
            Side pc = new Side(cloud, PC);
            mac.round();
            pc.round();
            mac.window.setDraft(mac.chat(0), "hola, te escribo");
            pc.window.setDraft(pc.chat(1), "nos vemos");
            mac.round();
            pc.round();
            mac.round();
            for (Side s : List.of(mac, pc)) {
                assertEquals("hola, te escribo", s.window.draft(s.chat(0)));
                assertEquals("nos vemos", s.window.draft(s.chat(1)));
            }
            mac.window.setDraft(mac.chat(0), ""); // sent on the Mac
            mac.round();
            pc.round();
            assertEquals("", pc.window.draft(pc.chat(0)), "gone on the PC too");
            assertEquals("nos vemos", mac.window.draft(mac.chat(1)));
        }
    }

    @Test
    void beforeTheChatsAreInNothingIsTakenForRemoved() throws Exception {
        try (FakeDav cloud = new FakeDav("u", "p")) {
            Side mac = new Side(cloud, MAC);
            Side pc = new Side(cloud, PC);
            mac.window.setDraft(mac.chat(0), "hola");
            mac.svc.setMarkedUnread(mac.chat(2), true).join();
            mac.round();
            pc.round();
            assertEquals("hola", pc.window.draft(pc.chat(0)));
            Side again = new Side(cloud, PC, false); // the PC started again: its chats aren't in yet, nor their drafts
            again.round();
            mac.round();
            assertEquals("hola", mac.window.draft(mac.chat(0)), "nothing the PC can't say yet is a removal");
            assertTrue(Present.of(mac.svc.chat(mac.chat(2))).markedUnread());
        }
    }

    @Test
    void aChatMarkedUnreadOnOneIsOnTheOtherAndReadingItThereUnmarksIt() throws Exception {
        try (FakeDav cloud = new FakeDav("u", "p")) {
            Side mac = new Side(cloud, MAC);
            Side pc = new Side(cloud, PC);
            mac.round();
            pc.round();
            String chat = mac.chat(3);
            mac.svc.setMarkedUnread(chat, true).join();
            mac.round();
            pc.round();
            assertTrue(Present.of(pc.svc.chat(chat)).markedUnread(), "marked on the PC's server too");
            pc.svc.markRead(chat);
            pc.round();
            mac.round();
            assertFalse(Present.of(mac.svc.chat(chat)).markedUnread(), "read on the PC: unmarked on the Mac");
        }
    }

    @Test
    void favouritesAddedOrTakenAwayOnEitherStandAndRecentsAndReactionsMeet() throws Exception {
        try (FakeDav cloud = new FakeDav("u", "p")) {
            Side mac = new Side(cloud, MAC);
            Side pc = new Side(cloud, PC);
            mac.library.toggleFavorite(sticker("uno"));
            mac.round();
            pc.round();
            assertTrue(pc.library.isFavorite(sticker("uno")), "the Mac's favourite on the PC");
            mac.library.toggleFavorite(sticker("dos")); // both change it before either's next round
            pc.library.toggleFavorite(sticker("uno")); // taken away on the PC
            pc.library.addRecent(sticker("tres"));
            pc.library.reacted("🎉");
            pc.library.reacted("🎉");
            mac.library.reacted("👍");
            mac.round();
            pc.round();
            mac.round();
            for (Side s : List.of(mac, pc)) {
                assertTrue(s.library.isFavorite(sticker("dos")), "the Mac's new favourite");
                assertFalse(s.library.isFavorite(sticker("uno")), "the PC's removal");
                assertTrue(s.library.isRecent(sticker("tres")));
                assertEquals(List.of("🎉", "👍"), s.library.mostReacted(2, List.of()));
            }
        }
    }

    @Test
    void aFavouritesCopyReachesTheOtherComputerMarkedAsFromElsewhereAndGoesWhenItsNoFavouriteAnyMore() throws Exception {
        try (FakeDav cloud = new FakeDav("u", "p")) {
            Side mac = new Side(cloud, MAC);
            Side pc = new Side(cloud, PC);
            Item uno = sticker("uno");
            mac.library.toggleFavorite(uno);
            String name = app.unichat.matrix.FavouriteCopies.name(uno.url());
            java.nio.file.Files.createDirectories(mac.copies);
            java.nio.file.Files.write(mac.copies.resolve(name + ".webp"), new byte[] {1, 2, 3}); // saved on the Mac
            java.nio.file.Files.write(mac.copies.resolve("not-ours.webp"), new byte[] {9});
            mac.round();
            pc.round();
            assertEquals(List.of((byte) 1, (byte) 2, (byte) 3), bytes(pc.copies.resolve(name + ".webp")), "the copy came whole");
            assertTrue(java.nio.file.Files.exists(pc.copies.resolve(name + ".elsewhere")), "marked: its address is the Mac's server's");
            assertFalse(java.nio.file.Files.exists(pc.copies.resolve("not-ours.webp")));
            assertFalse(java.nio.file.Files.exists(mac.copies.resolve(name + ".elsewhere")), "the Mac's own isn't marked");

            pc.library.toggleFavorite(uno); // no favourite any more
            pc.round();
            mac.round();
            assertFalse(cloud.files.containsKey(CopiesPart.DIR + "/" + name + ".webp"), "the account's copy goes with it");
        }
    }

    private static List<Byte> bytes(Path file) throws java.io.IOException {
        List<Byte> out = new java.util.ArrayList<>();
        for (byte b : java.nio.file.Files.readAllBytes(file)) out.add(b);
        return out;
    }

    @Test
    void anItemFromTheAccountThatIsntAMediaAddressIsNeverTaken() {
        app.unichat.service.picks.SyncedLibrary kept = new app.unichat.service.picks.SyncedLibrary(new MediaLibrary(dir.resolve("l.json")));
        var item = MediaLibrary.json(new Item(Kind.STICKER, "file:///etc/passwd", "image/png", 1, 1, null));
        var entry = com.fasterxml.jackson.databind.node.JsonNodeFactory.instance.objectNode().put("pos", 0);
        entry.set("item", item);
        Map<String, com.fasterxml.jackson.databind.@org.jspecify.annotations.Nullable JsonNode> planted = new java.util.HashMap<>();
        planted.put("fav STICKER url:file:///etc/passwd", entry);
        assertFalse(kept.adopt(planted));
    }
}
