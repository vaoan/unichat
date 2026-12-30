package app.unichat.service.pages;

import app.unichat.api.CloudAccounts;
import app.unichat.api.CloudService;
import app.unichat.api.CloudSync;
import app.unichat.api.Computer;
import app.unichat.api.Core;
import app.unichat.api.SettingsPages.Item;
import app.unichat.api.SettingsPages.Tone;
import app.unichat.api.SignIns;
import app.unichat.api.WindowState.Sheet;
import app.unichat.cloud.CloudAccount;
import app.unichat.cloud.CloudAccountsRole;
import app.unichat.cloud.VaultFixture;
import app.unichat.model.Network;
import app.unichat.service.AccountsDemo;
import app.unichat.service.FakeCloud;
import app.unichat.service.FakeCloudAccounts;
import app.unichat.service.FakeSession;
import app.unichat.service.MockChatService;
import app.unichat.service.SignInOutcome;
import app.unichat.settings.Settings;
import app.unichat.support.I18n;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Semaphore;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** "Recuperar desde la nube" on a fresh Unichat, as the core draws it: connect the cloud, open the vault, and what it carries is here. */
class RecoverPageTest {
    private static final String TEXT_FILE = "0a1b2c3d4e5f 2026-11.jsonl";
    private static final String TEXT = "{\"body\":\"nos vemos el lunes\"}\n";
    private static final String FAVOURITE = "{\"chats\":{\"telegram:42\":{\"favorite\":true}}}";
    /** A pin as the app writes it ({@code service/PinnedMessages}): only such a pin is a pin. */
    private static final String PINS =
        "{\"!familia:demo\":[{\"id\":\"$fijado\",\"sender\":\"@ana:demo\",\"preview\":\"hola\",\"sentAt\":1764579600000,\"pinnedAt\":1764579700000}]}";
    private static final String PASSWORD = "una contraseña larga";
    @TempDir
    Path dir;
    private final CloudAccounts accountsBefore = Core.cloudAccounts();
    private final AccountsDemo svc = new AccountsDemo();
    private final RecoverPage page = new RecoverPage();
    /** Released each time the page says what it shows changed on its own (a round ended, a read landed). */
    private final Semaphore told = new Semaphore(0);
    private VaultFixture account;
    private Context c;

    @BeforeEach
    void account() throws Exception {
        account = new VaultFixture(dir);
        Core.use(CloudAccountsRole.ROLE);
        c = Contexts.of(svc, new FakeSession(account.cloud()), told::release);
    }

    @AfterEach
    void close() throws Exception {
        Core.use(accountsBefore);
        svc.stop();
        account.close();
    }

    private Drawn draw() {
        Step step = c.steps().step(page.id());
        return step != null ? step.draw(c) : page.draw(c);
    }

    /** Whether the page says {@code text}: in a group's heading or help, or an item's. */
    private boolean says(String text) {
        return draw().page().groups().stream().anyMatch(g -> g.title().contains(text) || g.help().contains(text)
                || g.items().stream().anyMatch(i -> i.label().contains(text) || i.help().contains(text)));
    }

    /** Waits until {@code ready}, woken by each change the page tells (never by time). */
    private void until(BooleanSupplier ready) throws InterruptedException {
        while (!ready.getAsBoolean()) told.acquire();
    }

    private void waitFor(String text) throws InterruptedException {
        until(() -> says(text));
    }

    /** The account's address, login and {@code secret} typed in "Otro (WebDAV)", then "Conectar". */
    private void connect(String secret) throws ExecutionException, InterruptedException {
        draw().set("cloud.service", "OTHER");
        draw().set("cloud.url", account.url());
        draw().set("cloud.user", "u");
        draw().set("cloud.secret", secret);
        var _ = draw().press("cloud.connect", "").get();
    }

    /** The password typed in the vault's form and sent. */
    private void openWith(String password) throws ExecutionException, InterruptedException {
        until(() -> draw().has("vault.open.PASSWORD.secret"));
        draw().set("vault.open.PASSWORD.secret", password);
        var _ = draw().press("vault.open.PASSWORD", "").get();
    }

    private Item came(String part) {
        return draw().page().groups().stream().flatMap(g -> g.items().stream())
                .filter(i -> i.id().startsWith("recover.came.") && i.label().endsWith(part)).findFirst().orElseThrow();
    }

