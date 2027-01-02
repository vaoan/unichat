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
import java.nio.file.Path;
import java.security.MessageDigest;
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
 * the token: {@code POST /session {"code"}} trades it once, within its time, for the token and {@code "again"}, the
 * code for the next session (a reload: the page keeps the code, never the token).
 */
public final class WireServer implements AutoCloseable {
    /**
     * A role served: the interface it's called through and what answers; or, with {@code perWindow}, what answers each
     * window (its own place, say), by the window's id ({@code impl} then answers a call that names no window).
     */
    public record Role(Class<?> type, Object impl, java.util.function.@Nullable Function<String, Object> perWindow) {
        /** One that answers every window alike. */
        public Role(Class<?> type, Object impl) {
            this(type, impl, null);
        }

        /** What answers {@code window}. */
        Object implFor(String window) {
            java.util.function.Function<String, Object> each = perWindow;
            return each == null || window.isEmpty() ? impl : each.apply(window);
        }
    }

    /**
     * What a window may cost the core: a call's size in bytes, how many callbacks and handed-out roles it keeps, how
     * long a call's future is waited for, how many events wait for a window that reads slowly before it is dropped, and
     * how often a quiet window is pinged (a window gone is only noticed by writing to it), how many file handles it
     * keeps and how long one lives after its last use, the most an upload may weigh, and how many answers are built at
     * once (each a tree and its bytes: a chat list is megabytes, and however many calls arrive, the rest wait their turn).
     */
    public record Limits(int bodyBytes, int kept, Duration patience, int queued, Duration ping, int files, Duration fileLife,
                         long uploadBytes, int answering) {
        /**
         * A megabyte, a thousand, an hour (a sign-in waits on the person's phone), 256, fifteen seconds, 4096, an hour,
         * 2 GiB (more than any network takes), two.
         */
        public static final Limits DEFAULT = new Limits(1 << 20, 1000, Duration.ofHours(1), 256, Duration.ofSeconds(15));

        /** With the default files' limits and answers two at a time. */
        public Limits(int bodyBytes, int kept, Duration patience, int queued, Duration ping) {
            this(bodyBytes, kept, patience, queued, ping, 4096, Duration.ofHours(1), 2L << 30, 2);
        }

        /** These, with uploads up to {@code bytes}. */
        public Limits withUploadBytes(long bytes) {
            return new Limits(bodyBytes, kept, patience, queued, ping, files, fileLife, bytes, answering);
        }

        /** These, with {@code at} answers built at once. */
        public Limits withAnswering(int at) {
            return new Limits(bodyBytes, kept, patience, queued, ping, files, fileLife, uploadBytes, at);
        }
    }

    /** One window reading events: what waits for it (the end mark is an empty line), and its going heard ({@code left}). */
    private record Listener(BlockingQueue<byte[]> queue, String window, java.util.concurrent.CountDownLatch left) {}

    /** The header a window names itself with on each call ({@code ?window=} for its events). */
    static final String WINDOW = "X-Unichat-Window";
    /** The contract a window was built for, {@code "M.m"} ({@link Contract.Version}); {@code ?contract=} for events. */
    public static final String CONTRACT = "X-Unichat-Contract";
    /** What a window can show, comma-separated ({@code webm,ogg,webp-animated,lottie}): kept per window, see {@link #plays}. */
    public static final String PLAYS = "X-Unichat-Plays";
    /**
     * How a window names files: {@code handles} (the default: a window that isn't on this disk gets an id it fetches at
     * {@code GET /file/<id>} and gives back, never a path) or {@code paths} (the Java window, on this computer).
     */
    public static final String FILES = "X-Unichat-Files";
    /** An upload's name, percent-encoded ({@code POST /upload}). */
    public static final String NAME = "X-Unichat-Name";

    private static final byte[] END = new byte[0];

