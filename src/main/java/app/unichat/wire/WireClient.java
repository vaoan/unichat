package app.unichat.wire;

import app.unichat.support.HttpClients;

import com.fasterxml.jackson.databind.JavaType;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.reflect.Method;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Proxy;
import java.lang.reflect.Type;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Stream;

/**
 * The window's side of the wire: each role of the core as an object of its interface whose calls go to
 * {@link WireServer}. A callback handed to one stays here and hears what the core tells it, in order, on a thread of
 * its own; a role the core hands out is called there too. A future ends as the core's did, a failure is the one the
 * method declares when it can be made here.
 */
public final class WireClient implements AutoCloseable {
    private static final ObjectMapper JSON = WireJson.mapper();
    /** How long a call waits for its answer: a core that hangs doesn't hang the window (a future's job waits on). */
    static final java.time.Duration PATIENCE = java.time.Duration.ofMinutes(1);
    /** Its own, not the shared one: {@link #close()} ends it, and with it every call still waiting. */
    private final HttpClient http = HttpClients.Kind.LOCAL.fresh();
    private final URI base;
    private final String token;
    /** Each callback's id, per role it was given to (as the core holds them): let go by one role, the others keep theirs. */
    private final Map<Given, String> callbackIds = new java.util.HashMap<>();
    private final Map<String, Callback> callbacks = new ConcurrentHashMap<>();
    /** The core's roles as this window holds them, by their name there: one given back goes as itself (a weak hold). */
    private final Map<Object, String> handedOut = java.util.Collections.synchronizedMap(new java.util.WeakHashMap<>());
    /** What each "on…" method holds now (role.method), to let the one before go ({@link WireMethods#places}). */
    private final Map<String, Object> placed = new ConcurrentHashMap<>();
    private final AtomicLong ids = new AtomicLong();
    private final ExecutorService heard = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "wire-events");
        t.setDaemon(true);
        return t;
    });
    private volatile @Nullable Stream<String> events;
    private volatile Runnable lost = () -> { };
    private volatile boolean closing;
    private volatile java.time.Duration patience = PATIENCE;
    /** How this window names itself to the core: its callbacks and its place are its own, and go with it. */
    private final String window;

    /** A callback handed to the core: what it calls, its interface, and the type it was passed as ({@code Consumer<Place>}). */
    private record Callback(Object target, Class<?> type, Type declared) {}

    private WireClient(URI base, String token, String window) {
        this.base = base;
        this.token = token;
        this.window = window;
    }

    /** Tells {@code r} when the core goes (its events end) while this window still listens. */
    public void onLost(Runnable r) { lost = r; }

    private volatile Runnable rolesChanged = () -> { };

    /** Runs {@code r} each time the core serves or withdraws a role (its events must be open: a callback handed over). */
    public void onRoles(Runnable r) { rolesChanged = r; }

    /** {@link #connect(URI, String)}, giving up on a call after {@code patience} (a future the core answers is waited for). */
    public static WireClient connect(URI base, String token, java.time.Duration patience) throws IOException {
        WireClient c = connect(base, token);
        c.patience = patience;
        return c;
    }

    /** Connected to the core at {@code base} under a name of its own, its events already heard when this returns. */
    public static WireClient connect(URI base, String token) throws IOException {
        return connect(base, token, app.unichat.support.Randoms.hex(8));
    }

    /**
     * Connected to the core at {@code base} as {@code window} (the Java window is always the same one, so its place is
     * found again), its events already heard when this returns; a name the core wouldn't take is refused here.
     */
    public static WireClient connect(URI base, String token, String window) throws IOException {
        if (!WindowCallbacks.named(window)) throw new IllegalArgumentException("Not a window's name: letters, digits, _ and -, at most 64");
        WireClient c = new WireClient(base, token, window);
        c.listen();
        return c;
    }

    /** The core's role {@code name}, called through {@code type}. */
    public <T> T role(String name, Class<T> type) {
        T made = type.cast(Proxy.newProxyInstance(type.getClassLoader(), // NOPMD: UseProperClassLoader, the proxy lives where its interface does
                new Class<?>[] {type}, (proxy, m, args) -> switch (m.getName()) {
            case "equals" -> args != null && proxy == args[0];
            case "hashCode" -> System.identityHashCode(proxy);
            case "toString" -> "the core's " + name;
            default -> call(name, m, args == null ? new Object[0] : args);
        }));
        handedOut.put(made, name);
        return made;
    }

    /** How many of the window's callbacks it holds for the core to call. */
    int callbacksHeld() { return callbacks.size(); }

    @Override
    public void close() {
        closing = true;
        Stream<String> e = events;
        if (e != null) e.close();
        heard.shutdownNow();
        http.shutdownNow(); // close() waits for every answer, and a job the core never ends would hold the window for good
        try {
            http.awaitTermination(java.time.Duration.ZERO);
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
        }
    }

    @SuppressWarnings("FutureReturnValueIgnored") // a future the role declares is what the proxy gives its caller
    private @Nullable Object call(String role, Method m, Object[] args) throws Exception { // NOPMD: SignatureDeclareThrowsException, throws what the core's method threw
        ObjectNode call = JSON.createObjectNode().put("role", role).put("method", m.getName());
        ArrayNode types = call.putArray("types");
        for (Class<?> p : m.getParameterTypes()) types.add(p.getName());
        ArrayNode values = call.putArray("args");
        Type[] params = m.getGenericParameterTypes();
        for (int i = 0; i < args.length; i++) values.add(argument(role, args[i], params[i]));
        HttpRequest.Builder asked = HttpRequest.newBuilder(base.resolve("rpc")).header("Authorization", "Bearer " + token)
                .header(WireServer.WINDOW, window).header(WireServer.CONTRACT, Contract.CURRENT.toString()).header(WireServer.FILES, "paths").header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofByteArray(JSON.writeValueAsBytes(call)));
        // A plain call waits for its answer so long; a future's job takes what it takes (the core's own patience).
        HttpRequest request = (m.getReturnType() == CompletableFuture.class ? asked : asked.timeout(patience)).build();
        Type returns = m.getGenericReturnType();
        if (m.getReturnType() == CompletableFuture.class) {
            Type inner = returns instanceof ParameterizedType p ? p.getActualTypeArguments()[0] : Object.class;
            return http.<byte[]>sendAsync(request, HttpResponse.BodyHandlers.ofByteArray()).thenApply(r -> {
                try {
                    return answer(r.body(), inner, m);
                } catch (Throwable t) {
                    throw new java.util.concurrent.CompletionException(t);
                }
            }).whenComplete((v, e) -> { // a job's callbacks (its progress) live as long as the job
                for (Object a : args) forget(role, a);
            });
        }
        HttpResponse<byte[]> r = http.send(request, HttpResponse.BodyHandlers.ofByteArray());
        Object value = answer(r.body(), returns, m);
        if (WireMethods.lets(m.getName())) for (Object a : args) forget(role, a);
        if (WireMethods.places(m)) replaced(role, m.getName(), args[0]);
        return value;
    }

    private JsonNode argument(String role, @Nullable Object value, Type type) throws IOException {
        String ref = value == null ? null : handedOut.get(value);
        if (ref != null) return JSON.createObjectNode().put("ref", ref); // the core's own role, given back
        if (value != null && WireJson.staysThere(WireMethods.raw(type))) {
            WireMethods.callable(WireMethods.raw(type));
            String id;
            synchronized (callbackIds) {
                id = callbackIds.computeIfAbsent(new Given(role, value), v -> "c" + ids.incrementAndGet());
            }
            callbacks.putIfAbsent(id, new Callback(value, WireMethods.raw(type), type));
            return JSON.createObjectNode().put("callback", id);
        }
        return WireMethods.tree(JSON, value, type);
    }

    /** A callback object as given to one role: the same object given to two is two, each with its id. */
    private record Given(String role, Object value) {
        @Override public boolean equals(@Nullable Object o) { return o instanceof Given g && g.role.equals(role) && g.value == value; }

        @Override public int hashCode() { return role.hashCode() * 31 + System.identityHashCode(value); }
    }

    /** The callback {@code role}'s "on…" {@code method} holds now is {@code now}: the one before it, if another, is let go. */
    private void replaced(String role, String method, @Nullable Object now) {
        String key = role + "." + method;
        Object before = now == null ? placed.remove(key) : placed.put(key, now);
        if (before != null && before != now) forget(role, before);
    }

    /** A callback the core let go ({@link WireMethods#lets}): the window's side lets it go too. */
    private void forget(String role, @Nullable Object value) {
        if (value == null) return;
        String id;
        synchronized (callbackIds) {
            id = callbackIds.remove(new Given(role, value));
        }
        if (id != null) callbacks.remove(id);
    }

    private @Nullable Object answer(byte[] body, Type type, Method m) throws Exception { // NOPMD: SignatureDeclareThrowsException, throws what the core's method threw
        JsonNode a = JSON.readTree(body);
        if (a == null || !a.has("ok")) throw new IOException("The core answered something else (" + body.length + " bytes)");
        if (!a.get("ok").asBoolean()) {
            Throwable t = failure(a.path("error"), m);
            if (t instanceof Error e) throw e;
            throw t instanceof Exception e ? e : new WireException(t.getClass().getName(), String.valueOf(t.getMessage()));
        }
        if (a.has("ref")) return role(a.get("ref").asText(), WireMethods.raw(type));
        if (ContractCheck.strict()) ContractCheck.answer(m, a.path("value")); // the core's side checks too; here only in tests
        if (type == void.class || type == Void.class) return null;
        JavaType t = JSON.getTypeFactory().constructType(type);
        return JSON.convertValue(a.get("value"), t);
    }

    /** The failure as the method declares it (or as Java's own), else a {@link WireException} with the core's words. */
    private static Throwable failure(JsonNode error, Method m) {
        String type = error.path("type").asText();
        String message = error.path("message").asText();
        try {
            Class<?> c = Class.forName(type, false, WireClient.class.getClassLoader()); // NOPMD: UseProperClassLoader, the app's own classes
            boolean known = type.startsWith("java.") || type.startsWith(WireJson.APP);
            boolean declared = Stream.of(m.getExceptionTypes()).anyMatch(d -> d.isAssignableFrom(c));
            if (Throwable.class.isAssignableFrom(c) && (known || declared)) {
                return (Throwable) c.getConstructor(String.class).newInstance(message);
            }
        } catch (ReflectiveOperationException | LinkageError e) {
            // not one this side can make
        }
        return new WireException(type, message);
    }

    /**
     * One line of the core's events: ready, or news to tell on the window's own thread. One still arriving as this closes
     * is told to nobody: its thread was let go, and a refusal out of it ended the reader with an error (CI's log).
     */
    void heardLine(String line, CountDownLatch ready) {
        if (line.startsWith(": ready")) ready.countDown();
        else if (line.startsWith("data: ") && !closing) {
            try {
                heard.execute(() -> tell(line.substring(6)));
            } catch (java.util.concurrent.RejectedExecutionException closedMeanwhile) {
                // closed between the look and the hand-over: nothing more is told
            }
        }
    }

    /** Hears the core's events, and tells each to its callback in order. */
    private void listen() throws IOException {
        HttpRequest request = HttpRequest.newBuilder(base.resolve("events?window=" + window)).header("Authorization", "Bearer " + token)
                .header(WireServer.CONTRACT, Contract.CURRENT.toString()).GET().build();
        CountDownLatch ready = new CountDownLatch(1);
        HttpResponse<Stream<String>> r;
        try {
            r = http.send(request, HttpResponse.BodyHandlers.ofLines());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Interrupted connecting to the core", e);
        }
        if (r.statusCode() != 200) throw new IOException("The core refused the events: " + r.statusCode());
        Stream<String> lines = r.body();
        events = lines;
        Thread reader = new Thread(() -> {
            try {
                lines.forEach(line -> heardLine(line, ready));
            } catch (UncheckedIOException closed) {
                // the core went away or this closed
            }
            if (!closing) lost.run(); // the core went: its window is told
        }, "wire-events-reader");
        reader.setDaemon(true);
        reader.start();
        try {
            if (!ready.await(30, TimeUnit.SECONDS)) throw new IOException("The core didn't open its events");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Interrupted waiting for the core", e);
        }
    }

    private void tell(String data) {
        try {
            JsonNode event = JSON.readTree(data);
            if ("roles".equals(event.path("event").asText())) {
                rolesChanged.run();
                return;
            }
            Callback c = callbacks.get(event.path("callback").asText());
            if (c == null) return;
            JsonNode args = event.path("args");
            Method m = WireMethods.find(c.type(), event.path("method").asText(), args.size(), event.path("types"));
            Type[] params = m.getGenericParameterTypes();
            Object[] values = new Object[params.length];
            // A generic callback's T is what it was passed as: Consumer<Place> hears a Place, not a map.
            com.fasterxml.jackson.databind.type.TypeBindings bound = JSON.getTypeFactory().constructType(c.declared()).getBindings();
            for (int i = 0; i < params.length; i++) values[i] = JSON.convertValue(args.get(i), JSON.getTypeFactory().resolveMemberType(params[i], bound));
            m.setAccessible(true); // NOPMD: AvoidAccessibilityAlteration, a window's callback interface may be package-private
            m.invoke(c.target(), values);
        } catch (Exception e) {
            System.err.println("A callback from the core failed: " + e);
        }
    }
}
