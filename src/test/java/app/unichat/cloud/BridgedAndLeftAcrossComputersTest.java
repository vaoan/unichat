package app.unichat.cloud;

import app.unichat.CloudKept;
import app.unichat.Present;
import app.unichat.assist.WritingStyle;
import app.unichat.model.Chat;
import app.unichat.model.ConnectionState;
import app.unichat.model.MediaLibrary;
import app.unichat.service.BridgeAccess.DiscordGuild;
import app.unichat.service.KeptChoices;
import app.unichat.service.LeftChats;
import app.unichat.service.SyncedServers;
import app.unichat.service.WindowStates;
import app.unichat.settings.Settings;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Which Discord servers the person turned on or off, and the chats they deleted or left, reach their other computer and
 * are done there by its own bridge and server: the latest choice of a server wins, a server that bridge can't bridge is
 * never fought over, a deletion stays done and a chat that came back with a newer message stays. Nothing goes up again
 * once both agree.
 */
class BridgedAndLeftAcrossComputersTest {
    private static final String MAC = "0ac3d8a5-67fb-4ff0-961d-aa7c9beb8d65";
    private static final String PC = "e5e73dd8-169c-4545-b39b-1e4f92a489b0";
    private static final String ACCOUNT = "discordgo:111111111111111111";
    private static final String GAMES = "123456789012345678";
    private static final String WORK = "223456789012345678";
    private static final String OTHER = "323456789012345678";

    @TempDir Path dir;
    private Map<String, String> portableWere;
    private Map<String, String> keysWere;

    @BeforeEach
    void keep() {
        VaultParts.accountOpens = false;
        portableWere = Settings.get().portable();
        keysWere = VaultComputer.kept();
    }

    @AfterEach
    void putBack() {
        VaultParts.accountOpens = true;
        Settings.get().replacePortable(portableWere, k -> false);
        keysWere.forEach(Settings.get()::set);
    }

    /** One computer of the person's: the demo's chats (the same keys on both), its own Discord bridge, its own vault way in. */
    private static final class Side {
        final Choices svc;
        final VaultComputer computer;

        Side(Path root, FakeDav cloud, String machine) throws java.io.IOException {
            svc = new Choices(root.resolve(machine + "-choices"));
            computer = new VaultComputer(cloud, root, machine, false, CloudKept.of(svc, WindowStates.inMemory(),
                WritingStyle.in(root.resolve(machine + "-style")), new MediaLibrary(root.resolve(machine + "-library.json")),
                root.resolve(machine + "-media-library")));
        }

        void round() throws InterruptedException, java.util.concurrent.ExecutionException {
            assertNull(computer.round().error());
        }

        String chat(int i) {
            return svc.chats().stream().map(Chat::id).sorted().toList().get(i);
        }
    }

    /** The demo, online, with a Discord bridge of its own: its servers and whether each is bridged, what it was asked. */
    static final class Choices extends app.unichat.service.CopiesMock implements KeptChoices {
        final Map<String, Boolean> bridge = new ConcurrentHashMap<>();
        final List<String> asked = new CopyOnWriteArrayList<>();
        final Set<String> refused = ConcurrentHashMap.newKeySet();
        final List<String> leftHere = new CopyOnWriteArrayList<>();
        volatile @Nullable String account = ACCOUNT;
        final SyncedServers servers;
        final LeftChats left;

        Choices(Path dir) {
            servers = new SyncedServers(dir.resolve("discord-servers.json"), new SyncedServers.Bridge(() -> account,
                () -> CompletableFuture.completedFuture(guilds()), (id, on) -> bridging(id, on).handle((v, e) -> true)));
            left = new LeftChats(this, dir.resolve("left-chats.json"), id -> {
                leftHere.add(id);
                return super.leaveChat(id);
            });
        }

        private List<DiscordGuild> guilds() {
            List<DiscordGuild> out = new ArrayList<>();
            new TreeMap<>(bridge).forEach((id, on) -> out.add(new DiscordGuild(id, "Server " + id, on)));
            return out;
        }

