package app.unichat.desk;

import app.unichat.OwnerOnly;
import app.unichat.support.OwnerAcl;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.AclEntry;
import java.nio.file.attribute.AclFileAttributeView;
import java.util.List;
import java.util.Objects;
import java.util.ServiceLoader;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** Windows' DACL calls for support's OwnerAcl: found as its service, and never led out of the folder they restrict. */
class WindowsDaclTest {
    @TempDir Path dir;

    @Test
    void ownerAclFindsItAsItsService() {
        assertInstanceOf(WindowsDacl.class, ServiceLoader.load(OwnerAcl.Dacl.class).findFirst().orElseThrow());
    }

    @Test
    void onlyWhatsUnderTheFolderIsInsideIt() {
        String folder = "\\\\?\\d:\\a\\data";
        assertTrue(WindowsDacl.within("\\\\?\\d:\\a\\data\\texts\\x.jsonl", folder));
        assertTrue(WindowsDacl.within("\\\\?\\D:\\A\\Data\\x", folder), "Windows' paths, case aside");
        assertFalse(WindowsDacl.within("\\\\?\\d:\\a\\data", folder), "the folder itself isn't in it");
        assertFalse(WindowsDacl.within("\\\\?\\d:\\a\\database\\x", folder), "a sibling sharing its start");
        assertFalse(WindowsDacl.within("\\\\?\\c:\\users\\ana\\x", folder), "where a junction swapped in leads");
        assertTrue(WindowsDacl.within("\\\\?\\d:\\x", "\\\\?\\d:\\"), "a drive's root");
    }

    /** A junction in the folder (anyone may make one) is neither changed nor entered: what it leads to keeps its entries. */
    @Test
    void aJunctionInTheFolderLeadsNowhere() throws Exception {
        assumeTrue(OwnerAcl.applies(dir), "ACLs without POSIX modes: Windows");
        Path outside = Files.createDirectories(dir.resolve("outside"));
        Path theirs = Files.writeString(outside.resolve("theirs.txt"), "");
        List<AclEntry> before = acl(theirs);
        Path folder = Files.createDirectories(dir.resolve("data"));
        Path old = Files.writeString(folder.resolve("old.txt"), "");
        junction(folder.resolve("link"), outside);
        OwnerAcl.restrict(folder, true);
        OwnerOnly.folder(folder);
        OwnerOnly.tookItsFolders(old);
        assertEquals(before, acl(theirs), "what the junction leads to isn't the folder's");
        assertFalse(new WindowsDacl().kept(outside));
    }

    private static List<AclEntry> acl(Path p) throws IOException {
        return Objects.requireNonNull(Files.getFileAttributeView(p, AclFileAttributeView.class)).getAcl();
    }

    @SuppressFBWarnings(value = "COMMAND_INJECTION", justification = "cmd's mklink on the test's own temp folders, as a list")
    private static void junction(Path link, Path target) throws IOException, InterruptedException {
        Process p = new ProcessBuilder("cmd", "/c", "mklink", "/J", link.toString(), target.toString()).redirectErrorStream(true).start();
        p.getOutputStream().close();
        String said = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        assertEquals(0, p.waitFor(), said);
    }
}
