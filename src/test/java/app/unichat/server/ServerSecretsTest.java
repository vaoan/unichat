package app.unichat.server;

import app.unichat.OwnerOnly;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ServerSecretsTest {
    @TempDir
    Path dir;

    @Test
    void makesThemUpOnceAndKeepsThem() throws Exception {
        Properties first = new ServerSecrets(dir.resolve("new")).load();
        assertEquals(LocalServer.USER, first.getProperty("user"));
        assertEquals(24, first.getProperty("password").length());
        assertEquals(48, first.getProperty("registration_token").length());
        assertNotEquals(first.getProperty("registration_token"), first.getProperty("double_puppet_token"));
        assertEquals(first, new ServerSecrets(dir.resolve("new")).load());
    }

    /** Its folder is the person's, and so is what tuwunel and the bridges wrote in it before (their databases). */
    @Test
    void theServersFolderAndWhatItHeldAreThePersonsAlone() throws Exception {
        Path db = Files.writeString(Files.createDirectories(dir.resolve("whatsapp")).resolve("whatsapp.db"), "keys");
        new ServerSecrets(dir).load();
        OwnerOnly.folder(dir);
        OwnerOnly.file(dir.resolve("secrets.properties"));
        OwnerOnly.tookItsFolders(db);
    }

    /** %LOCALAPPDATA%\\Unichat, made with the server's folder, kept to the person too: it held 3 entries on the person's PC. */
    @Test
    void unichatsOwnFolderAboveTheServersIsThePersonsAlone() throws Exception {
        Path own = dir.resolve("Unichat");
        Path log = Files.writeString(Files.createDirectories(own.resolve("logs")).resolve("app.log"), "");
        new ServerSecrets(own.resolve("server"), own).load();
        OwnerOnly.folder(own);
        OwnerOnly.folder(own.resolve("server"));
        OwnerOnly.tookItsFolders(log);
    }

    /** It's the folder the default server folder is in; a server folder the person chose has none of Unichat's above it. */
    @Test
    void theServersOwnFolderIsTheDefaultsParentOnly() {
        Path windows = Platform.WINDOWS_AMD64.dataDir(null, "C:\\Users\\ana", "C:\\Users\\ana\\AppData\\Local");
        assertEquals(Path.of("C:\\Users\\ana\\AppData\\Local", "Unichat", "server"), windows);
        assertEquals(Path.of("C:\\Users\\ana\\AppData\\Local", "Unichat"), Platform.ownFolder(null, windows));
        assertEquals(Path.of("/Users/ana", "Library", "Application Support", "Unichat", "server"), Platform.MAC_ARM64.dataDir(null, "/Users/ana", null));
        assertEquals(Path.of("D:\\servers\\u"), Platform.WINDOWS_AMD64.dataDir("D:\\servers\\u", "C:\\Users\\ana", null));
        assertNull(Platform.ownFolder("D:\\servers\\u", Path.of("D:\\servers\\u")));
    }

    @Test
    void whatIsSavedIsKeptAndOnlyWhatIsMissingIsAdded() throws Exception {
        Files.writeString(dir.resolve("secrets.properties"), "password=mine\naccount_created=yes\n");
        Properties p = new ServerSecrets(dir).load();
        assertEquals("mine", p.getProperty("password"));
        assertEquals("yes", p.getProperty("account_created"));
        assertTrue(p.containsKey("registration_token"));
        assertEquals(p, new ServerSecrets(dir).load());
    }

    @Test
    void saveKeepsWhatIsAddedLater() throws Exception {
        ServerSecrets secrets = new ServerSecrets(dir);
        Properties p = secrets.load();
        p.setProperty("account_created", "yes");
        secrets.save(p);
        assertEquals("yes", secrets.load().getProperty("account_created"));
    }
}
