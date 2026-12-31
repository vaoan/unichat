package app.unichat;

import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.AclEntry;
import java.nio.file.attribute.AclEntryFlag;
import java.nio.file.attribute.AclEntryType;
import java.nio.file.attribute.AclFileAttributeView;
import java.nio.file.attribute.PosixFilePermissions;
import java.nio.file.attribute.UserPrincipal;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * What {@code support/SafeFile.ownerOnly} (and a temp folder of {@code Files.createTempDirectory}) guarantees on this
 * system, asserted. POSIX: the mode, {@code rw-------} for a file and {@code rwx------} for a folder. Windows has no
 * mode and SafeFile sets no ACL there: the file takes its folder's, so nobody it lets in is someone the folder doesn't
 * (on the person's own {@code %TEMP%} and data folder, them, SYSTEM and Administrators), and it's this process's own.
 */
public final class OwnerOnly {
    private OwnerOnly() {}

    public static void file(Path file) throws IOException { check(file, "rw-------", AclEntryFlag.FILE_INHERIT); }

    public static void folder(Path folder) throws IOException { check(folder, "rwx------", AclEntryFlag.DIRECTORY_INHERIT); }

    /** Whether {@code p}'s system has POSIX modes (else, Windows' ACLs). */
    public static boolean posix(Path p) { return p.getFileSystem().supportedFileAttributeViews().contains("posix"); }

    /** {@code passedOn}: the folder's entries that reach a new file ({@code FILE_INHERIT}) or folder. */
    private static void check(Path p, String mode, AclEntryFlag passedOn) throws IOException {
        if (posix(p)) {
            assertEquals(mode, PosixFilePermissions.toString(Files.getPosixFilePermissions(p)), p.toString());
            return;
        }
        Path folder = Objects.requireNonNull(p.toAbsolutePath().getParent(), p::toString);
        Set<UserPrincipal> lets = principals(p, null);
        Set<UserPrincipal> folderLets = new HashSet<>(principals(folder, passedOn));
        folderLets.add(Files.getOwner(p)); // the folder's "creator owner" becomes the file's owner
        assertTrue(folderLets.containsAll(lets), p + " lets in " + names(lets) + ", beyond its folder's " + names(folderLets));
        Path ours = Files.createTempFile(folder, "owner", ".probe");
        try {
            assertEquals(Files.getOwner(ours), Files.getOwner(p), p + " is this process's own");
        } finally {
            Files.delete(ours);
        }
    }

    /** Who {@code p}'s entries let in (a denial lets nobody in), only those passed on to what's made in it when {@code passedOn} is given. */
    private static Set<UserPrincipal> principals(Path p, @Nullable AclEntryFlag passedOn) throws IOException {
        AclFileAttributeView acl = Objects.requireNonNull(Files.getFileAttributeView(p, AclFileAttributeView.class), "no ACL on " + p);
        return acl.getAcl().stream().filter(e -> e.type() == AclEntryType.ALLOW && (passedOn == null || e.flags().contains(passedOn)))
                .map(AclEntry::principal).collect(Collectors.toSet());
    }

    private static List<String> names(Set<UserPrincipal> principals) {
        return principals.stream().map(UserPrincipal::getName).sorted().toList();
    }
}
