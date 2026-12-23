package app.unichat.service.pages;

import app.unichat.api.CloudSync;
import app.unichat.api.VaultView;
import app.unichat.cloud.VaultFixture;
import app.unichat.service.FakeSession;
import app.unichat.service.MockChatService;
import app.unichat.support.I18n;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Semaphore;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Ajustes → Nube → Bóveda as the core draws it, over an account in memory: making the vault, opening it on a new
 * computer or going on without it, a wrong secret, the states a vault can be in here, forgetting it, turning it off,
 * this computer's name; a step under way outlives a round, and a press on one the vault no longer fits is refused.
 */
class VaultPagesTest {
    private static final String PASSWORD = "una contraseña larga";
    private static final String LAPTOP = "2c7b4a4f-1e2d-4d1f-8b62-7a3e8d2f3c55";
    @TempDir
    Path dir;
    private VaultFixture account;
    private final CloudPage page = new CloudPage();
    /** Released each time the page says what it shows changed on its own (a read landed, a step ended). */
    private final Semaphore told = new Semaphore(0);
    private Context c;

    @BeforeEach
    void account() throws Exception {
        account = new VaultFixture(dir);
        c = window("w");
    }

    @AfterEach
    void close() throws Exception {
        account.close();
    }

    private Context window(String id) {
        Context any = Contexts.of(new MockChatService(), new FakeSession(account.cloud()), told::release);
        return new Context(any.svc(), id, any.place(), any.toast(), any.session(), any.later(), any.clock(), new Steps(), any.changed());
    }

    /** The page as {@code w}'s window sees it: its step, if one is under way, else the page. */
    private static Drawn drawn(CloudPage page, Context w) {
        Step step = w.steps().step(page.id());
        return step != null ? step.draw(w) : page.draw(w);
    }

    private Drawn draw() { return drawn(page, c); }

    private boolean says(Drawn d, String text) {
        return d.page().groups().stream().flatMap(g -> g.items().stream())
                .anyMatch(i -> i.label().contains(text) || i.help().contains(text));
    }

    private boolean says(String text) { return says(draw(), text); }

    /** Waits until {@code ready}, woken by each change the page tells (never by time). */
    private void until(BooleanSupplier ready) throws InterruptedException {
        while (!ready.getAsBoolean()) told.acquire();
    }

    private void waitFor(String text) throws InterruptedException {
        until(() -> says(text));
    }

    private void waitOpen() throws InterruptedException {
        waitFor(I18n.t("settings.vault.open"));
    }

    private void press(String id) throws ExecutionException, InterruptedException {
        var _ = draw().press(id, "").get();
    }

    private CloudSync.VaultState round() throws InterruptedException, ExecutionException {
        return account.cloud().syncNow().get().vault();
    }

    @Test
    void aNewComputerCanGoOnWithoutTheVault() throws Exception {
        String code = account.otherComputerMadeIt(null);
        waitFor(I18n.t("settings.vault.locked"));
        assertTrue(draw().has("vault.open.RECOVERY"), "offered next to opening it");
        press("vault.decline");
        until(() -> draw().has("vault.openIt"));
        assertFalse(draw().has("vault.decline"), "never asked again");
        assertEquals(CloudSync.VaultState.DECLINED, round());
        press("vault.openIt");
        assertTrue(says(I18n.t("settings.vault.declined")));
        draw().set("vault.open.RECOVERY.secret", code);
        press("vault.open.RECOVERY");
        waitOpen();
        assertEquals(CloudSync.VaultState.OPEN, round());
    }

    @Test
    void creatingOpensItWithNoCodeToKeep() throws Exception {
        until(() -> draw().has("vault.create"));
        press("vault.create");
        waitOpen();
        assertTrue(says(I18n.t("settings.vault.way.ACCOUNT")), "the connected account is its way in");
        assertFalse(draw().has("vault.code.notKept"), "nothing to keep");
        assertFalse(account.cloud().vault().vaultView().get().codeUnconfirmed());
    }

    @Test
    void aNewComputerOpensWithThePassword() throws Exception {
        account.otherComputerMadeIt(PASSWORD);
        waitFor(I18n.t("settings.vault.locked"));
        assertEquals(app.unichat.api.SettingsPages.Kind.SECRET, draw().item("vault.open.PASSWORD.secret").kind(), "typed unseen");
        draw().set("vault.open.PASSWORD.secret", PASSWORD);
        press("vault.open.PASSWORD");
        waitOpen();
        assertTrue(account.computers().containsKey(VaultFixture.HERE));
        assertEquals(CloudSync.VaultState.OPEN, round());
    }