    private static final ObjectMapper JSON = WireJson.mapper();
    private final HttpServer http;
    private final ExecutorService threads = Executors.newVirtualThreadPerTaskExecutor();
    private final String token;
    /**
     * What a page's session holds ({@code /session}): everything the token gives but paths and what is never served,
     * which only the Java window on this disk asks for, its token read from the owner-only link.
     */
    private final String pageToken = secret();
    private final Map<String, Role> roles = new ConcurrentHashMap<>();
    /** The roles served by name (not those handed out): what {@code GET /roles} describes. */
    private final Map<String, Role> served = new ConcurrentHashMap<>();
    /** Each role handed out, by its handle: the served role it came from, which takes it along when withdrawn. */
    private final Map<String, String> handedOutBy = new ConcurrentHashMap<>();

    /** Each object handed out, by identity, and its handle: asked for again, it is the same one. */
    private final java.util.IdentityHashMap<Object, String> handles = new java.util.IdentityHashMap<>(); // NOPMD: LooseCoupling, Error Prone wants the identity map typed as one
    private final WindowCallbacks callbacks = new WindowCallbacks();
    private final List<Listener> listeners = new CopyOnWriteArrayList<>();
    /** Told each window that went, however it went. */
    private volatile java.util.function.Consumer<String> whenGone = w -> { };
    private final Map<String, Instant> codes = new ConcurrentHashMap<>();
    /** The windows on this disk: named by the owner's token with paths. A page's session can never speak as one. */
    private final java.util.Set<String> local = ConcurrentHashMap.newKeySet();
    /** How long a tab can wait before a reload and still come back without a new address. */
    static final Duration AGAIN = Duration.ofHours(12);
    private final AtomicLong refs = new AtomicLong();
    private final Limits limits;
    /** The answers being built ({@link Limits#answering}). */
    private final Turns answering;
    private final FileHandles files;
    private final Uploads uploads;
    /** Where a slow call is said ({@link SlowCalls}). */
    private volatile SlowCalls slow = SlowCalls.toLog();

    private WireServer(HttpServer http, String token, Map<String, Role> roles, Limits limits, Path uploads) {
        this.http = http;
        this.token = token;
        this.roles.putAll(roles);
        this.served.putAll(roles);
        this.limits = limits;
        this.answering = new Turns(limits.answering());
        this.files = new FileHandles(limits.files(), limits.fileLife(), java.time.Clock.systemUTC());
        this.uploads = new Uploads(uploads);
    }

    /** Serves {@code roles} on a free port of the loopback address. */
    public static WireServer start(Map<String, Role> roles) throws IOException {
        return start(roles, 0, Limits.DEFAULT);
    }

    /** Serves {@code roles} on {@code port} of the loopback address (0: a free one). */
    public static WireServer start(Map<String, Role> roles, int port, Limits limits) throws IOException {
        return start(roles, port, limits, app.unichat.support.UploadFolder.path());
    }

    /** As {@link #start(Map, int, Limits)}, keeping uploads in {@code uploads} (those past a day go now). */
    public static WireServer start(Map<String, Role> roles, int port, Limits limits, Path uploads) throws IOException {
        Uploads.tidy(uploads, java.time.Clock.systemUTC());
        HttpServer http = HttpServer.create(new InetSocketAddress(java.net.InetAddress.getLoopbackAddress(), port), 0);
        WireServer s = new WireServer(http, secret(), roles, limits, uploads);
        http.setExecutor(s.threads);
        http.createContext("/rpc", s::rpc);
        http.createContext("/events", s::events);
        http.createContext("/session", s::session);
        http.createContext("/roles", s::described);
        http.createContext("/file/", s::file);
        http.createContext("/upload", s::upload);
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
        return app.unichat.support.Randoms.hex(32);
    }

    /**
     * A code for an address the browser opens (after {@code #}): traded once for the token, within {@code valid}. An
     * address is kept by the browser and seen by others on this computer; a used or late code lets nobody in.
     */
    public String oneTimeCode(Duration valid) {
        Instant now = Instant.now();
        codes.values().removeIf(until -> !now.isBefore(until)); // late ones let nobody in: they go
        String code = secret();
        codes.put(code, Instant.now().plus(valid));
        return code;
    }

