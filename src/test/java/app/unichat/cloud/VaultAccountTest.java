package app.unichat.cloud;

import app.unichat.api.CloudSync;

import app.unichat.api.VaultView;

import app.unichat.Present;
import app.unichat.settings.Settings;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Base64;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The account's own way in ({@link VaultSlot.Method#ACCOUNT}): being connected to the cloud account opens the vault on
 * any computer by itself, with nothing to type or keep; but not on one that declined it or was told to forget it, and a
 * removed computer comes back only when the person opens it there.
 */
class VaultAccountTest {
    private static final String DESK = "1b6a3f3e-0d1c-4c0e-9a51-6f2d7c1e2b44";
    private static final String LAPTOP = "2c7b4a4f-1e2d-4d1f-8b62-7a3e8d2f3c55";
    private static final String OTHER = "3d8c5b5a-2f3e-4e2a-9c73-8b4f9e3a4d66";

    @TempDir
    Path dir;
    private FakeDav cloud;
    private Map<String, String> portableWere;
    private Map<String, String> keysWere;
    private VaultComputer desk;
    private VaultComputer laptop;

    @BeforeEach
    void start() throws Exception {
        VaultParts.accountOpens = true;
        cloud = new FakeDav("u", "p");
        portableWere = Settings.get().portable();
        keysWere = VaultComputer.kept();
        desk = new VaultComputer(cloud, dir, DESK);
        laptop = new VaultComputer(cloud, dir, LAPTOP);
    }

    @AfterEach
    void stop() {
        cloud.close();
        Settings.get().replacePortable(portableWere, k -> false);
        keysWere.forEach(Settings.get()::set);
    }

    private Storage dav() {
        return new WebDav(cloud.url(), "u", "p");
    }

    private VaultView view(VaultComputer c) throws InterruptedException, java.util.concurrent.ExecutionException {
        return c.as(c.cloud.vault()::vaultView);
    }

    /** The vault key {@code c}'s own slot opens with the key it keeps. */
    private byte[] keyOf(VaultComputer c) throws java.io.IOException, VaultCrypto.Broken {
        Vault.Info info = Present.of(Vault.info(dav()));
        VaultSlot own = Present.of(Vault.slot(dav(), info, Present.of(c.get("cloud.machine"))));
        return own.unwrap(Base64.getDecoder().decode(c.get(VaultParts.KEY)));
    }

    @Test
    void aComputerConnectedToTheAccountOpensTheVaultByItself() throws Exception {
        desk.as(desk.cloud.vault()::createVault);
        assertEquals(CloudSync.VaultState.OPEN, desk.round().vault());
        assertEquals(CloudSync.VaultState.OPEN, laptop.round().vault(), "nothing to type: connected is enough");
        assertNotNull(laptop.get(VaultParts.ID), "it holds the vault from now on");
        assertArrayEquals(keyOf(desk), keyOf(laptop), "the same key");
        assertEquals(2, view(desk).computers().size(), "a computer of the vault, with a slot of its own");
    }

    @Test
    void aVaultMadeBeforeGetsTheAccountsWayInFromAComputerWhereItsOpen() throws Exception {
        Vault.Created made = Vault.create(dav(), DESK, "Escritorio");
        desk.madeHere(made);
        for (VaultSlot slot : Vault.slots(dav())) {
            if (slot.method() == VaultSlot.Method.ACCOUNT) Vault.removeSlot(dav(), slot.id()); // as vaults were before
        }
        assertEquals(CloudSync.VaultState.LOCKED, laptop.round().vault(), "nothing opens it yet");
        assertNull(laptop.get(VaultParts.ID));
        assertEquals(CloudSync.VaultState.OPEN, desk.round().vault());
        assertTrue(Vault.slots(dav()).stream().anyMatch(s -> s.method() == VaultSlot.Method.ACCOUNT), "written by the open computer");
        assertEquals(CloudSync.VaultState.OPEN, laptop.round().vault(), "then the other opens by itself");
    }

    @Test
    void aComputerThatDeclinedTheVaultStaysWithoutIt() throws Exception {
        desk.as(desk.cloud.vault()::createVault);
        laptop.as(() -> laptop.cloud.vault().declineVault(true));
        assertEquals(CloudSync.VaultState.DECLINED, laptop.round().vault());
        assertNull(laptop.get(VaultParts.ID));
    }

