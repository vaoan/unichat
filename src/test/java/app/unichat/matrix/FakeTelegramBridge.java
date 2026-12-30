package app.unichat.matrix;

import app.unichat.login.BridgeLogin;
import com.sun.net.httpserver.HttpServer;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Predicate;

/**
 * One computer's Telegram bridge as Unichat patches it, answering like bridgev2's provisioning API: its logins, its QR
 * login (a new made-up token at each wait, as the bridge renews it) and the accept endpoint of
 * {@code native/patches/telegram}. Every token here is made up, from pieces.
 */
final class FakeTelegramBridge implements AutoCloseable {
    /** What the QR login's wait does once the token was taken. */
    enum After { COMPLETE, PASSWORD }

    private final HttpServer server;
    final List<String> requests = new CopyOnWriteArrayList<>();
    /** The tokens accepted through the accept endpoint, in order. */
    final List<String> accepted = new CopyOnWriteArrayList<>();
    /** Whether a working login is signed in. */
    volatile boolean signedIn;
    /** Whether the bridge answers at all (false: it isn't running). */
    volatile boolean running = true;
    /** An answer of the accept endpoint's. */
    record Answer(int status, String body) {}

    /** The accept endpoint's answer; null: it accepts. */
    volatile @Nullable Answer acceptAnswer;
    /** When the QR login is taken: the token shown now was accepted by the other computer. */
    volatile Predicate<String> taken = url -> false;
    volatile After after = After.COMPLETE;
    /** Whether its flows include the QR login. */
    volatile boolean qr = true;
    /** Runs at each wait before it answers (the other computer's turn, the clock going on). */
    volatile Runnable onWait = () -> { };
    private final AtomicInteger shown = new AtomicInteger();
    private volatile String current = "";

    FakeTelegramBridge() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", ex -> {
            String path = ex.getRequestURI().getPath().replaceFirst("^/_matrix/provision", "");
            String body = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            requests.add(ex.getRequestMethod() + " " + path + " " + body);
            String[] a = running ? answer(path, body) : new String[] {"502", "{\"errcode\":\"M_UNKNOWN\",\"error\":\"down\"}"};
            byte[] b = a[1].getBytes(StandardCharsets.UTF_8);
            ex.sendResponseHeaders(Integer.parseInt(a[0]), b.length);
            try (OutputStream o = ex.getResponseBody()) {
                o.write(b);
            }
        });
        server.start();
    }

    static String token(int i) {
        return "tg://login?token=" + "AAECAwQFBgcICQoL" + String.format(java.util.Locale.ROOT, "%08d", i);
    }

    private String[] answer(String path, String body) {
        return switch (path) {
            case "/v3/whoami" -> ok(signedIn ? "{\"logins\":[{\"id\":\"777\",\"name\":\"Ana\",\"state\":{\"state_event\":\"CONNECTED\"}}]}"
                    : "{\"logins\":[]}");
            case "/v3/login/flows" -> ok("{\"flows\":[{\"id\":\"phone\",\"name\":\"Phone\",\"description\":\"\"}"
                    + (qr ? ",{\"id\":\"qr\",\"name\":\"QR\",\"description\":\"\"}" : "") + "]}");
            case "/v3/login/start/qr" -> ok(qr());
            case "/v3/login/step/Q1/fi.mau.telegram.login.show_qr/display_and_wait" -> waited();
            case "/v3/login/cancel/Q1" -> ok("{}");
            case "/v3/telegram/accept_login_token" -> accepting(body);
            default -> new String[] {"404", "{\"errcode\":\"M_UNRECOGNIZED\",\"error\":\"Unrecognized endpoint\"}"};
        };
    }

    private String[] accepting(String body) {
        Answer a = acceptAnswer;
        return a != null ? new String[] {String.valueOf(a.status()), a.body()} : accept(body);
    }

    private String[] accept(String body) {
        accepted.add(body.replaceAll(".*\"url\":\"([^\"]*)\".*", "$1"));
        return ok("{\"accepted\":true}");
    }

    private String qr() {
        current = token(shown.incrementAndGet());
        return "{\"login_id\":\"Q1\",\"type\":\"display_and_wait\",\"step_id\":\"fi.mau.telegram.login.show_qr\","
                + "\"display_and_wait\":{\"type\":\"qr\",\"data\":\"" + current + "\"}}";
    }

    private String[] waited() {
        onWait.run();
        if (!taken.test(current)) return ok(qr());
        if (after == After.PASSWORD) {
            return ok("{\"login_id\":\"Q1\",\"type\":\"user_input\",\"step_id\":\"fi.mau.telegram.login.password\","
                    + "\"user_input\":{\"fields\":[{\"type\":\"password\",\"id\":\"password\",\"name\":\"Password\"}]}}");
        }
        signedIn = true;
        return ok("{\"login_id\":\"Q1\",\"type\":\"complete\",\"step_id\":\"fi.mau.telegram.login.complete\",\"complete\":{\"user_login_id\":\"777\"}}");
    }

    /** How many tokens the QR login showed. */
    int shown() {
        return shown.get();
    }

    private static String[] ok(String body) {
        return new String[] {"200", body};
    }

    BridgeLogin api() {
        return new BridgeLogin("http://127.0.0.1:" + server.getAddress().getPort() + "/_matrix/provision", "tok", "@ana:localhost");
    }

    @Override
    public void close() {
        server.stop(0);
    }
}