    /** Serves static files too, from {@code root} in the class path, at {@code path} (a page that speaks the protocol). */
    public void page(String path, String root) {
        http.createContext(path, x -> StaticFiles.serve(x, path, root));
    }

    /** What {@code window} said it can show ({@link #PLAYS}); nothing for one that said nothing. */
    public java.util.Set<String> plays(String window) {
        return callbacks.plays(window);
    }

    /** How many of a window's callbacks the core may call now. */
    int callbacksHeld() { return callbacks.size(); }

    /** How many calls wait for their turn to have their answer built. */
    int waitingToAnswer() { return answering.waiting(); }

    /** Says the calls slower than {@code after} to {@code log} instead (tests). */
    void sayCallsSlowerThan(Duration after, java.util.function.Consumer<String> log) { slow = new SlowCalls(after, log); }

    /** How many roles it handed out (each object once). */
    long rolesHandedOut() { return refs.get(); }

    @Override
    public void close() {
        List<Listener> open = List.copyOf(listeners);
        for (Listener l : open) end(l);
        http.stop(1); // a call being answered gets its answer (signing out, which ends a core alone): a second at most
        heardGoing(open, Duration.ofSeconds(1)); // its end may be the JVM's: each window's going said (the log) first
        threads.shutdownNow();
    }

