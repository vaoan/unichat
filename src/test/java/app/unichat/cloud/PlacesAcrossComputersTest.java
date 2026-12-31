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
 * Each computer's server gives a message its own id: both go by when it was sent.
 */
class PlacesAcrossComputersTest {
    /** After every message the demo's chats came with (theirs are in the past), no further than a clock may be ahead ({@code SyncedReads.SKEW}), as a server keeps it (milliseconds). */
    private final Instant sent = Instant.now().plusSeconds(60).truncatedTo(java.time.temporal.ChronoUnit.MILLIS);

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

    private static void rounds(KeptAcrossComputersTest.Side... sides) throws InterruptedException, java.util.concurrent.ExecutionException {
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
            assertEquals(List.of("upTo " + chat(pc, 0) + " $pc-1"), pc.svc.reads,
                "read on the PC up to that message, privately: never as the person reading it there would");
            assertFalse(Present.of(pc.svc.chat(chat(pc, 0))).isUnread());

            int puts = cloud.puts.get();
            rounds(mac, pc, mac, pc);
            assertEquals(puts, cloud.puts.get(), "settled: nothing goes up again");
            assertEquals(1, pc.svc.reads.size(), "nor is it read again");

            mac.svc.said(chat(mac, 0), "$mac-2", sent.plusSeconds(30), "¿sí o no?"); // unread again on the Mac
            rounds(mac, pc, mac, pc);
            assertEquals(puts, cloud.puts.get(), "a chat unread again takes back no read");
            assertFalse(Present.of(pc.svc.chat(chat(pc, 0))).isUnread());
        }
    }

    @Test
    void aComputerOneMessageBehindReadsTheChatWhenTheMessageReadComes() throws Exception {
        try (FakeDav cloud = new FakeDav("u", "p")) {
            List<KeptAcrossComputersTest.Side> both = KeptAcrossComputersTest.withVault(dir, cloud);
            var mac = both.get(0);
            var pc = both.get(1);
            mac.svc.said(chat(mac, 0), "$mac-1", sent, "uno");
            mac.svc.said(chat(mac, 0), "$mac-2", sent.plusSeconds(10), "dos");
            pc.svc.said(chat(pc, 0), "$pc-1", sent, "uno"); // its bridge hasn't brought the second yet
            rounds(mac, pc, mac);
            mac.svc.markRead(chat(mac, 0));
            rounds(mac, pc, pc);
            assertEquals(List.of(), pc.svc.reads, "a time alone reads nothing: only the very message read");
            assertTrue(Present.of(pc.svc.chat(chat(pc, 0))).isUnread());
            pc.svc.said(chat(pc, 0), "$pc-2", sent.plusSeconds(10), "dos");
            rounds(pc);
            assertEquals(List.of("upTo " + chat(pc, 0) + " $pc-2"), pc.svc.reads, "read when it came: the Mac read it");
            assertFalse(Present.of(pc.svc.chat(chat(pc, 0))).isUnread());
            int puts = cloud.puts.get();
            rounds(mac, pc, mac, pc);
            assertEquals(puts, cloud.puts.get(), "settled: nothing goes up again");
        }
    }

    @Test
    void myOwnMessageStampedByMyComputersClockNeverReadsWhatCameBeforeItElsewhere() throws Exception {
        try (FakeDav cloud = new FakeDav("u", "p")) {
            List<KeptAcrossComputersTest.Side> both = KeptAcrossComputersTest.withVault(dir, cloud);
            var mac = both.get(0);
            var pc = both.get(1);
            mac.svc.said(chat(mac, 0), "$mac-1", sent, "¿vienes?");
            pc.svc.said(chat(pc, 0), "$pc-1", sent, "¿vienes?");
            pc.svc.said(chat(pc, 0), "$pc-2", sent.plusSeconds(60), "¿hola?"); // the friend again, not on the Mac yet
            rounds(mac, pc, mac);
            mac.svc.wrote(chat(mac, 0), "$mac-r", sent.plusSeconds(120), "sí, voy"); // the Mac's server's clock runs ahead
            mac.svc.markRead(chat(mac, 0));
            rounds(mac, pc, mac, pc);
            assertEquals(List.of(), pc.svc.reads, "the Mac read the friend's first message, not the one after it");
            assertTrue(Present.of(pc.svc.chat(chat(pc, 0))).isUnread());
            pc.svc.markRead(chat(pc, 0)); // read on the PC, as far as $pc-2
            rounds(pc, mac, pc, mac);
            mac.svc.said(chat(mac, 0), "$mac-2", sent.plusSeconds(60), "¿hola?"); // the Mac's bridge brings it
            assertTrue(mac.svc.reads.contains("upTo " + chat(mac, 0) + " $mac-2"),
                "the PC's read is the later: my own message, by the Mac's clock, never counted as one read " + mac.svc.reads);
        }
    }

    @Test
    void aChatReadOnThePhoneGoesUpFromNoComputer() throws Exception {
        try (FakeDav cloud = new FakeDav("u", "p")) {
            List<KeptAcrossComputersTest.Side> both = KeptAcrossComputersTest.withVault(dir, cloud);
            var mac = both.get(0);
            var pc = both.get(1);
            mac.svc.said(chat(mac, 0), "$mac-1", sent, "hola");
            pc.svc.said(chat(pc, 0), "$pc-1", sent, "hola");
            rounds(mac, pc, mac, pc);
            int puts = cloud.puts.get();
            for (var s : both) Present.of(s.svc.chat(chat(s, 0))).setUnreadCount(0); // the bridge passed on the phone's read
            rounds(mac, pc, mac, pc);
            assertEquals(puts, cloud.puts.get(), "each computer's server has it already");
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
            rounds(mac, pc, mac);
            int unread = Present.of(pc.svc.chat(chat(pc, 0))).unreadCount();
            mac.svc.markRead(chat(mac, 0));
            rounds(mac, pc, mac, pc);
            assertEquals(List.of(), pc.svc.reads, "nothing the Mac didn't read is read on the PC");
            assertEquals(unread, Present.of(pc.svc.chat(chat(pc, 0))).unreadCount());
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

            pcWindow.scrolledTo(chat(pc, 1), ""); // left on the PC as it was, at its newest
            pcWindow.open(null); // closed on the PC: what was read there is the PC's
            rounds(pc, mac);
            assertEquals("", pcWindow.scrolled(chat(pc, 1)));
            assertEquals("", mac.window.scrolled(chat(mac, 1)), "read last on the PC, at its newest: so on the Mac too");

            WindowState another = pc.windows.of("pc-2");
            assertEquals(pcRead.id(), another.openedAt(chat(pc, 0)), "a window opening it on the PC starts where the Mac left it");
            assertEquals("", pc.window.openedAt(chat(pc, 0)), "once");

            mac.window.scrolledTo(chat(mac, 0), ""); // read to its newest on the Mac
            rounds(mac, pc);
            assertEquals("", pc.window.scrolled(chat(pc, 0)), "at its newest on the PC too");
        }
    }

    @Test
    void aPlaceThisComputerCantFindNeverComesBackChanged() throws Exception {
        try (FakeDav cloud = new FakeDav("u", "p")) {
            List<KeptAcrossComputersTest.Side> both = KeptAcrossComputersTest.withVault(dir, cloud);
            var mac = both.get(0);
            var pc = both.get(1);
            Message old = mac.svc.said(chat(mac, 0), "$mac-old", Instant.parse("2001-01-01T00:00:00Z"), "hace mucho"); // loaded on the Mac only, older than all the PC has
            Message between = mac.svc.said(chat(mac, 0), "$mac-1", sent, "en medio"); // and this one too
            mac.svc.said(chat(mac, 0), "$mac-2", sent.plusSeconds(5), "lo último");
            Message before = pc.svc.said(chat(pc, 0), "$pc-0", sent.minusSeconds(60), "antes");
            pc.svc.said(chat(pc, 0), "$pc-2", sent.plusSeconds(5), "lo último");
            rounds(mac, pc, mac);
            mac.window.scrolledTo(chat(mac, 0), between.id());
            rounds(mac, pc, mac, pc);
            assertEquals(before.id(), pc.window.scrolled(chat(pc, 0)), "the newest the PC has before it");
            assertEquals(between.id(), mac.window.scrolled(chat(mac, 0)), "and the Mac's isn't moved back to it");
            pc.window.scrolledTo(chat(pc, 0), before.id()); // opened there on the PC, left without reading further
            rounds(pc, mac);
            assertEquals(between.id(), mac.window.scrolled(chat(mac, 0)), "nor through the PC's window");

            mac.window.scrolledTo(chat(mac, 0), old.id());
            rounds(mac, pc, mac, pc);
            assertEquals(old.id(), mac.window.scrolled(chat(mac, 0)), "one the PC can't find is no removal");
            assertEquals("", pc.window.openedAt(chat(pc, 0)), "and the PC opens it at its newest, not where the Mac was before");
            pc.window.scrolledTo(chat(pc, 0), "");
            rounds(pc, mac);
            assertEquals(old.id(), mac.window.scrolled(chat(mac, 0)), "left at its newest there, the Mac's stays");
            int puts = cloud.puts.get();
            rounds(mac, pc, mac, pc);
            assertEquals(puts, cloud.puts.get(), "settled: nothing goes up again");
        }
    }

    @Test
    void twoComputersEachHavingReadItsOwnSettleOnTheLater() throws Exception {
        try (FakeDav cloud = new FakeDav("u", "p")) {
            List<KeptAcrossComputersTest.Side> both = KeptAcrossComputersTest.withVault(dir, cloud);
            var mac = both.get(0);
            var pc = both.get(1);
            mac.svc.said(chat(mac, 0), "$mac-1", sent, "uno");
            pc.svc.said(chat(pc, 0), "$pc-1", sent, "uno");
            pc.svc.said(chat(pc, 0), "$pc-2", sent.plusSeconds(10), "dos"); // never reaches the Mac (its bridge missed it)
            rounds(mac, pc, mac);
            pc.svc.markRead(chat(pc, 0));
            rounds(pc); // the PC's goes up first
            mac.svc.markRead(chat(mac, 0)); // the Mac's after: a later change, of an older message
            rounds(mac, pc, mac, pc);
            int puts = cloud.puts.get();
            rounds(mac, pc, mac, pc);
            assertEquals(puts, cloud.puts.get(), "the Mac holds the PC's later read as it came, though it hasn't its message");
            assertEquals(List.of("read " + chat(mac, 0)), mac.svc.reads, "and reads nothing of it");
            mac.svc.said(chat(mac, 0), "$mac-2", sent.plusSeconds(10), "dos"); // its bridge brings it at last
            assertEquals(List.of("read " + chat(mac, 0), "upTo " + chat(mac, 0) + " $mac-2"), mac.svc.reads, "read as far as the PC did");
            assertEquals(List.of("read " + chat(pc, 0)), pc.svc.reads, "the PC's read never stepped back");
        }
    }

    @Test
    void aReadOfAMessageNoOneHasSentYetIsNeverHeld() throws Exception {
        try (FakeDav cloud = new FakeDav("u", "p")) {
            List<KeptAcrossComputersTest.Side> both = KeptAcrossComputersTest.withVault(dir, cloud);
            var mac = both.get(0);
            var pc = both.get(1);
            Instant tomorrow = Instant.now().plus(java.time.Duration.ofHours(20)); // a clock gone wrong, or planted
            mac.svc.said(chat(mac, 0), "$mac-1", tomorrow, "mañana");
            pc.svc.said(chat(pc, 0), "$pc-0", sent, "hoy");
            rounds(mac, pc, mac, pc);
            mac.svc.markRead(chat(mac, 0));
            rounds(mac, pc);
            pc.svc.said(chat(pc, 0), "$pc-1", sent.plusSeconds(10), "y ahora");
            pc.svc.markRead(chat(pc, 0)); // read on the PC since
            mac.svc.said(chat(mac, 0), "$mac-2", sent.plusSeconds(10), "y ahora"); // the Mac's bridge brings it too
            rounds(pc, mac, pc, mac);
            assertTrue(mac.svc.reads.contains("upTo " + chat(mac, 0) + " $mac-2"), "the PC's read reached it: " + mac.svc.reads);
            int puts = cloud.puts.get();
            rounds(mac, pc, mac, pc);
            assertEquals(puts, cloud.puts.get(), "settled on the PC's: the one no one sent yet never stopped it");
        }
    }

    @Test
    void aReadItsServerTurnedDownIsTriedAgainWhenTheChatChanges() throws Exception {
        try (FakeDav cloud = new FakeDav("u", "p")) {
            List<KeptAcrossComputersTest.Side> both = KeptAcrossComputersTest.withVault(dir, cloud);
            var mac = both.get(0);
            var pc = both.get(1);
            mac.svc.said(chat(mac, 0), "$mac-1", sent, "hola");
            pc.svc.said(chat(pc, 0), "$pc-1", sent, "hola");
            rounds(mac, pc, mac);
            pc.svc.readsRefused.set(1);
            mac.svc.markRead(chat(mac, 0));
            rounds(mac, pc);
            assertTrue(Present.of(pc.svc.chat(chat(pc, 0))).isUnread(), "not sent: not read");
            pc.svc.wrote(chat(pc, 0), "$pc-r", sent.plusSeconds(5), "ya voy"); // the chat changes
            assertEquals(List.of("refused " + chat(pc, 0) + " $pc-1", "upTo " + chat(pc, 0) + " $pc-1"), pc.svc.reads);
            assertFalse(Present.of(pc.svc.chat(chat(pc, 0))).isUnread());
        }
    }
}
