package app.unichat.cloud;

import app.unichat.api.CloudSync;

import app.unichat.api.VaultView;

import app.unichat.api.Computer;

import app.unichat.Present;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import static app.unichat.cloud.VaultFixture.HERE;
import static app.unichat.cloud.VaultFixture.OTHER;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Each computer's file in the vault: this one writes what's signed in on it, sealed, again only when it changes or an
 * hour went by; the others' are read with their names, only for computers still in the vault, and one that doesn't open
 * is skipped and named. Nothing of it while the vault isn't open here.
 */
class ComputersTest {
    private static final String LAPTOP = "2c7b4a4f-1e2d-4d1f-8b62-7a3e8d2f3c55";
    private static final Computer.Signed WHATSAPP = new Computer.Signed("whatsapp", "Personal", true);
    private static final Computer.Signed GMESSAGES = new Computer.Signed("gmessages", "+57 300 000 0000", false);
    private static final String OWN = Computers.DIR + "/" + HERE + ".json";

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

    /** This computer opened the vault another computer made, and ran a round. */
    private CloudSync.Status openedHere() throws Exception { // NOPMD: SignatureDeclareThrowsException, Vault.Exists among them
        String code = account.otherComputerMadeIt(null);
        account.openHere(code);
        return account.cloud().syncNow().get();
    }

    @Test
    void thisComputerWritesItsOwnFileSealedWithItsNetworksAndNoSecrets() throws Exception {
        account.signedHere(List.of(WHATSAPP, GMESSAGES));
        assertNull(openedHere().error());
        Map<String, byte[]> files = account.files();
        assertFalse(files.containsKey(OWN), "never plain");
        assertNotNull(files.get(Vault.ROOT + "/Computers/" + HERE + ".json"), "under the vault");
        byte[] opened = Present.of(account.sealed().get(OWN));
        Computer mine = Present.of(Computers.parse(HERE, opened));
        assertEquals(VaultActions.computerName(), mine.name());
        assertEquals(List.of(WHATSAPP, GMESSAGES), mine.signed());
        assertNotNull(mine.seen());
        Set<String> fields = new TreeSet<>();
        collect(new ObjectMapper().readTree(opened), fields);
        assertEquals(Set.of("machine", "name", "seen", "signed", "network", "account", "working"), fields, "nothing but these");
        assertTrue(account.cloud().computers().isEmpty(), "this computer isn't one of the others");
    }

    private static void collect(JsonNode n, Set<String> fields) {
        n.properties().forEach(e -> {
            fields.add(e.getKey());
            collect(e.getValue(), fields);
        });
        if (n.isArray()) n.forEach(c -> collect(c, fields));
    }

    @Test
    void unchangedItIsWrittenAgainOnlyOnceAnHour() throws Exception {
        account.otherComputerMadeIt(null);
        List<Computer.Signed> here = new ArrayList<>(List.of(WHATSAPP));
        Computers computers = new Computers(() -> List.copyOf(here));
        Instant t0 = Instant.parse("2026-12-01T10:00:00Z");
        computers.sync(account.sealed(), account.plain(), t0);
        computers.sync(account.sealed(), account.plain(), t0.plus(Duration.ofMinutes(10)));
        assertEquals(1, puts(), "unchanged: once");
        assertEquals(t0, Present.of(Computers.parse(HERE, Present.of(account.sealed().get(OWN)))).seen());
        computers.sync(account.sealed(), account.plain(), t0.plus(Computers.SEEN_EVERY));
        assertEquals(2, puts(), "an hour later: again, to say it's still there");
        here.add(GMESSAGES);
        computers.sync(account.sealed(), account.plain(), t0.plus(Computers.SEEN_EVERY).plusSeconds(60));
        assertEquals(3, puts(), "a change: at once");
        assertEquals(List.of(WHATSAPP, GMESSAGES), Present.of(Computers.parse(HERE, Present.of(account.sealed().get(OWN)))).signed());
    }

    @Test
    void nothingSignedInBeforeTheAccountsLoadNeverWritesOverTheFile() throws Exception {
        account.otherComputerMadeIt(null);
        List<Computer.Signed> here = new ArrayList<>();
        Computers computers = new Computers(() -> List.copyOf(here));
        Instant t0 = Instant.parse("2026-12-01T10:00:00Z");
        computers.sync(account.sealed(), account.plain(), t0); // just started: the service hasn't loaded its accounts
        assertEquals(0, puts(), "an empty list first thing is no news: the file from before stays");
        here.add(WHATSAPP);
        computers.sync(account.sealed(), account.plain(), t0.plusSeconds(60));
        assertEquals(List.of(WHATSAPP), Present.of(Computers.parse(HERE, Present.of(account.sealed().get(OWN)))).signed());
        here.clear();
        computers.sync(account.sealed(), account.plain(), t0.plusSeconds(120));
        assertEquals(List.of(), Present.of(Computers.parse(HERE, Present.of(account.sealed().get(OWN)))).signed(),
                "signed out after that: said");
    }

    private long puts() {
        return account.requests().stream().filter(("PUT " + Vault.ROOT + "/Computers/" + HERE + ".json")::equals).count();
    }