    /** Waits, {@code within} in all, for {@code open}'s windows to be heard going: their handlers run on virtual threads. */
    private static void heardGoing(List<Listener> open, Duration within) {
        long until = System.nanoTime() + within.toNanos();
        try {
            for (Listener l : open) {
                if (!l.left().await(Math.max(0, until - System.nanoTime()), TimeUnit.NANOSECONDS)) return;
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private void rpc(HttpExchange x) throws IOException {
        try (x) {
            if (!allowed(x, false) || !contracted(x) || !"POST".equals(x.getRequestMethod())) return;
            String window = WindowCallbacks.window(x.getRequestHeaders().getFirst(WINDOW));
            boolean paths = "paths".equals(x.getRequestHeaders().getFirst(FILES)) && owner(x);
            if (!speaksAs(x, window, paths)) return;
            callbacks.plays(window, x.getRequestHeaders().getFirst(PLAYS));
            WireJson.@Nullable FileNames names = paths ? null : names(window);
            byte[] read = body(x);
            if (read == null) return;
            byte[] body = answer(read, window, names);
            x.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
            SlicedWrites.send(x, 200, body);
        }
    }

    /**
     * The call made and its answer's bytes. Calls run as they come (one may wait an hour for a sign-in), but what an
     * answer costs while it's built (its tree, checked, then its bytes: a chat list is megabytes) is paid
     * {@link Limits#answering} at a time. The turn ends before the bytes are written, so a window that reads slowly keeps
     * no other waiting: each connection then holds its own answer's bytes until they're written.
     */
    private byte[] answer(byte[] read, String window, WireJson.@Nullable FileNames names) throws IOException {
        long start = System.nanoTime();
        ObjectNode answer = JSON.createObjectNode();
        String what = "?";
        Value v;
        try {
            JsonNode asked = java.util.Objects.requireNonNull(JSON.readTree(read), "no call in the body"); // refused as a bad call
            what = asked.path("role").asText() + "." + asked.path("method").asText();
            v = call(asked, window, names);
        } catch (Exception e) {
            failed(answer, e);
            slow.ended(what, window, start, 0);
            return JSON.writeValueAsBytes(answer);
        }
        long queued = System.nanoTime();
        long[] turn = {queued};
        byte[] bytes = answering.take(() -> {
            turn[0] = System.nanoTime();
            try {
                answered(answer, v, names);
            } catch (IOException | RuntimeException e) {
                failed(answer, e);
            }
            return JSON.writeValueAsBytes(answer);
        });
        if (v.method().getReturnType() != CompletableFuture.class) slow.ended(what, window, start, turn[0] - queued);
        return bytes;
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
            // The token lives only in the page's memory; a reload trades "again" (kept in the tab) for the next session.
            byte[] answer = JSON.writeValueAsBytes(JSON.createObjectNode().put("token", pageToken).put("again", oneTimeCode(AGAIN)));
            x.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
            x.getResponseHeaders().set("Cache-Control", "no-store");
            SlicedWrites.send(x, 200, answer);
        }
    }

    /** A call's value and the type it was declared with, the future's waited for. */
    private record Value(@Nullable Object value, Type type, Method method, String owner) {}

    private Value call(JsonNode call, String window, WireJson.@Nullable FileNames names) throws Exception { // NOPMD: SignatureDeclareThrowsException, throws what the role threw
        String called = call.path("role").asText();
        Role role = roles.get(called);
        if (role == null) throw new IllegalArgumentException("No role " + called);
        String owner = handedOutBy.getOrDefault(called, called); // the served role it belongs to
        String name = call.path("method").asText();
        JsonNode args = call.path("args");
        Method m = WireMethods.find(role.type(), name, args.size(), call.path("types"));
        if (names != null && NeverServed.to(role.type(), m)) { // as if it weren't there
            throw new IllegalArgumentException("No method " + name + " with " + args.size() + " values in " + role.type().getSimpleName());
        }
        ContractCheck.arguments(m, args); // a stranger's input: checked always, before anything is made of it
        Type[] params = m.getGenericParameterTypes();
        @Nullable Object[] values = new Object[params.length];
        for (int i = 0; i < params.length; i++) values[i] = argument(args.get(i), params[i], window, names, owner);
        Method remover = WireMethods.remover(role.type(), m);
        String by = remover == null ? "" : called + "." + remover.getName();
        List<WindowCallbacks.Key> given = given(args, window, owner);
        Map<WindowCallbacks.Key, Runnable> claims = remover == null ? Map.of() : claimed(given, by);
        if (claims == null) return new Value(null, m.getGenericReturnType(), m, owner); // kept once: the role isn't told twice
        Object out;
        boolean done = false;
        try {
            out = m.invoke(role.implFor(window), values);
            done = true;
        } catch (InvocationTargetException e) {
            throw unwrap(e.getCause() == null ? e : e.getCause());
        } finally {
            if (!done) claims.forEach((k, claim) -> callbacks.release(k, by, claim)); // not given after all
        }
        held(role, m, given, values, window, owner, remover, by, claims);
        if (WireMethods.lets(name)) for (WindowCallbacks.Key k : given) callbacks.let(k, called + "." + name);
        else if (out instanceof CompletableFuture<?>) for (WindowCallbacks.Key k : given) callbacks.forgetIfLoose(k);
        Type type = m.getGenericReturnType();
        if (out instanceof CompletableFuture<?> f) {
            try {
                out = f.get(limits.patience().toMillis(), TimeUnit.MILLISECONDS);
            } catch (ExecutionException e) { // a TimeoutException goes as it is: given up on here, the job goes on in the core
                throw unwrap(e.getCause() == null ? e : e.getCause()); // NOPMD: PreserveStackTrace, the cause is what's thrown, with its own
            }
            type = type instanceof ParameterizedType p ? p.getActualTypeArguments()[0] : Object.class;
        }
        return new Value(out, type, m, owner);
    }

    /** The callbacks this call gives, as the role {@code owner} holds them. */
    private static List<WindowCallbacks.Key> given(JsonNode args, String window, String owner) {
        List<WindowCallbacks.Key> given = new java.util.ArrayList<>();
        for (JsonNode a : args) if (a.path("callback").isTextual()) given.add(new WindowCallbacks.Key(window, owner, a.get("callback").asText()));
        return given;
    }

    /**
     * Claims each callback an "add…" gives, as one step each: null, with none claimed, when one is given already (a
     * page sending the same id again gets the same callback, and a role keeping a list would keep it once more each
     * time). Whatever the role, a callback is added once, and only its own "remove…" takes it away.
     */
    private @Nullable Map<WindowCallbacks.Key, Runnable> claimed(List<WindowCallbacks.Key> given, String by) {
        Map<WindowCallbacks.Key, Runnable> mine = new java.util.LinkedHashMap<>();
        for (WindowCallbacks.Key k : given) {
            Runnable claim = callbacks.claim(k, by, limits.kept());
            if (claim == null) {
                mine.forEach((m, c) -> callbacks.release(m, by, c));
                return null;
            }
            mine.put(k, claim);
        }
        return mine;
    }

    /**
     * What the window registered with this call, and how to undo it should the window go: an "add…" by its
     * "remove…", an "on…" by null in its place.
     */
    private void held(Role role, Method m, List<WindowCallbacks.Key> given, @Nullable Object[] values, String window, String owner,
            @Nullable Method remover, String by, Map<WindowCallbacks.Key, Runnable> claims) {
        if (WireMethods.places(m)) {
            WindowCallbacks.Key now = given.isEmpty() ? null : given.getFirst();
            callbacks.replaced(window, owner, m.getDeclaringClass().getName() + "." + m.getName(), now,
                    () -> invoke(m, role.implFor(window), new @Nullable Object[] {null}));
            return;
        }
        if (remover == null) return;
        claims.forEach((k, claim) -> callbacks.kept(k, by, claim, () -> invoke(remover, role.implFor(window), values)));
    }

    private static void invoke(Method m, Object on, @Nullable Object[] values) {
        try {
            m.invoke(on, values);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Couldn't call " + m.getName(), e);
        }
    }

    private @Nullable Object argument(@Nullable JsonNode node, Type type, String window, WireJson.@Nullable FileNames names, String owner)
            throws IOException {
        if (node == null || node.isNull()) return null;
        Class<?> raw = WireMethods.raw(type);
        if (WireJson.staysThere(raw) && node.isObject() && node.size() == 1 && node.path("ref").isTextual()) {
            Role given = roles.get(node.get("ref").asText()); // one of this core's roles, given back: itself
            if (given == null || !raw.isInstance(given.impl())) throw new IllegalArgumentException("No such " + raw.getSimpleName() + " here");
            return given.impl();
        }
        if (WireJson.staysThere(raw)) {
            WireMethods.callable(raw);
            // Only ever a callback: an object the JSON describes would be one the core then calls.
            if (!node.isObject() || node.size() != 1 || !node.path("callback").isTextual()) {
                throw new IllegalArgumentException("A " + raw.getSimpleName() + " is passed as {\"callback\": id}");
            }
            String id = node.get("callback").asText();
            WindowCallbacks.Key k = new WindowCallbacks.Key(window, owner, id);
            if (!callbacks.has(k) && callbacks.size() >= limits.kept()) throw new IllegalStateException("Too many callbacks");
            return callbacks.get(k, () -> callback(id, raw, window, names));
        }
        return JSON.readerFor(JSON.getTypeFactory().constructType(type)).withAttribute(WireJson.FILES, names).readValue(node);
    }

    /** What the core calls in place of the window's callback: each call goes out as an event. */
    private Object callback(String id, Class<?> type, String window, WireJson.@Nullable FileNames names) {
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
            for (int i = 0; args != null && i < args.length; i++) list.add(WireMethods.tree(JSON, args[i], params[i], names));
            publish(event, window);
            return WireMethods.zero(m.getReturnType());
        });
    }

