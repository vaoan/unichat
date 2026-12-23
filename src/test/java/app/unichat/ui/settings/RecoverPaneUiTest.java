package app.unichat.ui.settings;

import app.unichat.api.Preferences;
import app.unichat.api.CloudService;
import app.unichat.api.CloudSync;

import app.unichat.cloud.CloudAccount;
import app.unichat.cloud.VaultFixture;
import app.unichat.model.Network;
import app.unichat.service.BridgeDemo;
import app.unichat.service.SignInOutcome;
import app.unichat.settings.Settings;
import app.unichat.support.I18n;
import app.unichat.ui.FxWait;
import app.unichat.ui.Theme;
import javafx.event.Event;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.Control;
import javafx.scene.control.Labeled;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextInputControl;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.jspecify.annotations.Nullable;

import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** "Recuperar desde la nube" on a fresh Unichat: connect the cloud, open the vault, and what it carries is here. */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class RecoverPaneUiTest extends VaultPageTestBase {
    private static final String TEXT_FILE = "0a1b2c3d4e5f 2026-11.jsonl";
    private static final String TEXT = "{\"body\":\"nos vemos el lunes\"}\n";
    private static final String FAVOURITE = "{\"chats\":{\"telegram:42\":{\"favorite\":true}}}";
    private static final String PINS = "{\"!familia:demo\":[\"$fijado\"]}";
    private static final String PASSWORD_FIELD = "settings.vault.open.field.PASSWORD";
    private final List<String> toasts = new CopyOnWriteArrayList<>();
    private final BridgeDemo svc = new BridgeDemo();
    private final List<Network> again = new CopyOnWriteArrayList<>();

    @AfterEach
    void stopService() {
        svc.stop();
    }

    /** The pane alone in a window, as Ajustes → Cuentas shows it. */
    private void recover() throws InterruptedException {
        CloudPage.use(account.cloud());
        stage = FxWait.fx(() -> {
            Stage s = new Stage();
            s.setOpacity(0);
            Scene scene = new Scene(new ScrollPane(new VBox(recoverPane())), 720, 900);
            Theme.register(scene);
            s.setScene(scene);
            s.show();
            return s;
        });
    }

    private RecoverPane recoverPane() {
        RecoverPane p = new RecoverPane(account.cloud(), svc, toasts::add);
        p.onSignInAgain(again::add);
        return p;
    }

    /** The account's address, login and a secret typed in "Otro (WebDAV)", then "Conectar". */
    private void connect(String secret) throws InterruptedException {
        FxWait.until("the connect form", () -> hasButton(I18n.t("settings.cloud.service.OTHER")));
        click(I18n.t("settings.cloud.service.OTHER"));
        type(I18n.t("settings.cloud.url"), account.url());
        type(I18n.t("settings.cloud.user"), "u");
        type(I18n.t("settings.cloud.secret"), secret);
        click(I18n.t("settings.cloud.connect"));
    }

    private boolean hasField(String accessible) {
        return showing().stream().anyMatch(n -> n instanceof TextInputControl t && accessible.equals(t.getAccessibleText()));
    }

    private void enter(Node at) throws InterruptedException {
        FxWait.onFx(() -> Event.fireEvent(at, new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.ENTER, false, false, false, false)));
    }

    /** The password typed in the vault's form and sent with Enter. */
    private void openWith(String password) throws InterruptedException {
        FxWait.until("the vault's form", () -> hasField(I18n.t(PASSWORD_FIELD)));
        // Found, typed in and entered in one turn: the page may draw its form again between turns, and keys sent to the
        // form it replaced reach nothing.
        FxWait.onFx(() -> {
            TextInputControl field = field(I18n.t(PASSWORD_FIELD));
            field.setText(password);
            Event.fireEvent(field, new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.ENTER, false, false, false, false));
        });
    }

    @Test
    void aFreshComputerConnectsOpensTheVaultAndGetsEverything() throws Exception {
        account.notConnected();
        account.otherComputerMadeIt(PASSWORD);
        account.otherSent(Map.of("ui.theme", "DARK"), FAVOURITE, PINS, TEXT_FILE, TEXT);
        recover();
        connect("p");
        openWith(PASSWORD);
        FxWait.until("the vault open here", () -> account.cloud().status().vault() == CloudSync.VaultState.OPEN);
        waitFor(I18n.t("recover.applied"));
        assertEquals("DARK", Settings.get().getString("ui.theme"), "the other computer's theme");
        assertTrue(account.preferencesAdopted().stream().anyMatch(p -> p.contains("telegram:42") && p.contains("favorite")),
            account.preferencesAdopted().toString());
        assertTrue(account.pinsAdopted().contains(PINS), account.pinsAdopted().toString());
        assertEquals(TEXT, Files.readString(account.data().resolve("texts").resolve(VaultFixture.OTHER).resolve(TEXT_FILE)));
        for (String part : List.of("settings", "ai", "texts", "secrets", "pinned", "transcripts", "sessions")) {
            assertTrue(FxWait.fx(() -> says(I18n.t("recover.part." + part))), "it says " + part + " came");
        }
        assertFalse(FxWait.fx(() -> says(I18n.t("recover.noVault"))));
        assertFalse(FxWait.fx(() -> hasButton(I18n.t("sharedSignIn.again"))), "nothing signed in by itself yet");
        svc.outcomes = List.of(new SignInOutcome(Network.X, "99", SignInOutcome.State.FAILED, null));
        FxWait.onFx(() -> ((RecoverPane) root().lookup(".recover-pane")).refresh()); // as Ajustes → Cuentas tells it
        click(I18n.t("sharedSignIn.again"));
        assertEquals(List.of(Network.X), again, "that network's login");
        assertTrue(toasts.contains(I18n.t("settings.cloud.connected", I18n.t("settings.cloud.service.OTHER"))), toasts.toString());
    }

    @Test
    void withoutAVaultThePlainPartsComeAndItSaysSessionsNeedOne() throws Exception {
        account.notConnected();
        account.otherSent(Map.of("ui.theme", "DARK"), FAVOURITE, null, TEXT_FILE, TEXT);
        recover();
        connect("p");
        waitFor(I18n.t("recover.applied"));
        assertEquals("DARK", Settings.get().getString("ui.theme"));
        assertTrue(FxWait.fx(() -> says(I18n.t("recover.noVault"))), "sessions need the vault, and how to make one");
        assertTrue(FxWait.fx(() -> says(I18n.t("recover.part.settings"))));
        // The fixture has media off, and plain texts go by media's switch: never claimed.
        assertFalse(FxWait.fx(() -> says(I18n.t("recover.part.texts"))));
        assertFalse(FxWait.fx(() -> says(I18n.t("recover.part.sessions"))));
        assertFalse(FxWait.fx(() -> showing().stream().anyMatch(n -> n instanceof VaultOpenForm)), "no vault to open");
        assertTrue(FxWait.fx(() -> hasButton(I18n.t("recover.lookAgain"))));
    }

    @Test
    void aPartOfTheVaultThatDidntOpenIsMarkedNeverTicked() throws Exception {
        account.otherComputerMadeIt(PASSWORD);
        account.otherSent(Map.of("ui.theme", "DARK"), FAVOURITE, PINS, TEXT_FILE, TEXT);
        account.damagePart("unichat-pinned.json");
        recover();
        openWith(PASSWORD);
        waitFor(I18n.t("recover.applied"));
        String pinned = I18n.t("recover.part.pinned");
        assertFalse(FxWait.fx(() -> says("✓ " + pinned)), "never ticked");
        String unopened = I18n.t("recover.partUnopened", pinned);
        assertTrue(FxWait.fx(() -> showing().stream().anyMatch(n -> n instanceof Labeled l && ("✗ " + unopened).equals(l.getText())
                && unopened.equals(l.getAccessibleText()))), "marked, and read out so");
        assertTrue(FxWait.fx(() -> says("✓ " + I18n.t("recover.part.settings"))), "what opened is ticked");
        Labeled marked = FxWait.fx(() -> (Labeled) stage.getScene().getRoot().lookup(".recover-unopened"));
        try {
            for (Preferences.Theme theme : List.of(Preferences.Theme.LIGHT, Preferences.Theme.DARK)) {
                for (Preferences.Mode contrast : List.of(Preferences.Mode.OFF, Preferences.Mode.ON)) {
                    Settings.get().setTheme(theme);
                    Settings.get().setHighContrast(contrast);
                    FxWait.onFx(Theme::applyAll);
                    FxWait.settled();
                    String where = theme + " " + contrast;
                    // Set apart by more than its colour: a bar at its side and bold text, besides its ✗ and its words.
                    assertTrue(FxWait.fx(() -> marked.getBorder() != null && !marked.getBorder().getStrokes().isEmpty()), where + ": a bar");
                    assertTrue(FxWait.fx(() -> marked.getFont().getStyle().toLowerCase(java.util.Locale.ROOT).contains("bold")), where + ": bold");
                }
            }
        } finally {
            Settings.get().setTheme(Preferences.Theme.SYSTEM);
            Settings.get().setHighContrast(Preferences.Mode.SYSTEM);
            FxWait.onFx(Theme::applyAll);
        }
    }

    /** A computer that chose to go on without the vault is told so, with the vault's ways in to open it after all. */
    @Test
    void aComputerThatDeclinedTheVaultIsToldSoAndCanOpenIt() throws Exception {
        account.otherComputerMadeIt(PASSWORD);
        account.cloud().syncNow().get();
        account.cloud().vault().declineVault(true).get();
        assertEquals(CloudSync.VaultState.DECLINED, account.cloud().syncNow().get().vault());
        recover();
        waitFor(I18n.t("settings.vault.declined"));
        FxWait.until("the vault's form", () -> hasField(I18n.t(PASSWORD_FIELD)));
    }

    @Test
    void aCloudAlreadyConnectedSkipsToTheVault() throws Exception {
        account.otherComputerMadeIt(PASSWORD);
        recover();
        FxWait.until("the vault's form", () -> hasField(I18n.t(PASSWORD_FIELD)));
        assertFalse(FxWait.fx(() -> hasButton(I18n.t("settings.cloud.connect"))), "no connect form");
        assertFalse(FxWait.fx(() -> hasField(I18n.t("settings.cloud.url"))));
        assertTrue(FxWait.fx(() -> says(I18n.t("recover.locked"))));
    }

    @Test
    void aWrongPasswordSaysSoAndLetsTryAgain() throws Exception {
        account.otherComputerMadeIt(PASSWORD);
        recover();
        openWith("no es esta");
        waitFor(I18n.t("cloud.error.vaultWrongSecret"));
        TextInputControl field = FxWait.fx(() -> field(I18n.t(PASSWORD_FIELD)));
        assertSame(field, FxWait.fx(() -> stage.getScene().getFocusOwner()), "back in the field");
        assertEquals("", FxWait.fx(field::getText), "emptied as it went");
        openWith(PASSWORD);
        waitFor(I18n.t("recover.applied"));
        assertEquals(CloudSync.VaultState.OPEN, account.cloud().status().vault());
    }

    @Test
    void aFailedConnectionSaysWhyAndStays() throws Exception {
        account.notConnected();
        recover();
        connect("no es esta");
        String failed = I18n.t("settings.cloud.failed", "").strip();
        waitFor(failed);
        assertTrue(FxWait.fx(() -> showing().stream().anyMatch(n -> n instanceof Labeled l && l.getText() != null
            && l.getText().startsWith(failed) && l.getText().length() > failed.length())), "with the reason");
        assertTrue(FxWait.fx(() -> hasButton(I18n.t("settings.cloud.connect"))), "the form stays");
        assertEquals(account.url(), FxWait.fx(() -> field(I18n.t("settings.cloud.url")).getText()), "as it was typed");
        assertFalse(FxWait.fx(() -> says(I18n.t("recover.reading"))));
    }

    @Test
    void aRoundThatFailsSaysWhyAndCanBeTriedAgain() throws Exception {
        account.otherComputerMadeIt(PASSWORD);
        new CloudAccount(CloudService.OTHER, account.url(), "u", "otra").save(); // its password changed since
        recover();
        FxWait.until("the round's failure", () -> hasButton(I18n.t("settings.vault.retry")));
        assertTrue(FxWait.fx(() -> showing().stream().anyMatch(n -> n instanceof Labeled l && l.getText() != null
            && l.getText().startsWith(I18n.t("recover.failed", "").strip()))), "says why");
        assertFalse(FxWait.fx(() -> hasField(I18n.t(PASSWORD_FIELD))));
        new CloudAccount(CloudService.OTHER, account.url(), "u", "p").save();
        click(I18n.t("settings.vault.retry"));
        FxWait.until("the vault's form", () -> hasField(I18n.t(PASSWORD_FIELD)));
    }

    @Test
    void itsLastStepIsWhatsMissingHereWithItsWayIn() throws Exception {
        account.notConnected();
        account.otherComputerMadeIt(PASSWORD);
        account.computerFile(VaultFixture.OTHER, "Escritorio", List.of(new app.unichat.api.Computer.Signed("whatsapp", "Personal", true)));
        recover();
        connect("p");
        openWith(PASSWORD);
        waitFor(I18n.t("recover.applied"));
        waitFor(I18n.t("missingHere.title"));
        ButtonBase link = FxWait.fx(() -> button(I18n.t("missingHere.linkHere")));
        assertEquals("Vincular WhatsApp aquí, Personal", FxWait.fx(link::getAccessibleText));
        enter(link);
        assertEquals(List.of(Network.WHATSAPP), again, "that network's login, as by hand");
    }

    @Test
    void everyStepByKeyboardWithAccessibleTexts() throws Exception {
        String scale = Settings.get().getString("ui.fontScale");
        String contrast = Settings.get().getString("a11y.highContrast");
        try {
            Settings.get().setFontScale(1.6);
            Settings.get().setHighContrast(Preferences.Mode.ON);
            account.notConnected();
            account.otherComputerMadeIt(PASSWORD);
            svc.outcomes = List.of(new SignInOutcome(Network.X, "99", SignInOutcome.State.FAILED, null));
            recover();
            FxWait.onFx(Theme::applyAll);
            FxWait.until("the connect form", () -> hasButton(I18n.t("settings.cloud.service.OTHER")));
            click(I18n.t("settings.cloud.service.OTHER"));
            FxWait.settled();
            assertTrue(FxWait.fx(() -> stage.getScene().getRoot().getStyleClass().contains("contrast")), "precondition: high contrast");
            everyControlByTab("the connect step");
            type(I18n.t("settings.cloud.url"), account.url());
            type(I18n.t("settings.cloud.user"), "u");
            type(I18n.t("settings.cloud.secret"), "p");
            click(I18n.t("settings.cloud.connect"));
            FxWait.until("the vault's form", () -> hasField(I18n.t(PASSWORD_FIELD)));
            FxWait.settled();
            everyControlByTab("the vault step");
            openWith(PASSWORD);
            waitFor(I18n.t("recover.applied"));
            FxWait.settled();
            everyControlByTab("what came");
        } finally {
            Settings.get().set("ui.fontScale", scale);
            Settings.get().set("a11y.highContrast", contrast);
        }
    }

    /** Tab from the first control reaches every control showing, each named for a screen reader; nothing cut at this size. */
    private void everyControlByTab(String step) throws InterruptedException {
        List<Control> controls = FxWait.fx(() -> showing().stream()
            .filter(n -> n instanceof Control c && c.isFocusTraversable() && !c.isDisabled() && !(n instanceof ScrollPane))
            .map(n -> (Control) n).toList());
        assertFalse(controls.isEmpty(), step);
        Set<Node> reached = new LinkedHashSet<>();
        FxWait.onFx(() -> controls.get(0).requestFocus());
        for (int i = 0; i < controls.size() * 2 && !reached.containsAll(controls); i++) {
            FxWait.onFx(() -> {
                Node at = stage.getScene().getFocusOwner();
                reached.add(at);
                Event.fireEvent(at, new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.TAB, false, false, false, false));
            });
            FxWait.settled();
        }
        List<String> missed = new ArrayList<>();
        for (Control c : controls) if (!reached.contains(c) && !groupReached(c, reached)) missed.add(name(c) + " (" + c.getClass().getSimpleName() + ")");
        assertTrue(missed.isEmpty(), step + ": Tab never reaches " + missed);
        for (Control c : controls) {
            String name = FxWait.fx(() -> name(c));
            assertFalse(name == null || name.isBlank(), step + ": a " + c.getClass().getSimpleName() + " with no accessible text");
            if (c instanceof Labeled l) assertFalse(FxWait.fx(l::isTextTruncated), step + ": \"" + l.getText() + "\" is cut");
        }
        List<String> squeezed = FxWait.fx(() -> Squeezed.under(stage.getScene().getRoot(), step + " @160 %"));
        assertTrue(squeezed.isEmpty(), "cut or squeezed:\n" + String.join("\n", squeezed));
    }

    /** A toggle of a group whose chosen one Tab reached: a group is one Tab stop, the arrows go along it. */
    private static boolean groupReached(Control c, Set<Node> reached) {
        return c instanceof javafx.scene.control.ToggleButton t && t.getToggleGroup() != null
            && reached.stream().anyMatch(r -> r instanceof javafx.scene.control.ToggleButton o && o.getToggleGroup() == t.getToggleGroup());
    }

    /** What a screen reader says for {@code c}: its accessible text, else a button's own words. */
    private static @Nullable String name(Control c) {
        String a = c.getAccessibleText();
        if (a != null && !a.isBlank()) return a;
        return c instanceof ButtonBase b ? b.getText() : null;
    }
}