        /** As {@code matrix.DiscordServers} changes what's bridged: the bridge takes it, then it's kept as chosen. */
        CompletableFuture<Void> bridging(String id, boolean on) {
            asked.add((on ? "bridge " : "unbridge ") + id);
            if (refused.contains(id)) return CompletableFuture.failedFuture(new IllegalStateException("refused"));
            bridge.put(id, on);
            servers.chosen(id, on);
            return CompletableFuture.completedFuture(null);
        }

        /** A chat of this computer's server, as it arrives (its room, its key, its latest message). */
        void arrives(Chat c) {
            chats.put(c.id(), c);
        }

        Chat take(String id) {
            return Present.of(chats.remove(id));
        }

        @Override public ConnectionState connectionState() { return ConnectionState.ONLINE; }
        @Override public CompletableFuture<Void> leaveChat(String chatId) { return left.leave(chatId); }
        @Override public SyncedServers discordServers() { return servers; }
        @Override public LeftChats leftChats() { return left; }
    }

    private List<Side> withVault(FakeDav cloud) throws java.io.IOException, Vault.Exists {
        WebDav dav = new WebDav(cloud.url(), "u", "p");
        Vault.Created made = Vault.create(dav, MAC, "Mac");
        Vault.Computer pcWay = Vault.addComputer(dav, made.vk(), PC, "PC");
        Side mac = new Side(dir, cloud, MAC);
        Side pc = new Side(dir, cloud, PC);
        mac.computer.opened(made.info(), made.computer());
        pc.computer.opened(made.info(), pcWay);
        return List.of(mac, pc);
    }

    private static void bothKnow(Side s, String... guilds) {
        for (String g : guilds) s.svc.bridge.put(g, false);
    }

    @Test
    void aServerTurnedOnOrOffOnOneIsSoAtTheOthersBridgeAndSettled() throws Exception {
        try (FakeDav cloud = new FakeDav("u", "p")) {
            List<Side> both = withVault(cloud);
            Side mac = both.get(0);
            Side pc = both.get(1);
            bothKnow(mac, GAMES, WORK);
            bothKnow(pc, GAMES, WORK);
            pc.svc.bridge.put(WORK, true);
            mac.svc.bridge.put(WORK, true);
            mac.round();
            pc.round();
            mac.svc.bridging(GAMES, true).get(); // the person's switches on the Mac
            mac.svc.bridging(WORK, false).get();
            mac.round();
            pc.round();
            assertEquals(Map.of(GAMES, true, WORK, false), pc.svc.bridge, "the PC's own bridge does the same");
            mac.round();
            int puts = cloud.puts.get();
            pc.round();
            mac.round();
            assertEquals(puts, cloud.puts.get(), "settled: nothing goes up again");
            assertEquals(List.of("bridge " + GAMES, "unbridge " + WORK), pc.svc.asked, "each asked once");
        }
    }

    @Test
    void theLatestChoiceOfAServerWinsOnBoth() throws Exception {
        try (FakeDav cloud = new FakeDav("u", "p")) {
            List<Side> both = withVault(cloud);
            Side mac = both.get(0);
            Side pc = both.get(1);
            bothKnow(mac, GAMES);
            bothKnow(pc, GAMES);
            mac.svc.bridging(GAMES, true).get();
            mac.round();
            pc.round();
            assertTrue(Present.of(pc.svc.bridge.get(GAMES)));
            pc.svc.bridging(GAMES, false).get(); // later, on the PC
            pc.round();
            mac.round();
            pc.round();
            assertFalse(Present.of(mac.svc.bridge.get(GAMES)), "the PC's later choice");
            assertFalse(Present.of(pc.svc.bridge.get(GAMES)));
        }
    }

    @Test
    void aServerTheOtherBridgeDoesntListOrRefusesIsNeverFoughtOver() throws Exception {
        try (FakeDav cloud = new FakeDav("u", "p")) {
            List<Side> both = withVault(cloud);
            Side mac = both.get(0);
            Side pc = both.get(1);
            bothKnow(mac, GAMES, OTHER);
            bothKnow(pc, GAMES); // the PC's account isn't in OTHER
            pc.svc.refused.add(GAMES);
            mac.svc.bridging(GAMES, true).get();
            mac.svc.bridging(OTHER, true).get();
            for (int i = 0; i < 3; i++) {
                mac.round();
                pc.round();
                pc.svc.servers.apply().get(); // Discord connecting again
            }
            assertEquals(List.of("bridge " + GAMES), pc.svc.asked, "asked once, never again; the server it doesn't list never");
            assertEquals(Map.of(GAMES, false), pc.svc.bridge);
            assertTrue(Present.of(mac.svc.bridge.get(GAMES)), "nor undone where it was chosen");
        }
    }

