package app.unichat.web;

import app.unichat.CoreAlone;
import app.unichat.Present;
import app.unichat.api.CloudSync;
import app.unichat.api.VaultView;
import app.unichat.cloud.VaultFixture;
import app.unichat.service.FakeSession;
import app.unichat.service.MockChatService;
import app.unichat.service.WindowStates;
import app.unichat.service.WindowViews;
import app.unichat.support.I18n;
import app.unichat.support.Later;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Clock;
import java.time.ZoneId;

import static app.unichat.web.WebSettingsSteps.item;
import static app.unichat.web.WebSettingsSteps.itemQuery;
import static app.unichat.web.WebSteps.quoted;
import static app.unichat.web.WebSteps.settled;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Ajustes → Nube → Bóveda in the web window, over an account in memory: a vault made and its code kept (copied, saved,
 * printed, two groups typed back, taken off the clipboard after), a locked one opened, the key changed, the vault turned
 * off; and a computer's name, written by whoever named it, shown only as text.
 */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class WebVaultUiTest {
    private static final String PASSWORD = "una contraseña larga";
    private static final String LAPTOP = "2c7b4a4f-1e2d-4d1f-8b62-7a3e8d2f3c55";
    /** What the page hands the clipboard, saves and prints, kept in the page (headless Chrome has none of its own to read). */
    private static final String WATCH = "window.clip = null; navigator.clipboard.writeText = t => { window.clip = t; return Promise.resolve(); };"
            + " navigator.clipboard.readText = () => Promise.resolve(window.clip);"
            + " window.blobs = []; const made = URL.createObjectURL; URL.createObjectURL = b => { blobs.push(b); return made(b); };"
            + " window.revoked = []; const gone = URL.revokeObjectURL; URL.revokeObjectURL = u => { revoked.push(u); gone(u); };"
            + " window.saved = []; HTMLAnchorElement.prototype.click = function () { saved.push(this.download);"
            + " queueMicrotask(() => { window.revokedRightAfter = revoked.length; }); };"
            + " window.printed = []; window.print = () => printed.push(document.body.classList.contains('printing-code')); 0";
    @TempDir
    Path dir;
    private final MockChatService svc = new MockChatService();
    private final Later now = (ms, r) -> {
        Thread.ofVirtual().start(r);
        return () -> { };
    };
    private final WindowViews views = WindowViews.start(svc, WindowStates.shared(), now, Clock.system(ZoneId.systemDefault()));
    @SuppressWarnings("NullAway.Init") // the @BeforeEach makes it
    private VaultFixture account;

    @BeforeEach
    void account() throws Exception {
        account = new VaultFixture(dir);
    }

    @AfterEach
    void back() throws Exception {
        WindowViews.forget(svc);
        WindowStates.shared().flush();
        account.close();
    }

    private void open(WebPage p, CoreAlone core) throws java.io.IOException, InterruptedException {
        views.useSession(new FakeSession(account.cloud()));
        WebSettingsSteps.open(p, core, views, "cloud");
        var _ = p.eval(WATCH);
    }

    private static void press(WebPage p, String id) throws java.io.IOException, InterruptedException {
        p.waitFor(itemQuery(id) + "?.querySelector('button') != null");
        p.click(item(id) + " button");
    }

    private static String option(String id, String option) { return item(id) + " [data-option=" + quoted(option) + "]"; }

    private static String says(String text) {
        return "document.querySelector('#settings').textContent.includes(" + quoted(text) + ")";
    }

    /** The code the page shows, as one would copy it from there (two lines, read as one). */
    private static String codeShown(WebPage p) throws java.io.IOException, InterruptedException {
        p.waitFor(itemQuery("vault.code") + " !== null");
        return Present.of(p.eval(itemQuery("vault.code") + ".querySelector('pre.vault-code').textContent.replace('\\n', '')"));
    }

    private void typeGroups(WebPage p, String code) throws java.io.IOException, InterruptedException {
        press(p, "vault.code.next");
        p.waitFor("document.querySelector('[data-item^=\"vault.code.group.\"]') !== null");
        String[] groups = code.split("-");
        String asked = Present.of(p.eval("[...document.querySelectorAll('[data-item^=\"vault.code.group.\"]')].map(e => e.dataset.item.split('.').pop()).join(',')"));
        for (String g : asked.split(",")) {
            p.type(item("vault.code.group." + g) + " input", groups[app.unichat.Present.of(app.unichat.support.Numbers.intOf(g)) - 1]);
        }
        settled(p);
        press(p, "vault.code.check");
    }

    @Test
    void aVaultIsMadeItsCodeKeptAndChecked() throws Exception {
        try (CoreAlone core = CoreAlone.start(svc); HeadlessChrome chrome = HeadlessChrome.start(); WebPage p = chrome.page()) {
            open(p, core);
            press(p, "vault.create");
            press(p, "vault.newCode");
            String code = codeShown(p);
            assertEquals("1", p.eval("String(" + itemQuery("vault.code") + ".querySelector('pre.vault-code').textContent.split('\\n').length - 1)"),
                    "two lines, so large text never cuts it");
            p.click(option("vault.code", "copy"));
            p.waitFor("window.clip === " + quoted(code));
            p.waitFor(says(I18n.t("settings.vault.code.copied")));
            p.click(option("vault.code", "save"));
            assertEquals(I18n.t("settings.vault.code.fileName"), p.eval("saved[0]"), "downloaded as a text file");
            assertEquals(I18n.t("settings.vault.code.file", code), p.eval("blobs[0].text()"), "with the code and what it is");
            p.waitFor("window.revoked.length === 1");
            assertEquals("0", p.eval("String(window.revokedRightAfter)"), "its address lives past the click's tick: the download starts after it");
            p.click(option("vault.code", "print"));
            assertEquals("[true]", p.eval("JSON.stringify(printed)"), "printed with only the code shown");
            assertFalse(Boolean.parseBoolean(p.eval("document.body.classList.contains('printing-code')")), "the page back after");
            typeGroups(p, code);
            p.waitFor(itemQuery("vault.code") + " === null && " + itemQuery("vault.newCode") + " !== null");
            p.waitFor("window.clip === ''");
            assertFalse(account.cloud().vault().vaultView().get().codeUnconfirmed(), "kept");
        }
    }

    @Test
    void whatThePersonCopiedOverTheCodeIsLeftOnTheClipboard() throws Exception {
        try (CoreAlone core = CoreAlone.start(svc); HeadlessChrome chrome = HeadlessChrome.start(); WebPage p = chrome.page()) {
            open(p, core);
            press(p, "vault.create");
            press(p, "vault.newCode");
            codeShown(p);
            p.click(option("vault.code", "copy"));
            p.waitFor("window.clip !== null");
            var _ = p.eval("window.clip = 'algo suyo'; 0");
            press(p, "vault.cancel");
            p.waitFor(itemQuery("vault.code.notKept") + " !== null");
            settled(p);
            assertEquals("algo suyo", p.eval("window.clip"), "never theirs to empty");
        }
    }

    @Test
    void aLockedVaultIsOpenedWithItsPasswordOrDeclined() throws Exception {
        account.otherComputerMadeIt(PASSWORD);
        try (CoreAlone core = CoreAlone.start(svc); HeadlessChrome chrome = HeadlessChrome.start(); WebPage p = chrome.page()) {
            open(p, core);
            press(p, "vault.decline");
            press(p, "vault.openIt");
            p.waitFor(itemQuery("vault.open.PASSWORD.secret") + " !== null");
            assertEquals("password", p.eval(itemQuery("vault.open.PASSWORD.secret") + ".querySelector('input').type"), "typed unseen");
            p.type(item("vault.open.PASSWORD.secret") + " input", PASSWORD);
            settled(p);
            press(p, "vault.open.PASSWORD");
            p.waitFor(says(I18n.t("settings.vault.open")));
            assertEquals(CloudSync.VaultState.OPEN, account.cloud().syncNow().get().vault());
        }
    }

    @Test
    void theKeyIsChangedWithTheComputersListed() throws Exception {
        String code = account.otherComputerMadeIt(PASSWORD);
        account.anotherComputer(LAPTOP, "Portátil");
        account.cloud().vault().openVault(VaultView.Way.RECOVERY, code.toCharArray()).get();
        account.cloud().syncNow().get(); // a round with the keys as they are: one changed after it is told
        account.anotherComputer(VaultFixture.OTHER, "Escritorio"); // set up again: another key under the same machine
        account.cloud().syncNow().get();
        try (CoreAlone core = CoreAlone.start(svc); HeadlessChrome chrome = HeadlessChrome.start(); WebPage p = chrome.page()) {
            open(p, core);
            press(p, "vault.changeKey");
            p.waitFor(says(I18n.t("settings.vault.change.refused", "Escritorio")));
            assertTrue(Boolean.parseBoolean(p.eval(says("Portátil"))), "the laptop gets it");
            press(p, "vault.change.go");
            codeShown(p);
            p.waitFor(says(I18n.t("settings.vault.change.refusedAfter", "Escritorio")));
            assertTrue(account.offeredTheKey(LAPTOP), "the computers listed are offered the new key");
            assertFalse(account.offeredTheKey(VaultFixture.OTHER), "one whose key changed, not accepted, isn't");
            press(p, "vault.change.done");
            p.waitFor(itemQuery("vault.changeKey") + " !== null");
        }
    }

    @Test
    void turningOffIsAskedTwice() throws Exception {
        try (CoreAlone core = CoreAlone.start(svc); HeadlessChrome chrome = HeadlessChrome.start(); WebPage p = chrome.page()) {
            open(p, core);
            press(p, "vault.create");
            press(p, "vault.turnOff");
            press(p, "vault.next");
            press(p, "vault.yes");
            p.waitFor(itemQuery("vault.create") + " !== null");
            assertEquals(CloudSync.VaultState.NONE, account.cloud().vault().vaultView().get().state());
        }
    }

    @Test
    void aComputersNameIsTextEverywhere() throws Exception {
        String late = "5f0e7d7c-4b5a-4a4c-9e95-0d6b1a5c6f88";
        String code = account.otherComputerMadeIt(PASSWORD);
        account.cloud().vault().openVault(VaultView.Way.RECOVERY, code.toCharArray()).get();
        account.anotherComputer(late, "<img src=x onerror=\"window.bad=1\">" + "x".repeat(300) + "\u202E");
        account.cloud().syncNow().get();
        try (CoreAlone core = CoreAlone.start(svc); HeadlessChrome chrome = HeadlessChrome.start(); WebPage p = chrome.page()) {
            open(p, core);
            p.waitFor(itemQuery("vault.computer." + late) + " !== null");
            String shown = Present.of(p.text(item("vault.computer." + late)));
            assertTrue(shown.contains("<img"), "the name as written, as text: " + shown);
            assertFalse(shown.contains("x".repeat(100)) || shown.contains("\n") || shown.contains("\u202E"), "one line, cut, no marks: " + shown);
            press(p, "vault.computer." + late + ".remove");
            p.waitFor(says(I18n.t("settings.vault.change.receive")));
            assertEquals("0", p.eval("String(document.querySelectorAll('#settings img').length)"), "no element made of it");
            assertEquals("undefined", p.eval("typeof window.bad"));
        }
    }
}
