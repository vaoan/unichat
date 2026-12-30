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
    enum After { COMPLETE, PASSWORD, OTHER_INPUT }

    /** Telegram's two-step password step, as mautrix-telegram names it and its field. */
    static final String PASSWORD_STEP = "fi.mau.telegram.login.password";
    static final String PASSWORD_INCORRECT = "fi.mau.telegram.login.password.incorrect";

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
    /** The account the QR login signs into once taken (Telegram's user id: the login's id). */
    volatile String account = "777";
    /** Whether its one login is there but signed out (the session ended from another device). */
    volatile boolean loggedOut;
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
            Answer a = running ? answer(path, body) : new Answer(502, "{\"errcode\":\"M_UNKNOWN\",\"error\":\"down\"}");
            byte[] b = a.body().getBytes(StandardCharsets.UTF_8);
            ex.sendResponseHeaders(a.status(), b.length);
            try (OutputStream o = ex.getResponseBody()) {
                o.write(b);
            }
        });
        server.start();
    }

    static String token(int i) {
        return "tg://login?token=" + "AAECAwQFBgcICQoL" + String.format(java.util.Locale.ROOT, "%08d", i);
    }

    private Answer answer(String path, String body) {
        return switch (path) {
            case "/v3/whoami" -> ok(signedIn ? "{\"logins\":[{\"id\":\"" + account + "\",\"name\":\"Ana\",\"state\":{\"state_event\":\""
                    + (loggedOut ? "BAD_CREDENTIALS" : "CONNECTED") + "\"}}]}"
                    : "{\"logins\":[]}");
            case "/v3/login/flows" -> ok("{\"flows\":[{\"id\":\"phone\",\"name\":\"Phone\",\"description\":\"\"}"
                    + (qr ? ",{\"id\":\"qr\",\"name\":\"QR\",\"description\":\"\"}" : "") + "]}");
            case "/v3/login/start/qr" -> ok(qr());
            case "/v3/login/step/Q1/fi.mau.telegram.login.show_qr/display_and_wait" -> waited();
            case "/v3/login/cancel/Q1" -> ok("{}");
            case "/v3/logout/999" -> {
                signedIn = false;
                yield ok("{}");
            }
            case "/v3/telegram/accept_login_token" -> accepting(body);
            case "/v3/login/step/Q1/" + PASSWORD_STEP + "/user_input", "/v3/login/step/Q1/" + PASSWORD_INCORRECT + "/user_input" -> password(body);
            default -> new Answer(404, "{\"errcode\":\"M_UNRECOGNIZED\",\"error\":\"Unrecognized endpoint\"}");
        };
    }

    private Answer accepting(String body) {
        Answer a = acceptAnswer;
        return a != null ? a : accept(body);
    }

    private Answer accept(String body) {
        accepted.add(body.replaceAll(".*\"url\":\"([^\"]*)\".*", "$1"));
        return ok("{\"accepted\":true,\"device\":\"Mi Portátil, Colombia\",\"country\":\"Colombia\",\"password_pending\":" + passwordPending + "}");
    }

    private String qr() {
        current = token(shown.incrementAndGet());
        return "{\"login_id\":\"Q1\",\"type\":\"display_and_wait\",\"step_id\":\"fi.mau.telegram.login.show_qr\","
                + "\"display_and_wait\":{\"type\":\"qr\",\"data\":\"" + current + "\"}}";
    }

    private Answer waited() {
        onWait.run();
        if (!taken.test(current)) return ok(qr());
        if (after == After.PASSWORD) return ok(passwordStep(PASSWORD_STEP));
        if (after == After.OTHER_INPUT) {
            return ok("{\"login_id\":\"Q1\",\"type\":\"user_input\",\"step_id\":\"fi.mau.telegram.login.code\","
                    + "\"user_input\":{\"fields\":[{\"type\":\"2fa_code\",\"id\":\"code\",\"name\":\"Code\"}]}}");
        }
        return complete();
    }

    private Answer complete() {
        signedIn = true;
        return ok("{\"login_id\":\"Q1\",\"type\":\"complete\",\"step_id\":\"fi.mau.telegram.login.complete\",\"complete\":{\"user_login_id\":\"" + account + "\"}}");
    }

    /** The account's two-step password step, as mautrix-telegram shows it ({@code stepId}: asked, or asked again). */
    static String passwordStep(String stepId) {
        return "{\"login_id\":\"Q1\",\"type\":\"user_input\",\"step_id\":\"" + stepId + "\",\"user_input\":{\"fields\":"
                + "[{\"type\":\"password\",\"id\":\"" + PASSWORD_STEP + "\",\"name\":\"Password\"}]}}";
    }

    /** The account's two-step password; null: none set. */
    volatile @Nullable String password;
    /** What the password step answers instead (the bridge's own trouble); null: it checks the password. */
    volatile @Nullable Answer passwordAnswer;

    private Answer password(String body) {
        Answer a = passwordAnswer;
        if (a != null) return a;
        String given = body.replaceAll(".*\"" + java.util.regex.Pattern.quote(PASSWORD_STEP) + "\":\"([^\"]*)\".*", "$1");
        return given.equals(password) ? complete() : ok(passwordStep(PASSWORD_INCORRECT));
    }

    /** Whether the device let in still has its two-step password asked, as Telegram says on accepting. */
    volatile boolean passwordPending;

    /** How many tokens the QR login showed. */
    int shown() {
        return shown.get();
    }

    private static Answer ok(String body) {
        return new Answer(200, body);
    }

    BridgeLogin api() {
        return new BridgeLogin("http://127.0.0.1:" + server.getAddress().getPort() + "/_matrix/provision", "tok", "@ana:localhost");
    }

    @Override
    public void close() {
        server.stop(0);
    }
}