    /** {@code value}'s handle: the one it got before, else a new one within {@link Limits#kept}. */
    private String handOut(Class<?> type, Object value, String owner) {
        synchronized (handles) {
            String known = handles.get(value);
            if (known != null) return known;
            if (refs.get() >= limits.kept()) throw new IllegalStateException("Too many roles handed out");
            String ref = "r" + refs.incrementAndGet();
            roles.put(ref, new Role(type, value));
            handles.put(value, ref);
            handedOutBy.put(ref, owner);
            return ref;
        }
    }

    private void answered(ObjectNode answer, Value v, WireJson.@Nullable FileNames names) throws IOException {
        Object value = v.value();
        Class<?> raw = WireMethods.raw(v.type());
        if (value != null && WireJson.staysThere(raw)) {
            answer.put("ok", true);
            answer.put("ref", handOut(raw, value, v.owner()));
        } else {
            JsonNode tree = WireMethods.tree(JSON, value, v.type(), names);
            ContractCheck.answer(v.method(), tree);
            answer.put("ok", true);
            answer.set("value", tree);
        }
    }

    private static void failed(ObjectNode answer, Throwable e) {
        answer.put("ok", false);
        answer.putObject("error").put("type", e instanceof ContractCheck.Broken ? "contract" : e.getClass().getName()).put("message", String.valueOf(e.getMessage()));
    }

