package app.unichat.service;

import app.unichat.service.BridgeAccess.DiscordGuild;
import app.unichat.support.SafeFile;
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
 * Grupos), as the cloud carries them to their other computers: one entry per server id, {@code {"on", "account"}} (the
 * Discord account it was chosen on). Each computer has its own Discord bridge, so the choice is kept here
 * ({@link #FILE}) once the bridge took it; the latest choice of a server wins (the cloud's merge). One from another
 * computer is made at this bridge when it's up and signed in to that same account, and only once: a server this
 * bridge doesn't list (the account isn't in it here) waits for a later session, a refusal or a failure settles it, and a
 * choice settled here (made here, done, refused, or the bridge already so) is never made again. So a server the
 * bridge can't bridge is never fought over, nor a server an archive took away here ({@code matrix.DiscordRemovals}).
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
     * @param account the Discord account connected now (its account id), or null while none is
     * @param guilds  the servers the account is in, as the bridge lists them
     * @param set     bridges ({@code true}) or stops bridging a server; once the bridge took it, {@link #chosen} is told
     */
    public record Bridge(Supplier<@Nullable String> account, Supplier<CompletableFuture<List<DiscordGuild>>> guilds,
                         BiFunction<String, Boolean, CompletableFuture<Void>> set) {}

    private final Path file;
    private final Bridge bridge;
    /** Each server's choice, by id; guarded by this. */
    private final Map<String, ObjectNode> servers = new TreeMap<>();
    /** The servers whose choice is settled here; guarded by this. */
    private final Set<String> done = new TreeSet<>();
    /** The servers tried this session and not settled (not listed, or the list didn't come); guarded by this. */
    private final Set<String> tried = new HashSet<>();
    /** The run of {@link #apply} going on: the next one goes after it. Guarded by this. */
    private CompletableFuture<Void> running = CompletableFuture.completedFuture(null);

    public SyncedServers(Path file, Bridge bridge) {
        this.file = file;
        this.bridge = bridge;
        read();
    }

    /** The person turned {@code guild} on or off here and the bridge took it: their choice, with the account it's on. */
    public synchronized void chosen(String guild, boolean on) {
        String account = bridge.account().get();
        ObjectNode now = choice(on, account == null ? "" : account);
        boolean changed = !now.equals(servers.get(guild)) || !done.contains(guild);
        servers.put(guild, now);
        done.add(guild);
        if (changed) save();
    }

    /** Each server's choice, by id. */
    public synchronized Map<String, JsonNode> here() {
        return new TreeMap<>(servers);
    }

    /** Another computer's choices (a null removes one), kept and then made at this bridge; whether any changed here. */
    public boolean adopt(Map<String, @Nullable JsonNode> changes) {
        boolean any = false;
        synchronized (this) {
            for (var e : changes.entrySet()) {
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
            if (any) save();
        }
        if (any) {
            var _ = apply();
        }
        return any;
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
            if (!still(id, on, now != null)) continue;
            if (now == null || now == on) continue; // not this account's here (waits) or already so (settled)
            runs.add(bridge.set().apply(id, on).exceptionally(err -> {
                System.err.println("A Discord server chosen elsewhere wasn't " + (on ? "bridged" : "unbridged") + " here; left as it is: " + err);
                return null;
            }));
        }
        return CompletableFuture.allOf(runs.toArray(new CompletableFuture<?>[0]));
    }

    /** Whether {@code id}'s choice is still {@code on} (none newer came meanwhile): then it's tried, settled if {@code listed}. */
    private synchronized boolean still(String id, boolean on, boolean listed) {
        ObjectNode c = servers.get(id);
        if (c == null || c.path(ON).asBoolean() != on || done.contains(id)) return false;
        if (listed) {
            done.add(id);
            save();
        } else {
            tried.add(id);
        }
        return true;
    }

    private static ObjectNode choice(boolean on, String account) {
        return JSON.createObjectNode().put(ON, on).put(ACCOUNT, account);
    }

    private void read() {
        if (!Files.isRegularFile(file)) return;
        try {
            JsonNode n = JSON.readTree(file.toFile());
            n.path("servers").properties().forEach(e -> {
                JsonNode v = e.getValue();
                if (v.path(ON).isBoolean() && v.path(ACCOUNT).isTextual()) servers.put(e.getKey(), choice(v.path(ON).asBoolean(), v.path(ACCOUNT).asText()));
            });
            n.path("done").forEach(d -> { if (servers.containsKey(d.asText())) done.add(d.asText()); });
        } catch (IOException | RuntimeException e) {
            System.err.println("Discord servers chosen: " + file.getFileName() + " not read: " + e.getClass().getSimpleName());
        }
    }

    /** Caller holds this. */
    private void save() {
        ObjectNode n = JSON.createObjectNode().put("version", 1);
        n.putObject("servers").setAll(servers);
        var d = n.putArray("done");
        done.forEach(d::add);
        try {
            SafeFile.replace(file, JSON.writeValueAsBytes(n), true);
        } catch (IOException e) {
            System.err.println("Discord servers chosen: " + file.getFileName() + " not saved: " + e.getClass().getSimpleName());
        }
    }
}
