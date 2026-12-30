package app.unichat.login;

import app.unichat.support.DevTools;
import app.unichat.support.Errors;
import app.unichat.support.HttpClients;
import app.unichat.support.I18n;
import app.unichat.support.Requests;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;

/**
 * Chrome's debugging port, on this computer only: its pages, a tab's connection, the browser's cookies, and what each
 * of its answers says. Every failure is said in the person's words.
 */
final class ChromeTabs {
    private static final ObjectMapper JSON = new ObjectMapper();
    /** The page Chrome starts with. */
    static final String BLANK = "about:blank";
    /** The most a page's answer may hold: what a step reads is a token, a few hundred characters. */
    static final int MOST_PAGE_CHARS = 4096;
    /** How long the sign-in waits for Chrome's debugging socket to open before it says so. */
    static final Duration CONNECT_PATIENCE = Duration.ofSeconds(5);

    private final int port;

    ChromeTabs(int port) {
        this.port = port;
    }

    /** One of the debugging port's pages ({@code /json/version}, {@code /json/list}). */
    String get(String path) throws IOException, InterruptedException {
        return HttpClients.Kind.LOCAL.client().send(Requests.to(URI.create("http://127.0.0.1:" + port + path)).timeout(Duration.ofSeconds(5)).build(),
                HttpResponse.BodyHandlers.ofString()).body();
    }

    /** The addresses of the open pages; none while Chrome closes. */
    List<String> pages() throws IOException, InterruptedException {
        try {
            return tabsIn(get("/json/list"));
        } catch (java.net.ConnectException closing) {
            return List.of();
        }
    }

    /** The debugging address of the tab Chrome started with, if it's there yet. */
    @Nullable String blankTab() throws IOException, InterruptedException {
        return blankTabSocketIn(get("/json/list"));
    }

    /** By name, the cookies of {@code domain}. */
    Map<String, String> cookies(String domain) throws IOException, InterruptedException {
        return cookiesIn(send("{\"id\":1,\"method\":\"Storage.getCookies\"}"), domain);
    }

    /** Asks Chrome to close (it may close before answering). */
    void closeBrowser() throws IOException, InterruptedException {
        var _ = send("{\"id\":1,\"method\":\"Browser.close\"}");
    }

    /** One request to the browser over its debugging socket, connected only for this. */
    private String send(String message) throws IOException, InterruptedException {
        try (DevTools browser = connect(JSON.readTree(get("/json/version")).path("webSocketDebuggerUrl").asText())) {
            return ask(browser, message);
        }
    }

    /** A debugging connection within {@link #CONNECT_PATIENCE}, or a failure said in the person's words. */
    static DevTools connect(String url) throws IOException, InterruptedException {
        try {
            return DevTools.connect(HttpClients.Kind.LOCAL.client(), url, CONNECT_PATIENCE);
        } catch (DevTools.Unreachable e) {
            throw failure("login.chrome.noConnect", e);
        }
    }

    /** One request and its answer within 10 seconds, or a failure said in the person's words. */
    static String ask(DevTools to, String message) throws IOException, InterruptedException {
        try {
            return to.call(message, Duration.ofSeconds(10));
        } catch (DevTools.Silent e) {
            throw failure("login.chrome.noAnswer", e);
        }
    }

    /** A tab's request to go to {@code url}. */
    static String navigate(String url) {
        return JSON.createObjectNode().put("id", 2).put("method", "Page.navigate")
                .set("params", JSON.createObjectNode().put("url", url)).toString();
    }

    /** A tab's request to run {@code expression} and give back its value. */
    static String evaluate(String expression) {
        return JSON.createObjectNode().put("id", 3).put("method", "Runtime.evaluate")
                .set("params", JSON.createObjectNode().put("expression", expression).put("returnByValue", true)).toString();
    }

    /** {@code text} as a JavaScript string. */
    static String jsString(String text) {
        return JSON.getNodeFactory().textNode(text).toString();
    }

    /** The identity for one tab, client hints included: a {@code --user-agent} flag would apply to Google too and leave the hints saying otherwise. */
    static String identity(String userAgent) {
        boolean windows = userAgent.contains("Windows");
        boolean mac = userAgent.contains("Macintosh");
        ObjectNode params = JSON.createObjectNode().put("userAgent", userAgent)
                .put("platform", windows ? "Win32" : mac ? "MacIntel" : "Linux x86_64");
        Matcher chromeVersion = Pattern.compile("Chrome/(\\d+)").matcher(userAgent);
        if (chromeVersion.find()) {
            String major = chromeVersion.group(1);
            ObjectNode hints = params.putObject("userAgentMetadata");
            ArrayNode brands = hints.putArray("brands");
            brands.addObject().put("brand", "Google Chrome").put("version", major);
            brands.addObject().put("brand", "Not?A_Brand").put("version", "8");
            brands.addObject().put("brand", "Chromium").put("version", major);
            hints.put("platform", windows ? "Windows" : mac ? "macOS" : "Linux").put("platformVersion", "")
                    .put("architecture", "x86").put("model", "").put("mobile", false).put("bitness", "64");
        }
        return JSON.createObjectNode().put("id", 1).put("method", "Emulation.setUserAgentOverride").set("params", params).toString();
    }

    /** The debugging address of the tab Chrome started with, if it's in {@code json}. */
    static @Nullable String blankTabSocketIn(String json) throws IOException {
        for (JsonNode t : JSON.readTree(json)) {
            if ("page".equals(t.path("type").asText()) && BLANK.equals(t.path("url").asText())) return t.path("webSocketDebuggerUrl").asText();
        }
        return null;
    }

    /** The addresses of the open pages. */
    static List<String> tabsIn(String json) throws IOException {
        List<String> out = new ArrayList<>();
        for (JsonNode t : JSON.readTree(json)) {
            if ("page".equals(t.path("type").asText())) out.add(t.path("url").asText());
        }
        return out;
    }

    /** By name, the cookies of {@code domain}: values exactly as sent, quotes included. */
    static Map<String, String> cookiesIn(String response, String domain) throws IOException {
        Map<String, String> out = new LinkedHashMap<>();
        for (JsonNode c : JSON.readTree(response).path("result").path("cookies")) {
            if (app.unichat.api.BridgeCookies.belongs(c.path("domain").asText(), domain)) out.put(c.path("name").asText(), c.path("value").asText());
        }
        return out;
    }

    /** The text a {@code Runtime.evaluate} answer holds; null for anything else, or anything far too long. */
    static @Nullable String evaluatedIn(String response) throws IOException {
        JsonNode value = JSON.readTree(response).path("result").path("result").path("value");
        return value.isTextual() && value.asText().length() <= MOST_PAGE_CHARS ? value.asText() : null;
    }

    /** Chrome's debugging socket failed: the text {@code key} for the person, {@code cause} for the log. */
    static IOException failure(String key, @Nullable Throwable cause) {
        return new Failure(I18n.t(key), cause);
    }

    /** A failure already said in the person's words. */
    private static final class Failure extends IOException implements Errors.Told {
        @java.io.Serial
        private static final long serialVersionUID = 1L;

        Failure(String message, @Nullable Throwable cause) {
            super(message, cause);
        }
    }
}
