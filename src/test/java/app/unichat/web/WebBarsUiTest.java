package app.unichat.web;

import app.unichat.CoreAlone;
import app.unichat.Present;
import app.unichat.api.AppUpdates;
import app.unichat.api.Bars;
import app.unichat.api.Core;
import app.unichat.api.WindowState;
import app.unichat.model.Account;
import app.unichat.model.AccountStatus;
import app.unichat.model.Chat;
import app.unichat.model.ConnectionState;
import app.unichat.model.Network;
import app.unichat.service.FakeUpdates;
import app.unichat.service.ToldService;
import app.unichat.service.WindowStates;
import app.unichat.service.WindowViews;
import app.unichat.settings.Settings;
import app.unichat.support.ManualLater;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.time.Clock;
import java.time.ZoneId;
import java.util.List;

import static app.unichat.web.WebSteps.quoted;
import static app.unichat.web.WebSteps.ready;
import static app.unichat.web.WebSteps.settled;
import static org.junit.jupiter.api.Assertions.assertEquals;

/** The web window draws the bars the core says ({@code bars}): the banner, the update, the account alerts, the toasts. */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class WebBarsUiTest {
    private final ToldService svc = new ToldService();
    private final AppUpdates before = Core.updates();
    private final WindowViews views = WindowViews.start(svc, WindowStates.shared(), new ManualLater(), Clock.system(ZoneId.systemDefault()));

    @AfterEach
    void clean() {
        Core.use(before);
        WindowViews.forget(svc);
        WindowStates.shared().flush();
        Settings.get().clearSession();
    }

    /** The id the page speaks to the core as. */
    private static String windowId(WebPage p) throws java.io.IOException, InterruptedException {
        return Present.of(p.eval("import('./client.js').then(m => m.windowId)"));
    }

    @Test
    void theBannerSaysWhatTheCoreSays() throws Exception {
        try (CoreAlone core = CoreAlone.start(svc); HeadlessChrome chrome = HeadlessChrome.start(); WebPage p = chrome.page()) {
            ready(p, core);
            Bars.Banner said = Present.of(views.bars(windowId(p)).banner());
            p.waitFor("document.getElementById('banner')?.textContent === " + quoted(said.text()));
            svc.connection(ConnectionState.ONLINE, true);
            p.waitFor("document.getElementById('banner') === null");
        }
    }

    @Test
    void anUpdateCanBeDownloadedOrDismissed() throws Exception {
        FakeUpdates updates = new FakeUpdates();
        Core.use(updates);
        try (CoreAlone core = CoreAlone.start(svc); HeadlessChrome chrome = HeadlessChrome.start(); WebPage p = chrome.page()) {
            ready(p, core);
            Bars.UpdateLine line = Present.of(views.bars(windowId(p)).update());
            p.waitFor("document.querySelector('#update .text')?.textContent === " + quoted(line.text()));
            assertEquals(line.address(), p.eval("document.querySelector('#update a.download').getAttribute('href')"));
            assertEquals(line.downloadA11y(), p.eval("document.querySelector('#update a.download').getAttribute('aria-label')"));
            assertEquals(line.dismiss(), p.eval("document.querySelector('#update button.dismiss').getAttribute('aria-label')"));
            p.click("#update button.dismiss");
            p.waitFor("document.getElementById('update') === null");
            assertEquals(List.of(FakeUpdates.RELEASE), updates.dismissed());
        }
    }

    @Test
    void aClosedSessionIsSaidAtTheFootWithItsFix() throws Exception {
        Network withChats = svc.chats().stream().filter(c -> !c.bridgeBot() && !c.space()).map(Chat::network).findFirst().orElseThrow();
        svc.accounts(new Account("a", withChats, "Personal", AccountStatus.NEEDS_LOGIN, null));
        try (CoreAlone core = CoreAlone.start(svc); HeadlessChrome chrome = HeadlessChrome.start(); WebPage p = chrome.page()) {
            ready(p, core);
            String window = windowId(p);
            Bars.AccountAlert alert = views.bars(window).alerts().getFirst();
            p.waitFor("document.querySelector('.alerts .alert .line')?.textContent === " + quoted(alert.line()));
            assertEquals(alert.fixA11y(), p.eval("document.querySelector('.alerts .alert button.fix').getAttribute('aria-label')"));
            assertEquals(alert.fix(), p.text(".alerts .alert button.fix"));
            p.click(".alerts .alert button.fix");
            settled(p);
            assertEquals(new WindowState.Sheet(WindowState.Sheet.Kind.SETTINGS, withChats, "addAccount"),
                    WindowStates.shared().of(window).place().sheet());
            WindowStates.shared().of(window).closeSheet();
        }
    }

    @Test
    void aToastShowsForTheTimeTheCoreSays() throws Exception {
        try (CoreAlone core = CoreAlone.start(svc); HeadlessChrome chrome = HeadlessChrome.start(); WebPage p = chrome.page()) {
            ready(p, core);
            settled(p);
            String window = windowId(p);
            views.toasts().tell(window, "hola");
            p.waitFor("document.querySelector('#toast[role=status]')?.textContent === 'hola'");
            assertEquals("3000", p.eval("document.getElementById('toast').dataset.millis"));
            p.reducedMotion(true);
            views.toasts().tell(window, "otra");
            p.waitFor("document.querySelector('#toast[role=status]')?.textContent === 'otra'");
            assertEquals("5000", p.eval("document.getElementById('toast').dataset.millis"));
        }
    }

    @Test
    void aPreferencesWarningIsShownAsAToast() throws Exception {
        svc.warning("x");
        try (CoreAlone core = CoreAlone.start(svc); HeadlessChrome chrome = HeadlessChrome.start(); WebPage p = chrome.page()) {
            ready(p, core);
            p.waitFor("document.querySelector('#toast[role=status]')?.textContent === 'x'");
        }
    }
}