    @Test
    void aFreshComputerConnectsOpensTheVaultAndGetsEverything() throws Exception {
        account.notConnected();
        account.otherComputerMadeIt(PASSWORD);
        account.otherSent(Map.of("ui.theme", "DARK"), FAVOURITE, PINS, TEXT_FILE, TEXT);
        assertTrue(draw().has("cloud.service"), "nothing connected: the connect form first");
        connect("p");
        assertTrue(Contexts.TOASTS.contains(I18n.t("settings.cloud.connected", I18n.t("settings.cloud.service.OTHER"))), Contexts.TOASTS.toString());
        openWith(PASSWORD);
        waitFor(I18n.t("recover.applied"));
        assertEquals(CloudSync.VaultState.OPEN, account.cloud().status().vault());
        assertEquals("DARK", Settings.get().getString("ui.theme"), "the other computer's theme");
        assertTrue(account.preferencesAdopted().stream().anyMatch(p -> p.contains("telegram:42") && p.contains("favorite")),
                account.preferencesAdopted().toString());
        assertTrue(account.pinsAdopted().contains(PINS), account.pinsAdopted().toString());
        assertEquals(TEXT, Files.readString(account.data().resolve("texts").resolve(VaultFixture.OTHER).resolve(TEXT_FILE)));
        for (String part : List.of("settings", "ai", "texts", "secrets", "pinned", "transcripts", "sessions")) {
            Item line = came(I18n.t("recover.part." + part));
            assertEquals("✓ " + I18n.t("recover.part." + part), line.label(), part + " came");
            assertEquals(Tone.OK, line.tone());
        }
        assertFalse(says(I18n.t("recover.noVault")));
        assertTrue(says(I18n.t("recover.signingIn")), "the accounts the vault keeps sign in by themselves, said so");
        assertFalse(draw().has("signIn.0.again"), "nothing signed in by itself yet");
        svc.outcomes = List.of(new SignInOutcome(Network.X, "99", SignInOutcome.State.FAILED, null));
        var _ = draw().press("signIn.0.again", "").get();
        assertEquals(new Sheet(Sheet.Kind.SETTINGS, Network.X, SignIns.PAGE), c.place().place().sheet(), "that network's login");
    }

    @Test
    void withoutAVaultThePlainPartsComeAndItSaysSessionsNeedOne() throws Exception {
        account.notConnected();
        account.otherSent(Map.of("ui.theme", "DARK"), FAVOURITE, null, TEXT_FILE, TEXT);
        connect("p");
        waitFor(I18n.t("recover.applied"));
        assertEquals("DARK", Settings.get().getString("ui.theme"));
        assertTrue(says(I18n.t("recover.noVault")), "sessions need the vault, and how to make one");
        assertEquals("✓ " + I18n.t("recover.part.settings"), came(I18n.t("recover.part.settings")).label());
        // The fixture has media off, and plain texts go by media's switch: never claimed.
        assertFalse(says(I18n.t("recover.part.texts")));
        assertFalse(says(I18n.t("recover.part.sessions")));
        assertFalse(draw().has("vault.open.PASSWORD.secret"), "no vault to open");
        assertTrue(draw().has("recover.again"));
    }

    @Test
    void aPartOfTheVaultThatDidntOpenIsMarkedNeverTicked() throws Exception {
        account.otherComputerMadeIt(PASSWORD);
        account.otherSent(Map.of("ui.theme", "DARK"), FAVOURITE, PINS, TEXT_FILE, TEXT);
        account.damagePart("unichat-pinned.json");
        openWith(PASSWORD);
        waitFor(I18n.t("recover.applied"));
        String pinned = I18n.t("recover.part.pinned");
        assertFalse(draw().page().groups().stream().flatMap(g -> g.items().stream()).anyMatch(i -> i.label().equals("✓ " + pinned)),
                "never ticked");
        String unopened = I18n.t("recover.partUnopened", pinned);
        Item marked = came(unopened);
        assertEquals("✗ " + unopened, marked.label());
        assertEquals(unopened, marked.a11y(), "read out so");
        assertEquals(Tone.ERROR, marked.tone(), "set apart by its tone, besides its ✗ and its words");
        assertEquals(Tone.OK, came(I18n.t("recover.part.settings")).tone(), "what opened is ticked");
        assertEquals(CloudSync.VaultState.OPEN, account.cloud().syncNow().get().vault()); // another round, nothing more to say
        assertEquals("✗ " + unopened, came(unopened).label(), "what came is the round the page waited for, never a later one's");
    }

