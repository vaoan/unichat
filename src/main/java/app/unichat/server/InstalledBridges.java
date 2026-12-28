package app.unichat.server;

import app.unichat.api.BridgeReleases.Installed;
import app.unichat.settings.Settings;
import app.unichat.support.AppVersion;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * The bridges installed on this computer, for the bridges' release check ({@code update/BridgeChecker}): each bridge
 * versions.env pins whose file {@link BinaryStore} installed, with its upstream repository and the version recorded
 * beside it ({@code <name>.version}: its tag, plus the natives release for one Unichat built).
 */
public final class InstalledBridges {
    /** A recorded version is one short line: anything longer isn't one. */
    private static final long MAX_VERSION_BYTES = 256;

    private InstalledBridges() {}

    /** The bridges of Unichat's own server here; none when it doesn't run one. */
    public static List<Installed> here() {
        LocalServer local = Settings.get().localServer() ? LocalServer.get() : null;
        return local == null ? List.of() : in(local.dir().resolve("bin"), Manifest.bundled());
    }

    /** Every repository a bridge can come from (versions.env's), each once: the same for everyone. */
    public static List<String> repos() {
        return Manifest.bundled().bridges().values().stream().map(Manifest.Component::repo).distinct().toList();
    }

    /** The bridges of {@code manifest} with a version recorded in {@code bin}, in the manifest's order. */
    static List<Installed> in(Path bin, Manifest manifest) {
        List<Installed> out = new ArrayList<>();
        for (Manifest.Component c : manifest.bridges().values()) {
            String version = recorded(bin.resolve(c.name() + ".version"));
            if (version != null) out.add(new Installed(c.name(), c.repo(), running(version, c.tag())));
        }
        return List.copyOf(out);
    }

    /**
     * What a bridge recorded as {@code version} runs from its next start: this Unichat's {@code pin} when the record is
     * older, as a bridge not in use keeps its old binary until it starts and Unichat installs the pin over it.
     */
    private static String running(String version, String pin) {
        int plus = version.indexOf('+');
        return AppVersion.isNewer(pin, plus < 0 ? version : version.substring(0, plus)) ? pin : version;
    }

    private static @Nullable String recorded(Path file) {
        try {
            if (!Files.isRegularFile(file) || Files.size(file) > MAX_VERSION_BYTES) return null;
            String v = Files.readString(file).strip();
            return v.isEmpty() ? null : v;
        } catch (IOException e) {
            return null;
        }
    }
}
