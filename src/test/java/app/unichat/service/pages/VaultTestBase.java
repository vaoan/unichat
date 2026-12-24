package app.unichat.service.pages;

import app.unichat.api.CloudSync;
import app.unichat.api.VaultView;
import app.unichat.cloud.VaultFixture;
import app.unichat.service.FakeSession;
import app.unichat.service.MockChatService;
import app.unichat.support.I18n;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Semaphore;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** What the vault page's tests share: the core's cloud page over an account in memory, one window's view of it, and how they look and press. */
abstract class VaultTestBase { // NOPMD: AbstractClassWithoutAbstractMethod, a base for the vault page's tests, never run alone
    protected static final String PASSWORD = "una contraseña larga";
    protected static final String LAPTOP = "2c7b4a4f-1e2d-4d1f-8b62-7a3e8d2f3c55";
    @TempDir
    Path dir;
    protected VaultFixture account;
    protected final CloudPage page = new CloudPage();
    /** Released each time the page says what it shows changed on its own (a read landed, a step ended). */
    protected final Semaphore told = new Semaphore(0);
    protected Context c;

    @BeforeEach
    void account() throws Exception {
        account = new VaultFixture(dir);
        c = window("w");
    }

    @AfterEach
    void close() throws Exception {
        account.close();
    }

    protected Context window(String id) {
        Context any = Contexts.of(new MockChatService(), new FakeSession(account.cloud()), told::release);
        return new Context(any.svc(), id, any.place(), any.toast(), any.session(), any.later(), any.clock(), new Steps(), any.changed(), true);
    }

    /** The page as {@code w}'s window sees it: its step, if one is under way, else the page. */
    protected static Drawn drawn(CloudPage page, Context w) {
        Step step = w.steps().step(page.id());
        return step != null ? step.draw(w) : page.draw(w);
    }

    protected Drawn draw() { return drawn(page, c); }

    protected boolean says(Drawn d, String text) {
        return d.page().groups().stream().flatMap(g -> g.items().stream())
                .anyMatch(i -> i.label().contains(text) || i.help().contains(text));
    }

    protected boolean says(String text) { return says(draw(), text); }

    /** Waits until {@code ready}, woken by each change the page tells (never by time). */
    protected void until(BooleanSupplier ready) throws InterruptedException {
        while (!ready.getAsBoolean()) told.acquire();
    }

    protected void waitFor(String text) throws InterruptedException {
        until(() -> says(text));
    }

    protected void waitOpen() throws InterruptedException {
        waitFor(I18n.t("settings.vault.open"));
    }

    protected void press(String id) throws ExecutionException, InterruptedException {
        var _ = draw().press(id, "").get();
    }

    protected CloudSync.VaultState round() throws InterruptedException, ExecutionException {
        return account.cloud().syncNow().get().vault();
    }

    /** This computer opened the vault another made, with a password and a laptop besides. */
    protected void openedWithOthers() throws Exception { // NOPMD: SignatureDeclareThrowsException, it passes on Vault.Exists, which only Exception names outside cloud
        String code = account.otherComputerMadeIt(PASSWORD);
        account.anotherComputer(LAPTOP, "Portátil");
        account.cloud().vault().openVault(VaultView.Way.RECOVERY, code.toCharArray()).get();
        assertEquals(CloudSync.VaultState.OPEN, round());
    }
}
