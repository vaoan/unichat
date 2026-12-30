package app.unichat.matrix;

import org.jspecify.annotations.Nullable;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/**
 * The vault's values a bridge refused, per account key ({@code bridge/account}) by their {@code valuesHash}, kept in a
 * machine-only setting so a launch never signs in again with them nor tells the person again; tried again only once they
 * change. Only hashes are kept, never a value.
 */
final class RefusedValues {
    private final SettingMap kept;

    /** @param setting the machine-only setting that holds them ({@code cloud.…}: never synced) */
    RefusedValues(String setting) {
        this.kept = new SettingMap(setting);
    }

    /** Whether {@code key}'s values with {@code hash} were refused (compared in constant time: a hash of secrets). */
    boolean refused(String key, String hash) {
        return same(kept.get(key), hash);
    }

    /** Whether two values' hashes are one, compared in constant time (hashes of secrets). */
    static boolean same(@Nullable String a, String b) {
        return a != null && MessageDigest.isEqual(a.getBytes(StandardCharsets.UTF_8), b.getBytes(StandardCharsets.UTF_8));
    }

    void refuse(String key, String hash) {
        kept.put(key, hash);
    }

    void forget(String key) {
        kept.remove(key);
    }
}
