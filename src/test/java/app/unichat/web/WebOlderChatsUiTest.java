package app.unichat.web;

import app.unichat.CoreAlone;
import app.unichat.Present;
import app.unichat.api.Bars;
import app.unichat.api.LoadOlderChats;
import app.unichat.api.LoadOlderChats.OlderChatsPlan;
import app.unichat.api.WindowState;
import app.unichat.api.WindowState.Sheet;
import app.unichat.model.Network;
import app.unichat.service.DemoOlderChats;
import app.unichat.service.OlderChats;
import app.unichat.service.TaskLines;
import app.unichat.service.WindowStates;
import app.unichat.service.WindowViews;
import app.unichat.settings.Settings;
import app.unichat.support.ManualLater;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.io.IOException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

import static app.unichat.web.WebSteps.quoted;
import static app.unichat.web.WebSteps.ready;
import static app.unichat.web.WebSteps.settled;
import static app.unichat.web.WebSteps.until;
import static app.unichat.web.WebSteps.windowId;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The web window draws "Load older chats" as the core asks it ({@code loadOlder}), and the run's answers as the core says them. */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class WebOlderChatsUiTest {
    /** How long the core gathers the bars' changes before it tells the windows ({@code Tasks.COALESCE_MS}). */
    private static final long COALESCE_MS = 100;
    /** How long an older chats' answer shows ({@code Tasks.RESULT_MS}). */
    private static final long RESULT_MS = 6000;

    private final DemoOlderChats svc = new DemoOlderChats();
    private final ManualLater later = new ManualLater();
    private final WindowViews views = WindowViews.start(svc, WindowStates.shared(), later,
            Clock.fixed(Instant.parse("2030-03-04T12:30:00Z"), ZoneOffset.UTC));

    WebOlderChatsUiTest() {
        svc.skipDemoPauses();
    }

    @AfterEach
    void clean() {
        WindowViews.forget(svc);
        WindowStates.shared().flush();
        Settings.get().clearSession();
        svc.stop();
    }

    private static WindowState place(WebPage p) throws IOException, InterruptedException {
        return WindowStates.shared().of(windowId(p));
    }

    private LoadOlderChats older(WebPage p) throws IOException, InterruptedException {
        return views.older(windowId(p));
    }

    /** The core puts the sheet for {@code n} (null: every network) in the page's place, and the page draws its frame. */
    private static void sheet(WebPage p, @org.jspecify.annotations.Nullable Network n) throws IOException, InterruptedException {
        place(p).showSheet(new Sheet(Sheet.Kind.OLDER_CHATS, n, ""));
        p.waitFor("document.querySelector('#sheet[data-kind=OLDER_CHATS]') !== null");
        settled(p);
    }

    /** Each plan as the page draws it: its network, name, lines and what a screen reader says. */
    private static JsonNode plansDrawn(WebPage p) throws IOException, InterruptedException {
        return HeadlessChrome.JSON.readTree(Present.of(p.eval("JSON.stringify([...document.querySelectorAll('.older-chats .plan')]"
                + ".map(e => ({network: e.dataset.network, name: e.querySelector('.name')?.textContent ?? null,"
                + " lines: [...e.querySelectorAll('.line')].map(l => l.textContent), a11y: e.getAttribute('aria-label')})))")));
    }

    private static JsonNode plansOfTheCore(List<OlderChatsPlan> plans) {
        List<Object> out = new ArrayList<>();
        for (OlderChatsPlan plan : plans) {
            out.add(java.util.Map.of("network", plan.network().name(), "name", plan.name(), "lines", plan.lines(), "a11y", plan.a11y()));
        }
        return HeadlessChrome.JSON.valueToTree(out);
    }

    private static String loadDisabled(WebPage p) throws IOException, InterruptedException {
        return Present.of(p.eval("String(document.getElementById('older-load')?.disabled)"));
    }

    @Test
    void theSheetSaysWhatWillHappenPerNetwork() throws Exception {
        try (CoreAlone core = CoreAlone.start(svc); HeadlessChrome chrome = HeadlessChrome.start(); WebPage p = chrome.page()) {
            ready(p, core);
            sheet(p, null);
            LoadOlderChats.OlderChatsView v = older(p).view(List.of());
            assertTrue(v.plans().size() >= 4, "the demo's bridged networks with a step: " + v.plans());
            assertEquals(plansOfTheCore(v.plans()), plansDrawn(p), "each plan's lines and what it says, as the core words them");
            assertEquals(v.title(), p.text("#older-chats-title"));
            assertEquals(v.title(), p.eval("document.getElementById('sheet').getAttribute('aria-label') ?? "
                    + "document.getElementById(document.getElementById('sheet').getAttribute('aria-labelledby'))?.textContent"),
                    "the sheet is named by its title");
            assertEquals(v.traffic(), p.text(".older-chats .traffic"));
            until(p, "document.activeElement?.id === 'older-cancel'");
            assertEquals(v.cancel(), p.text("#older-cancel"), "Cancel has the focus");
            assertEquals(v.load(), p.text("#older-load"));
            assertEquals("false", loadDisabled(p), "the others run without Instagram");
            OlderChatsPlan instagram = v.plans().stream().filter(x -> x.network() == Network.INSTAGRAM).findFirst().orElseThrow();
            assertEquals(instagram.tick(), p.text(".older-chats .tick[data-network=INSTAGRAM]"));
            assertEquals(instagram.risk(), p.text(".older-chats .risk[data-network=INSTAGRAM]"));
            assertEquals("false", p.eval("String(document.querySelector('.older-chats .tick[data-network=INSTAGRAM] input').checked)"),
                    "off on each opening");
            p.key("Escape");
            until(p, "document.getElementById('sheet') === null");
            settled(p);
            assertEquals(Sheet.NONE, place(p).place().sheet(), "Esc closes it in the core");
            assertEquals(List.of(), svc.asked(), "and nothing ran");

            sheet(p, Network.INSTAGRAM);
            until(p, "document.querySelectorAll('.older-chats .plan').length === 1");
            assertEquals("true", loadDisabled(p), "Instagram alone, unticked: nothing would run");
            p.click(".older-chats .tick[data-network=INSTAGRAM] input");
            until(p, "document.getElementById('older-load').disabled === false");
            assertTrue(older(p).view(List.of(Network.INSTAGRAM)).loadable(), "the core's word, asked again on the tick");
            p.click(".older-chats .tick[data-network=INSTAGRAM] input");
            until(p, "document.getElementById('older-load').disabled === true");
        }
    }

    @Test
    void loadingRunsAndEachResultShowsForItsTime() throws Exception {
        try (CoreAlone core = CoreAlone.start(svc); HeadlessChrome chrome = HeadlessChrome.start(); WebPage p = chrome.page()) {
            ready(p, core);
            settled(p);
            sheet(p, null);
            assertEquals("false", loadDisabled(p));
            p.click(".older-chats .tick[data-network=INSTAGRAM] input");
            until(p, "document.querySelector('.older-chats .tick[data-network=INSTAGRAM] input').checked === true");
            settled(p);
            p.click("#older-load");
            until(p, "document.getElementById('sheet') === null");
            settled(p);
            assertEquals(List.of(List.of(Network.TELEGRAM, Network.WHATSAPP, Network.DISCORD, Network.GOOGLE_MESSAGES, Network.INSTAGRAM)),
                    svc.asked(), "Load runs the plans that run, Instagram ticked");
            assertEquals(Sheet.NONE, place(p).place().sheet(), "and the core closed the sheet");

            OlderChats.Loading end = Present.of(svc.loading());
            assertEquals(OlderChats.Stage.DONE, end.stage());
            assertTrue(later.pending() > 0, "the core's tell and the answers' end wait on its timers");
            later.runDue(COALESCE_MS);
            Bars.TaskLine line = views.bars(windowId(p)).tasks().stream().filter(t -> t.id().equals(TaskLines.OLDER_CHATS)).findFirst()
                    .orElseThrow(() -> new AssertionError("the core says the answers"));
            String said = line.what();
            assertTrue(end.answers().size() == 5 && !said.isBlank(), "each network's answer: " + said);
            until(p, "document.querySelector('.tasks .task[data-id=olderChats] .what')?.textContent === " + quoted(said));

            later.runDue(RESULT_MS);
            later.runDue(COALESCE_MS);
            until(p, "document.querySelector('.tasks .task[data-id=olderChats]') === null");
        }
    }
}