    @Test
    void aWrongPasswordSaysSoAndChangesNothing() throws Exception {
        account.otherComputerMadeIt(PASSWORD);
        waitFor(I18n.t("settings.vault.locked"));
        Map<String, byte[]> before = account.files();
        draw().set("vault.open.PASSWORD.secret", "otra contraseña cualquiera");
        ExecutionException wrong = org.junit.jupiter.api.Assertions.assertThrows(ExecutionException.class,
                () -> draw().press("vault.open.PASSWORD", "").get());
        assertEquals(I18n.t("cloud.error.vaultWrongSecret"), app.unichat.Present.of(wrong.getCause()).getMessage());
        assertTrue(account.same(before), "nothing written");
        assertEquals(CloudSync.VaultState.LOCKED, round());
        press("vault.open.PASSWORD"); // what was typed went with the try: nothing to try again
        assertEquals(CloudSync.VaultState.LOCKED, round());
        draw().set("vault.open.PASSWORD.secret", PASSWORD); // at once
        press("vault.open.PASSWORD");
        waitOpen();
    }

    @Test
    void aNewComputerOpensWithTheRecoveryCode() throws Exception {
        String code = account.otherComputerMadeIt(PASSWORD);
        waitFor(I18n.t("settings.vault.locked"));
        draw().set("vault.open.RECOVERY.secret", code.toLowerCase(java.util.Locale.ROOT).replace('-', ' '));
        press("vault.open.RECOVERY");
        waitOpen();
        assertEquals(CloudSync.VaultState.OPEN, round());
    }

    @Test
    void aComputerRemovedFromTheVaultSaysSoAndOpensAgain() throws Exception {
        String code = account.otherComputerMadeIt(null);
        account.cloud().vault().openVault(VaultView.Way.RECOVERY, code.toCharArray()).get();
        account.cloud().syncNow().get();
        account.removeHere();
        assertEquals(CloudSync.VaultState.REMOVED, round());
        waitFor(I18n.t("settings.vault.removed"));
        assertFalse(draw().has("vault.decline"));
        draw().set("vault.open.RECOVERY.secret", code);
        press("vault.open.RECOVERY");
        waitOpen();
    }

    /** This computer opened the vault another made, with a password and a laptop besides. */
    private void openedWithOthers() throws Exception { // NOPMD: SignatureDeclareThrowsException, it passes on Vault.Exists, which only Exception names outside cloud
        String code = account.otherComputerMadeIt(PASSWORD);
        account.anotherComputer(LAPTOP, "Portátil");
        account.cloud().vault().openVault(VaultView.Way.RECOVERY, code.toCharArray()).get();
        assertEquals(CloudSync.VaultState.OPEN, round());
    }

    @Test
    void theComputersAreListedByNameAndThisOneCanBeRenamed() throws Exception {
        openedWithOthers();
        waitOpen();
        assertTrue(says("Escritorio") && says("Portátil") && says(I18n.t("settings.vault.computer.here", "")));
        assertTrue(says(I18n.t("settings.vault.computer.seen", "Portátil", "")), "and when first seen");
        press("vault.rename");
        assertEquals(I18n.t("settings.vault.renameField"), draw().item("rename.name").label());
        draw().set("rename.name", "Mesa de la cocina");
        press("rename.save");
        until(() -> says(I18n.t("settings.vault.thisComputer", "Mesa de la cocina")));
        assertEquals("Mesa de la cocina", account.computers().get(VaultFixture.HERE));
    }

    @Test
    void aComputersNameIsOneLineOf64() throws Exception {
        String late = "5f0e7d7c-4b5a-4a4c-9e95-0d6b1a5c6f88";
        openedWithOthers();
        account.anotherComputer(late, "<b>una</b>\nlínea\u202E" + "x".repeat(300));
        round();
        until(() -> draw().has("vault.computer." + late));
        String label = draw().item("vault.computer." + late).label();
        String name = label.contains(" · ") ? label.substring(0, label.indexOf(" · ")) : label;
        assertTrue(name.startsWith("<b>una</b> línea"), "text, as it came: " + name);
        assertFalse(name.contains("\n") || name.contains("\u202E"), "one line, no mark turning it around: " + name);
        assertEquals(65, name.codePointCount(0, name.length()), "64 and the ellipsis: " + name);
    }

