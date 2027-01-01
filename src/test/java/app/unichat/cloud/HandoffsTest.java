package app.unichat.cloud;

import app.unichat.Present;
import app.unichat.support.HandoffBox;
import app.unichat.support.HandoffRequest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.CompletableFuture;

import static app.unichat.cloud.VaultFixture.HERE;
import static app.unichat.cloud.VaultFixture.OTHER;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The asks in: this computer's goes up sealed under its own name and comes down again, the other computers' are read
 * only when addressed here, from a computer of the vault, with a token of its shape and before their end; nothing while
 * the vault isn't open here.
 */
class HandoffsTest {
    private static final String LAPTOP = "2c7b4a4f-1e2d-4d1f-8b62-7a3e8d2f3c55";
    private static final String ASK = "5e1f0a2b-3c4d-4e5f-8a9b-0c1d2e3f4a5b";
    /** Made up, built from pieces: never a token of Telegram's. */
    private static final String URL = "tg://login?token=" + "AAECAwQF" + "BgcICQoL" + "DA0ODxAR";

    @TempDir
    Path dir;
    private VaultFixture account;

    @BeforeEach
    void start() throws IOException {
        account = new VaultFixture(dir);
    }

    @AfterEach
    void stop() throws Exception {
        account.close();
    }

    private void opened() throws Exception { // NOPMD: SignatureDeclareThrowsException, Vault.Exists among them
        account.openHere(account.otherComputerMadeIt(null));
    }

    private static HandoffRequest ask(String from, String to, String url, Instant until) {
        return new HandoffRequest(ASK, from, "Un nombre que el archivo dice", HandoffRequest.TELEGRAM, to, url, until);
    }

    private void otherAsks(String from, HandoffRequest r) throws IOException {
        account.sealed().mkdirs(Handoffs.DIR);
        account.sealed().put(Handoffs.path(from), Handoffs.json(r));
    }

    @Test
    void thisComputersAskGoesUpSealedUnderItsOwnNameAndIsTakenBack() throws Exception {
        opened();
        Instant until = Instant.now().plus(Duration.ofMinutes(5));
        account.cloud().handoffs().post(ask("whatever", OTHER, URL, until));
        assertFalse(account.files().containsKey(Handoffs.path(HERE)), "never plain");
        assertNotNull(account.files().get(Vault.ROOT + "/Handoff/" + HERE + ".json"), "under the vault");
        HandoffRequest sent = Present.of(Handoffs.parse(HERE, Present.of(account.sealed().get(Handoffs.path(HERE)))));
        assertEquals(HERE, sent.machine(), "this computer's machine, whatever the ask said");
        assertEquals("", sent.name(), "it never names itself: the reader names it as the vault does");
        assertEquals(URL, sent.url());
        assertEquals(OTHER, sent.to());
        account.cloud().handoffs().withdraw();
        assertNull(account.sealed().get(Handoffs.path(HERE)));
        account.cloud().handoffs().withdraw(); // nothing there: nothing to do
    }

    @Test
    void anAskTravelsFromOneComputerToTheOtherThroughTheVaultAndGoesWhenTakenBack() throws Exception {
        java.util.Map<String, String> keysWere = VaultComputer.kept();
        try (FakeDav dav = new FakeDav("u", "p")) {
            WebDav plain = new WebDav(dav.url(), "u", "p");
            Vault.Created made = Vault.create(plain, OTHER, "Escritorio");
            Vault.Computer laptopWay = Vault.addComputer(plain, made.vk(), LAPTOP, "Portátil");
            VaultComputer desk = new VaultComputer(dav, dir.resolve("two"), OTHER).opened(made.info(), made.computer())
                .set(VaultActions.NAME, "Escritorio");
            VaultComputer laptop = new VaultComputer(dav, dir.resolve("two"), LAPTOP).opened(made.info(), laptopWay);
            Instant until = Instant.now().plus(Duration.ofMinutes(5));
            laptop.now(() -> {
                laptop.cloud.handoffs().post(ask("", OTHER, URL, until));
                return null;
            });
            assertTrue(laptop.now(() -> laptop.cloud.handoffs().addressedHere()).isEmpty(), "its own ask isn't one for it");
            List<HandoffRequest> came = desk.now(() -> desk.cloud.handoffs().addressedHere());
            assertEquals(1, came.size(), "the desk reads the laptop's ask");
            assertEquals(LAPTOP, came.get(0).machine());
            assertEquals(URL, came.get(0).url());
            assertEquals("Portátil", came.get(0).name(), "named as the vault's list of computers names it");
            assertTrue(desk.now(() -> desk.cloud.handoffs().anyAsked()), "one listing says there is one");
            assertFalse(laptop.now(() -> laptop.cloud.handoffs().anyAsked()), "its own isn't one");
            assertTrue(dav.files.keySet().stream().noneMatch(p -> p.startsWith(Handoffs.DIR)), "never plain");
            laptop.now(() -> {
                laptop.cloud.handoffs().withdraw();
                return null;
            });
            assertTrue(desk.now(() -> desk.cloud.handoffs().addressedHere()).isEmpty(), "taken back: none");
        } finally {
            keysWere.forEach(app.unichat.settings.Settings.get()::set);
        }
    }

