package app.unichat.wire;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import app.unichat.support.Numbers;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.io.OutputStream;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Proxy;
import java.lang.reflect.Type;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicLong;
import java.time.Duration;
import java.time.Instant;

/**
 * The core's side of the wire: its roles served on this computer only (the loopback address, a random port), to
 * whoever holds the token. {@code POST /rpc} calls one ({@code {"role", "method", "args"}}, answered
 * {@code {"ok": true, "value"}}, or {@code {"ok": false, "error": {"type", "message"}}}, or {@code "ref"} for a role it
 * hands out); a callback passed in is {@code {"callback": id}}, and what it hears goes out on {@code GET /events} as
 * server-sent events ({@code {"callback", "method", "args"}}). Anything from another site (its Host or Origin) is
 * refused, so a web page can't reach it through the browser. A page opened by address gets a one-time code there, not
 * the token: {@code POST /session {"code"}} trades it once, within its time, for the token.
 */
public final class WireServer implements AutoCloseable {
    /** A role served: the interface it's called through and what answers. */
    public record Role(Class<?> type, Object impl) {}

    /**
     * What a window may cost the core: a call's size in bytes, how many callbacks and handed-out roles it keeps, how
     * long a call's future is waited for, and how many events wait for a window that reads slowly before it is dropped.
     */
    public record Limits(int bodyBytes, int kept, Duration patience, int queued) {
        /** A megabyte, a thousand, two minutes, 256. */
        public static final Limits DEFAULT = new Limits(1 << 20, 1000, Duration.ofMinutes(2), 256);
    }

    /** One window reading events: what waits for it; the end mark is an empty line. */
    private record Listener(BlockingQueue<byte[]> queue) {}

    private static final byte[] END = new byte[0];
    private static final SecureRandom RANDOM = new SecureRandom();

    private static final ObjectMapper JSON = WireJson.mapper();
    private final HttpServer http;
    private final ExecutorService threads = Executors.newVirtualThreadPerTaskExecutor();
    private final String token;
    private final Map<String, Role> roles = new ConcurrentHashMap<>();
    private final Map<String, Object> callbacks = new ConcurrentHashMap<>();
    /** The callback id each "on…" method holds now (role.method), to let the one before go. */
    private final Map<String, String> placed = new ConcurrentHashMap<>();
    private final List<Listener> listeners = new CopyOnWriteArrayList<>();
    private final Map<String, Instant> codes = new ConcurrentHashMap<>();
    private final AtomicLong refs = new AtomicLong();
    private final Limits limits;

    private WireServer(HttpServer http, String token, Map<String, Role> roles, Limits limits) {
        this.http = http;
        this.token = token;
        this.roles.putAll(roles);
        this.limits = limits;
    }

    /** Serves {@code roles} on a free port of the loopback address. */
    public static WireServer start(Map<String, Role> roles) throws IOException {
        return start(roles, 0, Limits.DEFAULT);
    }

    /** Serves {@code roles} on {@code port} of the loopback address (0: a free one). */
    public static WireServer start(Map<String, Role> roles, int port, Limits limits) throws IOException {
        HttpServer http = HttpServer.create(new InetSocketAddress(java.net.InetAddress.getLoopbackAddress(), port), 0);
        WireServer s = new WireServer(http, secret(), roles, limits);
        http.setExecutor(s.threads);
        http.createContext("/rpc", s::rpc);
        http.createContext("/events", s::events);
        http.createContext("/session", s::session);
        http.start();
        return s;
    }

    /** Where it answers: {@code http://127.0.0.1:<port>/}. */
    public URI address() {
        return URI.create("http://127.0.0.1:" + http.getAddress().getPort() + "/");
    }

    /** What a caller shows to be let in: {@code Authorization: Bearer <token>}, or {@code ?token=} for events. */
    public String token() { return token; }

    private static String secret() {
        byte[] secret = new byte[32];
        RANDOM.nextBytes(secret);
        return HexFormat.of().formatHex(secret);
    }

    /**
     * A code for an address the browser opens (after {@code #}): traded once for the token, within {@code valid}. An
     * address is kept by the browser and seen by others on this computer; a used or late code lets nobody in.
     */
    public String oneTimeCode(Duration valid) {
        String code = secret();
        codes.put(code, Instant.now().plus(valid));
        return code;
    }

    /** Serves static files too, from {@code root} in the class path, at {@code path} (a page that speaks the protocol). */
    public void page(String path, String root) {
        http.createContext(path, x -> StaticFiles.serve(x, path, root));
    }

    /** How many of a window's callbacks the core may call now. */
    int callbacksHeld() { return callbacks.size(); }

    @Override
    public void close() {
        for (Listener l : listeners) end(l);
        http.stop(1); // a call being answered gets its answer (signing out, which ends a core alone): a second at most
        threads.shutdownNow();
    }