    /** A computer that chose to go on without the vault is told so, with the vault's ways in to open it after all. */
    @Test
    void aComputerThatDeclinedTheVaultIsToldSoAndCanOpenIt() throws Exception {
        account.otherComputerMadeIt(PASSWORD);
        account.cloud().syncNow().get();
        account.cloud().vault().declineVault(true).get();
        assertEquals(CloudSync.VaultState.DECLINED, account.cloud().syncNow().get().vault());
        waitFor(I18n.t("settings.vault.declined"));
        openWith(PASSWORD);
        waitFor(I18n.t("recover.applied"));
    }

    @Test
    void aCloudAlreadyConnectedSkipsToTheVault() throws Exception {
        account.otherComputerMadeIt(PASSWORD);
        until(() -> draw().has("vault.open.PASSWORD.secret"));
        assertFalse(draw().has("cloud.connect"), "no connect form");
        assertFalse(draw().has("cloud.url"));
        assertTrue(says(I18n.t("recover.locked")));
    }

    @Test
    void aWrongPasswordSaysSoAndLetsTryAgain() throws Exception {
        account.otherComputerMadeIt(PASSWORD);
        ExecutionException wrong = assertThrows(ExecutionException.class, () -> openWith("no es esta"));
        assertEquals(I18n.t("cloud.error.vaultWrongSecret"), app.unichat.Present.of(wrong.getCause()).getMessage());
        assertEquals("", draw().item("vault.open.PASSWORD.secret").value(), "a secret is never drawn back");
        openWith(PASSWORD);
        waitFor(I18n.t("recover.applied"));
        assertEquals(CloudSync.VaultState.OPEN, account.cloud().status().vault());
    }

    @Test
    void aFailedConnectionSaysWhyAndStays() throws Exception {
        account.notConnected();
        connect("no es esta");
        String failed = I18n.t("settings.cloud.failed", "").strip();
        String said = draw().item("cloud.said").label();
        assertTrue(said.startsWith(failed) && said.length() > failed.length(), "with the reason: " + said);
        assertTrue(draw().has("cloud.connect"), "the form stays");
        assertEquals(account.url(), draw().item("cloud.url").value(), "as it was typed");
        assertFalse(says(I18n.t("recover.reading")));
    }

    @Test
    void aRoundThatFailsSaysWhyAndCanBeTriedAgain() throws Exception {
        account.otherComputerMadeIt(PASSWORD);
        new CloudAccount(CloudService.OTHER, account.url(), "u", "otra").save(); // its password changed since
        until(() -> draw().has("recover.retry"));
        assertTrue(draw().item("recover.failed").label().startsWith(I18n.t("recover.failed", "").strip()), "says why");
        assertFalse(draw().has("vault.open.PASSWORD.secret"));
        new CloudAccount(CloudService.OTHER, account.url(), "u", "p").save();
        var _ = draw().press("recover.retry", "").get();
        until(() -> draw().has("vault.open.PASSWORD.secret"));
    }

    @Test
    void itsLastStepIsWhatsMissingHereWithItsWayIn() throws Exception {
        account.notConnected();
        account.otherComputerMadeIt(PASSWORD);
        account.computerFile(VaultFixture.OTHER, "Escritorio", List.of(new Computer.Signed("whatsapp", "Personal", true)));
        connect("p");
        openWith(PASSWORD);
        waitFor(I18n.t("recover.applied"));
        waitFor(I18n.t("missingHere.title"));
        assertEquals(I18n.t("missingHere.linkHereA11y", "WhatsApp", "Personal"), draw().item("missing.0.link").a11y());
        var _ = draw().press("missing.0.link", "").get();
        assertEquals(new Sheet(Sheet.Kind.SETTINGS, Network.WHATSAPP, SignIns.PAGE), c.place().place().sheet(), "that network's login, as by hand");
    }

    @Test
    void eachWindowHasItsOwnWayThroughAndLeavingStartsAgain() throws Exception {
        account.notConnected();
        draw().set("cloud.service", "OTHER");
        draw().set("cloud.url", "https://typed.example/");
        Context other = new Context(c.svc(), "w2", c.place(), c.toast(), c.session(), c.later(), c.clock(), new Steps(), c.changed(), true);
        page.draw(other).set("cloud.service", "OTHER");
        assertEquals("", page.draw(other).item("cloud.url").value(), "another window's typing is its own");
        assertEquals("https://typed.example/", draw().item("cloud.url").value());
        page.left("w");
        draw().set("cloud.service", "OTHER");
        assertEquals("", draw().item("cloud.url").value(), "left: what was typed went");
    }