    @Test
    void aChoiceWaitsForTheOtherBridgeSignedInToTheSameAccount() throws Exception {
        try (FakeDav cloud = new FakeDav("u", "p")) {
            List<Side> both = withVault(cloud);
            Side mac = both.get(0);
            Side pc = both.get(1);
            bothKnow(mac, GAMES);
            bothKnow(pc, GAMES);
            pc.svc.account = null; // Discord not up there yet
            mac.svc.bridging(GAMES, true).get();
            mac.round();
            pc.round();
            pc.svc.account = "discordgo:999999999999999999"; // another person's account
            pc.svc.servers.apply().get();
            assertEquals(List.of(), pc.svc.asked, "nothing for another account, nor before Discord is up");
            pc.svc.account = ACCOUNT; // signed in to the same one
            pc.svc.servers.apply().get();
            assertEquals(Map.of(GAMES, true), pc.svc.bridge);
        }
    }

    /**
     * Turning a server off deletes its rooms there: a choice goes only sealed in the vault. Without one nothing goes, and
     * one planted in the account's plain settings (anyone holding its login can write there) unbridges nothing.
     */
    @Test
    void withoutAVaultAServerChoiceNeverTravelsAndOnePlantedInThePlainSettingsDoesNothing() throws Exception {
        try (FakeDav cloud = new FakeDav("u", "p")) {
            Side mac = new Side(dir, cloud, MAC);
            Side pc = new Side(dir, cloud, PC);
            bothKnow(mac, GAMES);
            bothKnow(pc, GAMES);
            pc.svc.bridge.put(GAMES, true);
            mac.round();
            pc.round();
            mac.svc.bridging(GAMES, true).get();
            mac.svc.bridging(GAMES, false).get();
            mac.round();
            var json = new com.fasterxml.jackson.databind.ObjectMapper();
            var file = (com.fasterxml.jackson.databind.node.ObjectNode) json.readTree(cloud.files.get(CloudAccount.SETTINGS_FILE));
            ((com.fasterxml.jackson.databind.node.ObjectNode) file.get("entries")).putObject(Stamps.key(CloudKept.SERVERS, GAMES))
                .put("at", Instant.now().plusSeconds(3600).toString()).putObject("v").put("on", false).put("account", ACCOUNT);
            cloud.put(CloudAccount.SETTINGS_FILE, json.writeValueAsBytes(file));
            pc.round();
            pc.svc.servers.apply().get();
            assertEquals(List.of(), pc.svc.asked, "never asked of the PC's bridge");
            assertTrue(Present.of(pc.svc.bridge.get(GAMES)));
        }
    }

    /** "Not this version" said on one computer is said on the other, sealed: never in the plain settings. */
    @Test
    void theUpdateDismissedOnOneIsDismissedOnTheOther() throws Exception {
        try (FakeDav cloud = new FakeDav("u", "p")) {
            List<Side> both = withVault(cloud);
            Side mac = both.get(0);
            Side pc = both.get(1);
            mac.round();
            pc.round();
            mac.computer.set("app.update.dismissed", "1.5.6");
            mac.round();
            pc.round();
            assertEquals("1.5.6", pc.computer.get("app.update.dismissed"));
            for (byte[] f : cloud.files.values()) {
                assertFalse(new String(f, java.nio.charset.StandardCharsets.UTF_8).contains("1.5.6"), "nothing of it plain");
            }
            mac.round();
            int puts = cloud.puts.get();
            pc.round();
            mac.round();
            assertEquals(puts, cloud.puts.get(), "settled: nothing goes up again");
        }
    }