    @Test
    void telegramsLoginIdTravelsWithItsAccountAndOnlyOfItsShape() throws Exception {
        Computer.Signed telegram = new Computer.Signed("telegram", "@ana", true, "777");
        account.signedHere(List.of(telegram, WHATSAPP));
        assertNull(openedHere().error());
        Computer mine = Present.of(Computers.parse(HERE, Present.of(account.sealed().get(OWN))));
        assertEquals(List.of(telegram, WHATSAPP), mine.signed(), "its id kept, none for the others");
        byte[] odd = Computers.json(new Computer(HERE, "x", Instant.parse("2026-12-01T09:00:00Z"),
                List.of(new Computer.Signed("telegram", "@ana", true, "7 7\n" + "x".repeat(80)))));
        assertNull(Present.of(Computers.parse(HERE, odd)).signed().get(0).id(), "not a login id: none");
    }

    @Test
    void othersAreReadWithTheirNames() throws Exception {
        String code = account.otherComputerMadeIt(null);
        account.anotherComputer(OTHER, "Portátil");
        account.computerFile(OTHER, "Portátil", List.of(GMESSAGES));
        account.openHere(code);
        assertNull(account.cloud().syncNow().get().error());
        List<Computer> others = account.cloud().computers();
        assertEquals(1, others.size(), others.toString());
        assertEquals(new Computer(OTHER, "Portátil", Instant.parse("2026-12-01T09:00:00Z"), List.of(GMESSAGES)), others.get(0));
    }

    @Test
    void aComputerRemovedFromTheVaultIsNotListed() throws Exception {
        String code = account.otherComputerMadeIt(null);
        account.computerFile(OTHER, "Escritorio", List.of(GMESSAGES));
        account.openHere(code);
        account.cloud().syncNow().get();
        assertEquals(1, account.cloud().computers().size(), "listed while it's in the vault");
        account.removeComputer(OTHER);
        assertNull(account.cloud().syncNow().get().error());
        assertTrue(account.cloud().computers().isEmpty(), "its file is still there, its way in isn't");
    }

    @Test
    void aFileThatDoesntOpenIsSkippedAndNamed() throws Exception {
        String code = account.otherComputerMadeIt(null);
        account.anotherComputer(OTHER, "Portátil");
        account.anotherComputer(LAPTOP, "Oficina");
        account.computerFile(LAPTOP, "Oficina", List.of(WHATSAPP));
        account.damageComputerFile(OTHER);
        account.openHere(code);
        CloudSync.Status s = account.cloud().syncNow().get();
        assertNull(s.error(), "the round goes on");
        assertEquals(List.of(LAPTOP), account.cloud().computers().stream().map(Computer::machine).toList());
        assertEquals(Map.of(OTHER, "Portátil"), Present.of(s.vaultNotice()).computersDamaged(), "named: " + s.vaultNotice());
    }

    @Test
    void aNameFromTheAccountIsOnePlainLine() throws Exception {
        String code = account.otherComputerMadeIt(null);
        String raw = "A\u202eb\nc" + "x".repeat(100);
        account.computerFile(OTHER, raw, List.of(new Computer.Signed("whatsapp", "Mi\ncuenta\u200f", true)));
        account.openHere(code);
        account.cloud().syncNow().get();
        Computer other = account.cloud().computers().get(0);
        assertEquals(VaultView.label(raw), other.name());
        assertFalse(other.name().contains("\n") || other.name().contains("\u202e"));
        assertEquals(VaultView.label("Mi\ncuenta\u200f"), other.signed().get(0).account(), "an account's label too");
    }

    @Test
    void onlyNamesOfOursBecomeFiles() throws Exception {
        account.otherComputerMadeIt(null);
        account.computerFile(OTHER, "Escritorio", List.of());
        List<String> read = new ArrayList<>();
        Storage sealed = new Through(account.sealed()) {
            @Override public List<String> list(String folder) {
                return List.of("../x.json", "notauuid.json", OTHER + ".txt", OTHER.toUpperCase(java.util.Locale.ROOT) + ".json", "",
                    LAPTOP + ".json", OTHER + ".json");
            }

            @Override public byte @Nullable [] get(String path) throws IOException {
                read.add(path);
                return super.get(path);
            }
        };
        Computers computers = new Computers(List::of);
        computers.sync(sealed, account.plain(), Instant.parse("2026-12-01T10:00:00Z"));
        assertEquals(List.of(Computers.DIR + "/" + OTHER + ".json"), read, "only a computer of the vault's, by its id");
        assertEquals(List.of(OTHER), computers.others().stream().map(Computer::machine).toList());
    }

    @Test
    void notOpenNothingIsWrittenOrRead() throws Exception {
        account.signedHere(List.of(WHATSAPP));
        assertEquals(CloudSync.VaultState.NONE, account.cloud().syncNow().get().vault());
        assertTrue(account.requests().stream().noneMatch(r -> r.contains("Computers")), "none: " + account.requests());
        String code = account.otherComputerMadeIt(null);
        account.computerFile(OTHER, "Escritorio", List.of(GMESSAGES));
        int before = account.requests().size();
        assertEquals(CloudSync.VaultState.LOCKED, account.cloud().syncNow().get().vault());
        assertTrue(account.requests().subList(before, account.requests().size()).stream().noneMatch(r -> r.contains("Computers")),
            "locked: " + account.requests());
        assertTrue(account.cloud().computers().isEmpty());
        account.openHere(code);
        account.cloud().syncNow().get();
        assertEquals(1, account.cloud().computers().size());
        account.cloud().vault().forgetHere().get();
        assertEquals(CloudSync.VaultState.LOCKED, account.cloud().syncNow().get().vault());
        assertTrue(account.cloud().computers().isEmpty(), "what was read while open goes with it");
    }
}
