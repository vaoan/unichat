package app.unichat.service;

import app.unichat.service.BridgeAccess.DiscordGuild;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.CompletableFuture;
import java.util.function.BiFunction;
import java.util.function.Supplier;

/**
 * Which Discord servers the person turned on or off in Unichat (Ajustes → Cuentas → Discord → servers, and "add group" in
 * Grupos), as the cloud carries them to their other computers, only sealed in the vault (turning one off deletes its
 * rooms: one planted in the plain account must never do that): one entry per server id, {@code {"on", "account"}} (the
 * Discord account it was chosen on). Each computer has its own Discord bridge, so the choice is kept here ({@link #FILE})
 * once the bridge took it; the latest choice of a server wins (the cloud's merge). One from another computer is made at
 * this bridge when it's up and signed in to that same account, and only once: a server this bridge doesn't list (the
 * account isn't in it here), a list that didn't come or a bridge that didn't answer in time waits for a later session; an
 * answer (done or refused) settles it, and a choice settled here (made here, answered, or the bridge already so) is never
 * made again. So a server the bridge can't bridge is never fought over, nor a server an archive took away here
 * ({@code matrix.DiscordRemovals}).
 */
public final class SyncedServers {
    /** Where this computer keeps them, in its data folder. */
    public static final String FILE = "discord-servers.json";
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String ON = "on";
    private static final String ACCOUNT = "account";

    /**
     * This computer's Discord bridge, as this needs it.
     *
     * @param account the Discord account connected now (its account id, naming the login), or null while none is
     * @param guilds  the servers the account is in, as the bridge lists them; fails when its answer isn't that list
     * @param set     bridges ({@code true}) or stops bridging a server: whether the bridge answered (done or refused),
     *                false when it said nothing in time; once it took it, {@link #chosen} is told
     */
    public record Bridge(Supplier<@Nullable String> account, Supplier<CompletableFuture<List<DiscordGuild>>> guilds,
                         BiFunction<String, Boolean, CompletableFuture<Boolean>> set) {}

    private final KeptFile file;
    private final Bridge bridge;
    /** Each server's choice, by id; guarded by this. */
    private final Map<String, ObjectNode> servers = new TreeMap<>();
    /** The servers whose choice is settled here; guarded by this. */
    private final Set<String> done = new TreeSet<>();
    /** The servers tried this session and not settled; guarded by this. */
    private final Set<String> tried = new HashSet<>();
    /** How many changes were made: each write's version ({@link KeptFile}). Guarded by this. */
    private long changes;
    /** The run of {@link #apply} going on: the next one goes after it. Guarded by this. */
    private CompletableFuture<Void> running = CompletableFuture.completedFuture(null);

    public SyncedServers(Path file, Bridge bridge) {
        this.file = new KeptFile(file, "Discord servers chosen");
        this.bridge = bridge;
        read(file);
    }

    /**
     * The person turned {@code guild} on or off here and the bridge took it: their choice, with the account it's on (with
     * none showing connected, the one it was chosen on before; none before: nothing is kept, no computer could say whose).
     */
    public void chosen(String guild, boolean on) {
        String account = bridge.account().get();
        byte[] bytes;
        long version;
        synchronized (this) {
            ObjectNode was = servers.get(guild);
            String whose = account != null ? account : was == null ? null : was.path(ACCOUNT).asText();
            if (whose == null) return;
            ObjectNode now = choice(on, whose);
            if (now.equals(was) && done.contains(guild)) return;
            servers.put(guild, now);
            done.add(guild);
            bytes = bytes();
            version = ++changes;
        }
        file.write(bytes, version);
    }

    /** Each server's choice, by id. */
    public synchronized Map<String, JsonNode> here() {
        return new TreeMap<>(servers);
    }

    /** Another computer's choices (a null removes one), kept and then made at this bridge; whether any changed here. */
    public boolean adopt(Map<String, @Nullable JsonNode> changed) {
        byte[] bytes;
        long version;
        synchronized (this) {
            boolean any = false;
            for (var e : changed.entrySet()) {
                JsonNode v = e.getValue();
                if (v == null) {
                    any |= servers.remove(e.getKey()) != null;
                    done.remove(e.getKey());
                    continue;
                }
                if (!v.path(ON).isBoolean() || !v.path(ACCOUNT).isTextual()) continue; // not a choice of ours
                ObjectNode c = choice(v.path(ON).asBoolean(), v.path(ACCOUNT).asText());
                if (c.equals(servers.get(e.getKey()))) continue;
                servers.put(e.getKey(), c);
                done.remove(e.getKey());
                tried.remove(e.getKey());
                any = true;
            }
            if (!any) return false;
            bytes = bytes();
            version = ++changes;
        }
        file.write(bytes, version);
        var _ = apply();
        return true;
    }