    @Test
    void forgettingItHereAsksOnce() throws Exception {
        openedWithOthers();
        waitOpen();
        press("vault.forget");
        assertTrue(says(I18n.t("settings.vault.forgetHelp")));
        assertTrue(account.computers().containsKey(VaultFixture.HERE), "only once confirmed");
        press("vault.forgetYes");
        waitFor(I18n.t("settings.vault.locked"));
        assertFalse(account.computers().containsKey(VaultFixture.HERE));
    }

    @Test
    void forgettingTheOnlyComputerWarnsOnlyWhenNothingElseOpensIt() throws Exception {
        VaultView only = new VaultView(CloudSync.VaultState.OPEN, java.util.Set.of(VaultView.Way.RECOVERY),
                java.util.List.of(new VaultView.Computer(VaultFixture.HERE, "Escritorio", null, true, false, false, false)), true);
        assertTrue(VaultForgetStep.onlyKey(only));
        assertFalse(VaultForgetStep.onlyKey(new VaultView(only.state(), java.util.Set.of(VaultView.Way.RECOVERY, VaultView.Way.ACCOUNT),
                only.computers(), true)), "the connected account opens it again");
        assertFalse(VaultForgetStep.onlyKey(new VaultView(only.state(), only.ways(), only.computers(), false)), "the code kept");
        until(() -> draw().has("vault.create"));
        press("vault.create");
        waitOpen();
        press("vault.forget");
        assertFalse(draw().has("vault.forgetOnly"), "made here, the connected account opens it");
        press("vault.cancel");
        account.removeAccountWayIn(); // a vault made before there was one
        var _ = account.cloud().vault().newRecoveryCode().get(); // its code not confirmed kept
        CloudPage again = new CloudPage(); // the page opened again: the vault read afresh
        until(() -> drawn(again, c).has("vault.forget"));
        var _ = drawn(again, c).press("vault.forget", "").get();
        assertTrue(drawn(again, c).has("vault.forgetOnly"), "nothing else opens it: warned");
    }

    @Test
    void turningOffAsksTwice() throws Exception {
        openedWithOthers();
        waitOpen();
        press("vault.turnOff");
        assertTrue(says(I18n.t("settings.vault.turnOffAsk")) && !says(I18n.t("settings.vault.turnOffWhat")), "the first time, only whether");
        press("vault.next");
        assertTrue(says(I18n.t("settings.vault.turnOffWhat")));
        assertTrue(account.vaultThere(), "nor after the first yes");
        press("vault.cancel");
        waitOpen();
        assertTrue(account.vaultThere(), "cancelled: the vault as it was");

        press("vault.turnOff");
        press("vault.next");
        press("vault.yes");
        until(() -> draw().has("vault.create"));
        assertFalse(account.vaultThere(), "deleted from the account");
        assertEquals(CloudSync.VaultState.NONE, round());
    }

    @Test
    void turningOffThatFailsSaysSoAndTriesAgain() throws Exception {
        openedWithOthers();
        waitOpen();
        account.failOnce(app.unichat.cloud.CloudAccount.SETTINGS_FILE);
        press("vault.turnOff");
        press("vault.next");
        press("vault.yes");
        until(() -> says(I18n.t("settings.vault.turnOffFailed")) && draw().has("vault.retry"));
        assertTrue(account.vaultThere(), "the vault left as it was");
        press("vault.retry");
        until(() -> draw().has("vault.create"));
        assertFalse(account.vaultThere());
    }

    @Test
    void aVaultFolderThatWontGoIsStillOffAndSaysWhatsLeft() throws Exception {
        openedWithOthers();
        waitOpen();
        account.failVaultDeleteOnce();
        press("vault.turnOff");
        press("vault.next");
        press("vault.yes");
        until(() -> draw().has("vault.create") && says(I18n.t("cloud.error.vaultLeftovers")));
        assertFalse(says(I18n.t("settings.vault.turnOffFailed")), "never \"left as it was\"");
        assertEquals(CloudSync.VaultState.NONE, round());
        account.cloud().vault().vaultView().get();
        assertTrue(says(I18n.t("cloud.error.vaultLeftovers")), "a round drawing the page again keeps it");
    }

    @Test
    void aChangeNobodyVouchesForIsSaidAndAWayInStillOpensIt() throws Exception {
        String code = account.otherComputerMadeIt(null);
        account.cloud().vault().openVault(VaultView.Way.RECOVERY, code.toCharArray()).get();
        assertEquals(CloudSync.VaultState.OPEN, round());
        account.raiseGenerationByHand();
        assertEquals(CloudSync.VaultState.UNRECOGNIZED, round());
        waitFor(I18n.t("settings.vault.unrecognized"));
        assertFalse(draw().has("vault.decline"), "nothing to decline: it's this computer's vault");
        draw().set("vault.open.RECOVERY.secret", code);
        press("vault.open.RECOVERY");
        waitOpen();
        assertEquals(CloudSync.VaultState.OPEN, round());
    }

