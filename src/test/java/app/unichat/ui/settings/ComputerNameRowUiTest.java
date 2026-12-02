package app.unichat.ui.settings;

import app.unichat.cloud.VaultFixture;
import app.unichat.support.I18n;
import app.unichat.ui.FxWait;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.TextInputControl;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** "Este equipo: <nombre> · Cambiar nombre" on the open vault's page: changed by keyboard, Esc leaves it, a save waits. */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class ComputerNameRowUiTest extends VaultPageTestBase {
    @Test
    void thisComputersNameCanBeChangedByKeyboard() throws Exception {
        String code = account.otherComputerMadeIt(null);
        account.openHere(code);
        String was = account.computers().get(VaultFixture.HERE);
        page();
        waitFor(I18n.t("settings.vault.thisComputer", was));
        long written = account.slotWrites(VaultFixture.HERE);
        tabTo(I18n.t("settings.vault.rename"));
        press(javafx.scene.input.KeyCode.ENTER);
        TextInputControl name = FxWait.fx(() -> field(I18n.t("settings.vault.renameField")));
        assertEquals(name, FxWait.fx(() -> root().getScene().getFocusOwner()), "the field takes the keys at once");
        FxWait.onFx(() -> name.setText("Casa"));
        press(javafx.scene.input.KeyCode.ENTER);
        waitFor(I18n.t("settings.vault.thisComputer", "Casa"));
        assertEquals("Casa", account.computers().get(VaultFixture.HERE));
        assertEquals(written + 1, account.slotWrites(VaultFixture.HERE), "renamed once");

        tabTo(I18n.t("settings.vault.rename"));
        press(javafx.scene.input.KeyCode.ENTER);
        FxWait.onFx(() -> field(I18n.t("settings.vault.renameField")).setText("Otra"));
        press(javafx.scene.input.KeyCode.ESCAPE);
        FxWait.until("the name shown again", () -> hasButton(I18n.t("settings.vault.rename")));
        assertTrue(FxWait.fx(() -> says(I18n.t("settings.vault.thisComputer", "Casa"))), "left as it was");
        account.vaultJobsDone();
        assertEquals(written + 1, account.slotWrites(VaultFixture.HERE), "nothing written");
        assertEquals("Casa", account.computers().get(VaultFixture.HERE));
    }

    @Test
    void whileTheNameIsSavedCancelWaitsAndAFailureIsToldOnTheField() throws Exception {
        String code = account.otherComputerMadeIt(null);
        account.openHere(code);
        page();
        waitFor(I18n.t("settings.vault.thisComputer", account.computers().get(VaultFixture.HERE)));
        tabTo(I18n.t("settings.vault.rename"));
        press(javafx.scene.input.KeyCode.ENTER);
        TextInputControl name = FxWait.fx(() -> field(I18n.t("settings.vault.renameField")));
        Button cancel = FxWait.fx(() -> showing().stream().filter(n -> n instanceof Button b && I18n.t("folders.dialog.cancel").equals(b.getText()))
                .map(n -> (Button) n).findFirst().orElseThrow());
        Runnable release = account.holdVaultReadOnce();
        try {
            FxWait.onFx(() -> name.setText("Casa"));
            press(javafx.scene.input.KeyCode.ENTER);
            assertTrue(FxWait.fx(cancel::isDisabled), "Cancel can't leave a save half seen");
        } finally {
            release.run();
        }
        waitFor(I18n.t("settings.vault.thisComputer", "Casa"));

        tabTo(I18n.t("settings.vault.rename"));
        press(javafx.scene.input.KeyCode.ENTER);
        TextInputControl again = FxWait.fx(() -> field(I18n.t("settings.vault.renameField")));
        FxWait.onFx(() -> again.setText("   "));
        press(javafx.scene.input.KeyCode.ENTER);
        String why = I18n.t("cloud.error.computerNameEmpty");
        FxWait.until("the failure said", () -> why.equals(again.getAccessibleHelp()));
        assertFalse(FxWait.fx(() -> showing().stream().filter(n -> n instanceof Button b && I18n.t("folders.dialog.cancel").equals(b.getText()))
                .anyMatch(Node::isDisabled)), "and Cancel back");
        FxWait.onFx(() -> again.setText("Casa 2"));
        press(javafx.scene.input.KeyCode.ENTER);
        waitFor(I18n.t("settings.vault.thisComputer", "Casa 2"));
    }
}