    @Test
    void itIsOfferedOnlyWithBridgesAndACloudAndGoesBackToTheAccounts() {
        assertTrue(RecoverPage.offered(svc, new FakeSession(account.cloud())));
        assertFalse(RecoverPage.offered(svc, new FakeSession()), "no cloud");
        assertFalse(RecoverPage.offered(svc, null), "no session");
        MockChatService demo = new MockChatService();
        try {
            assertFalse(RecoverPage.offered(demo, new FakeSession(account.cloud())), "the demo: nothing to recover into");
            Context demoWindow = Contexts.of(demo, new FakeSession(account.cloud()), () -> { });
            assertEquals(I18n.t("settings.cloud.unavailable"), page.draw(demoWindow).item("recover.unavailable").label());
        } finally {
            demo.stop();
        }
        assertFalse(page.listed());
        assertTrue(page.followsCloud());
        assertEquals("accounts", page.backTo());
        assertEquals(I18n.t("common.back"), draw().page().back(), "a back button");
    }

    @Test
    void theAccountsPageOffersItWhileThereIsNoAccount() throws Exception {
        AccountsPage accounts = new AccountsPage();
        Drawn d = accounts.draw(c);
        assertEquals(I18n.t("recover.button"), d.item("accounts.recover").label());
        var _ = d.press("accounts.recover", "").get();
        assertEquals(new Sheet(Sheet.Kind.SETTINGS, null, "recover"), c.place().place().sheet());
        AccountsDemo signedIn = new AccountsDemo(new app.unichat.model.Account("telegram-1", Network.TELEGRAM, "+57 300",
                app.unichat.model.AccountStatus.CONNECTED, null));
        try {
            assertFalse(accounts.draw(Contexts.of(signedIn, new FakeSession(account.cloud()), () -> { })).has("accounts.recover"),
                    "a network signed in: not a fresh computer");
        } finally {
            signedIn.stop();
        }
        assertFalse(accounts.draw(Contexts.of(svc, new FakeSession(), () -> { })).has("accounts.recover"), "no cloud");
    }

    /** A round on a fake cloud the test ends by hand. */
    private Context fake(FakeCloud cloud, FakeCloudAccounts accounts) {
        Core.use(accounts);
        return Contexts.of(svc, new FakeSession(cloud), told::release);
    }

    private static CloudSync.Status connected(CloudSync.VaultState vault) {
        return new CloudSync.Status(true, null, null, 0, 0, null, 0, null, 0, null, vault, CloudSync.Moving.NONE, null);
    }

    @Test
    void aRoundItWaitsForIsNeverDrawnOver() {
        FakeCloud cloud = new FakeCloud();
        FakeCloudAccounts accounts = new FakeCloudAccounts();
        accounts.saved(new CloudAccounts.Connected(CloudService.OTHER, "ana"));
        c = fake(cloud, accounts);
        assertTrue(draw().has("recover.progress"), "a round, with its bar");
        assertEquals(List.of("sync"), cloud.asked(), "one round, however often it is drawn");
        cloud.status(connected(CloudSync.VaultState.NONE)); // the status moves on while the round goes
        assertTrue(draw().has("recover.progress"), "still the round it waits for");
        assertFalse(draw().has("recover.again"));
        cloud.roundDone();
        assertTrue(draw().has("recover.again"), "the round done: what it found");
        assertFalse(draw().has("recover.progress"));
    }

    @Test
    void aRoundThatEndsNotConnectedSaysSo() {
        FakeCloud cloud = new FakeCloud();
        FakeCloudAccounts accounts = new FakeCloudAccounts();
        accounts.saved(new CloudAccounts.Connected(CloudService.OTHER, "ana"));
        c = fake(cloud, accounts);
        assertTrue(draw().has("recover.progress"));
        cloud.roundDone(); // the status still says nothing is connected
        assertEquals(I18n.t("recover.failed", I18n.t("recover.notConnected")), draw().item("recover.failed").label());
        assertEquals(Tone.WARNING, draw().item("recover.failed").tone());
    }
}
