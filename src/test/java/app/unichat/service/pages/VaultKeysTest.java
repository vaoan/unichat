package app.unichat.service.pages;

import app.unichat.api.SettingsPages.Item;
import app.unichat.api.SettingsPages.Kind;
import app.unichat.cloud.CloudAccount;
import app.unichat.cloud.VaultFixture;
import app.unichat.support.I18n;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.ExecutionException;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The vault's keys and codes as the core draws them: a recovery code shown once and two of its groups asked back, a
 * password added, the key changed (alone or to take a computer out) with who gets it, a computer whose key changed
 * accepted only once the person says so, and what a change leaves to do.
 */
class VaultKeysTest extends VaultTestBase {
    private static final String LATE = "5f0e7d7c-4b5a-4a4c-9e95-0d6b1a5c6f88";

    /** "Crear bóveda", then "Hacer un código nuevo": its code as the step shows it. */
    private String createThenNewCode() throws ExecutionException, InterruptedException {
        until(() -> draw().has("vault.create"));
        press("vault.create");
        until(() -> draw().has("vault.newCode"));
        press("vault.newCode");
        return codeShown();
    }

    /** The code the step shows, once it does. */
    private String codeShown() throws InterruptedException {
        until(() -> draw().has("vault.code"));
        return draw().item("vault.code").value();
    }

    /** "Ya lo guardé", then the two groups asked typed from {@code code} (the first wrong unless {@code right}), checked. */
    private void typeGroups(String code, boolean right) throws ExecutionException, InterruptedException {
        press("vault.code.next");
        String[] groups = code.split("-");
        List<Integer> asked = draw().page().groups().stream().flatMap(g -> g.items().stream()).map(Item::id)
                .filter(id -> id.startsWith("vault.code.group.")).map(id -> app.unichat.Present.of(app.unichat.support.Numbers.intOf(id.substring("vault.code.group.".length()))))
                .toList();
        assertEquals(2, asked.size(), "two groups asked");
        draw().set("vault.code.group." + asked.get(0), right ? groups[asked.get(0) - 1].toLowerCase(java.util.Locale.ROOT) : "ZZZZ");
        draw().set("vault.code.group." + asked.get(1), groups[asked.get(1) - 1]);
        press("vault.code.check");
    }

    private boolean keyChanged(String machine) throws ExecutionException, InterruptedException {
        return account.cloud().vault().vaultView().get().computers().stream().filter(m -> m.machine().equals(machine))
                .findFirst().orElseThrow().keyChanged();
    }

    private String failure(String id) {
        ExecutionException e = assertThrows(ExecutionException.class, () -> draw().press(id, "").get());
        return app.unichat.Present.of(app.unichat.Present.of(e.getCause()).getMessage());
    }

    @Test
    void aNewCodeIsShownAndTwoGroupsAskedBack() throws Exception {
        String code = createThenNewCode();
        Item shown = draw().item("vault.code");
        assertEquals(Kind.CODE, shown.kind());
        assertEquals(I18n.t("settings.vault.code.file", code), shown.detail(), "what's saved and printed says what it is");
        assertEquals(1, account.computers().size(), "made, with this computer in it");

        typeGroups(code, false);
        assertTrue(says(I18n.t("settings.vault.code.wrongGroups")));
        assertTrue(account.cloud().vault().vaultView().get().codeUnconfirmed(), "not taken as kept");
        press("vault.code.showAgain");
        assertEquals(code, draw().item("vault.code").value(), "the same code shown again");
        typeGroups(code, true);
        waitOpen();
        assertFalse(draw().has("vault.code"), "gone once kept");
        assertFalse(account.cloud().vault().vaultView().get().codeUnconfirmed());
        until(() -> says(I18n.t("settings.vault.way.RECOVERY")));
    }

    /** A code's step wiped (its window went, or showed another page) holds nothing of the code any more. */
    @Test
    void aCodesStepWipedHoldsNothingOfIt() throws Exception {
        String code = createThenNewCode();
        Step step = app.unichat.Present.of(c.steps().step(page.id()));
        assertEquals(code, step.draw(c).item("vault.code").value());
        step.wipe();
        assertEquals("", step.draw(c).item("vault.code").value(), "nothing of it outlives the step");
    }

    @Test
    void aPasswordIsAddedTypedTwice() throws Exception {
        until(() -> draw().has("vault.create"));
        press("vault.create");
        until(() -> draw().has("vault.addPassword"));
        press("vault.addPassword");
        assertEquals(Kind.SECRET, draw().item("vault.password.field").kind());
        draw().set("vault.password.field", PASSWORD);
        draw().set("vault.password.again", "otra");
        assertEquals(I18n.t("settings.vault.password.differ"), failure("vault.password.add"));
        assertEquals("", draw().item("vault.password.field").value(), "never sent back, and gone with the try");
        draw().set("vault.password.field", PASSWORD);
        draw().set("vault.password.again", PASSWORD);
        press("vault.password.add");
        until(() -> says(I18n.t("settings.vault.way.PASSWORD")) && !draw().has("vault.addPassword"));
        assertTrue(account.ways().contains("PASSWORD"), "a way in: " + account.ways());
    }

