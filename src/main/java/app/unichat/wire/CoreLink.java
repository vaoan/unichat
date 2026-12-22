package app.unichat.wire;

import app.unichat.support.SafeFile;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.Map;

/**
 * Where a core running as its own process ({@code --core}) listens, and its token: {@value #FILE} in the data folder,
 * readable by its owner only, written once the core serves and removed when it ends. A window ({@code --window}) finds
 * the core through it; the token is never in an address or a process's arguments.
 */
public final class CoreLink {
    public static final String FILE = "core-link.json";
    private static final ObjectMapper JSON = new ObjectMapper();

    private CoreLink() {}

    /** Leaves {@code server}'s address and token in {@code dataDir}, for its owner only. */
    public static void write(Path dataDir, WireServer server) throws IOException {
        byte[] json = JSON.writeValueAsBytes(Map.of("address", server.address().toString(), "token", server.token()));
        SafeFile.replace(dataDir.resolve(FILE), json, true);
    }

    /** Connects to the core whose link is in {@code dataDir}; an {@link IOException} when there's none or it doesn't answer. */
    public static WireClient connect(Path dataDir) throws IOException {
        return connect(dataDir, null);
    }

    /** {@link #connect(Path)} as the window {@code window} (null: a name of its own). */
    public static WireClient connect(Path dataDir, @Nullable String window) throws IOException {
        JsonNode link;
        try {
            link = JSON.readTree(Files.readString(dataDir.resolve(FILE), StandardCharsets.UTF_8));
        } catch (NoSuchFileException e) {
            throw new IOException("No Unichat core is running for " + dataDir, e);
        }
        String address = link.path("address").asText("");
        String token = link.path("token").asText("");
        if (address.isEmpty() || token.isEmpty()) throw new IOException("The core's link in " + dataDir + " is not one");
        return window == null ? WireClient.connect(URI.create(address), token) : WireClient.connect(URI.create(address), token, window);
    }

    /** The core ended: its link goes. */
    public static void forget(Path dataDir) {
        try {
            Files.deleteIfExists(dataDir.resolve(FILE));
        } catch (IOException e) {
            System.err.println("The core's link stays: " + e.getMessage());
        }
    }
}