    private static Exception unwrap(Throwable t) {
        Throwable c = t;
        while ((c instanceof CompletionException || c instanceof ExecutionException) && c.getCause() != null) c = c.getCause();
        if (c instanceof Error err) throw err;
        return (Exception) c;
    }

    private void events(HttpExchange x) throws IOException {
        if (!allowed(x, true) || !contracted(x)
                || !speaksAs(x, WindowCallbacks.window(WireMethods.query(x.getRequestURI(), "window")), false)) {
            x.close();
            return;
        }
        x.getResponseHeaders().set("Content-Type", "text/event-stream; charset=utf-8");
        x.getResponseHeaders().set("Cache-Control", "no-store");
        x.sendResponseHeaders(200, 0);
        // This thread writes for this window alone: the core only queues (publish), so a window that reads slowly or
        // never holds up nobody else, and is dropped when its queue is full.
        String window = WindowCallbacks.window(WireMethods.query(x.getRequestURI(), "window"));
        Listener me = new Listener(new LinkedBlockingQueue<>(limits.queued()), window, new java.util.concurrent.CountDownLatch(1));
        List<Listener> before = window.isEmpty() ? List.of() : listeners.stream().filter(l -> l.window().equals(window)).toList();
        listeners.add(me);
        if (!before.isEmpty()) {
            // A reload (a tab keeps its id) opens its events before the core notices the old page went, on its next
            // write: the old page's streams end now, and what it registered is let go before the new page registers.
            for (Listener old : before) end(old);
            gone(window);
        }
        try (x; OutputStream out = x.getResponseBody()) { // chunked, in the JDK's own pieces: lesson-ok: http-answer-whole
            out.write(": ready\n\n".getBytes(StandardCharsets.UTF_8));
            out.flush();
            // A window gone is only noticed by writing to it: a quiet one is pinged.
            for (byte[] line = next(me); line != END; line = next(me)) {
                out.write(line);
                out.flush();
            }
        } catch (IOException | InterruptedException gone) {
            // the window went, or the server closes
        } finally {
            listeners.remove(me);
            try {
                if (listeners.stream().noneMatch(l -> l.window().equals(window))) {
                    gone(window);
                    files.gone(window);
                }
            } finally {
                me.left().countDown();
            }
        }
    }

    /** {@code window} went: what it registered is undone, and the core hears it. */
    private void gone(String window) {
        callbacks.gone(window);
        try {
            whenGone.accept(window);
        } catch (RuntimeException e) {
            System.err.println("A window's going wasn't heard: " + e);
        }
    }

    /** Whether {@code window}'s events are open: it is there. */
    public boolean listens(String window) {
        return listeners.stream().anyMatch(l -> l.window().equals(window));
    }

    /** Tells {@code l} each window that goes (its events ended: closed, killed, reloaded). */
    public void onGone(java.util.function.Consumer<String> l) {
        whenGone = l;
    }