    @Test
    void aComputerToldToForgetItIsntBroughtBackByItselfButOpensWithTheAccount() throws Exception {
        desk.as(desk.cloud.vault()::createVault);
        assertEquals(CloudSync.VaultState.OPEN, laptop.round().vault());
        laptop.as(laptop.cloud.vault()::forgetHere);
        assertEquals(CloudSync.VaultState.LOCKED, laptop.round().vault(), "forgotten here: it stays so");
        assertEquals(CloudSync.VaultState.LOCKED, laptop.round().vault());
        assertTrue(view(laptop).ways().contains(VaultView.Way.ACCOUNT), "offered on the page");
        laptop.as(() -> laptop.cloud.vault().openVault(VaultView.Way.ACCOUNT, new char[0]));
        assertEquals(CloudSync.VaultState.OPEN, laptop.round().vault());
        assertNull(laptop.get(VaultParts.FORGOTTEN), "opened again: forgetting it is over");
    }

    @Test
    void aRemovedComputerStaysOutUntilTheAccountOpensItThere() throws Exception {
        desk.as(desk.cloud.vault()::createVault);
        assertEquals(CloudSync.VaultState.OPEN, laptop.round().vault());
        desk.as(() -> desk.cloud.vault().removeAndChangeKey(LAPTOP, Set.of(DESK)));
        assertEquals(CloudSync.VaultState.REMOVED, laptop.round().vault(), "never back by itself");
        assertTrue(view(laptop).ways().contains(VaultView.Way.ACCOUNT));
        laptop.as(() -> laptop.cloud.vault().openVault(VaultView.Way.ACCOUNT, new char[0]));
        assertEquals(CloudSync.VaultState.OPEN, laptop.round().vault(), "the person opened it there");
        assertArrayEquals(keyOf(desk), keyOf(laptop), "on the new key");
    }

    @Test
    void aChangeOfKeyKeepsTheAccountsWayInAndMakesNoCodeWhenThereWasNone() throws Exception {
        desk.as(desk.cloud.vault()::createVault);
        byte[] before = keyOf(desk);
        CloudSync.KeyChanged changed = desk.as(() -> desk.cloud.vault().rotateKey(Set.of(DESK)));
        assertNull(changed.code(), "no code to keep");
        assertEquals(Set.of(), changed.dropped(), "the account's way in isn't dropped");
        byte[] now = keyOf(desk);
        assertArrayEquals(now, Vault.openWithAccount(dav()), "it opens the new key");
        assertFalse(java.util.Arrays.equals(before, now), "a new key");
        assertEquals(1, Vault.slots(dav()).stream().filter(s -> s.method() == VaultSlot.Method.ACCOUNT).count(), "the old one went");
        VaultComputer other = new VaultComputer(cloud, dir, OTHER);
        assertEquals(CloudSync.VaultState.OPEN, other.round().vault(), "a new computer joins the new key by itself");
    }

    @Test
    void aComputerHoldingAVaultNeverSwitchesToAnotherByItself() throws Exception {
        desk.as(desk.cloud.vault()::createVault);
        assertEquals(CloudSync.VaultState.OPEN, laptop.round().vault());
        String held = laptop.get(VaultParts.ID);
        cloud.files.keySet().removeIf(p -> p.startsWith(Vault.ROOT + "/"));
        Vault.create(dav(), OTHER, "Otro"); // another vault put there, with the account's way in
        assertEquals(CloudSync.VaultState.LOCKED, laptop.round().vault(), "never left for another by itself");
        assertEquals(held, laptop.get(VaultParts.ID), "the one it holds is kept");
        assertEquals(1, Vault.computers(dav()).size(), "no slot of its in the other");
    }

    @Test
    void aJoinThatCantBeWrittenLeavesItLockedAndTheRoundGoesOn() throws Exception {
        desk.as(desk.cloud.vault()::createVault);
        cloud.failOnce.add(Vault.SLOTS + "/" + LAPTOP + ".json");
        CloudSync.Status s = laptop.round();
        assertEquals(CloudSync.VaultState.LOCKED, s.vault(), "not joined");
        assertNull(s.error(), "the round went on");
        assertNull(laptop.get(VaultParts.ID));
        assertEquals(CloudSync.VaultState.OPEN, laptop.round().vault(), "the next round joins");
    }

    @Test
    void anAccountSlotWhoseKeyIsntOneIsNoWayIn() throws Exception {
        desk.as(desk.cloud.vault()::createVault);
        for (VaultSlot slot : Vault.slots(dav())) {
            if (slot.method() != VaultSlot.Method.ACCOUNT) continue;
            String path = Vault.SLOTS + "/" + slot.id() + ".json";
            String json = new String(Present.of(cloud.files.get(path)), StandardCharsets.UTF_8);
            cloud.put(path, json.replace(slot.params().get("key").asText(), "c2hvcnQ=").getBytes(StandardCharsets.UTF_8));
        }
        assertNull(Vault.openWithAccount(dav()), "a key that isn't 32 bytes opens nothing");
        assertTrue(Vault.slots(dav()).stream().noneMatch(s -> s.method() == VaultSlot.Method.ACCOUNT), "and isn't a slot");
    }
}
