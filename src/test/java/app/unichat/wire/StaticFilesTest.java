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
    private static HttpResponse<String> get(WireServer s, String path) throws Exception {
        try (HttpClient http = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build()) {
            return http.send(HttpRequest.newBuilder(URI.create(s.address() + path.substring(1))).build(), HttpResponse.BodyHandlers.ofString());
        }
    }

    private static WireServer served() throws Exception {
        WireServer s = WireServer.start(CoreRoles.web(new MockChatService()));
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
}
