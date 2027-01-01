package app.unichat.cloud;

import app.unichat.api.VaultView;
import app.unichat.support.HandoffBox;
import app.unichat.support.Errors;
import app.unichat.support.HandoffRequest;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.time.InstantSource;
import java.time.format.DateTimeParseException;
import java.util.List;

/**
 * The person's computers asking each other in ({@link HandoffRequest}): each computer's own ask in the vault,
 * {@code Unichat/Handoff/<machine>.json}, sealed, written and deleted only by that computer (no file has two writers).
 * Read as {@link OwnFiles} reads (only computers still in the vault, only names of ours, bounded), named as the vault's
 * list of computers names its writer, and only an ask whose every field has its shape: a token that isn't one, an ask for
 * another computer or past its end is none. Every call is a vault job
 * of its own ({@link Cloud#onWorker}), apart from the round's media, so an ask goes up and is read within seconds.
 */
final class Handoffs implements HandoffBox {
    static final String DIR = CloudAccount.ROOT + "/Handoff";
    private static final ObjectMapper JSON = new ObjectMapper();
    /** How long a call waits for its turn (a round's vault part, other jobs); then it's {@link HandoffBox.Busy}. */
    static final Duration TURN = Duration.ofSeconds(60);
    /** Past its turn, how long its requests may take at most before the call says so (each has its own deadline). */
    private static final Duration ANSWERED = Duration.ofMinutes(5);

    private final Cloud cloud;
    private final InstantSource clock;
    private final Duration turn;

    Handoffs(Cloud cloud, InstantSource clock) {
        this(cloud, clock, TURN);
    }

    Handoffs(Cloud cloud, InstantSource clock, Duration turn) {
        this.cloud = cloud;
        this.clock = clock;
        this.turn = turn;
    }

    @FunctionalInterface
    private interface Sealed<T> {
        T run(Storage sealed, Storage plain) throws IOException;
    }

    /**
     * {@code job} over the vault while it's open here, once its turn comes within {@link #turn}; {@link HandoffBox.Closed}
     * or {@link HandoffBox.Busy} when not now, an IOException when the account failed. Its wait is the turn's and then its
     * requests' own deadlines.
     */
    private <T> T inVault(Sealed<T> job) throws IOException {
        try {
            return cloud.<T>onWorker(dav -> {
                try (VaultParts.Round vault = cloud.stateOf(dav)) {
                    Storage sealed = vault.open() ? vault.personal(dav) : null;
                    if (sealed == null) throw new HandoffBox.Closed();
                    return job.run(sealed, dav);
                }
            }, false, turn).get(turn.plus(ANSWERED).toNanos(), java.util.concurrent.TimeUnit.NANOSECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            java.io.InterruptedIOException stopped = new java.io.InterruptedIOException("Interrupted");
            stopped.initCause(e);
            throw stopped;
        } catch (java.util.concurrent.ExecutionException e) {
            Throwable cause = Errors.unwrap(e);
            if (cause instanceof Cloud.NoAccount) {
                HandoffBox.Closed closed = new HandoffBox.Closed();
                closed.initCause(e);
                throw closed;
            }
            throw cause instanceof IOException io ? io : new IOException(cause);
        } catch (java.util.concurrent.TimeoutException e) { // its turn came, the account then never finished: a failure
            throw new IOException("The vault didn't answer in time", e);
        }
    }

    @Override
    public void post(HandoffRequest ask) throws IOException {
        HandoffRequest mine = ask.from(Cloud.machine(), "");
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

    @Override
    public boolean anyAsked() throws IOException {
        String own = Cloud.machine() + OwnFiles.JSON_FILE;
        return inVault((sealed, plain) -> sealed.list(DIR).stream().anyMatch(name -> !name.equals(own)));
    }

    /**
     * The asks addressed to {@code mine} of the vault's other computers, at {@code now}, each named as the vault's list of
     * computers names its writer (a slot without a name asks nothing).
     */
    static List<HandoffRequest> read(Storage sealed, Storage plain, String mine, Instant now) throws IOException {
        OwnFiles.Read<HandoffRequest> read = OwnFiles.others(sealed, DIR, Vault.computers(plain), mine, (machine, label, bytes) -> {
            HandoffRequest r = parse(machine, bytes);
            String name = VaultView.label(label);
            return r == null || name.isBlank() ? null : r.from(machine, name);
        });
        return read.read().stream().filter(r -> r.to().equals(mine) && now.isBefore(r.until())).toList();
    }

    static String path(String machine) {
        return OwnFiles.path(DIR, machine);
    }

    /** {@code r} as its file holds it: its writer never names itself (the vault's list does). */
    static byte[] json(HandoffRequest r) {
        ObjectNode n = JSON.createObjectNode();
        n.put("id", r.id()).put("machine", r.machine()).put("network", r.network()).put("to", r.to()).put("url", r.url())
                .put("until", r.until().toString());
        try {
            return JSON.writeValueAsBytes(n);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    /** {@code machine}'s ask as its file holds it, unnamed; null unless every field has its shape. */
    static @Nullable HandoffRequest parse(String machine, byte[] json) {
        try {
            JsonNode n = JSON.readTree(json);
            if (n == null) return null;
            String id = text(n, "id");
            String network = text(n, "network");
            String to = text(n, "to");
            String url = text(n, "url");
            String until = text(n, "until");
            if (id == null || to == null || !Ids.ours(id) || !machine.equals(text(n, "machine")) || !Ids.ours(to) || network == null || url == null
                    || !HandoffRequest.token(network, url) || until == null) {
                return null;
            }
            return new HandoffRequest(id, machine, "", network, to, url, Instant.parse(until));
        } catch (IOException | DateTimeParseException e) {
            return null;
        }
    }

    private static @Nullable String text(JsonNode n, String field) {
        JsonNode v = n.get(field);
        return v != null && v.isTextual() ? v.asText() : null;
    }
}
