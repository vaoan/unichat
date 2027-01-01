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
import app.unichat.service.ArchiveWaking;
import app.unichat.service.FakeUpdates;
import app.unichat.service.SendAs;
import app.unichat.service.UploadQueue;
import app.unichat.service.ToldService;
import app.unichat.service.WindowStates;
import app.unichat.service.WindowViews;
import app.unichat.settings.Settings;
import app.unichat.support.ManualLater;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;
import org.jspecify.annotations.Nullable;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.ZoneId;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.DoubleConsumer;

import static app.unichat.web.WebSteps.quoted;
import static app.unichat.web.WebSteps.ready;
import static app.unichat.web.WebSteps.settled;
import static app.unichat.web.WebSteps.windowId;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The web window draws the bars the core says ({@code bars}): the banner, the update, the account alerts, the toasts,
 * and the task bars one above the other.
 */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class WebBarsUiTest {
    private final WorkingService svc = new WorkingService();
    private final AppUpdates before = Core.updates();
    private final ManualLater later = new ManualLater();
    private final WindowViews views = WindowViews.start(svc, WindowStates.shared(), later, Clock.system(ZoneId.systemDefault()));
    @TempDir Path dir;

    /** The demo whose archive the test wakes and whose files to send stay going up until the test ends. */
    private static final class WorkingService extends ToldService {
        final CompletableFuture<Void> sending = new CompletableFuture<>();
        final List<Runnable> wakingHeard = new CopyOnWriteArrayList<>();
        volatile ArchiveWaking.@Nullable Waking waking;

        @Override public ArchiveWaking.@Nullable Waking waking() { return waking; }
        @Override public void addWakingListener(Runnable l) { wakingHeard.add(l); }
        @Override public void removeWakingListener(Runnable l) { wakingHeard.remove(l); }

        @Override
        public CompletableFuture<Void> sendQueuedFile(String chatId, Path file, @Nullable String replyToId, SendAs as, DoubleConsumer progress) {
            return sending;
        }

        void wake(ArchiveWaking.@Nullable Waking w) {
            waking = w;
            wakingHeard.forEach(Runnable::run);
        }
    }

    @AfterEach
    void clean() {
        Core.use(before);
        UploadQueue.of(svc).cancel();
        svc.sending.complete(null);
        UploadQueue.forget(svc);
        WindowViews.forget(svc);
        WindowStates.shared().flush();
        Settings.get().clearSession();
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

    @Test
    void theCoresTasksShowOneAboveTheOther() throws Exception {
        Chat chat = WebSteps.inboxChats(svc).getFirst();
        Path a = Files.writeString(dir.resolve("nota.txt"), "hola");
        Path b = Files.writeString(dir.resolve("otra.txt"), "adiós");
        try (CoreAlone core = CoreAlone.start(svc); HeadlessChrome chrome = HeadlessChrome.start(); WebPage p = chrome.page()) {
            ready(p, core);
            settled(p);
            String window = windowId(p);
            UploadQueue.of(svc).addAll(List.of(new UploadQueue.Upload(chat.id(), a, null, SendAs.DOCUMENT),
                    new UploadQueue.Upload(chat.id(), b, null, SendAs.DOCUMENT)));
            svc.wake(new ArchiveWaking.Waking(ArchiveWaking.Step.CHATS, 2, 10));
            later.runAll(); // the core tells the windows once for both
            List<Bars.TaskLine> said = views.bars(window).tasks();
            p.waitFor("String([...document.querySelectorAll('.tasks .task')].map(t => t.dataset.id)) === 'uploads,waking'");
            assertEquals(said.get(0).what(), p.text(".tasks .task[data-id=uploads] .what"));
            assertEquals(said.get(1).count(), p.text(".tasks .task[data-id=waking] .count"));
            assertEquals("0.2", p.eval("String(document.querySelector('.tasks .task[data-id=waking] progress').value)"));
            assertEquals(said.get(0).a11y(), p.eval("document.querySelector('.tasks .task[data-id=uploads]').getAttribute('aria-label')"));

            p.click(".tasks .task[data-id=uploads] button.where");
            settled(p);
            assertEquals(chat.id(), WindowStates.shared().of(window).place().chatId(), "its chat opens through the core");

            Bars.TaskAction cancel = said.get(0).actions().getFirst();
            assertEquals(cancel.a11y(), p.eval("document.querySelector('.tasks .task[data-id=uploads] .actions button').getAttribute('aria-label')"));
            p.click(".tasks .task[data-id=uploads] .actions button");
            settled(p);
            assertEquals(1, UploadQueue.of(svc).status().total(), "what hadn't started is dropped: the one going up stays");
        }
    }

    /**
     * A screen reader hears a task when what it does changes (one appears, a step begins), never each count or second:
     * the lines aren't live regions, one region says what each does.
     */
    @Test
    void theTasksAreSaidWhenWhatTheyDoChangesNotAtEveryCount() throws Exception {
        try (CoreAlone core = CoreAlone.start(svc); HeadlessChrome chrome = HeadlessChrome.start(); WebPage p = chrome.page()) {
            ready(p, core);
            settled(p);
            String window = windowId(p);
            svc.wake(new ArchiveWaking.Waking(ArchiveWaking.Step.CHATS, 2, 10));
            later.runAll();
            Bars.TaskLine waking = views.bars(window).tasks().getFirst();
            p.waitFor("document.querySelector('.tasks .task[data-id=waking] .count')?.textContent === " + quoted(waking.count()));
            assertEquals("0", p.eval("String(document.querySelectorAll('.tasks .task[role=status], .tasks .task[aria-live]').length)"),
                    "a line isn't a live region: its count would be said each time it moves");
            assertEquals(waking.what(), p.eval("document.querySelector('.tasks-said[role=status]').textContent"));
            svc.wake(new ArchiveWaking.Waking(ArchiveWaking.Step.CHATS, 3, 10));
            later.runAll();
            String moved = views.bars(window).tasks().getFirst().count();
            p.waitFor("document.querySelector('.tasks .task[data-id=waking] .count')?.textContent === " + quoted(moved));
            assertEquals(waking.what(), p.eval("document.querySelector('.tasks-said[role=status]').textContent"), "the count moved: nothing new said");
        }
    }

    /**
     * Changes of the bars told in a row have the page ask for them one call at a time, and once more after, never once each.
     * Its asks are counted while held, so other news (the disk, the update check, the demo's own) can't add one meanwhile:
     * news coming while an ask is on its way only asks once more after it, however many (CI: one late news merged into the
     * held ask made the count one short of one ask a news). The hold starts only while no ask is on its way: one already
     * going came back held, counted as none.
     */
    @Test
    void barChangesInARowAskForTheBarsOneAtATime() throws Exception {
        try (CoreAlone core = CoreAlone.start(svc); HeadlessChrome chrome = HeadlessChrome.start(); WebPage p = chrome.page()) {
            p.beforeEachLoad(WebSteps.WATCH + "window.banners = watch('bars', 'banner');");
            ready(p, core);
            settled(p);
            // Held from a look that sees no ask on its way, its counts kept in that same turn of the page: an ask of other
            // news already going when the hold began came back held though it never counted as one (at most 0, CI).
            p.waitFor("window.banners.now === 0 && Object.assign(window.banners, {holding: true, most: 0, from: window.banners.asked,"
                    + " heardFrom: window.heard.bars ?? 0})");
            String[] from = Present.of(p.eval("window.banners.from + ',' + window.banners.heardFrom")).split(",");
            int asked = Integer.parseInt(from[0]);
            int heard = Integer.parseInt(from[1]);
            for (ConnectionState s : List.of(ConnectionState.CONNECTING, ConnectionState.ONLINE, ConnectionState.CONNECTING)) svc.connection(s, true);
            p.waitFor("window.heard.bars >= " + (heard + 3) + " && window.banners.held.length === 1");
            assertEquals("1", p.eval("String(window.banners.most)"), "one ask on its way, however many changes");
            assertEquals(String.valueOf(asked + 1), p.eval("String(window.banners.asked)"), "news meanwhile asks nothing yet");
            // The answer let go, the next held again: the one more ask the news meanwhile owe, counted before it comes back.
            var _ = p.eval("(window.banners.release(), window.banners.holding = true) && 0");
            p.waitFor("window.banners.held.length === 1");
            assertEquals(String.valueOf(asked + 2), p.eval("String(window.banners.asked)"), "the one on its way, then once more, never once each");
            assertEquals("1", p.eval("String(window.banners.most)"));
            var _ = p.eval("window.banners.release() || 0");
            settled(p);
        }
    }

    /** Task lines come and go while the region that says them stays: the page draws each time, and never stops. */
    @Test
    void taskLinesComeAndGoWhileTheRegionStays() throws Exception {
        try (CoreAlone core = CoreAlone.start(svc); HeadlessChrome chrome = HeadlessChrome.start(); WebPage p = chrome.page()) {
            ready(p, core);
            settled(p);
            for (int round = 0; round < 3; round++) {
                svc.wake(new ArchiveWaking.Waking(ArchiveWaking.Step.CHATS, 2, 10));
                later.runAll();
                p.waitFor("document.querySelector('.tasks .task[data-id=waking]') !== null");
                svc.wake(null);
                later.runAll();
                p.waitFor("document.querySelector('.tasks .task') === null");
                assertEquals("1", p.eval("String(document.querySelectorAll('.tasks-said[role=status]').length)"), "the region stays");
            }
            assertEquals("false", p.eval("String(document.querySelector('.tasks-said').parentElement.matches('main'))"),
                    "the region and its lines are one element of their own: a view never draws several roots that come and go");
        }
    }

    /** The banner comes and goes inside the bars' own element: a view never draws several roots that come and go. */
    @Test
    void theBannerComesAndGoesInsideTheBarsOwnElement() throws Exception {
        try (CoreAlone core = CoreAlone.start(svc); HeadlessChrome chrome = HeadlessChrome.start(); WebPage p = chrome.page()) {
            ready(p, core);
            for (int round = 0; round < 2; round++) {
                svc.connection(ConnectionState.CONNECTING, true);
                p.waitFor("document.querySelector('#banner') !== null");
                assertEquals("true", p.eval("String(document.querySelector('#banner').parentElement.matches('.bars'))"));
                svc.connection(ConnectionState.ONLINE, true);
                p.waitFor("document.querySelector('#banner') === null");
            }
        }
    }
}
