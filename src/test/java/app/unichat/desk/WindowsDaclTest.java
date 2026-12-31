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
import java.nio.file.attribute.AclEntryPermission;
import java.nio.file.attribute.AclEntryType;
import java.nio.file.attribute.AclFileAttributeView;
import java.nio.file.attribute.UserPrincipal;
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

    /** A drive letter that's another name for a folder (subst, a mapped share): restricted there as anywhere. */
    @Test
    void aFolderOnASubstDriveIsRestricted() throws Exception {
        assumeTrue(OwnerAcl.applies(dir), "ACLs without POSIX modes: Windows");
        char letter = 'Z';
        while (letter > 'H' && Files.exists(Path.of(letter + ":\\"))) letter--;
        String drive = letter + ":";
        run("subst", drive, dir.toString());
        try {
            Path folder = Files.createDirectories(Path.of(drive + "\\data"));
            Path old = Files.writeString(folder.resolve("old.txt"), "");
            OwnerAcl.restrict(folder, true);
            OwnerOnly.folder(folder);
            OwnerOnly.tookItsFolders(old); // the walk's bounds are the drive's real volume, as its handles say
            app.unichat.support.SafeFile.at(folder.resolve("secrets.properties")).ownerOnly().write("k=v".getBytes(StandardCharsets.UTF_8));
            OwnerOnly.file(folder.resolve("secrets.properties"));
        } finally {
            run("subst", drive, "/D");
        }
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

    /** Something the folder holds that this account can't change: said, and the folder tried again next run. */
    @Test
    void aFolderHoldingWhatItCantChangeIsTriedAgain() throws Exception {
        assumeTrue(OwnerAcl.applies(dir), "ACLs without POSIX modes: Windows");
        Path folder = Files.createDirectories(dir.resolve("data"));
        Path stuck = Files.writeString(folder.resolve("stuck.txt"), "");
        // OWNER RIGHTS reading only: even its owner can't read or change its ACL
        UserPrincipal ownerRights = dir.getFileSystem().getUserPrincipalLookupService().lookupPrincipalByName("OWNER RIGHTS");
        Objects.requireNonNull(Files.getFileAttributeView(stuck, AclFileAttributeView.class)).setAcl(List.of(AclEntry.newBuilder()
                .setType(AclEntryType.ALLOW).setPrincipal(ownerRights).setPermissions(AclEntryPermission.READ_DATA).build()));
        assumeTrue(lockedOut(stuck), "this account passes every ACL by its privileges (CI's elevated runner): nothing is refused");
        OwnerAcl.restrict(folder, true); // said, never a save's failure
        assertTrue(OwnerAcl.keptFromFolder(folder), "the folder's own entries are its owner's alone already");
        assertFalse(OwnerAcl.alone(folder, true), "but not taken as done: tried again next run");
        Files.delete(stuck);
        OwnerOnly.tookItsFolders(folder);
    }

    private static boolean lockedOut(Path p) {
        try {
            var _ = new WindowsDacl().kept(p);
            return false;
        } catch (IOException refused) {
            return true;
        }
    }

    private static List<AclEntry> acl(Path p) throws IOException {
        return Objects.requireNonNull(Files.getFileAttributeView(p, AclFileAttributeView.class)).getAcl();
    }

    private static void junction(Path link, Path target) throws IOException, InterruptedException {
        run("cmd", "/c", "mklink", "/J", link.toString(), target.toString());
    }

    @SuppressFBWarnings(value = "COMMAND_INJECTION", justification = "Windows' own tools on the test's own temp folders, as a list")
    private static void run(String... command) throws IOException, InterruptedException {
        Process p = new ProcessBuilder(command).redirectErrorStream(true).start();
        p.getOutputStream().close();
        String said = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        assertEquals(0, p.waitFor(), said);
    }
}