    @Test
    void theGroupsAskedAreTheCoresAndTwoDifferent() {
        assertArrayEquals(new int[] {3, 6}, CodeStep.groups(8, new Drawn(2, 2, 5)), "a group drawn twice is drawn again; in order");
    }

    @Test
    void stoppingBeforeTheGroupsSaysTheCodeMustBeKeptAndOffersANewOne() throws Exception {
        String first = createThenNewCode();
        press("vault.cancel");
        until(() -> draw().has("vault.code.notKept"));
        press("vault.newCode");
        String second = codeShown();
        assertNotEquals(first, second, "a new code");
        typeGroups(second, true);
        until(() -> !draw().has("vault.code.notKept") && draw().has("vault.newCode"));
    }

    @Test
    void aCodeThatCouldntBeNotedAsKeptSaysSo() throws Exception {
        String code = createThenNewCode();
        CloudAccount.forget(); // the account gone meanwhile: nothing can be noted
        press("vault.code.next");
        typeAsked(code);
        assertTrue(failure("vault.code.check").startsWith(I18n.t("settings.vault.code.keptFailed", "").substring(0, 20)));
        assertFalse(says(I18n.t("settings.vault.code.keptLine")));
    }

    /** The groups asked, typed right, on the step as it is. */
    private void typeAsked(String code) {
        String[] groups = code.split("-");
        draw().page().groups().stream().flatMap(g -> g.items().stream()).map(Item::id).filter(id -> id.startsWith("vault.code.group."))
                .toList().forEach(id -> draw().set(id, groups[app.unichat.Present.of(app.unichat.support.Numbers.intOf(id.substring("vault.code.group.".length()))) - 1]));
    }

    @Test
    void computersAreListedAndOneCanBeRemoved() throws Exception {
        openedWithOthers();
        waitOpen();
        assertEquals(I18n.t("settings.vault.computer.removeOf", "Portátil"), draw().item("vault.computer." + LAPTOP + ".remove").a11y());
        assertFalse(draw().has("vault.computer." + VaultFixture.HERE + ".remove"), "this one goes with \"forget it here\"");
        press("vault.computer." + LAPTOP + ".remove");
        until(() -> says(I18n.t("settings.vault.change.receive")));
        assertTrue(says("Escritorio") && says(I18n.t("settings.vault.change.removing", "Portátil")), "who gets the new key, and who not");
        assertTrue(account.computers().containsKey(LAPTOP), "nothing before it's confirmed");
        press("vault.change.go");
        codeShown();
        assertEquals(Set.of(VaultFixture.HERE, VaultFixture.OTHER), account.computers().keySet());
        assertTrue(says(I18n.t("settings.vault.change.dropped", I18n.t("settings.vault.way.PASSWORD"))));
        assertEquals(I18n.t("settings.vault.change.addAgainOf", I18n.t("settings.vault.way.PASSWORD")), draw().item("vault.change.addAgain").a11y());
        press("vault.change.addAgain");
        assertTrue(draw().has("vault.password.field") && says(I18n.t("settings.vault.password.help")), "the password asked again");
    }

    @Test
    void aComputerWhoseKeyChangedGetsNothingUntilThePersonSaysItsTheirs() throws Exception {
        openedWithOthers();
        account.anotherComputer(VaultFixture.OTHER, "Escritorio"); // set up again: another key under the same machine
        round();
        waitFor(I18n.t("settings.vault.change.keyChanged", "Escritorio"));
        press("vault.changeKey");
        waitFor(I18n.t("settings.vault.change.refused", "Escritorio"));
        press("vault.change.go");
        codeShown();
        assertTrue(says(I18n.t("settings.vault.change.refusedAfter", "Escritorio")));
        assertTrue(keyChanged(VaultFixture.OTHER), "still refused");
        press("vault.change.done");
        until(() -> draw().has("vault.changeKey"));
    }

    @Test
    void aComputerWhoseKeyChangedIsAcceptedOnlyOnceThePersonSaysItsTheirs() throws Exception {
        openedWithOthers();
        account.anotherComputer(VaultFixture.OTHER, "Escritorio");
        round();
        waitFor(I18n.t("settings.vault.change.keyChanged", "Escritorio"));
        String accept = "vault.computer." + VaultFixture.OTHER + ".accept";
        assertEquals(I18n.t("settings.vault.change.acceptOf", "Escritorio"), draw().item(accept).a11y());
        press(accept);
        assertTrue(says(I18n.t("settings.vault.change.acceptAsk", "Escritorio")));
        press("vault.cancel");
        assertTrue(keyChanged(VaultFixture.OTHER), "nothing without a yes");
        press(accept);
        press("vault.accept.yes");
        until(() -> !says(I18n.t("settings.vault.change.keyChanged", "Escritorio")) && draw().has("vault.changeKey"));
        assertFalse(keyChanged(VaultFixture.OTHER), "accepted");
        press("vault.changeKey");
        waitFor(I18n.t("settings.vault.change.receive"));
        assertFalse(says(I18n.t("settings.vault.change.refused", "Escritorio")), "it gets the new key");
        press("vault.change.go");
        codeShown();
        assertFalse(says(I18n.t("settings.vault.change.refusedAfter", "Escritorio")));
    }

