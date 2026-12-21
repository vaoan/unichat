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
            if (!servable(rest) || !TYPES.containsKey(ext) || !"GET".equals(x.getRequestMethod())) {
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

    /**
     * Whether {@code rest} names a page's file: an optional folder, then a name of dot-separated parts with a letters-only
     * extension; lowercase letters, digits and dashes, nothing else (no "..", no second folder). One pass, no pattern.
     */
    static boolean servable(CharSequence rest) {
        int n = rest.length();
        int slash = -1;
        int partStart = 0;
        int dots = 0;
        boolean extLetters = true;
        for (int i = 0; i < n; i++) {
            char c = rest.charAt(i);
            if (c == '/' || c == '.') {
                if (i == partStart || (c == '/' && (slash >= 0 || dots > 0))) return false;
                if (c == '/') slash = i;
                else dots++;
                partStart = i + 1;
                extLetters = true;
            } else if ((c >= '0' && c <= '9') || c == '-') {
                extLetters = false;
            } else if (c < 'a' || c > 'z') {
                return false;
            }
        }
        return dots > 0 && partStart < n && extLetters;
    }
}