    @Test
    void aVaultFileGoneByHandSendsNothingUntilThePersonSaysAskedTwice() throws Exception {
        String code = account.otherComputerMadeIt(null);
        account.cloud().vault().openVault(VaultView.Way.RECOVERY, code.toCharArray()).get();
        assertEquals(CloudSync.VaultState.OPEN, round());
        account.deleteVaultFileByHand();
        assertEquals(CloudSync.VaultState.MISSING, round());
        waitFor(I18n.t("settings.vault.missing"));
        press("vault.leaveMissing");
        assertTrue(says(I18n.t("settings.vault.missingAsk")));
        press("vault.cancel");
        waitFor(I18n.t("settings.vault.missing"));
        assertEquals(CloudSync.VaultState.MISSING, round(), "cancelled: nothing changed");
        press("vault.leaveMissing");
        press("vault.next");
        assertTrue(says(I18n.t("settings.vault.missingWhat")));
        press("vault.yes");
        until(() -> draw().has("vault.create"));
        assertEquals(CloudSync.VaultState.NONE, round(), "back to plain, as the person said");
    }

    @Test
    void aLockedComputerOpensWithTheConnectedAccountWithNothingToType() throws Exception {
        account.otherComputerMadeIt(null);
        waitFor(I18n.t("settings.vault.locked"));
        assertTrue(says(I18n.t("settings.vault.open.help.ACCOUNT")), "said what opens it");
        press("vault.open.ACCOUNT");
        waitOpen();
        assertEquals(CloudSync.VaultState.OPEN, round());
    }

    @Test
    void aVaultThisComputerCantOpenIsDeletedAskedTwice() throws Exception {
        account.otherComputerMadeIt(null);
        waitFor(I18n.t("settings.vault.locked"));
        press("vault.deleteLocked");
        assertTrue(says(I18n.t("settings.vault.deleteLockedAsk")));
        press("vault.next");
        assertTrue(says(I18n.t("settings.vault.deleteLockedWhat")));
        assertTrue(account.vaultThere(), "nothing deleted before the second yes");
        press("vault.yes");
        until(() -> draw().has("vault.create"));
        assertFalse(account.vaultThere());
        assertEquals(CloudSync.VaultState.NONE, round());
    }

    /** Two windows: one asks "turn off?" a second time while the other turns it off; its step stays, its yes is refused. */
    @Test
    void aStepInOneWindowOutlivesARoundAndAStalePressIsRefused() throws Exception {
        openedWithOthers();
        waitOpen();
        Context w2 = window("w2");
        press("vault.turnOff");
        press("vault.next");
        var _ = drawn(page, w2).press("vault.turnOff", "").get();
        var _ = drawn(page, w2).press("vault.next", "").get();
        var _ = drawn(page, w2).press("vault.yes", "").get();
        until(() -> drawn(page, w2).has("vault.create"));
        assertEquals(CloudSync.VaultState.NONE, round());
        assertTrue(says(I18n.t("settings.vault.turnOffWhat")), "w's question still on screen after the round");
        ExecutionException stale = org.junit.jupiter.api.Assertions.assertThrows(ExecutionException.class,
                () -> draw().press("vault.yes", "").get());
        assertEquals(I18n.t("settings.vault.changed"), app.unichat.Present.of(stale.getCause()).getMessage());
        until(() -> draw().has("vault.create"));
    }

    @Test
    void aLateReadNeverDrawsOverAStepBegunSince() throws Exception {
        openedWithOthers();
        Runnable release = account.holdVaultReadOnce();
        CloudPage opened = new CloudPage();
        assertTrue(says(drawn(opened, c), I18n.t("settings.vault.reading")), "its first read, held");
        c.steps().begin(opened.id(), new VaultRenameStep(opened.id(), new VaultUse(account.cloud(), new VaultReads()), "Escritorio"));
        release.run();
        account.cloud().vault().vaultView().get(); // the worker is one: the held answer came before this one
        assertTrue(drawn(opened, c).has("rename.name"), "the step still there, not the page drawn over it");
        c.steps().end(opened.id());
        assertTrue(says(drawn(opened, c), I18n.t("settings.vault.open")), "the read landed: the page, once the step ended");
    }
}
