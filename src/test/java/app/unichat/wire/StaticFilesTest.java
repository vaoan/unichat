package app.unichat.wire;

import app.unichat.service.MockChatService;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** A page's own files, from its folder and one level of subfolders (its vendored modules), and nothing else. */
class StaticFilesTest {
    private static HttpResponse<String> get(WireServer s, String path) throws java.io.IOException, InterruptedException {
        try (HttpClient http = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build()) {
            return http.send(HttpRequest.newBuilder(URI.create(s.address() + path.substring(1))).build(), HttpResponse.BodyHandlers.ofString());
        }
    }

    private static WireServer served() throws java.io.IOException {
        WireServer s = WireServer.start(CoreRoles.window(new MockChatService(), null));
        s.page("/", "app/unichat/wire/web");
        return s;
    }

    @Test
    void aFileInASubfolderIsServed() throws Exception {
        try (WireServer s = served()) {
            HttpResponse<String> r = get(s, "/vendor/htm.module.js");
            assertEquals(200, r.statusCode());
            assertEquals("text/javascript; charset=utf-8", r.headers().firstValue("Content-Type").orElse(""));
        }
    }

    @Test
    void nothingOutsideThePagesFolderIsEverServed() throws Exception {
        try (WireServer s = served()) {
            for (String path : List.of("/../x.js", "/vendor/../../x.js", "/%2e%2e/x.js", "/a/b/c.js", "/vendor/", "/vendor/..%2Fapp.js")) {
                assertEquals(404, get(s, path).statusCode(), path);
            }
        }
    }

    @Test
    void aFileNameIsReadInOnePass() {
        app.unichat.CountedReads hostile = new app.unichat.CountedReads("a".repeat(20_000) + ".a-");
        org.junit.jupiter.api.Assertions.assertFalse(StaticFiles.servable(hostile));
        org.junit.jupiter.api.Assertions.assertTrue(hostile.perChar() < 4, "read each char a few times: " + hostile.perChar());
        for (String ok : List.of("index.html", "vendor/preact.module.js", "a.b-c.js")) org.junit.jupiter.api.Assertions.assertTrue(StaticFiles.servable(ok), ok);
        for (String bad : List.of("", ".js", "a.", "a..js", "x/y/z.js", "/a.js", "A.js", "a/.js", "a.j1", "noext", "a/b")) {
            org.junit.jupiter.api.Assertions.assertFalse(StaticFiles.servable(bad), bad);
        }
    }
}
