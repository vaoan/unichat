package app.unichat.cloud;

import app.unichat.api.VaultView;

import app.unichat.api.Computer;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Supplier;

/**
 * Each computer's own file in the vault, {@code Unichat/Computers/<machine>.json}, sealed (only ever over
 * {@link SealedStorage}, while the vault is open here): this computer writes its name and what is signed in on it, again
 * when that changes or {@link #SEEN_EVERY} went by (never an empty list before anything went up: the accounts not
 * loaded yet); the others' are read, only those still in the vault (a computer
 * slot), each name from the account one plain line. One that doesn't open is skipped and named ({@link #damaged}).
 */
final class Computers {
    static final String DIR = CloudAccount.ROOT + "/Computers";
    /** How often an unchanged file is written again, so its {@code seen} says the computer is still there. */
    static final Duration SEEN_EVERY = Duration.ofHours(1);
    private static final String JSON_FILE = ".json";
    private static final ObjectMapper JSON = new ObjectMapper();

    private final Supplier<List<Computer.Signed>> here;
    /**
     * What went up last from here (its seen as {@link Instant#EPOCH}), when, and its bytes; null before the first. Under
     * this object's lock: {@code unseen} may come from the texts' thread while a round writes.
     */
    private @Nullable Computer sent;
    private @Nullable Instant sentAt;
    private byte @Nullable [] sentBytes;
    private volatile List<Computer> others = List.of();
    private volatile Map<String, String> damaged = Map.of();

    /** @param here what is signed in on this computer now */
    Computers(Supplier<List<Computer.Signed>> here) {
        this.here = here;
    }

    /**
     * One round over the vault: this computer's file written when due, then the others' read.
     *
     * @param sealed the vault, as {@link SealedStorage}
     * @param plain the account itself, for the vault's computers (their slots)
     */
    synchronized void sync(Storage sealed, Storage plain, Instant now) throws IOException {
        writeOwn(sealed, now);
        readOthers(sealed, plain);
    }

    private void writeOwn(Storage sealed, Instant now) throws IOException {
        String machine = Cloud.machine();
        Computer what = new Computer(machine, VaultActions.computerName(), Instant.EPOCH, here.get());
        // Nothing signed in before anything went up this session is the service not having loaded its accounts yet:
        // written, it would tell the other computers this one has nothing. A computer with no account has nothing to say.
        if (what.signed().isEmpty() && sent == null) return;
        Instant last = sentAt;
        if (what.equals(sent) && last != null && now.isBefore(last.plus(SEEN_EVERY))) return;
        byte[] bytes = json(new Computer(machine, what.name(), now, what.signed()));
        sealed.mkdirs(DIR);
        sealed.put(path(machine), bytes);
        sent = what;
        sentAt = now;
        sentBytes = bytes;
    }

    private void readOthers(Storage sealed, Storage plain) throws IOException {
        Map<String, String> vault = Vault.computers(plain);
        String mine = Cloud.machine();
        List<Computer> read = new ArrayList<>();
        Map<String, String> broken = new TreeMap<>();
        for (String name : sealed.list(DIR)) {
            String machine = name.endsWith(JSON_FILE) ? name.substring(0, name.length() - JSON_FILE.length()) : "";
            // Only a name of ours, of a computer still in the vault, becomes a path read.
            if (!Ids.ours(machine) || machine.equals(mine) || !vault.containsKey(machine)) continue;
            Computer c;
            try {
                byte[] bytes = sealed.get(path(machine));
                c = bytes == null ? null : parse(machine, bytes);
            } catch (SealedStorage.Damaged e) {
                c = null;
            }
            if (c != null) read.add(c);
            else broken.put(machine, vault.getOrDefault(machine, ""));
        }
        others = List.copyOf(read);
        damaged = Map.copyOf(broken);
    }

    /** The other computers as the last round read them. */
    List<Computer> others() { return others; }

    /** The computers whose file didn't open in the last round (machine → its name in the vault). */
    Map<String, String> damaged() { return damaged; }

    /** Whether {@code plain} at {@code path} is this computer's file as it last wrote it (sealed again on a change of key). */
    synchronized boolean holds(String path, byte[] plain) {
        byte[] mine = sentBytes;
        return mine != null && path.equals(path(Cloud.machine())) && Arrays.equals(mine, plain);
    }

    /** Every file read afresh, and this computer's written again: the vault is another one now. */
    synchronized void unseen() {
        sent = null;
        sentAt = null;
        sentBytes = null;
        others = List.of();
        damaged = Map.of();
    }

    private static String path(String machine) {
        return DIR + "/" + machine + JSON_FILE;
    }

    /** {@code c} as its file holds it: nothing but its machine, name, seen and each account's network, label and state. */
    static byte[] json(Computer c) {
        ObjectNode n = JSON.createObjectNode();
        n.put("machine", c.machine()).put("name", c.name()).put("seen", c.seen().toString());
        ArrayNode signed = n.putArray("signed");
        for (Computer.Signed s : c.signed()) {
            signed.addObject().put("network", s.network()).put("account", s.account()).put("working", s.working());
        }
        try {
            return JSON.writeValueAsBytes(n);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    /** {@code machine}'s file as read from the vault, every text one plain line; null when it isn't one. */
    static @Nullable Computer parse(String machine, byte[] json) {
        try {
            JsonNode n = JSON.readTree(json);
            if (n == null || !n.path("name").isTextual() || !n.path("seen").isTextual() || !n.path("signed").isArray()) return null;
            List<Computer.Signed> signed = new ArrayList<>();
            for (JsonNode s : n.get("signed")) {
                if (!s.path("network").isTextual() || !s.path("account").isTextual()) return null;
                signed.add(new Computer.Signed(VaultView.label(s.get("network").asText()), VaultView.label(s.get("account").asText()),
                    s.path("working").asBoolean(false)));
            }
            return new Computer(machine, VaultView.label(n.get("name").asText()), Instant.parse(n.get("seen").asText()), signed);
        } catch (IOException | DateTimeParseException e) {
            return null;
        }
    }
}