    @Test
    void anAskAddressedHereFromAComputerOfTheVaultIsRead() throws Exception {
        opened();
        Instant until = Instant.now().plus(Duration.ofMinutes(5));
        otherAsks(OTHER, ask(OTHER, HERE, URL, until));
        List<HandoffRequest> here = account.cloud().handoffs().addressedHere();
        assertEquals(1, here.size());
        assertEquals(URL, here.get(0).url());
        assertEquals(OTHER, here.get(0).machine());
        assertEquals("Escritorio", here.get(0).name(), "the vault's name of it, never what its file says");
    }

    /**
     * A call whose turn doesn't come in time (a long round, jobs before it) is {@link HandoffBox.Busy} and never runs
     * late: timed out by its caller but run anyway, the hand-over's listings piled up behind a round and every next one
     * timed out behind them, "the vault didn't answer" again and again (2026-12-31). Not open here: {@link HandoffBox.Closed}.
     */
    @Test
    void aCallWhoseTurnDoesntComeIsBusyAndNeverRunsLate() throws Exception {
        assertThrows(HandoffBox.Closed.class, () -> account.cloud().handoffs().anyAsked(), "not open here: nothing now");
        opened();
        java.util.concurrent.CountDownLatch holding = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.CountDownLatch release = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.atomic.AtomicInteger ran = new java.util.concurrent.atomic.AtomicInteger();
        CompletableFuture<Object> ahead = account.cloud().onWorker(dav -> {
            holding.countDown();
            try {
                release.await(); // a long job ahead of it
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return true;
        });
        holding.await();
        CompletableFuture<Object> late = account.cloud().onWorker(dav -> ran.incrementAndGet(), false, Duration.ZERO);
        Handoffs soon = new Handoffs(account.cloud(), java.time.InstantSource.system(), Duration.ZERO);
        CompletableFuture<Boolean> asked = CompletableFuture.supplyAsync(() -> {
            try {
                return soon.anyAsked();
            } catch (IOException e) {
                throw new java.util.concurrent.CompletionException(e);
            }
        });
        release.countDown();
        ahead.get();
        assertInstanceOf(HandoffBox.Busy.class, assertThrows(java.util.concurrent.ExecutionException.class, late::get).getCause());
        assertInstanceOf(HandoffBox.Busy.class, assertThrows(java.util.concurrent.ExecutionException.class, asked::get).getCause());
        assertEquals(0, ran.get(), "never run, its turn having come late");
        assertFalse(account.cloud().handoffs().anyAsked(), "with its turn in time, it reads as ever");
    }

    @Test
    void anyAskedIsOneListingOfAnotherComputersFile() throws Exception {
        opened();
        assertFalse(account.cloud().handoffs().anyAsked(), "none");
        account.cloud().handoffs().post(ask(HERE, OTHER, URL, Instant.now().plus(Duration.ofMinutes(5))));
        assertFalse(account.cloud().handoffs().anyAsked(), "only this computer's own");
        otherAsks(OTHER, ask(OTHER, LAPTOP, URL, Instant.now().plus(Duration.ofMinutes(5))));
        assertTrue(account.cloud().handoffs().anyAsked(), "another's, to whomever");
    }

    @Test
    void moreFilesThanComputersOrOneBiggerThanAnAskIsReadAsNone() throws Exception {
        opened();
        Instant until = Instant.now().plus(Duration.ofMinutes(5));
        account.sealed().mkdirs(Handoffs.DIR);
        account.sealed().put(Handoffs.path(OTHER), (new String(Handoffs.json(ask(OTHER, HERE, URL, until)), StandardCharsets.UTF_8)
                + " ".repeat(OwnFiles.MAX_BYTES)).getBytes(StandardCharsets.UTF_8));
        assertTrue(account.cloud().handoffs().addressedHere().isEmpty(), "bigger than any ask: not one");
        otherAsks(OTHER, ask(OTHER, HERE, URL, until));
        assertEquals(1, account.cloud().handoffs().addressedHere().size());
        for (int i = 0; i < OwnFiles.MAX; i++) {
            account.sealed().put(Handoffs.DIR + "/" + java.util.UUID.randomUUID() + ".json", new byte[] {1});
        }
        assertTrue(account.cloud().handoffs().addressedHere().isEmpty(), "more than a person's computers: none read");
    }

    @Test
    void anAskForAnotherComputerPastItsEndOrNotOfTheVaultIsNone() throws Exception {
        opened();
        account.anotherComputer(LAPTOP, "Portátil");
        Instant until = Instant.now().plus(Duration.ofMinutes(5));
        otherAsks(OTHER, ask(OTHER, LAPTOP, URL, until));
        assertTrue(account.cloud().handoffs().addressedHere().isEmpty(), "the laptop's, not this computer's");
        otherAsks(OTHER, ask(OTHER, HERE, URL, Instant.now().minusSeconds(1)));
        assertTrue(account.cloud().handoffs().addressedHere().isEmpty(), "over");
        String stranger = "9f8e7d6c-5b4a-4392-8170-6f5e4d3c2b1a";
        otherAsks(stranger, ask(stranger, HERE, URL, until));
        otherAsks(OTHER, ask(LAPTOP, HERE, URL, until));
        assertTrue(account.cloud().handoffs().addressedHere().isEmpty(), "a computer not in the vault, or a file under another's name");
    }

    @Test
    void onlyATelegramLoginTokenIsAnAsk() {
        Instant until = Instant.now().plus(Duration.ofMinutes(5));
        for (String url : List.of("https://example.com/?token=AAECAwQFBgcICQoLDA0ODxAR", "tg://login?token=short",
                URL + "&x=1", "tg://resolve?domain=AAECAwQFBgcICQoLDA0ODxAR", URL + "\n")) {
            assertNull(Handoffs.parse(OTHER, Handoffs.json(ask(OTHER, HERE, url, until))), url);
        }
        assertNull(Handoffs.parse(OTHER, Handoffs.json(new HandoffRequest(ASK, OTHER, "x", "whatsapp", HERE, URL, until))));
        assertNull(Handoffs.parse(OTHER, "{\"id\":1}".getBytes(StandardCharsets.UTF_8)));
        assertNull(Handoffs.parse(OTHER, "not json".getBytes(StandardCharsets.UTF_8)));
        assertNotNull(Handoffs.parse(OTHER, Handoffs.json(ask(OTHER, HERE, URL, until))));
        assertFalse(ask(OTHER, HERE, URL, until).toString().contains(URL), "the token is never in a log line");
    }

    @Test
    void nothingGoesNorComesWhileTheVaultIsntOpenHere() {
        Instant until = Instant.now().plus(Duration.ofMinutes(5));
        assertThrows(IOException.class, () -> account.cloud().handoffs().post(ask(HERE, OTHER, URL, until)));
        assertThrows(IOException.class, () -> account.cloud().handoffs().addressedHere());
        assertThrows(IOException.class, () -> account.cloud().handoffs().withdraw());
        assertThrows(IOException.class, () -> account.cloud().handoffs().anyAsked());
    }
}
