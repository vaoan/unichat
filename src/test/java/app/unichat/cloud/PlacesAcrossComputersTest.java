package app.unichat.cloud;

import app.unichat.Present;
import app.unichat.api.WindowState;
import app.unichat.model.Message;
import app.unichat.settings.Settings;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Where the person is in each chat reaches their other computers, in the vault: how far they read it (applied there with
 * a private receipt only, never past what was read) and where they were reading it (never moving a chat open there).
 * Each computer's server gives a message its own id: both go by when it was sent and what it said.
 */
class PlacesAcrossComputersTest {
    /** After every message the demo's chats came with (theirs are in the past), as a server keeps it (milliseconds). */
    private final Instant sent = Instant.now().plusSeconds(3600).truncatedTo(java.time.temporal.ChronoUnit.MILLIS);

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

    /**
     * The {@code n}th of {@code s}'s chats with something to read (not muted nor archived: nothing is counted unread
     * there), the same chat on both computers.
     */
    private static String chat(KeptAcrossComputersTest.Side s, int n) {
        return s.svc.chats().stream().filter(c -> !c.muted() && !c.archived() && !c.space() && c.prefKey() != null)
            .map(app.unichat.model.Chat::id).sorted().skip(n).findFirst().orElseThrow();
    }

    private static void rounds(KeptAcrossComputersTest.Side... sides) throws Exception {
        for (KeptAcrossComputersTest.Side s : sides) s.round();
    }

    @Test
    void aChatReadOnOneIsReadOnTheOtherWithAPrivateReceiptOnly() throws Exception {
        try (FakeDav cloud = new FakeDav("u", "p")) {
            List<KeptAcrossComputersTest.Side> both = KeptAcrossComputersTest.withVault(dir, cloud);
            var mac = both.get(0);
            var pc = both.get(1);
            mac.svc.said(chat(mac, 0), "$mac-1", sent, "¿vienes mañana?");
            pc.svc.said(chat(pc, 0), "$pc-1", sent, "¿vienes mañana?");
            rounds(mac, pc, mac);
            mac.svc.markRead(chat(mac, 0));
            rounds(mac, pc);
            assertEquals(List.of("upTo " + chat(pc, 0) + " " + sent), pc.svc.reads,
                "read on the PC up to that message, privately: never as the person reading it there would");
            assertFalse(Present.of(pc.svc.chat(chat(pc, 0))).isUnread());

            int puts = cloud.puts.get();
            rounds(mac, pc, mac, pc);
            assertEquals(puts, cloud.puts.get(), "settled: nothing goes up again");
            assertEquals(1, pc.svc.reads.size(), "nor is it read again");
        }
    }

    @Test
    void whatCameAfterTheReadIsNeverMarkedRead() throws Exception {
        try (FakeDav cloud = new FakeDav("u", "p")) {
            List<KeptAcrossComputersTest.Side> both = KeptAcrossComputersTest.withVault(dir, cloud);
            var mac = both.get(0);
            var pc = both.get(1);
            mac.svc.said(chat(mac, 0), "$mac-1", sent, "hola");
            pc.svc.said(chat(pc, 0), "$pc-1", sent, "hola");
            pc.svc.said(chat(pc, 0), "$pc-2", sent.plusSeconds(60), "¿estás?"); // on the PC only, as yet
            mac.svc.said(chat(mac, 1), "$mac-3", sent, "uno");
            pc.svc.said(chat(pc, 1), "$pc-3", sent, "otro"); // the same moment, another message
            rounds(mac, pc, mac);
            int unread = Present.of(pc.svc.chat(chat(pc, 0))).unreadCount();
            mac.svc.markRead(chat(mac, 0));
            mac.svc.markRead(chat(mac, 1));
            rounds(mac, pc, mac, pc);
            assertEquals(List.of(), pc.svc.reads, "nothing the Mac didn't read is read on the PC");
            assertEquals(unread, Present.of(pc.svc.chat(chat(pc, 0))).unreadCount());
            assertTrue(Present.of(pc.svc.chat(chat(pc, 1))).isUnread());
        }
    }

    @Test
    void whereAChatWasReadReachesTheOtherAndNeverMovesAChatOpenThere() throws Exception {
        try (FakeDav cloud = new FakeDav("u", "p")) {
            List<KeptAcrossComputersTest.Side> both = KeptAcrossComputersTest.withVault(dir, cloud);
            var mac = both.get(0);
            var pc = both.get(1);
            Message macRead = mac.svc.said(chat(mac, 0), "$mac-1", sent, "lo de ayer");
            mac.svc.said(chat(mac, 0), "$mac-2", sent.plusSeconds(5), "y lo de hoy");
            Message pcRead = pc.svc.said(chat(pc, 0), "$pc-1", sent, "lo de ayer");
            pc.svc.said(chat(pc, 0), "$pc-2", sent.plusSeconds(5), "y lo de hoy");
            Message macOpen = mac.svc.said(chat(mac, 1), "$mac-3", sent, "abierto");
            mac.svc.said(chat(mac, 1), "$mac-4", sent.plusSeconds(5), "y más");
            pc.svc.said(chat(pc, 1), "$pc-3", sent, "abierto");
            pc.svc.said(chat(pc, 1), "$pc-4", sent.plusSeconds(5), "y más");
            WindowState pcWindow = pc.windows.of("pc-window");
            pcWindow.open(chat(pc, 1)); // the person reads it on the PC now, at its newest
            rounds(mac, pc, mac);
            mac.window.scrolledTo(chat(mac, 0), macRead.id());
            mac.window.scrolledTo(chat(mac, 1), macOpen.id());
            rounds(mac, pc, mac, pc);
            assertEquals(pcRead.id(), pc.window.scrolled(chat(pc, 0)), "the same message, by its id on the PC");
            assertEquals("", pcWindow.scrolled(chat(pc, 1)), "the chat open on the PC stays where it's being read");

            int puts = cloud.puts.get();
            rounds(mac, pc, mac, pc);
            assertEquals(puts, cloud.puts.get(), "settled: nothing goes up again");

            pcWindow.open(null); // closed on the PC: where the Mac left it is where it opens
            rounds(pc);
            assertEquals("$pc-3", pcWindow.scrolled(chat(pc, 1)));

            mac.window.scrolledTo(chat(mac, 0), ""); // read to its newest on the Mac
            rounds(mac, pc);
            assertEquals("", pc.window.scrolled(chat(pc, 0)), "at its newest on the PC too");
        }
    }
}
