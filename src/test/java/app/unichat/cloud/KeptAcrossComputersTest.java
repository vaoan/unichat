package app.unichat.cloud;

import app.unichat.CloudKept;
import app.unichat.Present;
import app.unichat.assist.WritingStyle;
import app.unichat.model.ConnectionState;
import app.unichat.model.MediaLibrary;
import app.unichat.model.MediaLibrary.Item;
import app.unichat.model.MediaLibrary.Kind;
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
        VaultParts.accountOpens = false; // a vault opened as each test says
        portableWere = Settings.get().portable();
        keysWere = VaultComputer.kept();
    }

    @AfterEach
    void putBack() {
        VaultParts.accountOpens = true;
        Settings.get().replacePortable(portableWere, k -> false);
        keysWere.forEach(Settings.get()::set);
    }

    /** The Mac and the PC with a vault open on both: what the person wrote goes only there. */
    private List<Side> withVault(FakeDav cloud) throws java.io.IOException, Vault.Exists {
        return withVault(dir, cloud);
    }

    /** The same in {@code dir} (the other tests of what's kept across computers). */
    static List<Side> withVault(Path dir, FakeDav cloud) throws java.io.IOException, Vault.Exists {
        WebDav dav = new WebDav(cloud.url(), "u", "p");
        Vault.Created made = Vault.create(dav, MAC, "Mac");
        Vault.Computer pcWay = Vault.addComputer(dav, made.vk(), PC, "PC");
        Side mac = new Side(dir, cloud, MAC);
        Side pc = new Side(dir, cloud, PC);
        mac.computer.opened(made.info(), made.computer());
        pc.computer.opened(made.info(), pcWay);
        return List.of(mac, pc);
    }

    /** One computer of the person's: its own chats (the demo's, the same keys on both), drafts, style and library. */
    static final class Side {
        final OnlineDemo svc;
        final WindowStates windows = WindowStates.inMemory();
        final WindowState window = windows.of("w");
        final MediaLibrary library;
        /** Its favourites' own copies ({@code matrix.SavedMedia} keeps them there). */
        final Path copies;
        final VaultComputer computer;
        /** The demo's chats as they came, the same on both: their order in the list changes as they're used. */
        final List<String> chats;

        Side(Path root, FakeDav cloud, String machine) throws java.io.IOException {
            this(root, cloud, machine, true);
        }

        /** {@code online}: whether its chats are in (false: started again, its server not there yet). */
        Side(Path root, FakeDav cloud, String machine, boolean online) throws java.io.IOException {
            svc = new OnlineDemo(online);
            library = new MediaLibrary(root.resolve(machine + "-library.json"));
            copies = root.resolve(machine + "-media-library");
            chats = svc.chats().stream().map(app.unichat.model.Chat::id).toList();
            computer = new VaultComputer(cloud, root, machine, false,
                CloudKept.of(svc, windows, WritingStyle.in(root.resolve(machine + "-style")), library, copies));
        }

        void round() throws InterruptedException, java.util.concurrent.ExecutionException {
            assertNull(computer.round().error());
        }

        String chat(int i) {
            return chats.get(i);
        }
    }

    /** The demo's chats, online at once (a demo starts connecting). */
    static final class OnlineDemo extends app.unichat.service.CopiesMock {
        private final boolean online;

        OnlineDemo(boolean online) {
            this.online = online;
        }

        @Override public ConnectionState connectionState() { return online ? ConnectionState.ONLINE : ConnectionState.CONNECTING; }

        /** The favourites' copies the core was told came from another computer, each round's by file. */
        final List<java.util.Set<String>> copiesCame = new java.util.concurrent.CopyOnWriteArrayList<>();

        @Override public void copiesArrived(java.util.Set<String> names) {
            copiesCame.add(names);
            super.copiesArrived(names);
        }

        /** How each chat was read here, in turn: "read <chat>" (the person, as the setting says) or "upTo <chat> <time>" (another computer's, privately). */
        final List<String> reads = new java.util.concurrent.CopyOnWriteArrayList<>();

        @Override public void markRead(String chatId) {
            reads.add("read " + chatId);
            super.markRead(chatId);
        }

        /** How many reads from another computer its server turns down next. */
        final java.util.concurrent.atomic.AtomicInteger readsRefused = new java.util.concurrent.atomic.AtomicInteger();

        @Override public java.util.concurrent.CompletableFuture<Boolean> markReadUpTo(String chatId, String messageId) {
            if (readsRefused.getAndUpdate(n -> Math.max(0, n - 1)) > 0) {
                reads.add("refused " + chatId + " " + messageId);
                return java.util.concurrent.CompletableFuture.completedFuture(false);
            }
            reads.add("upTo " + chatId + " " + messageId);
            return super.markReadUpTo(chatId, messageId);
        }

        /** {@code text} came to {@code chatId} at {@code at} as message {@code id} (each server gives it its own), unread. */
        app.unichat.model.Message said(String chatId, String id, java.time.Instant at, String text) {
            app.unichat.model.Chat c = Present.of(chat(chatId));
            c.setUnreadCount(c.unreadCount() + 1); // counted as it comes, as a server's sync brings both
            return message(chatId, id, at, text, false);
        }

        /** The person sent {@code text} to {@code chatId}, stamped {@code at} by this computer's server. */
        app.unichat.model.Message wrote(String chatId, String id, java.time.Instant at, String text) {
            return message(chatId, id, at, text, true);
        }

        private app.unichat.model.Message message(String chatId, String id, java.time.Instant at, String text, boolean mine) {
            app.unichat.model.Message m = new app.unichat.model.Message(id, chatId, mine ? "@me:demo" : "@friend:demo", mine ? "Yo" : "Friend", mine, at);
            m.setBody(text);
            append(Present.of(chat(chatId)), m);
            return m;
        }
    }

    private static Item sticker(String id) {
        var info = com.fasterxml.jackson.databind.node.JsonNodeFactory.instance.objectNode();
        info.putObject("fi.mau.bridged_sticker").put("id", id);
        return new Item(Kind.STICKER, "mxc://localhost/" + id, "image/webp", 64, 64, info);
    }

    @Test
    void eachComputersDraftReachesTheOtherAndASentOneGoes() throws Exception {
        try (FakeDav cloud = new FakeDav("u", "p")) {
            List<Side> both = withVault(cloud);
            Side mac = both.get(0);
            Side pc = both.get(1);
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
    void withoutAVaultADraftNeverGoesToTheAccount() throws Exception {
        try (FakeDav cloud = new FakeDav("u", "p")) {
            Side mac = new Side(dir, cloud, MAC);
            Side pc = new Side(dir, cloud, PC);
            mac.window.setDraft(mac.chat(0), "un borrador secreto");
            mac.round();
            pc.round();
            assertEquals("", pc.window.draft(pc.chat(0)));
            for (byte[] f : cloud.files.values()) {
                assertFalse(new String(f, java.nio.charset.StandardCharsets.UTF_8).contains("borrador secreto"), "nothing of it plain");
            }
        }
    }

    @Test
    void beforeTheChatsAreInNothingIsTakenForRemoved() throws Exception {
        try (FakeDav cloud = new FakeDav("u", "p")) {
            List<Side> both = withVault(cloud);
            Side mac = both.get(0);
            Side pc = both.get(1);
            mac.window.setDraft(mac.chat(0), "hola");
            mac.svc.setMarkedUnread(mac.chat(2), true).get();
            mac.round();
            pc.round();
            assertEquals("hola", pc.window.draft(pc.chat(0)));
            Side again = new Side(dir, cloud, PC, false); // the PC started again: its chats aren't in yet, nor their drafts
            again.computer.values.putAll(pc.computer.values); // its vault held as before
            again.round();
            mac.round();
            assertEquals("hola", mac.window.draft(mac.chat(0)), "nothing the PC can't say yet is a removal");
            assertTrue(Present.of(mac.svc.chat(mac.chat(2))).markedUnread());
        }
    }

    @Test
    void aChatMarkedUnreadOnOneIsOnTheOtherAndReadingItThereUnmarksIt() throws Exception {
        try (FakeDav cloud = new FakeDav("u", "p")) {
            Side mac = new Side(dir, cloud, MAC);
            Side pc = new Side(dir, cloud, PC);
            mac.round();
            pc.round();
            String chat = mac.chat(3);
            mac.svc.setMarkedUnread(chat, true).get();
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
            Side mac = new Side(dir, cloud, MAC);
            Side pc = new Side(dir, cloud, PC);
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
            Side mac = new Side(dir, cloud, MAC);
            Side pc = new Side(dir, cloud, PC);
            Item uno = sticker("uno");
            Item dos = sticker("dos");
            mac.library.toggleFavorite(uno);
            mac.library.toggleFavorite(dos);
            String name = app.unichat.matrix.FavouriteCopies.name(uno.url());
            String other = app.unichat.matrix.FavouriteCopies.name(dos.url());
            app.unichat.service.picks.Picking picking = app.unichat.service.WindowViews.ofItsOwn(pc.svc).composing().picking();
            picking.useLibrary(pc.library);
            java.util.concurrent.atomic.AtomicInteger told = new java.util.concurrent.atomic.AtomicInteger();
            picking.picks("w").onChanged(told::incrementAndGet);
            try {
                mac.round();
                pc.round(); // the favourites are on the PC, their copies not yet
                java.nio.file.Files.createDirectories(mac.copies);
                java.nio.file.Files.write(mac.copies.resolve(name + ".webp"), new byte[] {1, 2, 3}); // saved on the Mac
                java.nio.file.Files.write(mac.copies.resolve(other + ".webm"), new byte[] {4});
                java.nio.file.Files.write(mac.copies.resolve("not-ours.webp"), new byte[] {9});
                mac.round();
                int before = told.get();
                pc.round();
                assertEquals(List.of((byte) 1, (byte) 2, (byte) 3), bytes(pc.copies.resolve(name + ".webp")), "the copy came whole");
                assertTrue(java.nio.file.Files.exists(pc.copies.resolve(name + ".elsewhere")), "marked: its address is the Mac's server's");
                assertEquals(List.of(java.util.Set.of(name + ".webp", other + ".webm")), pc.svc.copiesCame,
                        "the core is told the round's copies came, once, to draw and send them from the copies");
                assertEquals(before + 1, told.get(), "and every window's picks hear it once, to draw the favourites again");
                assertEquals(List.of(), mac.svc.copiesCame, "the Mac's own came from nowhere");
            } finally {
                picking.stop();
            }
            assertFalse(java.nio.file.Files.exists(pc.copies.resolve("not-ours.webp")));
            assertFalse(java.nio.file.Files.exists(mac.copies.resolve(name + ".elsewhere")), "the Mac's own isn't marked");

            pc.library.toggleFavorite(uno); // no favourite any more
            pc.round();
            mac.round();
            assertFalse(cloud.files.containsKey(CopiesPart.DIR + "/" + name + ".webp"), "the account's copy goes with it");
        }
    }

    /** A round that fails after some copies came still tells them: next round they're here, and never told again. */
    @Test
    void copiesThatCameBeforeTheRoundFailedAreStillTold() throws Exception {
        try (FakeDav cloud = new FakeDav("u", "p")) {
            Side mac = new Side(dir, cloud, MAC);
            Side pc = new Side(dir, cloud, PC);
            List<String> names = new java.util.ArrayList<>();
            for (String id : List.of("uno", "dos")) {
                Item i = sticker(id);
                mac.library.toggleFavorite(i);
                names.add(app.unichat.matrix.FavouriteCopies.name(i.url()) + ".webp");
            }
            names.sort(java.util.Comparator.naturalOrder()); // the order the account's list is gone through
            java.nio.file.Files.createDirectories(mac.copies);
            for (String n : names) java.nio.file.Files.write(mac.copies.resolve(n), new byte[] {1});
            mac.round();
            cloud.failReadOnce.add(CopiesPart.DIR + "/" + names.get(1)); // the network drops after the first came
            var _ = pc.computer.round();
            assertTrue(cloud.failReadOnce.isEmpty(), "the second copy's read failed");
            pc.round();
            assertEquals(List.of(java.util.Set.of(names.get(0)), java.util.Set.of(names.get(1))), pc.svc.copiesCame);
        }
    }

    @Test
    void aCopysHashBesideItNeverTakesItsPlace() throws Exception {
        try (FakeDav cloud = new FakeDav("u", "p")) {
            Side mac = new Side(dir, cloud, MAC);
            Side pc = new Side(dir, cloud, PC);
            Item uno = sticker("uno");
            mac.library.toggleFavorite(uno);
            String name = app.unichat.matrix.FavouriteCopies.name(uno.url());
            java.nio.file.Files.createDirectories(mac.copies);
            java.nio.file.Files.write(mac.copies.resolve(name + ".webp"), new byte[] {1, 2, 3});
            java.nio.file.Files.write(mac.copies.resolve(name + app.unichat.support.CopyName.SIDECAR), new byte[] {7}); // as SavedMedia keeps it
            java.nio.file.Files.createDirectories(pc.copies);
            java.nio.file.Files.write(pc.copies.resolve(name + app.unichat.support.CopyName.SIDECAR), new byte[] {7}); // brought by 1.5.2
            mac.round();
            pc.round();
            assertEquals(List.of((byte) 1, (byte) 2, (byte) 3), bytes(pc.copies.resolve(name + ".webp")), "the copy came, whatever hash lies beside it");
            assertFalse(cloud.files.containsKey(CopiesPart.DIR + "/" + name + app.unichat.support.CopyName.SIDECAR), "a hash is never a copy that travels");
        }
    }

    @Test
    void theCopiesGoIntoTheVaultWhenItOpensAndComeBackPlainWhenItsTurnedOff() throws Exception {
        try (FakeDav cloud = new FakeDav("u", "p")) {
            Side mac = new Side(dir, cloud, MAC);
            Item uno = sticker("uno");
            mac.library.toggleFavorite(uno);
            String name = app.unichat.matrix.FavouriteCopies.name(uno.url()) + ".webp";
            java.nio.file.Files.createDirectories(mac.copies);
            java.nio.file.Files.write(mac.copies.resolve(name), new byte[] {4, 5, 6});
            mac.round();
            assertTrue(cloud.files.containsKey(CopiesPart.DIR + "/" + name), "plain while there's no vault");
            WebDav dav = new WebDav(cloud.url(), "u", "p");
            Vault.Created made = Vault.create(dav, MAC, "Mac");
            mac.computer.opened(made.info(), made.computer());
            mac.round();
            mac.round();
            assertTrue(cloud.files.keySet().stream().noneMatch(p -> p.startsWith(CopiesPart.DIR + "/")), "nothing of it plain: " + cloud.files.keySet());
            assertTrue(cloud.files.keySet().stream().anyMatch(p -> p.startsWith(Vault.ROOT + "/Library/")), "sealed in the vault");
            mac.computer.as(mac.computer.cloud.vault()::turnOffVault);
            mac.round();
            assertTrue(cloud.files.containsKey(CopiesPart.DIR + "/" + name), "plain again once the vault's off");
        }
    }

    private static List<Byte> bytes(Path file) throws java.io.IOException {
        List<Byte> out = new java.util.ArrayList<>();
        for (byte b : java.nio.file.Files.readAllBytes(file)) out.add(b);
        return out;
    }

    @Test
    void aFavouriteTakenAwayOnOneStaysGoneWhateverTheOtherAddsOrUsesMeanwhile() throws Exception {
        try (FakeDav cloud = new FakeDav("u", "p")) {
            Side mac = new Side(dir, cloud, MAC);
            Side pc = new Side(dir, cloud, PC);
            for (String s : List.of("a", "b", "z")) mac.library.toggleFavorite(sticker(s));
            mac.library.addRecent(sticker("r1"));
            mac.library.addRecent(sticker("r2"));
            mac.round();
            pc.round();
            mac.library.toggleFavorite(sticker("z")); // taken away on the Mac
            mac.round();
            pc.library.toggleFavorite(sticker("y")); // the PC, not yet round since, adds one and uses a recent
            pc.library.addRecent(sticker("r1"));
            pc.library.reacted("👍");
            pc.round();
            mac.round();
            for (Side s : List.of(mac, pc)) {
                assertFalse(s.library.isFavorite(sticker("z")), "the Mac's removal stands");
                assertEquals(List.of("y", "b", "a"), s.library.favorites(Kind.STICKER).stream().map(i -> i.url().substring(16)).toList(),
                    "newest first, the same on both");
                assertEquals("mxc://localhost/r1", s.library.recents(Kind.STICKER).getFirst().url(), "the last used first");
            }
        }
    }

    @Test
    void aFavouriteFromTheAccountKeepsOnlyWhatDescribesItsFile() throws Exception {
        MediaLibrary library = new MediaLibrary(dir.resolve("l.json"));
        app.unichat.service.picks.SyncedLibrary kept = new app.unichat.service.picks.SyncedLibrary(library);
        var json = new com.fasterxml.jackson.databind.ObjectMapper();
        var info = json.readTree("""
            {"mimetype":"image/webp","w":64,"h":64,"size":10,"thumbnail_url":"https://evil.example/t.png","preview":"file:///etc/passwd",
             "fi.mau.bridged_sticker":{"id":"7","network":"telegram","pack_url":"x","nested":{"deep":1}},"junk":"%s"}""".formatted("x".repeat(5000)));
        Item planted = new Item(Kind.STICKER, "mxc://localhost/p", "image/webp", 64, 64, info);
        var entry = json.createObjectNode().put("at", 5);
        entry.set("item", MediaLibrary.json(planted));
        Map<String, com.fasterxml.jackson.databind.@org.jspecify.annotations.Nullable JsonNode> in = new java.util.HashMap<>();
        in.put(MediaLibrary.timeKey(MediaLibrary.FAVORITE, planted), entry);
        assertTrue(kept.adopt(in));
        var got = Present.of(library.favorites(Kind.STICKER).getFirst().info());
        assertEquals(java.util.Set.of("mimetype", "w", "h", "size", "fi.mau.bridged_sticker"), names(got));
        assertEquals(java.util.Set.of("id", "network", "pack_url"), names(got.get("fi.mau.bridged_sticker")));
    }

    private static java.util.Set<String> names(com.fasterxml.jackson.databind.JsonNode n) {
        java.util.Set<String> out = new java.util.TreeSet<>();
        n.fieldNames().forEachRemaining(out::add);
        return out;
    }

    @Test
    void anItemFromTheAccountThatIsntAMediaAddressIsNeverTaken() {
        app.unichat.service.picks.SyncedLibrary kept = new app.unichat.service.picks.SyncedLibrary(new MediaLibrary(dir.resolve("l.json")));
        var item = MediaLibrary.json(new Item(Kind.STICKER, "file:///etc/passwd", "image/png", 1, 1, null));
        var entry = com.fasterxml.jackson.databind.node.JsonNodeFactory.instance.objectNode().put("at", 1);
        entry.set("item", item);
        Map<String, com.fasterxml.jackson.databind.@org.jspecify.annotations.Nullable JsonNode> planted = new java.util.HashMap<>();
        planted.put("fav STICKER url:file:///etc/passwd", entry);
        assertFalse(kept.adopt(planted));
    }
}