    /**
     * Makes at this bridge each choice from elsewhere not settled here, for the account connected now: after any run
     * going on, never two at once. Never fails: what fails is logged and settled, or left for a later session.
     */
    public CompletableFuture<Void> apply() {
        CompletableFuture<Void> next = new CompletableFuture<>();
        CompletableFuture<Void> before;
        synchronized (this) {
            before = running;
            running = next;
        }
        var _ = before.thenCompose(v -> once()).whenComplete((v, e) -> next.complete(null));
        return next;
    }

    private CompletableFuture<Void> once() {
        try {
            String account = bridge.account().get();
            Map<String, Boolean> due = account == null ? Map.of() : due(account);
            if (due.isEmpty()) return CompletableFuture.completedFuture(null);
            return bridge.guilds().get().thenCompose(listed -> make(due, listed)).exceptionally(e -> {
                System.err.println("Discord servers chosen elsewhere wait: the bridge's list didn't come (" + e.getClass().getSimpleName() + ")");
                return null;
            });
        } catch (RuntimeException e) {
            System.err.println("Discord servers chosen elsewhere wait: " + e.getClass().getSimpleName());
            return CompletableFuture.completedFuture(null);
        }
    }

    /** The choices for {@code account} not settled here nor tried this session: server → bridged. */
    private synchronized Map<String, Boolean> due(String account) {
        Map<String, Boolean> out = new LinkedHashMap<>();
        servers.forEach((id, c) -> {
            if (!done.contains(id) && !tried.contains(id) && c.path(ACCOUNT).asText().equals(account)) out.put(id, c.path(ON).asBoolean());
        });
        return out;
    }

    private CompletableFuture<Void> make(Map<String, Boolean> due, List<DiscordGuild> listed) {
        Map<String, Boolean> bridged = new TreeMap<>();
        for (DiscordGuild g : listed) bridged.put(g.id(), g.bridged());
        List<CompletableFuture<Void>> runs = new java.util.ArrayList<>();
        for (var e : due.entrySet()) {
            String id = e.getKey();
            boolean on = e.getValue();
            Boolean now = bridged.get(id);
            if (!tryNow(id, on)) continue; // a newer choice came meanwhile: its own run makes it
            if (now == null) continue; // not this account's here: waits for a later session
            if (now == on) {
                settle(id, on);
                continue;
            }
            runs.add(bridge.set().apply(id, on).handle((answered, err) -> {
                if (err == null && Boolean.TRUE.equals(answered)) settle(id, on);
                else System.err.println("A Discord server chosen elsewhere wasn't " + (on ? "bridged" : "unbridged") + " here: no answer in time, tried again next session");
                return null;
            }));
        }
        return CompletableFuture.allOf(runs.toArray(new CompletableFuture<?>[0]));
    }

    /** Whether {@code id}'s choice is still {@code on} and not settled: then it's tried, not again this session. */
    private synchronized boolean tryNow(String id, boolean on) {
        ObjectNode c = servers.get(id);
        if (c == null || c.path(ON).asBoolean() != on || done.contains(id)) return false;
        tried.add(id);
        return true;
    }

    /** {@code id}'s choice {@code on} is settled here (if it's still the choice): never made again. */
    private void settle(String id, boolean on) {
        byte[] bytes;
        long version;
        synchronized (this) {
            ObjectNode c = servers.get(id);
            if (c == null || c.path(ON).asBoolean() != on || !done.add(id)) return;
            bytes = bytes();
            version = ++changes;
        }
        file.write(bytes, version);
    }

    private static ObjectNode choice(boolean on, String account) {
        return JSON.createObjectNode().put(ON, on).put(ACCOUNT, account);
    }

    private void read(Path from) {
        if (!Files.isRegularFile(from)) return;
        try {
            JsonNode n = JSON.readTree(from.toFile());
            n.path("servers").properties().forEach(e -> {
                JsonNode v = e.getValue();
                if (v.path(ON).isBoolean() && v.path(ACCOUNT).isTextual()) servers.put(e.getKey(), choice(v.path(ON).asBoolean(), v.path(ACCOUNT).asText()));
            });
            n.path("done").forEach(d -> { if (servers.containsKey(d.asText())) done.add(d.asText()); });
        } catch (IOException | RuntimeException e) {
            System.err.println("Discord servers chosen: " + from.getFileName() + " not read: " + e.getClass().getSimpleName());
        }
    }

    /** What the file holds now. Caller holds this. */
    private byte[] bytes() {
        ObjectNode n = JSON.createObjectNode().put("version", 1);
        n.putObject("servers").setAll(servers);
        var d = n.putArray("done");
        done.forEach(d::add);
        try {
            return JSON.writeValueAsBytes(n);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }
}