    private void rpc(HttpExchange x) throws IOException {
        try (x) {
            if (!allowed(x, false) || !"POST".equals(x.getRequestMethod())) return;
            byte[] read = body(x);
            if (read == null) return;
            ObjectNode answer = JSON.createObjectNode();
            try {
                JsonNode call = JSON.readTree(read);
                answered(answer, call(call));
            } catch (Exception e) {
                failed(answer, e);
            }
            byte[] body = JSON.writeValueAsBytes(answer);
            x.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
            x.sendResponseHeaders(200, body.length);
            x.getResponseBody().write(body);
        }
    }

    /** The call's bytes, or null after refusing one bigger than {@link Limits#bodyBytes} (413), before reading it. */
    private byte @Nullable [] body(HttpExchange x) throws IOException {
        String header = x.getRequestHeaders().getFirst("Content-Length");
        Long length = header == null ? null : Numbers.longOf(header.trim());
        if (length == null || length < 0 || length > limits.bodyBytes()) {
            x.sendResponseHeaders(413, -1);
            return null;
        }
        return x.getRequestBody().readNBytes(length.intValue());
    }

    /** {@code POST /session {"code"}}: the token, once per code and within its time; 403 otherwise. */
    private void session(HttpExchange x) throws IOException {
        try (x) {
            if (!ours(x) || !"POST".equals(x.getRequestMethod()) || x.getRequestHeaders().getFirst("Origin") == null) {
                x.sendResponseHeaders(403, -1);
                return;
            }
            byte[] read = body(x);
            if (read == null) return;
            Instant until = codes.remove(JSON.readTree(read).path("code").asText(""));
            if (until == null || !Instant.now().isBefore(until)) {
                x.sendResponseHeaders(403, -1);
                return;
            }
            byte[] answer = JSON.writeValueAsBytes(JSON.createObjectNode().put("token", token));
            x.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
            x.getResponseHeaders().set("Cache-Control", "no-store");
            x.sendResponseHeaders(200, answer.length);
            x.getResponseBody().write(answer);
        }
    }

    /** A call's value and the type it was declared with, the future's waited for. */
    private record Value(@Nullable Object value, Type type) {}

    private Value call(JsonNode call) throws Exception { // NOPMD: SignatureDeclareThrowsException, throws what the role threw
        Role role = roles.get(call.path("role").asText());
        if (role == null) throw new IllegalArgumentException("No role " + call.path("role").asText());
        String name = call.path("method").asText();
        JsonNode args = call.path("args");
        Method m = WireMethods.find(role.type(), name, args.size(), call.path("types"));
        Type[] params = m.getGenericParameterTypes();
        @Nullable Object[] values = new Object[params.length];
        for (int i = 0; i < params.length; i++) values[i] = argument(args.get(i), params[i]);
        Object out;
        try {
            out = m.invoke(role.impl(), values);
        } catch (InvocationTargetException e) {
            throw unwrap(e.getCause() == null ? e : e.getCause());
        }
        if (WireMethods.places(m)) replaced(call.path("role").asText() + "." + name, args.path(0).path("callback").asText(null));
        boolean job = out instanceof CompletableFuture<?>;
        if (WireMethods.lets(name) || job) for (JsonNode a : args) if (a.path("callback").isTextual()) callbacks.remove(a.get("callback").asText());
        Type type = m.getGenericReturnType();
        if (out instanceof CompletableFuture<?> f) {
            try {
                out = f.get(limits.patience().toMillis(), TimeUnit.MILLISECONDS);
            } catch (TimeoutException late) {
                f.cancel(true);
                throw late;
            } catch (ExecutionException e) {
                throw unwrap(e.getCause() == null ? e : e.getCause()); // NOPMD: PreserveStackTrace, the cause is what's thrown, with its own
            }
            type = type instanceof ParameterizedType p ? p.getActualTypeArguments()[0] : Object.class;
        }
        return new Value(out, type);
    }

    /** The callback id {@code key} holds now is {@code now}: the one before it, if another, is let go. */
    private void replaced(String key, @Nullable String now) {
        String before = now == null ? placed.remove(key) : placed.put(key, now);
        if (before != null && !before.equals(now)) callbacks.remove(before);
    }

    private @Nullable Object argument(@Nullable JsonNode node, Type type) {
        if (node == null || node.isNull()) return null;
        Class<?> raw = WireMethods.raw(type);
        if (WireJson.staysThere(raw)) {
            // Only ever a callback: an object the JSON describes would be one the core then calls.
            if (!node.isObject() || node.size() != 1 || !node.path("callback").isTextual()) {
                throw new IllegalArgumentException("A " + raw.getSimpleName() + " is passed as {\"callback\": id}");
            }
            String id = node.get("callback").asText();
            if (!callbacks.containsKey(id) && callbacks.size() >= limits.kept()) throw new IllegalStateException("Too many callbacks");
            return callbacks.computeIfAbsent(id, k -> callback(k, raw));
        }
        return JSON.convertValue(node, JSON.getTypeFactory().constructType(type));
    }

