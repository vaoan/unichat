package app.unichat.login;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.security.InvalidAlgorithmParameterException;
import java.security.InvalidKeyException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import javax.crypto.BadPaddingException;
import javax.crypto.Cipher;
import javax.crypto.IllegalBlockSizeException;
import javax.crypto.NoSuchPaddingException;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import app.unichat.api.CookieSpec;
import app.unichat.api.SessionCookies;
import app.unichat.model.Network;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;
import java.util.Map;

class ChromiumCookiesTest {
    private static final byte[] KEY = "0123456789abcdef".getBytes(StandardCharsets.US_ASCII); // NOPMD: HardCodedCryptoKey, a fixture's

    @SuppressFBWarnings(value = {"CIPHER_INTEGRITY", "PADDING_ORACLE", "STATIC_IV"}, justification = "makes a fixture the way Chromium stores cookies (v10), to test reading them; Chromium's v10 format uses a fixed IV of spaces; the fixture must too")
    private static byte[] encryptV10(byte[] plain) throws InvalidKeyException, NoSuchAlgorithmException, IllegalBlockSizeException, InvalidAlgorithmParameterException, BadPaddingException, NoSuchPaddingException {
        byte[] iv = new byte[16];
        java.util.Arrays.fill(iv, (byte) 0x20);
        Cipher c = Cipher.getInstance("AES/CBC/PKCS5Padding");
        c.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(KEY, "AES"), new IvParameterSpec(iv));
        byte[] ct = c.doFinal(plain);
        byte[] out = new byte[3 + ct.length];
        out[0] = 'v';
        out[1] = '1';
        out[2] = '0';
        System.arraycopy(ct, 0, out, 3, ct.length);
        return out;
    }

    @Test
    void classifyMarksWindowsAndV20AsInApp() {
        byte[] v10 = "v10abc".getBytes(StandardCharsets.US_ASCII);
        byte[] v20 = "v20abc".getBytes(StandardCharsets.US_ASCII);
        assertEquals(ChromiumCookies.Support.NEEDS_IN_APP_LOGIN, ChromiumCookies.classify("Windows 11", v10));
        assertEquals(ChromiumCookies.Support.NEEDS_IN_APP_LOGIN, ChromiumCookies.classify("Mac OS X", v20));
        assertEquals(ChromiumCookies.Support.SUPPORTED, ChromiumCookies.classify("Mac OS X", v10));
    }

    @Test
    void decryptsV10WithGivenKey() throws Exception {
        byte[] plain = "synthetic-session-value".getBytes(StandardCharsets.UTF_8);
        assertEquals("synthetic-session-value", ChromiumCookies.decryptValue(encryptV10(plain), KEY, ".example.com"));

        // Recent Chrome prepends SHA-256(host_key) to the plaintext.
        assertEquals("synthetic-session-value", ChromiumCookies.decryptValue(encryptV10(hashed(".example.com", plain)), KEY, ".example.com"));
    }

    /**
     * The 32 bytes before the value were stripped whenever they weren't printable text, a guess: an older value of more
     * than 32 bytes starting with any other byte lost its start. Only the row's own host hash is stripped now.
     */
    @Test
    void onlyTheRowsOwnHostHashIsStripped() throws Exception {
        byte[] old = new byte[40];
        java.util.Arrays.fill(old, (byte) 'a');
        old[0] = (byte) 0xC3;
        old[1] = (byte) 0xB1; // "ñ" in UTF-8: no hash, all of it the value
        assertEquals(new String(old, StandardCharsets.UTF_8), ChromiumCookies.decryptValue(encryptV10(old), KEY, ".example.com"));
        byte[] plain = "synthetic-session-value".getBytes(StandardCharsets.UTF_8);
        String moved = ChromiumCookies.decryptValue(encryptV10(hashed(".other.com", plain)), KEY, ".example.com");
        assertTrue(moved.length() > plain.length, "another host's hash stays: the value isn't this row's");
    }

    private static byte[] hashed(String host, byte[] plain) throws NoSuchAlgorithmException {
        byte[] hash = MessageDigest.getInstance("SHA-256").digest(host.getBytes(StandardCharsets.UTF_8));
        byte[] withHash = new byte[hash.length + plain.length];
        System.arraycopy(hash, 0, withHash, 0, hash.length);
        System.arraycopy(plain, 0, withHash, hash.length, plain.length);
        return withHash;
    }

    @Test
    void aProfilesDatabaseGivesItsLiveCookiesForTheNetwork(@TempDir Path dir) throws Exception {
        Path db = dir.resolve("Cookies");
        long future = (System.currentTimeMillis() + 11_644_473_600_000L + 86_400_000L) * 1000L;
        try (Connection c = DriverManager.getConnection("jdbc:sqlite:" + db);
             Statement st = c.createStatement()) {
            st.execute("CREATE TABLE cookies (host_key TEXT, name TEXT, encrypted_value BLOB, expires_utc INTEGER)");
            try (PreparedStatement ps = c.prepareStatement("INSERT INTO cookies VALUES (?, ?, ?, ?)")) {
                row(ps, ".instagram.com", "sessionid", encryptV10("abc".getBytes(StandardCharsets.UTF_8)), future);
                row(ps, "www.instagram.com", "csrftoken", encryptV10("tok".getBytes(StandardCharsets.UTF_8)), 0);
                row(ps, ".instagram.com", "mid", encryptV10("old".getBytes(StandardCharsets.UTF_8)), 1);
                row(ps, ".example.com", "ds_user_id", encryptV10("other".getBytes(StandardCharsets.UTF_8)), 0);
                row(ps, ".instagram.com", "ig_did", new byte[0], 0);
                row(ps, ".instagram.com", "rur", "v20abc".getBytes(StandardCharsets.US_ASCII), 0);
            }
        }
        SessionCookies got = ChromiumCookies.read(db, CookieSpec.forNetwork(Network.INSTAGRAM), KEY);
        assertEquals(Map.of("sessionid", "abc", "csrftoken", "tok"), got.values(), "expired, elsewhere, empty and app-bound ones left out");
        assertTrue(got.complete());
    }

    @Test
    void aDatabaseThatIsntOneCantBeRead(@TempDir Path dir) throws Exception {
        Path db = dir.resolve("Cookies");
        Files.writeString(db, "not a database");
        assertThrows(IllegalStateException.class, () -> ChromiumCookies.read(db, CookieSpec.forNetwork(Network.INSTAGRAM), KEY));
    }

    @Test
    void theProfilesAreDefaultAndNumberedOnesWithTheirDatabaseWhereverItIs(@TempDir Path root) throws Exception {
        Path main = Files.createDirectories(root.resolve("Default").resolve("Network"));
        Files.writeString(main.resolve("Cookies"), "");
        Path second = Files.createDirectories(root.resolve("Profile 2"));
        Files.writeString(second.resolve("Cookies"), "");
        Files.createDirectories(root.resolve("Profile 3"));
        Files.createDirectories(root.resolve("System Profile"));
        assertEquals(List.of(root.resolve("Default"), second, root.resolve("Profile 3")), ChromiumCookies.profiles(root));
        assertEquals(main.resolve("Cookies"), ChromiumCookies.cookiesFile(root.resolve("Default")));
        assertEquals(second.resolve("Cookies"), ChromiumCookies.cookiesFile(second));
        assertNull(ChromiumCookies.cookiesFile(root.resolve("Profile 3")));
        assertEquals(List.of(), ChromiumCookies.profiles(root.resolve("none")));
    }

    private static void row(PreparedStatement ps, String host, String name, byte[] value, long expires) throws SQLException {
        ps.setString(1, host);
        ps.setString(2, name);
        ps.setBytes(3, value);
        ps.setLong(4, expires);
        ps.executeUpdate();
    }
}