    @Test
    void aChatDeletedOnOneIsLeftOnTheOtherAndStaysGone() throws Exception {
        try (FakeDav cloud = new FakeDav("u", "p")) {
            List<Side> both = withVault(cloud);
            Side mac = both.get(0);
            Side pc = both.get(1);
            mac.round();
            pc.round();
            String gone = mac.chat(2);
            String kept = mac.chat(3);
            mac.svc.leaveChat(gone).get(); // "Delete chat" on the Mac
            mac.round();
            pc.round();
            assertNull(pc.svc.chat(gone), "left and forgotten on the PC's own server too");
            assertNotNull(pc.svc.chat(kept), "nothing else");
            assertEquals(List.of(gone), pc.svc.leftHere);
            mac.round();
            int puts = cloud.puts.get();
            pc.round();
            mac.round();
            pc.round();
            assertEquals(puts, cloud.puts.get(), "settled: nothing goes up again");
            assertEquals(List.of(gone), pc.svc.leftHere, "left once");
            assertEquals(List.of(gone), mac.svc.leftHere);
        }
    }

    /** Both computers deleted the chat before either's round: each keeps the other's time, and nothing goes up again. */
    @Test
    void aChatDeletedOnBothSettlesWithoutUploadingAgain() throws Exception {
        try (FakeDav cloud = new FakeDav("u", "p")) {
            List<Side> both = withVault(cloud);
            Side mac = both.get(0);
            Side pc = both.get(1);
            mac.round();
            pc.round();
            String chat = mac.chat(2);
            mac.svc.leaveChat(chat).get();
            pc.svc.leaveChat(chat).get();
            for (int i = 0; i < 2; i++) {
                mac.round();
                pc.round();
            }
            int puts = cloud.puts.get();
            mac.round();
            pc.round();
            mac.round();
            assertEquals(puts, cloud.puts.get(), "settled: nothing goes up again");
            assertEquals(mac.svc.left.here(), pc.svc.left.here(), "both hold the later deletion");
        }
    }

    @Test
    void aChatThatCameBackWithANewerMessageStays() throws Exception {
        try (FakeDav cloud = new FakeDav("u", "p")) {
            List<Side> both = withVault(cloud);
            Side mac = both.get(0);
            Side pc = both.get(1);
            mac.round();
            pc.round();
            String chat = mac.chat(2);
            mac.svc.leaveChat(chat).get();
            Present.of(pc.svc.chat(chat)).setLastActivity(Instant.now().plusSeconds(120)); // written in after the deletion
            mac.round();
            pc.round();
            pc.round();
            assertNotNull(pc.svc.chat(chat), "alive again: it stays");
            assertEquals(List.of(), pc.svc.leftHere);
        }
    }

    @Test
    void aDeletionWaitsUntilItsChatIsKnownThere() throws Exception {
        try (FakeDav cloud = new FakeDav("u", "p")) {
            List<Side> both = withVault(cloud);
            Side mac = both.get(0);
            Side pc = both.get(1);
            String chat = mac.chat(2);
            Chat notYet = pc.svc.take(chat); // the PC's bridge hasn't brought it yet
            mac.round();
            pc.round();
            mac.svc.leaveChat(chat).get();
            mac.round();
            pc.round();
            assertEquals(List.of(), pc.svc.leftHere, "nothing to leave yet");
            int puts = cloud.puts.get();
            pc.round();
            assertEquals(puts, cloud.puts.get(), "waiting sends nothing");
            notYet.setLastActivity(Instant.now().minusSeconds(3600));
            pc.svc.arrives(notYet);
            pc.round();
            assertEquals(List.of(chat), pc.svc.leftHere, "left once it came");
            assertNull(pc.svc.chat(chat));
        }
    }

    @Test
    void withoutAVaultADeletionNeverTravels() throws Exception {
        try (FakeDav cloud = new FakeDav("u", "p")) {
            Side mac = new Side(dir, cloud, MAC);
            Side pc = new Side(dir, cloud, PC);
            mac.round();
            pc.round();
            String chat = mac.chat(2);
            String key = Present.of(Present.of(mac.svc.chat(chat)).prefKey());
            mac.svc.leaveChat(chat).get();
            mac.round();
            pc.round();
            assertNotNull(pc.svc.chat(chat), "a deletion goes only sealed: one planted in the account's plain files can't remove chats");
            for (byte[] f : cloud.files.values()) {
                Map<String, Stamp> entries = EntriesPart.entriesOf(f);
                assertFalse(entries != null && entries.containsKey(Stamps.key(CloudKept.LEFT, key)), "nothing of it plain");
            }
        }
    }
}