    /** What the core calls in place of the window's callback: each call goes out as an event. */
    private Object callback(String id, Class<?> type) {
        return Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] {type}, (proxy, m, args) -> { // NOPMD: UseProperClassLoader, where its interface is
            switch (m.getName()) {
                case "equals" -> { return args != null && proxy == args[0]; }
                case "hashCode" -> { return System.identityHashCode(proxy); }
                case "toString" -> { return "callback " + id; }
                default -> { }
            }
            ObjectNode event = JSON.createObjectNode().put("callback", id).put("method", m.getName());
            ArrayNode list = event.putArray("args");
            Type[] params = m.getGenericParameterTypes();
            for (int i = 0; args != null && i < args.length; i++) list.add(WireMethods.tree(JSON, args[i], params[i]));
            publish(event);
            return WireMethods.zero(m.getReturnType());
        });
    }

    private void answered(ObjectNode answer, Value v) throws IOException {
        answer.put("ok", true);
        Object value = v.value();
        Class<?> raw = WireMethods.raw(v.type());
        if (value != null && WireJson.staysThere(raw)) {
            if (refs.get() >= limits.kept()) throw new IllegalStateException("Too many roles handed out");
            String ref = "r" + refs.incrementAndGet();
            roles.put(ref, new Role(raw, value));
            answer.put("ref", ref);
        } else {
            answer.set("value", WireMethods.tree(JSON, value, v.type()));
        }
    }

    private static void failed(ObjectNode answer, Throwable e) {
        answer.put("ok", false);
        answer.putObject("error").put("type", e.getClass().getName()).put("message", String.valueOf(e.getMessage()));
    }

    private static Exception unwrap(Throwable t) {
        Throwable c = t;
        while ((c instanceof CompletionException || c instanceof ExecutionException) && c.getCause() != null) c = c.getCause();
        if (c instanceof Error err) throw err;
        return (Exception) c;
    }

    private void events(HttpExchange x) throws IOException {
        if (!allowed(x, true)) {
            x.close();
            return;
        }
        x.getResponseHeaders().set("Content-Type", "text/event-stream; charset=utf-8");
        x.getResponseHeaders().set("Cache-Control", "no-store");
        x.sendResponseHeaders(200, 0);
        // This thread writes for this window alone: the core only queues (publish), so a window that reads slowly or
        // never holds up nobody else, and is dropped when its queue is full.
        Listener me = new Listener(new LinkedBlockingQueue<>(limits.queued()));
        listeners.add(me);
        try (x; OutputStream out = x.getResponseBody()) {
            out.write(": ready\n\n".getBytes(StandardCharsets.UTF_8));
            out.flush();
            for (byte[] line = me.queue().take(); line != END; line = me.queue().take()) {
                out.write(line);
                out.flush();
            }
        } catch (IOException | InterruptedException gone) {
            // the window went, or the server closes
        } finally {
            listeners.remove(me);
        }
    }

    private void publish(ObjectNode event) throws IOException {
        byte[] line = ("data: " + JSON.writeValueAsString(event) + "\n\n").getBytes(StandardCharsets.UTF_8);
        for (Listener l : List.copyOf(listeners)) {
            if (!l.queue().offer(line)) { // too far behind: dropped, told to end once its writer gets there
                listeners.remove(l);
                end(l);
            }
        }
    }

    /** Tells a listener's writer to end: what waited is dropped, which makes room for the end mark. */
    private static void end(Listener l) {
        do l.queue().clear(); while (!l.queue().offer(END)); // a publish may fill it again in between
    }

    /** Only the token's holder, and nothing a page of another site sends through the browser (its Host or Origin). */
    private boolean allowed(HttpExchange x, boolean inQuery) throws IOException {
        boolean ours = ours(x);
        String given = x.getRequestHeaders().getFirst("Authorization");
        if (given != null && given.startsWith("Bearer ")) given = given.substring(7);
        else if (inQuery) given = WireMethods.query(x.getRequestURI(), "token");
        else given = null;
        boolean holder = given != null && MessageDigest.isEqual(given.getBytes(StandardCharsets.UTF_8), token.getBytes(StandardCharsets.UTF_8));
        if (ours && holder) return true;
        x.sendResponseHeaders(ours ? 401 : 403, -1);
        return false;
    }

    /** Sent to this server by its own address, and from no other site's page (Host and Origin). */
    private boolean ours(HttpExchange x) {
        int port = http.getAddress().getPort();
        String host = x.getRequestHeaders().getFirst("Host");
        String origin = x.getRequestHeaders().getFirst("Origin");
        return host != null && (host.equals("127.0.0.1:" + port) || host.equals("localhost:" + port))
                && (origin == null || origin.equals("http://127.0.0.1:" + port) || origin.equals("http://localhost:" + port));
    }
}