    private static final byte[] PING = ": ping\n\n".getBytes(StandardCharsets.UTF_8);

    /** What the listener's writer sends next: an event, the end mark, or a ping after {@link Limits#ping} of quiet. */
    private byte[] next(Listener l) throws InterruptedException {
        byte[] line = l.queue().poll(limits.ping().toMillis(), TimeUnit.MILLISECONDS);
        return line == null ? PING : line;
    }

    /** Serves {@code role} as {@code name} from now on (in place of one by that name); every window hears it. */
    public void serve(String name, Role role) {
        roles.put(name, role);
        served.put(name, role);
        rolesChanged();
    }

    /** Serves {@code name} no more: the roles it handed out and the callbacks it held go with it; every window hears it. */
    public void withdraw(String name) {
        roles.remove(name);
        served.remove(name);
        callbacks.withdrawn(name);
        synchronized (handles) {
            for (Map.Entry<String, String> e : List.copyOf(handedOutBy.entrySet())) {
                if (!e.getValue().equals(name)) continue;
                handedOutBy.remove(e.getKey());
                Role gone = roles.remove(e.getKey());
                if (gone != null) handles.remove(gone.impl()); // its callbacks are its served role's, gone above
            }
        }
        rolesChanged();
    }

    /** How many callbacks the served role {@code name} holds (tests). */
    int callbacksOf(String name) { return callbacks.of(name); }

    /** Every window hears {@code {"event":"roles"}}, and reads {@code /roles} again. */
    private void rolesChanged() {
        byte[] line = "data: {\"event\":\"roles\"}\n\n".getBytes(StandardCharsets.UTF_8);
        for (Listener l : List.copyOf(listeners)) {
            if (!l.queue().offer(line)) {
                listeners.remove(l);
                end(l);
            }
        }
    }

