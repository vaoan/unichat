package app.unichat.ui.login;

import app.unichat.api.BridgeSignIn;

import app.unichat.api.BridgeCookies;
import app.unichat.api.SignIns;
import app.unichat.service.SiteWatch;
import app.unichat.support.ManualLater;
import app.unichat.ui.FxWait;
import app.unichat.model.Network;
import com.sun.net.httpserver.HttpServer;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.layout.StackPane;
import javafx.stage.Stage;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import app.unichat.Present;
import org.jspecify.annotations.Nullable;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A real web page in the real login window: what it sends is what comes out, the core deciding when it's enough. */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class LoginCaptureUiTest {
    @BeforeAll
    static void toolkit() throws Exception {
        CompletableFuture<Void> up = new CompletableFuture<>();
        try {
            Platform.startup(() -> up.complete(null));
        } catch (IllegalStateException running) {
            up.complete(null);
        }
        up.get();
        Platform.setImplicitExit(false);
    }

    private static volatile @Nullable String agent;

    /** Opens {@code embed} over a stage of its own, the core's watch deciding; what it gave completes {@code done}. */
    private static Stage[] open(SignIns.Embed embed, SiteWatch watch) {
        Stage[] owner = new Stage[1];
        Platform.runLater(() -> {
            owner[0] = new Stage();
            owner[0].setScene(new Scene(new StackPane(), 200, 100));
            owner[0].show();
            LoginWebView.open(owner[0], embed, seen -> watch.seen(embed, seen), () -> { });
        });
        return owner;
    }

    private static void page(HttpServer server, String path, String html) {
        server.createContext(path, ex -> {
            if (path.equals("/login")) {
                ex.getResponseHeaders().add("Set-Cookie", "JSESSIONID=ajax123; Path=/; HttpOnly");
                ex.getResponseHeaders().add("Set-Cookie", "li_at=sesion; Path=/; HttpOnly");
                agent = ex.getRequestHeaders().getFirst("User-Agent");
            }
            byte[] b = html.getBytes(StandardCharsets.UTF_8);
            ex.getResponseHeaders().add("Content-Type", "text/html");
            ex.sendResponseHeaders(200, b.length);
            try (var o = ex.getResponseBody()) {
                o.write(b);
            }
        });
    }

    @Test
    void itTakesTheHeadersThePageSendsAndTheHttpOnlyCookie() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        page(server, "/login", "<script>setTimeout(function () { location.href = '/feed'; }, 300);</script>");
        // Keeps making requests, as a real page does: the window's script arrives after the page has loaded.
        page(server, "/feed", """
                <script>
                setInterval(function () {
                  var x = new XMLHttpRequest();
                  x.open('GET', '/api');
                  x.setRequestHeader('X-LI-Track', '{"clientVersion":"1.2.3"}');
                  x.setRequestHeader('X-Other', 'no me interesa');
                  x.send();
                  if (window.fetch) fetch('/api', {headers: {'X-LI-Page-Instance': 'urn:li:page:d_flagship3_feed'}});
                  else { var y = new XMLHttpRequest(); y.open('GET', '/api'); y.setRequestHeader('X-LI-Page-Instance', 'urn:li:page:d_flagship3_feed'); y.send(); }
                }, 200);
                </script>""");
        page(server, "/api", "{}");
        server.start();
        String base = "http://127.0.0.1:" + server.getAddress().getPort();
        BridgeSignIn.CookieParams params = new BridgeSignIn.CookieParams(base + "/login", "UA", List.of(
                new BridgeSignIn.CookieField("cookie_header", true, List.of(new BridgeSignIn.Source("request_header", "Cookie", null)), "\\bJSESSIONID=[^;]+"),
                new BridgeSignIn.CookieField("track", true, List.of(new BridgeSignIn.Source("request_header", "X-LI-Track", null)), "clientVersion"),
                new BridgeSignIn.CookieField("page", true, List.of(new BridgeSignIn.Source("request_header", "X-LI-Page-Instance", null)), "urn:li:page")),
                null, ".*/feed.*");
        CompletableFuture<Map<String, String>> done = new CompletableFuture<>();
        Stage[] owner = open(new SignIns.Embed(SignIns.Embed.Mode.CAPTURE, Network.LINKEDIN, params), new SiteWatch(new ManualLater(), done::complete));
        try {
            Map<String, String> v = done.get();
            assertTrue(Present.of(v.get("cookie_header")).contains("JSESSIONID=ajax123"), "an HttpOnly cookie too");
            assertEquals("UA", agent, "the browser the bridge asked for");
            assertEquals("{\"clientVersion\":\"1.2.3\"}", v.get("track"));
            assertEquals("urn:li:page:d_flagship3_feed", v.get("page"));
            assertEquals(3, v.size(), "only what was asked for");
        } finally {
            server.stop(0);
            Platform.runLater(() -> { if (owner[0] != null) owner[0].close(); });
        }
    }

    @Test
    void aPageThatShowsNoHeadersStillFinishes() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        page(server, "/login", "<script>setTimeout(function () { location.href = '/feed'; }, 300);</script>");
        page(server, "/feed", "<p>sin peticiones</p>");
        server.start();
        String base = "http://127.0.0.1:" + server.getAddress().getPort();
        BridgeSignIn.CookieParams params = new BridgeSignIn.CookieParams(base + "/login", null, List.of(
                new BridgeSignIn.CookieField("cookie_header", true, List.of(new BridgeSignIn.Source("request_header", "Cookie", null)), "\\bJSESSIONID=[^;]+"),
                new BridgeSignIn.CookieField("track", true, List.of(new BridgeSignIn.Source("request_header", "X-LI-Track", null)), "clientVersion"),
                new BridgeSignIn.CookieField("page", true, List.of(new BridgeSignIn.Source("request_header", "X-LI-Page-Instance", null)), "urn:li:page")),
                null, ".*/feed.*");
        CompletableFuture<Map<String, String>> done = new CompletableFuture<>();
        ManualLater later = new ManualLater();
        Stage[] owner = open(new SignIns.Embed(SignIns.Embed.Mode.CAPTURE, Network.LINKEDIN, params), new SiteWatch(later, done::complete));
        try {
            FxWait.until("signed in, its headers waited for", () -> later.pending() == 1);
            later.runAll(); // the wait is over: the core manages without them
            Map<String, String> v = done.get();
            assertTrue(Present.of(v.get("cookie_header")).contains("JSESSIONID=ajax123"));
            assertTrue(Present.of(v.get("track")).contains("clientVersion"));
            assertEquals(BridgeCookies.identity(Network.LINKEDIN, params), agent, "the bridge names no browser: the one it uses itself");
        } finally {
            server.stop(0);
            Platform.runLater(() -> { if (owner[0] != null) owner[0].close(); });
        }
    }
}
