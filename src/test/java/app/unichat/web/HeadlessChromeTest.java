package app.unichat.web;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The web window's tests drive a Chrome of their own, headless: pages, modules, input, permissions, files, its end. */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class HeadlessChromeTest {
    private static final Map<String, String> FILES = Map.of(
            "/index.html", """
                    <!doctype html><html><body>
                    <h1 id="title">Hello</h1>
                    <button id="b" onclick="document.body.dataset.clicked = 'yes'">Press</button>
                    <input id="t" onkeydown="if (event.key === 'Enter') document.body.dataset.sent = this.value">
                    <input id="f" type="file" multiple onchange="document.body.dataset.chosen = [...this.files].map(f => f.name).join(',')">
                    <div id="drop" style="width:200px;height:200px" ondragover="event.preventDefault()"
                         ondrop="event.preventDefault(); document.body.dataset.dropped = [...event.dataTransfer.files].map(f => f.name).join(',')">drop</div>
                    <script type="module" src="a.js"></script>
                    </body></html>""",
            "/a.js", "import { word } from './b.js'; document.body.dataset.module = word;",
            "/b.js", "export const word = 'imported';",
            "/throws.html", "<!doctype html><script type=\"module\">await Promise.resolve(); throw new Error('broken page');</script>",
            "/moving.html", "<!doctype html><div id=\"cover\" style=\"position:fixed;inset:0;z-index:1\"></div>"
                    + "<button id=\"m\" style=\"position:absolute;left:10px;top:10px\" onclick=\"document.body.dataset.hit = 'yes'\">m</button>"
                    + "<script>const b = document.getElementById('m'); let t0 = performance.now(); const step = () => { const t = performance.now() - t0; "
                    + "if (t < 400) { b.style.top = (10 + t) + 'px'; setTimeout(step, 10); } else document.getElementById('cover').remove(); }; "
                    + "window.move = () => { t0 = performance.now(); step(); return 0; };</script>",
            "/staged.html", "<!doctype html><div id=\"cover\" style=\"position:fixed;inset:0;z-index:1\"></div><div style=\"height:3000px\"></div>"
                    + "<button id=\"s\" onclick=\"document.body.dataset.hit = 'yes'\">s</button>"
                    + "<script>const uncover = () => setTimeout(() => document.getElementById('cover').remove(), 200); "
                    + "window.redraw = () => { setTimeout(() => { const b = document.getElementById('s'); b.replaceWith(b.cloneNode(true)); }, 100); uncover(); return 0; }; "
                    + "window.scrollAway = () => { setTimeout(() => scrollTo(0, 0), 100); uncover(); return 0; }; "
                    + "window.breakSoon = () => { setTimeout(() => { throw new Error('broken while waiting'); }, 50); return 0; };</script>",
            "/jumping.html", "<!doctype html><body data-hits=\"\"><button id=\"d\" style=\"position:absolute;left:10px;top:200px\" onclick=\"document.body.dataset.hits += 'd'\">d</button>"
                    + "<button id=\"j\" style=\"position:absolute;left:10px;top:10px\" onclick=\"document.body.dataset.hits += 'j'\">j</button>"
                    + "<script>const j = document.getElementById('j'), d = document.getElementById('d'); const box = Element.prototype.getBoundingClientRect; "
                    + "let looks = 0; Element.prototype.getBoundingClientRect = function () { if (this === j && ++looks === 2) "
                    + "setTimeout(() => { j.style.top = '200px'; d.style.top = '10px'; }, 0); return box.call(this); };</script>",
            "/reloads.html", "<!doctype html><button id=\"r\" onclick=\"location.reload()\">r</button>"
                    + "<script>sessionStorage.loads = String(Number(sessionStorage.loads ?? 0) + 1);</script>",
            "/picture.html", "<!doctype html><img id=\"p\" src=\"missing.png\" onerror=\"document.body.dataset.handled = 'yes'\">");

    @SuppressWarnings("NullAway.Init") // serve() sets it before every test
    private HttpServer server;
    private URI page = URI.create("about:blank");
    @TempDir Path dir;

    @BeforeEach
    void serve() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", x -> {
            String body = FILES.get(x.getRequestURI().getPath());
            byte[] bytes = (body == null ? "" : body).getBytes(StandardCharsets.UTF_8);
            x.getResponseHeaders().set("Content-Type", x.getRequestURI().getPath().endsWith(".js") ? "text/javascript" : "text/html");
            x.sendResponseHeaders(body == null ? 404 : 200, bytes.length == 0 ? -1 : bytes.length);
            try (var out = x.getResponseBody()) {
                out.write(bytes);
            }
        });
        server.start();
        page = URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/index.html");
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    @Test
    void itLoadsAPageAndReadsIt() throws Exception {
        try (HeadlessChrome chrome = HeadlessChrome.start(); WebPage p = chrome.page()) {
            p.open(page);
            assertEquals("Hello", p.text("#title"));
            p.click("#b");
            p.waitFor("document.body.dataset.clicked === 'yes'");
            p.type("#t", "hola");
            p.key("Enter");
            p.waitFor("document.body.dataset.sent === 'hola'");
            assertThrows(IOException.class, () -> p.waitFor("missing.thing"), "a condition that throws ends the wait");
        }
    }

    /** A page that throws ends a wait at once, saying what it threw: never a wait to JUnit's limit. */
    @Test
    void whatAPageThrowsEndsTheWait() throws Exception {
        try (HeadlessChrome chrome = HeadlessChrome.start(); WebPage p = chrome.page()) {
            IOException e = assertThrows(IOException.class, () -> {
                p.open(URI.create(page.toString().replace("index.html", "throws.html")));
                p.waitFor("false");
            });
            assertTrue(String.valueOf(e.getMessage()).contains("broken page"), e.getMessage());
        }
    }

    /**
     * A click waits for its element to stay put and be what's under the mouse: one moving down the page under a cover
     * (as a bar drawn above pushes a list) is pressed where it ends up, never where it was nor on the cover.
     */
    @Test
    void aClickPressesTheElementWhereItEndsUpNeverWhereItWas() throws Exception {
        try (HeadlessChrome chrome = HeadlessChrome.start(); WebPage p = chrome.page()) {
            p.open(URI.create(page.toString().replace("index.html", "moving.html")));
            var _ = p.eval("move()"); // it starts moving now, under its cover, for 400 ms
            p.click("#m");
            p.waitFor("document.body.dataset.hit === 'yes'");
        }
    }

    /** An element drawn again (a list's row redrawn) while a click waits for it is pressed as it is now, never as it was. */
    @Test
    void aClickPressesTheElementDrawnAgainWhileItWaited() throws Exception {
        pressedAfter("redraw()");
    }

    /** An element scrolled out of view while a click waits for it is scrolled back, as a person would, and pressed. */
    @Test
    void aClickScrollsBackToAnElementScrolledAwayWhileItWaited() throws Exception {
        pressedAfter("scrollAway()");
    }

    private void pressedAfter(String staging) throws IOException, InterruptedException {
        try (HeadlessChrome chrome = HeadlessChrome.start(); WebPage p = chrome.page()) {
            p.open(URI.create(page.toString().replace("index.html", "staged.html")));
            var _ = p.eval(staging); // under its cover for 200 ms, it changes at 100 ms
            p.click("#s");
            p.waitFor("document.body.dataset.hit === 'yes'");
        }
    }

    /**
     * An element that moves after its place was read and before the press (the core's news redrawing a list) is pressed
     * where it is then: a press landing on another is swallowed before the page sees it, and the click tries again.
     */
    @Test
    void aPressThatLandsOnAnotherIsSwallowedAndTriedAgain() throws Exception {
        try (HeadlessChrome chrome = HeadlessChrome.start(); WebPage p = chrome.page()) {
            p.open(URI.create(page.toString().replace("index.html", "jumping.html")));
            p.click("#j");
            p.waitFor("document.body.dataset.hits === 'j'");
        }
    }

    /** A click that reloads the page is one click: pressed once, never again on the page it brought. */
    @Test
    void aClickThatReloadsThePageIsPressedOnce() throws Exception {
        try (HeadlessChrome chrome = HeadlessChrome.start(); WebPage p = chrome.page()) {
            p.open(URI.create(page.toString().replace("index.html", "reloads.html")));
            p.click("#r");
            p.waitFor("document.readyState === 'complete' && sessionStorage.loads === '2'");
            assertEquals("2", p.eval("sessionStorage.loads"), "pressed again on the page it brought");
        }
    }

    /**
     * A wait looks once at a time: a frame that comes after the look it was asked for gave up on it (a page behind
     * another, a slow runner) starts no second round of looks, which doubled at each one.
     */
    @Test
    void aLateFrameStartsNoSecondRoundOfLooks() throws Exception {
        try (HeadlessChrome chrome = HeadlessChrome.start(); WebPage p = chrome.page()) {
            p.open(page);
            var _ = p.eval("window.requestAnimationFrame = f => setTimeout(f, 150); window.looks = 0; window.t0 = performance.now(); 0");
            p.waitFor("++window.looks > 0 && performance.now() - window.t0 > 1000");
            int looks = app.unichat.Present.of(app.unichat.support.Numbers.intOf(app.unichat.Present.of(p.eval("String(window.looks)"))));
            assertTrue(looks < 40, "looks in a second, one a 100 ms at most: " + looks);
        }
    }

    /** A page that throws while a click waits ends the click saying what it threw, never a "never there" a minute later. */
    @Test
    void whatAPageThrowsWhileAClickWaitsEndsTheClick() throws Exception {
        try (HeadlessChrome chrome = HeadlessChrome.start(); WebPage p = chrome.page()) {
            p.open(URI.create(page.toString().replace("index.html", "staged.html")));
            var _ = p.eval("breakSoon()"); // its cover stays: only the throw can end the click
            IOException e = assertThrows(IOException.class, () -> p.click("#s"));
            assertTrue(String.valueOf(e.getMessage()).contains("broken while waiting"), e.getMessage());
        }
    }

    /** A condition that never holds ends the wait saying which, and where the keyboard is: never a silent JUnit limit. */
    @Test
    void aConditionThatNeverHoldsSaysWhatAndWhereTheKeyboardIs() throws Exception {
        try (HeadlessChrome chrome = HeadlessChrome.start(); WebPage p = chrome.page()) {
            p.open(page);
            IOException e = assertThrows(IOException.class, () -> p.waitFor("document.title === 'nunca'", 100));
            assertTrue(String.valueOf(e.getMessage()).contains("never held: document.title === 'nunca'; the keyboard on <body"), e.getMessage());
        }
    }

    /** A picture that fails to load is the page's to handle (its onError): it ends no wait, as a throw does. */
    @Test
    void aPictureThatFailsToLoadEndsNoWait() throws Exception {
        try (HeadlessChrome chrome = HeadlessChrome.start(); WebPage p = chrome.page()) {
            p.open(URI.create(page.toString().replace("index.html", "picture.html")));
            p.waitFor("document.body.dataset.handled === 'yes'");
            p.waitFor("true");
        }
    }

    /** An answer that doesn't come in time is the socket's own failure (one that never opens: DevToolsTest). */
    @Test
    void theSocketSaysWhyItFailed() throws Exception {
        try (HeadlessChrome chrome = HeadlessChrome.start(); java.net.http.HttpClient http = java.net.http.HttpClient.newHttpClient();
             app.unichat.support.DevTools browser = app.unichat.support.DevTools.connect(http, chrome.browserSocket())) {
            String answer = browser.call("{\"id\":1,\"method\":\"Browser.getVersion\"}", java.time.Duration.ofDays(1));
            assertTrue(HeadlessChrome.JSON.readTree(answer).path("result").has("product"), "an answer in time: " + answer);
            assertThrows(app.unichat.support.DevTools.Silent.class,
                    () -> browser.call("{\"id\":2,\"method\":\"Browser.getVersion\"}", java.time.Duration.ZERO));
        }
    }

    @Test
    void modulesLoad() throws Exception {
        try (HeadlessChrome chrome = HeadlessChrome.start(); WebPage p = chrome.page()) {
            p.open(page);
            p.waitFor("document.body.dataset.module === 'imported'");
        }
    }

    @Test
    void notificationsCanBeGranted() throws Exception {
        try (HeadlessChrome chrome = HeadlessChrome.start(); WebPage p = chrome.page()) {
            p.open(page);
            p.grant("notifications");
            assertEquals("granted", p.eval("Notification.permission"));
        }
    }

    @Test
    void filesCanBeDroppedAndChosen() throws Exception {
        Path a = Files.writeString(dir.resolve("a.txt"), "a");
        Path b = Files.writeString(dir.resolve("b.txt"), "b");
        try (HeadlessChrome chrome = HeadlessChrome.start(); WebPage p = chrome.page()) {
            p.open(page);
            p.setFiles("#f", List.of(a, b));
            p.waitFor("document.body.dataset.chosen === 'a.txt,b.txt'");
            p.dropFiles("#drop", List.of(b));
            p.waitFor("document.body.dataset.dropped === 'b.txt'");
        }
    }

    @Test
    void itEndsWithNothingLeftRunning() throws Exception {
        HeadlessChrome chrome = HeadlessChrome.start(); // NOPMD: CloseResource, closing it is what this test checks
        ProcessHandle main = chrome.handle();
        List<ProcessHandle> all = main.descendants().toList();
        assertFalse(all.isEmpty(), "Chrome starts helpers of its own");
        chrome.close();
        assertFalse(main.isAlive());
        assertTrue(all.stream().noneMatch(ProcessHandle::isAlive), "and they end with it");
        assertFalse(Files.exists(chrome.profile()), "its profile goes too");
    }

    /**
     * A Chrome that never says it listens (one hung at start in a full run, and the run waited with it for good: a read
     * of its error stream can't be interrupted) is waited for only as long as the test may: an interrupt, which is how
     * JUnit's limit ends a test, ends the wait and the process.
     */
    @Test
    void aChromeThatNeverListensIsWaitedForOnlyUntilInterrupted() throws Exception {
        Process silent = new ProcessBuilder("cat").redirectOutput(ProcessBuilder.Redirect.DISCARD).start(); // says nothing until its input ends; lgtm[java/relative-path-command] the system's cat, found as a shell finds it; a test only
        java.util.concurrent.CompletableFuture<Throwable> ended = new java.util.concurrent.CompletableFuture<>();
        Thread.ofVirtual().start(() -> {
            Thread.currentThread().interrupt(); // JUnit's limit, already passed
            try {
                ended.complete(new AssertionError("it listened at " + HeadlessChrome.listening(silent)));
            } catch (Exception e) {
                ended.complete(e);
            }
        });
        assertInstanceOf(InterruptedException.class, ended.get(), "the wait ends with the interrupt");
        silent.waitFor();
        assertFalse(silent.isAlive(), "and the process with it");
    }
}
