package app.unichat.wire;

import com.sun.net.httpserver.HttpExchange;

import java.io.IOException;
import java.io.InputStream;
import java.util.Map;

/**
 * A page that speaks the protocol, served from the class path: only its own files and one level of subfolders (its
 * vendored modules), never a path out of its folder.
 */
final class StaticFiles {
    private static final Map<String, String> TYPES = Map.of("html", "text/html; charset=utf-8", "js", "text/javascript; charset=utf-8",
            "mjs", "text/javascript; charset=utf-8",
            "css", "text/css; charset=utf-8", "svg", "image/svg+xml");

    private StaticFiles() {}

    static void serve(HttpExchange x, String path, String root) throws IOException {
        try (x) {
            String rest = x.getRequestURI().getPath().substring(path.length());
            if (rest.isEmpty() || rest.equals("/")) rest = "index.html";
            if (rest.startsWith("/")) rest = rest.substring(1);
            String ext = rest.substring(rest.lastIndexOf('.') + 1);
            if (!rest.matches("([a-z0-9-]+/)?[a-z0-9-]+(\\.[a-z0-9-]+)*\\.[a-z]+") || !TYPES.containsKey(ext) || !"GET".equals(x.getRequestMethod())) {
                x.sendResponseHeaders(404, -1);
                return;
            }
            try (InputStream in = StaticFiles.class.getResourceAsStream("/" + root + "/" + rest)) {
                if (in == null) {
                    x.sendResponseHeaders(404, -1);
                    return;
                }
                byte[] body = in.readAllBytes();
                x.getResponseHeaders().set("Content-Type", TYPES.get(ext));
                x.getResponseHeaders().set("Content-Security-Policy", "default-src 'self'; img-src 'self' data:; connect-src 'self'; frame-ancestors 'none'; base-uri 'none'; form-action 'none'");
                x.getResponseHeaders().set("Referrer-Policy", "no-referrer");
                x.getResponseHeaders().set("X-Content-Type-Options", "nosniff");
                x.sendResponseHeaders(200, body.length);
                x.getResponseBody().write(body);
            }
        }
    }
}
