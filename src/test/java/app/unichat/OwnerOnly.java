package app.unichat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.AclEntry;
import java.nio.file.attribute.AclEntryFlag;
import java.nio.file.attribute.AclEntryPermission;
import java.nio.file.attribute.AclEntryType;
import java.nio.file.attribute.AclFileAttributeView;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * What owner-only means on this system ({@code support/SafeFile.ownerOnly}, {@code support/Folders.ownerOnly}), asserted.
 * POSIX: the mode, {@code rw-------} for a file and {@code rwx------} for a folder. Windows: one entry and nothing
 * inherited from the folder, allowing everything to this account alone (the domain in {@code %USERDOMAIN%}, a
 * backslash and {@code user.name}); a folder's entry passes on to what's made in it.
 */
public final class OwnerOnly {
    private OwnerOnly() {}

    public static void file(Path file) throws IOException { check(file, "rw-------", Set.of()); }

    public static void folder(Path folder) throws IOException {
        check(folder, "rwx------", Set.of(AclEntryFlag.FILE_INHERIT, AclEntryFlag.DIRECTORY_INHERIT));
    }

    /** Whether {@code p}'s system has POSIX modes (else, Windows' ACLs). */
    public static boolean posix(Path p) { return p.getFileSystem().supportedFileAttributeViews().contains("posix"); }

    private static void check(Path p, String mode, Set<AclEntryFlag> passedOn) throws IOException {
        if (posix(p)) {
            assertEquals(mode, PosixFilePermissions.toString(Files.getPosixFilePermissions(p)), p.toString());
            return;
        }
        AclFileAttributeView view = Objects.requireNonNull(Files.getFileAttributeView(p, AclFileAttributeView.class), "no ACL on " + p);
        List<AclEntry> acl = view.getAcl();
        assertEquals(1, acl.size(), () -> p + ": one entry, none from its folder: " + acl);
        AclEntry only = acl.getFirst();
        String me = System.getenv("USERDOMAIN") + "\\" + System.getProperty("user.name");
        assertEquals(me.toLowerCase(Locale.ROOT), only.principal().getName().toLowerCase(Locale.ROOT), () -> p + ": " + acl);
        assertEquals(AclEntryType.ALLOW, only.type(), p::toString);
        assertEquals(EnumSet.allOf(AclEntryPermission.class), only.permissions(), p::toString);
        assertEquals(passedOn, only.flags(), p::toString);
    }
}
