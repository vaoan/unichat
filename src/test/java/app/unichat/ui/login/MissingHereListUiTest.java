package app.unichat.ui.login;

import app.unichat.api.Preferences;
import app.unichat.api.CloudSync;

import app.unichat.api.Computer;
import app.unichat.cloud.VaultFixture;
import app.unichat.model.Network;
import app.unichat.service.BridgeDemo;
import app.unichat.service.SignInOutcome;
import app.unichat.settings.Settings;
import app.unichat.support.I18n;
import app.unichat.support.Formats;
import app.unichat.ui.FxWait;
import app.unichat.ui.Theme;
import app.unichat.ui.login.MissingHere.Item;
import app.unichat.ui.login.MissingHere.Kind;
import app.unichat.ui.settings.CloudPage;
import app.unichat.ui.settings.Squeezed;
import javafx.application.Platform;
import javafx.event.Event;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.Labeled;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** "Falta en este equipo": each network the person has on another computer and not here, with its way in by keyboard. */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class MissingHereListUiTest {
    private static final Instant NOW = Instant.parse("2026-12-01T11:00:00Z");
    private static final Instant TWO_HOURS_AGO = NOW.minus(Duration.ofHours(2));
    private static final Item WHATSAPP = new Item(Network.WHATSAPP, "Personal", Kind.LINK_HERE, null, null);
    private static final Item TELEGRAM = new Item(Network.TELEGRAM, "Ana", Kind.LINK_HERE, null, null);
    private static final Item MESSAGES = new Item(Network.GOOGLE_MESSAGES, "+57 300", Kind.GOOGLE_MESSAGES_ELSEWHERE, "Portátil", TWO_HOURS_AGO);

    @TempDir
    Path dir;
    private final List<Network> started = new CopyOnWriteArrayList<>();
    private final List<Stage> stages = new ArrayList<>();

    @BeforeAll
    static void toolkit() throws Exception {
        try {
            CountDownLatch up = new CountDownLatch(1);
            Platform.startup(up::countDown);
            up.await();
        } catch (IllegalStateException alreadyRunning) {
            // another UI test started the toolkit
        }
        Platform.setImplicitExit(false);
    }

    @AfterEach
    void close() throws InterruptedException {
        FxWait.onFx(() -> stages.forEach(Stage::close));
    }

    /** The list alone on a hidden stage, its sign-ins into {@link #started}. */
    private MissingHereList list(Item... items) throws InterruptedException {
        MissingHereList l = FxWait.fx(() -> {
            MissingHereList m = new MissingHereList(List.of(items), started::add, NOW);
            Stage s = new Stage();
            s.setOpacity(0);
            Scene scene = new Scene(new VBox(new Button("antes"), m), 640, 700);
            Theme.register(scene);
            s.setScene(scene);
            s.show();
            stages.add(s);
            return m;
        });
        FxWait.settled();
        return l;
    }

    private static Node row(MissingHereList l, Network n) {
        return l.lookupAll(".missing-here-row").stream().filter(r -> r.getAccessibleText().startsWith(n.displayName() + ",")).findFirst()
            .orElseThrow(() -> new AssertionError("no row for " + n));
    }

    private static Button button(Node in, String text) {
        return in.lookupAll(".button").stream().filter(b -> b instanceof Button x && x.isVisible() && text.equals(x.getText()))
            .map(b -> (Button) b).findFirst().orElseThrow(() -> new AssertionError("no button " + text));
    }

    private static boolean hasButton(Node in, String text) {
        return in.lookupAll(".button").stream().anyMatch(b -> b instanceof Button x && x.isVisible() && x.isManaged() && text.equals(x.getText()));
    }

    private static List<String> texts(Node root) {
        List<String> out = new ArrayList<>();
        for (Node n : root.lookupAll(".label")) if (n instanceof Label l && l.isVisible() && l.getText() != null) out.add(l.getText());
        return out;
    }

    private static void key(Node at, KeyCode code) throws InterruptedException {
        FxWait.onFx(() -> Event.fireEvent(at, new KeyEvent(KeyEvent.KEY_PRESSED, "", "", code, false, false, false, false)));
    }

    /** Tab from wherever the focus is until {@code target} has it, or fails naming what it passed. */
    private static void tabTo(Scene scene, Node target) throws InterruptedException {
        List<Node> passed = new ArrayList<>();
        for (int i = 0; i < 20 && FxWait.fx(scene::getFocusOwner) != target; i++) {
            FxWait.onFx(() -> {
                Node at = scene.getFocusOwner();
                passed.add(at);
                Event.fireEvent(at, new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.TAB, false, false, false, false));
            });
            FxWait.settled();
        }
        assertSame(target, FxWait.fx(scene::getFocusOwner), "Tab reaches it, past " + passed);
    }

    @Test
    void eachItemHasItsWayInByKeyboard() throws Exception {
        MissingHereList l = list(WHATSAPP, TELEGRAM);
        Node whatsapp = FxWait.fx(() -> row(l, Network.WHATSAPP));
        assertEquals("WhatsApp, Personal: Escanea un código QR con tu teléfono. Vincular aquí", FxWait.fx(whatsapp::getAccessibleText));
        assertEquals("Telegram, Ana: Escanea un código QR con tu teléfono. Vincular aquí", FxWait.fx(() -> row(l, Network.TELEGRAM).getAccessibleText()));

        Button link = FxWait.fx(() -> button(row(l, Network.WHATSAPP), I18n.t("missingHere.linkHere")));
        assertEquals("Vincular WhatsApp aquí, Personal", FxWait.fx(link::getAccessibleText));
        Scene scene = FxWait.fx(l::getScene);
        FxWait.onFx(() -> scene.getRoot().lookup(".button").requestFocus());
        tabTo(scene, link);
        key(link, KeyCode.ENTER);
        Button again = FxWait.fx(() -> button(row(l, Network.TELEGRAM), I18n.t("missingHere.linkHere")));
        tabTo(scene, again);
        key(again, KeyCode.ENTER);
        assertEquals("Vincular Telegram aquí, Ana", FxWait.fx(again::getAccessibleText));
        assertEquals(List.of(Network.WHATSAPP, Network.TELEGRAM), started);
    }

    @Test
    void bringingGoogleMessagesHereWarnsFirst() throws Exception {
        MissingHereList l = list(MESSAGES);
        Node row = FxWait.fx(() -> row(l, Network.GOOGLE_MESSAGES));
        Button bring = FxWait.fx(() -> button(row, I18n.t("missingHere.bringHere")));
        assertEquals("Traer Google Messages aquí desde Portátil", FxWait.fx(bring::getAccessibleText));
        Scene scene = FxWait.fx(l::getScene);
        FxWait.onFx(() -> scene.getRoot().lookup(".button").requestFocus());
        tabTo(scene, bring);
        key(bring, KeyCode.ENTER);
        FxWait.settled();
        assertEquals(List.of(), started, "never without the warning");
        assertTrue(FxWait.fx(l::asking), "a warning is open: the list isn't drawn again meanwhile");
        assertTrue(FxWait.fx(() -> texts(row).stream().anyMatch(t -> t.contains("dejará de funcionar en Portátil"))), FxWait.fx(() -> texts(row)).toString());
        Button cancel = FxWait.fx(() -> button(row, I18n.t("common.cancel")));
        assertSame(cancel, FxWait.fx(scene::getFocusOwner), "the safe answer has the focus");
        assertEquals("Google Messages funciona en un solo equipo a la vez: si lo traes aquí, dejará de funcionar en Portátil. Cancelar",
            FxWait.fx(cancel::getAccessibleText), "a screen reader lands on Cancelar: it says the warning too");
        key(cancel, KeyCode.ENTER);
        FxWait.settled();
        assertEquals(List.of(), started, "cancelled: nothing");
        assertFalse(FxWait.fx(l::asking));
        assertFalse(FxWait.fx(() -> hasButton(row, I18n.t("common.cancel"))), "the warning is gone");
        assertSame(bring, FxWait.fx(scene::getFocusOwner), "back where it was");

        key(bring, KeyCode.ENTER);
        FxWait.settled();
        Button sure = FxWait.fx(() -> row.lookupAll(".button").stream()
            .filter(b -> b != bring && b instanceof Button x && I18n.t("missingHere.bringHere").equals(x.getText())).map(b -> (Button) b)
            .findFirst().orElseThrow());
        assertTrue(FxWait.fx(sure::getAccessibleText).contains("Portátil"), FxWait.fx(sure::getAccessibleText));
        tabTo(scene, sure);
        key(sure, KeyCode.ENTER);
        assertEquals(List.of(Network.GOOGLE_MESSAGES), started, "Google Messages' login starts");
    }

    @Test
    void seenIsSaidInWords() throws Exception {
        assertEquals("hace 2 horas", Formats.ago(TWO_HOURS_AGO, NOW));
        MissingHereList l = list(MESSAGES);
        assertTrue(FxWait.fx(() -> texts(l)).contains("en Portátil, visto hace 2 horas"), FxWait.fx(() -> texts(l)).toString());
        assertTrue(FxWait.fx(() -> row(l, Network.GOOGLE_MESSAGES).getAccessibleText()).contains("en Portátil, visto hace 2 horas"));
        I18n.use("en");
        try {
            assertEquals("2 hours ago", Formats.ago(TWO_HOURS_AGO, NOW));
            MissingHereList en = list(MESSAGES);
            assertTrue(FxWait.fx(() -> texts(en)).contains("on Portátil, seen 2 hours ago"), FxWait.fx(() -> texts(en)).toString());
        } finally {
            I18n.use("es");
        }
    }

    @Test
    void fineAt160PercentAndHighContrast() throws Exception {
        String scale = Settings.get().getString("ui.fontScale");
        String contrast = Settings.get().getString("a11y.highContrast");
        try {
            Settings.get().setFontScale(1.6);
            Settings.get().setHighContrast(Preferences.Mode.ON);
            MissingHereList l = list(WHATSAPP, TELEGRAM, MESSAGES);
            FxWait.onFx(Theme::applyAll);
            FxWait.settled();
            assertTrue(FxWait.fx(() -> l.getScene().getRoot().getStyleClass().contains("contrast")), "precondition: high contrast");
            key(FxWait.fx(() -> button(l, I18n.t("missingHere.bringHere"))), KeyCode.ENTER);
            FxWait.settled();
            List<String> bad = new ArrayList<>(FxWait.fx(() -> Squeezed.under(l, "missing @160 %")));
            for (Node b : FxWait.fx(() -> List.copyOf(l.lookupAll(".button")))) {
                if (FxWait.fx(((Labeled) b)::isTextTruncated)) bad.add("button \"" + ((Labeled) b).getText() + "\" is cut");
            }
            for (Node n : FxWait.fx(() -> List.copyOf(l.lookupAll(".label")))) {
                if (FxWait.fx(((Labeled) n)::isTextTruncated)) bad.add("\"" + ((Labeled) n).getText() + "\" is cut");
            }
            assertTrue(bad.isEmpty(), String.join("\n", bad));
        } finally {
            Settings.get().set("ui.fontScale", scale);
            Settings.get().set("a11y.highContrast", contrast);
            FxWait.onFx(Theme::applyAll);
        }
    }

    /** Ajustes → Cuentas: the list under the accounts, reached by Tab, and Enter starts that network's login there. */
    @Test
    void theAccountsPageListsItAndTabReachesIt() throws Exception {
        BridgeDemo svc = new BridgeDemo();
        Stage[] stage = new Stage[1];
        try (VaultFixture account = new VaultFixture(dir)) {
            String code = account.otherComputerMadeIt(null);
            account.anotherComputer(VaultFixture.OTHER, "Portátil");
            account.computerFile(VaultFixture.OTHER, "Portátil", List.of(new Computer.Signed("signal", "+57 300", true),
                new Computer.Signed("twitter", "99", true), new Computer.Signed("instagram", "ana", true)));
            svc.outcomes = List.of(new SignInOutcome(Network.X, "99", SignInOutcome.State.FAILED, "expired"),
                new SignInOutcome(Network.INSTAGRAM, "ana", SignInOutcome.State.SIGNING_IN, null));
            account.openHere(code);
            assertEquals(CloudSync.VaultState.OPEN, account.cloud().syncNow().get().vault());
            CloudPage.use(account.cloud());
            AccountsPane pane = FxWait.fx(() -> {
                stage[0] = new Stage();
                stage[0].setOpacity(0);
                AccountsPane p = new AccountsPane(svc, t -> { }, id -> { });
                Scene sc = new Scene(p, 700, 800);
                Theme.register(sc);
                stage[0].setScene(sc);
                stage[0].show();
                return p;
            });
            stages.add(stage[0]);
            FxWait.settled();
            Parent list = FxWait.fx(() -> (Parent) pane.lookup(".missing-here"));
            assertTrue(FxWait.fx(() -> texts(list)).contains(I18n.t("missingHere.title")));
            assertEquals(1, FxWait.fx(() -> list.lookupAll(".missing-here-row").size()),
                "only Signal: X and Instagram sign in by themselves, said in the sign-in lines " + FxWait.fx(() -> texts(list)));
            Button link = FxWait.fx(() -> button(list, I18n.t("missingHere.linkHere")));
            assertEquals("Vincular Signal aquí, +57 300", FxWait.fx(link::getAccessibleText));
            tabTo(FxWait.fx(pane::getScene), link);
            key(link, KeyCode.ENTER);
            FxWait.until("Signal's login starts", () -> texts(pane).contains("Conectar Signal"));
        } finally {
            CloudPage.use(null);
            FxWait.onFx(() -> {
                Stage s = stage[0];
                if (s != null) s.close();
            });
            svc.stop();
        }
    }

    /** A round that reads another computer's file again redraws the list, never over a warning the person is answering. */
    @Test
    void aRoundFindingMoreShowsItButNeverOverAnOpenWarning() throws Exception {
        BridgeDemo svc = new BridgeDemo();
        Stage[] stage = new Stage[1];
        try (VaultFixture account = new VaultFixture(dir)) {
            // The demo has every network: Google Messages isn't here in this one.
            svc.disconnectAccount(svc.accounts().stream().filter(a -> a.network() == Network.GOOGLE_MESSAGES).findFirst().orElseThrow()).get();
            String code = account.otherComputerMadeIt(null);
            account.openHere(code);
            assertEquals(CloudSync.VaultState.OPEN, account.cloud().syncNow().get().vault());
            CloudPage.use(account.cloud());
            AccountsPane pane = FxWait.fx(() -> {
                stage[0] = new Stage();
                stage[0].setOpacity(0);
                AccountsPane p = new AccountsPane(svc, t -> { }, id -> { });
                Scene sc = new Scene(p, 700, 800);
                Theme.register(sc);
                stage[0].setScene(sc);
                stage[0].show();
                return p;
            });
            stages.add(stage[0]);
            FxWait.settled();
            assertNull(FxWait.fx(() -> pane.lookup(".missing-here")), "nothing missing: no list");
            account.computerFile(VaultFixture.OTHER, "Escritorio", List.of(new Computer.Signed("gmessages", "+57 300", true)));
            account.cloud().syncNow().get();
            FxWait.until("the round's list", () -> pane.lookup(".missing-here") != null);
            Button bring = FxWait.fx(() -> button(pane, I18n.t("missingHere.bringHere")));
            key(bring, KeyCode.ENTER);
            FxWait.settled();
            account.computerFile(VaultFixture.OTHER, "Escritorio", List.of(new Computer.Signed("gmessages", "+57 300", true),
                new Computer.Signed("telegram", "Ana", true)));
            account.cloud().syncNow().get();
            FxWait.onFx(pane::refresh);
            FxWait.settled();
            assertTrue(FxWait.fx(() -> hasButton(pane, I18n.t("common.cancel"))), "the warning stays while it's open");
            FxWait.onFx(() -> button(pane, I18n.t("common.cancel")).fire());
            FxWait.onFx(pane::refresh);
            FxWait.until("Telegram listed once the warning closed", () -> texts(pane).contains("Telegram"));
        } finally {
            CloudPage.use(null);
            svc.stop();
        }
    }

    /** A redraw after a round leaves the focus where the person had it, when that is still on screen. */
    @Test
    void aRedrawKeepsTheFocusWhereItWas() throws Exception {
        BridgeDemo svc = new BridgeDemo();
        try (VaultFixture account = new VaultFixture(dir)) {
            String code = account.otherComputerMadeIt(null);
            account.openHere(code);
            account.cloud().syncNow().get();
            CloudPage.use(account.cloud());
            Button[] elsewhere = new Button[1];
            AccountsPane pane = FxWait.fx(() -> {
                Stage s = new Stage();
                s.setOpacity(0);
                AccountsPane p = new AccountsPane(svc, t -> { }, id -> { });
                elsewhere[0] = new Button("fuera");
                Scene sc = new Scene(new VBox(elsewhere[0], p), 700, 800);
                Theme.register(sc);
                s.setScene(sc);
                s.show();
                stages.add(s);
                return p;
            });
            FxWait.settled();
            FxWait.onFx(elsewhere[0]::requestFocus);
            account.computerFile(VaultFixture.OTHER, "Escritorio", List.of(new Computer.Signed("signal", "+57 300", true)));
            account.cloud().syncNow().get();
            FxWait.until("the round's list", () -> pane.lookup(".missing-here") != null);
            FxWait.settled();
            assertSame(elsewhere[0], FxWait.fx(() -> pane.getScene().getFocusOwner()), "the focus stays where it was");
        } finally {
            CloudPage.use(null);
            svc.stop();
        }
    }

    /** The session's cloud given while Cuentas is already open: its rounds are followed from then on. */
    @Test
    void aCloudGivenWhileTheAccountsShowIsFollowed() throws Exception {
        BridgeDemo svc = new BridgeDemo();
        try (VaultFixture account = new VaultFixture(dir)) {
            CloudPage.use(null);
            AccountsPane pane = FxWait.fx(() -> {
                Stage s = new Stage();
                s.setOpacity(0);
                AccountsPane p = new AccountsPane(svc, t -> { }, id -> { });
                Scene sc = new Scene(p, 700, 800);
                Theme.register(sc);
                s.setScene(sc);
                s.show();
                stages.add(s);
                return p;
            });
            FxWait.settled();
            String code = account.otherComputerMadeIt(null);
            account.computerFile(VaultFixture.OTHER, "Escritorio", List.of(new Computer.Signed("signal", "+57 300", true)));
            account.openHere(code);
            FxWait.onFx(() -> CloudPage.use(account.cloud()));
            account.cloud().syncNow().get();
            FxWait.until("the list after the new cloud's round", () -> pane.lookup(".missing-here") != null);
        } finally {
            CloudPage.use(null);
            svc.stop();
        }
    }
}
