package app.unichat;

import com.sun.security.auth.module.NTSystem;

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
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * What owner-only means on this system ({@code support/SafeFile.ownerOnly}, {@code support/Folders.ownerOnly}), asserted.
 * POSIX: the mode, {@code rw-------} for a file and {@code rwx------} for a folder. Windows: one entry, allowing
 * everything to the account this program runs as (its token's, not the environment's) alone, and its DACL protected, so
 * no folder's entries reach it, now or later; a folder's entry passes on to what's made in it.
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
        AclEntry only = onlyEntry(p);
        assertEquals(passedOn, only.flags(), p::toString);
        assertTrue(app.unichat.support.OwnerAcl.keptFromFolder(p), () -> p + ": its folder's entries could come back");
    }

    /**
     * Windows: what a tool wrote in an owner-only folder (or what was there already) has its folder's one entry and no
     * other. POSIX keeps the mode the tool chose: there, the folder is what keeps others out.
     */
    public static void tookItsFolders(Path p) throws IOException {
        if (!posix(p)) onlyEntry(p);
    }

    private static AclEntry onlyEntry(Path p) throws IOException {
        AclFileAttributeView view = Objects.requireNonNull(Files.getFileAttributeView(p, AclFileAttributeView.class), "no ACL on " + p);
        List<AclEntry> acl = view.getAcl();
        assertEquals(1, acl.size(), () -> p + ": one entry, none from its folder: " + acl);
        AclEntry only = acl.getFirst();
        assertEquals(account().toLowerCase(Locale.ROOT), only.principal().getName().toLowerCase(Locale.ROOT), () -> p + ": " + acl);
        assertEquals(AclEntryType.ALLOW, only.type(), p::toString);
        assertEquals(EnumSet.allOf(AclEntryPermission.class), only.permissions(), p::toString);
        return only;
    }

    /** The account this program runs as, {@code DOMAIN\name}, from its token. */
    public static String account() {
        NTSystem token = new NTSystem();
        return token.getDomain() + "\\" + token.getName();
    }
}