    @Test
    void aChangedKeyAcceptedInTheConfirmationGetsTheNewKey() throws Exception {
        openedWithOthers();
        account.anotherComputer(VaultFixture.OTHER, "Escritorio");
        round();
        waitOpen();
        press("vault.changeKey");
        waitFor(I18n.t("settings.vault.change.refused", "Escritorio"));
        press("vault.computer." + VaultFixture.OTHER + ".accept");
        press("vault.accept.yes");
        assertTrue(says(I18n.t("settings.vault.change.accepted", "Escritorio")), "back in the change, accepted");
        press("vault.change.go");
        codeShown();
        assertFalse(says(I18n.t("settings.vault.change.refusedAfter", "Escritorio")), "not refused");
        assertTrue(account.offeredTheKey(VaultFixture.OTHER), "offered the new key: it opens on its next round");
    }

    @Test
    void aNewCodeThatCouldntBeNotedAsKeptAfterAChangeSaysSo() throws Exception {
        openedWithOthers();
        waitOpen();
        press("vault.changeKey");
        waitFor(I18n.t("settings.vault.change.receive"));
        press("vault.change.go");
        String code = codeShown();
        CloudAccount.forget();
        press("vault.code.next");
        typeAsked(code);
        assertTrue(failure("vault.code.check").startsWith(I18n.t("settings.vault.code.keptFailed", "").substring(0, 20)));
        assertFalse(says(I18n.t("settings.vault.code.keptLine")));
    }

    @Test
    void aCodeKeptAfterAChangeSaysSoAndTheChangeEnds() throws Exception {
        openedWithOthers();
        waitOpen();
        press("vault.changeKey");
        waitFor(I18n.t("settings.vault.change.receive"));
        press("vault.change.go");
        String code = codeShown();
        assertFalse(draw().has("vault.cancel"), "done is the way out: the key already changed");
        typeGroups(code, true);
        assertTrue(says(I18n.t("settings.vault.code.keptLine")));
        assertFalse(account.cloud().vault().vaultView().get().codeUnconfirmed());
        press("vault.change.done");
        until(() -> draw().has("vault.changeKey") && !draw().has("vault.code.notKept"));
    }

    @Test
    void aComputerAddedAfterThePageWasDrawnShowsUpFlaggedInTheConfirmation() throws Exception {
        openedWithOthers();
        waitOpen();
        account.anotherComputer(LATE, "Tardío"); // while the page shows: no round has seen it
        assertFalse(says("Tardío"), "not drawn yet");
        press("vault.changeKey");
        waitFor(I18n.t("settings.vault.change.unseen", "Tardío"));
        press("vault.change.go");
        codeShown();
        assertFalse(says(I18n.t("settings.vault.change.refusedAfter", "Tardío")), "listed and confirmed: it gets the key");
    }

    @Test
    void aComputerAppearingBetweenConfirmingAndChangingGetsNothingAndIsNamed() throws Exception {
        openedWithOthers();
        waitOpen();
        press("vault.changeKey");
        waitFor(I18n.t("settings.vault.change.receive"));
        account.anotherComputer(LATE, "Tardío"); // after the list was shown
        press("vault.change.go");
        codeShown();
        assertTrue(says(I18n.t("settings.vault.change.refusedAfter", "Tardío")));
        assertFalse(says(I18n.t("settings.vault.change.refusedAfter", "Portátil")), "the ones listed got it");
    }

    @Test
    void aComputersNameInTheChangeIsOneLineOf64() throws Exception {
        openedWithOthers();
        account.anotherComputer(LATE, "<b>una</b>\nlínea" + "x".repeat(300));
        round();
        waitOpen();
        press("vault.changeKey");
        waitFor(I18n.t("settings.vault.change.receive"));
        String line = draw().item("vault.change." + LATE).label();
        assertFalse(line.contains("\n"), "one line");
        assertFalse(line.contains("x".repeat(100)), "cut to 64: " + line);
    }

    /** Draws the numbers given, in order: which groups are asked is the point, not chance. */
    private static final class Drawn extends Random {
        private static final long serialVersionUID = 1L;
        private final int[] next;
        private int i;

        @SuppressFBWarnings(value = "PREDICTABLE_RANDOM", justification = "a test's draws, given in order")
        Drawn(int... next) { this.next = next.clone(); }

        @Override public int nextInt(int bound) { return next[i++]; }
    }
}
