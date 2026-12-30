package app.unichat.cloud;

import app.unichat.api.VaultView;
import app.unichat.support.HandoffBox;
import app.unichat.support.HandoffRequest;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.time.Instant;
import java.time.InstantSource;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * The person's computers asking each other in ({@link HandoffRequest}): each computer's own ask in the vault,
 * {@code Unichat/Handoff/<machine>.json}, sealed, written and deleted only by that computer (no file has two writers).
 * Read only for computers still in the vault (a computer slot), only names of ours, and only an ask whose every field
 * has its shape: a token that isn't one, an ask for another computer or past its end is none. Every call is a vault job
 * of its own ({@link Cloud#onWorker}), apart from the round's media, so an ask goes up and is read within seconds.
 */
final class Handoffs implements HandoffBox {
    static final String DIR = CloudAccount.ROOT + "/Handoff";
    private static final String JSON_FILE = ".json";
    private static final ObjectMapper JSON = new ObjectMapper();
    /** How long a call waits for its turn and the account's answer; a round's vault part is short, media never in the way. */
    private static final long WAIT_SECONDS = 60;

    private final Cloud cloud;
    private final InstantSource clock;

    Handoffs(Cloud cloud, InstantSource clock) {
        this.cloud = cloud;
        this.clock = clock;
    }

    @FunctionalInterface
    private interface Sealed<T> {
        T run(Storage sealed, Storage plain) throws IOException;
    }

    /** {@code job} over the vault while it's open here; an IOException otherwise. */
    private <T> T inVault(Sealed<T> job) throws IOException {
        try {
            return cloud.<T>onWorker(dav -> {
                try (VaultParts.Round vault = cloud.stateOf(dav)) {
                    Storage sealed = vault.open() ? vault.personal(dav) : null;
                    if (sealed == null) throw new IOException("The vault isn't open here");
                    return job.run(sealed, dav);
                }
            }).get(WAIT_SECONDS, java.util.concurrent.TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            java.io.InterruptedIOException stopped = new java.io.InterruptedIOException("Interrupted");
            stopped.initCause(e);
            throw stopped;
        } catch (java.util.concurrent.ExecutionException e) {
            throw e.getCause() instanceof IOException io ? io : new IOException(e.getCause()); // NOPMD: PreserveStackTrace, the future's wrapper is dropped; its cause has the trace
        } catch (java.util.concurrent.TimeoutException e) {
            throw new IOException("The vault didn't answer in time", e);
        }
    }

    @Override
    public void post(HandoffRequest ask) throws IOException {
        HandoffRequest mine = ask.from(Cloud.machine(), VaultActions.computerName());
        byte[] bytes = json(mine);
        var _ = this.<Boolean>inVault((sealed, plain) -> {
            sealed.mkdirs(DIR);
            sealed.put(path(mine.machine()), bytes);
            return true;
        });
    }

    @Override
    public void withdraw() throws IOException {
        var _ = this.<Boolean>inVault((sealed, plain) -> {
            String own = path(Cloud.machine());
            if (sealed.exists(own)) sealed.delete(own);
            return true;
        });
    }

    @Override
    public List<HandoffRequest> addressedHere() throws IOException {
        return inVault((sealed, plain) -> read(sealed, plain, Cloud.machine(), clock.instant()));
    }

    /** The asks addressed to {@code mine} of the vault's other computers, at {@code now}. */
    static List<HandoffRequest> read(Storage sealed, Storage plain, String mine, Instant now) throws IOException {
        List<String> names = sealed.list(DIR);
        if (names.isEmpty()) return List.of();
        Map<String, String> vault = Vault.computers(plain);
        List<HandoffRequest> out = new ArrayList<>();
        for (String name : names) {
            String machine = name.endsWith(JSON_FILE) ? name.substring(0, name.length() - JSON_FILE.length()) : "";
            if (!Ids.ours(machine) || machine.equals(mine) || !vault.containsKey(machine)) continue;
            byte[] bytes;
            try {
                bytes = sealed.get(path(machine));
            } catch (SealedStorage.Damaged e) {
                continue; // another key's, or damaged: not an ask
            }
            HandoffRequest r = bytes == null ? null : parse(machine, bytes);
            if (r != null && r.to().equals(mine) && now.isBefore(r.until())) out.add(r);
        }
        return List.copyOf(out);
    }

    static String path(String machine) {
        return DIR + "/" + machine + JSON_FILE;
    }

    static byte[] json(HandoffRequest r) {
        ObjectNode n = JSON.createObjectNode();
        n.put("id", r.id()).put("machine", r.machine()).put("name", r.name()).put("network", r.network()).put("to", r.to())
                .put("url", r.url()).put("expires", r.expires().toString()).put("until", r.until().toString());
        try {
            return JSON.writeValueAsBytes(n);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    /** {@code machine}'s ask as its file holds it; null unless every field has its shape. */
    static @Nullable HandoffRequest parse(String machine, byte[] json) {
        try {
            JsonNode n = JSON.readTree(json);
            if (n == null) return null;
            String id = text(n, "id");
            String network = text(n, "network");
            String to = text(n, "to");
            String url = text(n, "url");
            String name = text(n, "name");
            String expires = text(n, "expires");
            String until = text(n, "until");
            if (id == null || to == null || !Ids.ours(id) || !machine.equals(text(n, "machine")) || !Ids.ours(to) || network == null || url == null
                    || !HandoffRequest.token(network, url) || name == null || expires == null || until == null) {
                return null;
            }
            return new HandoffRequest(id, machine, VaultView.label(name), network, to, url, Instant.parse(expires), Instant.parse(until));
        } catch (IOException | DateTimeParseException e) {
            return null;
        }
    }

    private static @Nullable String text(JsonNode n, String field) {
        JsonNode v = n.get(field);
        return v != null && v.isTextual() ? v.asText() : null;
    }
}