    /** Tells {@code window} the event: its callbacks are its own. */
    private void publish(ObjectNode event, String window) throws IOException {
        byte[] line = ("data: " + JSON.writeValueAsString(event) + "\n\n").getBytes(StandardCharsets.UTF_8);
        for (Listener l : List.copyOf(listeners)) {
            if (!l.window().equals(window)) continue;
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
        boolean holder = given != null && (same(given, token) || same(given, pageToken));
        if (ours && holder) return true;
        x.sendResponseHeaders(ours ? 401 : 403, -1);
        return false;
    }

    /**
     * Whether this call may speak as {@code window}: a window on this disk ({@code paths}, the owner's) holds its id from
     * its first call, and a page's session that names it (to read its step, a recovery code, or act on it) is refused.
     */
    private boolean speaksAs(HttpExchange x, String window, boolean paths) throws IOException {
        if (window.isEmpty()) return true;
        if (paths) local.add(window);
        else if (local.contains(window) && !owner(x)) {
            x.sendResponseHeaders(403, -1);
            return false;
        }
        return true;
    }

    /** {@code window} is on this disk, though it never calls here (a window in the core's own program): no page names it. */
    public void reserve(String window) { local.add(window); }

    /** Whether {@code window} is on this disk: it names files by their paths, with the owner's token. */
    public boolean onThisDisk(String window) { return local.contains(window); }

    /** Whether the call carries the owner's token (the Java window's), not a page's session. */
    private boolean owner(HttpExchange x) {
        String given = x.getRequestHeaders().getFirst("Authorization");
        return given != null && given.startsWith("Bearer ") && same(given.substring(7), token);
    }

    private static boolean same(String given, String secret) {
        return MessageDigest.isEqual(given.getBytes(StandardCharsets.UTF_8), secret.getBytes(StandardCharsets.UTF_8));
    }

    /**
     * Whether the window was built for this core's contract major ({@link #CONTRACT}, or {@code ?contract=} where a
     * browser can't set headers: events); otherwise 426 with why, before anything is read or called.
     */
    private boolean contracted(HttpExchange x) throws IOException {
        String said = x.getRequestHeaders().getFirst(CONTRACT);
        if (said == null) said = WireMethods.query(x.getRequestURI(), "contract");
        Contract.Version v = Contract.Version.parse(said);
        if (v != null && v.major() == Contract.CURRENT.major()) return true;
        ObjectNode answer = JSON.createObjectNode().put("ok", false);
        answer.putObject("error").put("type", "contract").put("message", "This window was built for contract "
                + (v == null ? "none" : String.valueOf(v.major())) + "; the core speaks " + Contract.CURRENT.major());
        byte[] body = JSON.writeValueAsBytes(answer);
        x.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        SlicedWrites.send(x, 426, body);
        return false;
    }

    /** How {@code window} names files: by its own handles; one it doesn't hold names nothing. */
    private WireJson.FileNames names(String window) {
        return new WireJson.FileNames() {
            @Override public String id(Path file) { return files.handle(window, file); }

            @Override
            public Path path(String id) {
                FileHandles.Opened o = files.open(window, id);
                if (o == null) throw new IllegalArgumentException("No such file");
                return o.path();
            }
        };
    }

    /**
     * {@code GET /file/<id>?window=}: the file the window's handle names (the token in the query as for events: an
     * {@code <img>} can't send headers); 404 alike for another window's, an expired or a made-up one.
     */
    private void file(HttpExchange x) throws IOException {
        try (x) {
            if (!allowed(x, true)) return;
            String method = x.getRequestMethod();
            String id = x.getRequestURI().getPath().substring("/file/".length());
            String window = WindowCallbacks.window(WireMethods.query(x.getRequestURI(), "window"));
            if (!speaksAs(x, window, false)) return;
            FileHandles.Opened opened = "GET".equals(method) || "HEAD".equals(method) ? files.open(window, id) : null;
            if (opened == null || !java.nio.file.Files.isRegularFile(opened.path())) {
                x.sendResponseHeaders(404, -1);
                return;
            }
            FileServing.send(x, opened);
        }
    }

    /**
     * {@code POST /upload} ({@link #NAME}, the bytes as the body): kept for the core, answered with the window's handle
     * to it; one past {@link Limits#uploadBytes}, or without its length, is refused before a byte is read (413).
     */
    private void upload(HttpExchange x) throws IOException {
        try (x) {
            if (!allowed(x, false) || !contracted(x) || !"POST".equals(x.getRequestMethod())) return;
            String header = x.getRequestHeaders().getFirst("Content-Length");
            Long length = header == null ? null : Numbers.longOf(header.trim());
            if (length == null || length < 0 || length > limits.uploadBytes()) {
                x.sendResponseHeaders(413, -1);
                return;
            }
            String window = WindowCallbacks.window(x.getRequestHeaders().getFirst(WINDOW));
            if (!speaksAs(x, window, false)) return;
            String said = x.getRequestHeaders().getFirst(NAME);
            String name;
            try {
                name = said == null ? "" : java.net.URLDecoder.decode(said, StandardCharsets.UTF_8);
            } catch (IllegalArgumentException badlyEncoded) {
                name = "";
            }
            ObjectNode answer = JSON.createObjectNode();
            try {
                Path file = uploads.store(x.getRequestBody(), length, name);
                answer.put("ok", true).put("value", files.handle(window, file));
            } catch (IOException e) {
                failed(answer, e);
            }
            byte[] body = JSON.writeValueAsBytes(answer);
            x.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
            SlicedWrites.send(x, 200, body);
        }
    }

    /** {@code GET /roles}: the contract of the roles served, to the token's holder (no version needed: it's how one is learned). */
    private void described(HttpExchange x) throws IOException {
        try (x) {
            if (!allowed(x, false) || !"GET".equals(x.getRequestMethod())) return;
            byte[] body = JSON.writeValueAsBytes(Contract.of(served));
            x.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
            SlicedWrites.send(x, 200, body);
        }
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
