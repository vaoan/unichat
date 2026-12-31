package app.unichat.support;

import com.sun.security.auth.module.NTSystem;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.AclEntry;
import java.nio.file.attribute.AclEntryFlag;
import java.nio.file.attribute.AclEntryPermission;
import java.nio.file.attribute.AclEntryType;
import java.nio.file.attribute.AclFileAttributeView;
import java.nio.file.attribute.UserPrincipal;
import java.util.EnumSet;
import java.util.List;

/**
 * Owner-only where a file has an ACL and no POSIX mode (Windows): one entry, allowing everything to this account alone,
 * and the folder's entries neither copied in nor let back later (the DACL is protected, {@link WindowsDacl}), so nobody
 * the folder lets in (other accounts, Users) reads it. A folder's entry passes on to what's made in it, what tools write
 * there included, and what's in it already that took the folder's entries takes this one instead. "This account" is
 * the one this program runs as, from its token, never from the environment. SYSTEM and Administrators get no entry:
 * they can take any file anyway, and nothing Unichat runs is theirs.
 */
public final class OwnerAcl {
    /** Whether a path's DACL is protected, and protecting it as it is: Windows' own calls, a fake in tests. */
    interface Dacl {
        boolean kept(Path p) throws IOException;

        void protect(Path p) throws IOException;
    }

    private static final Dacl WINDOWS = new WindowsDacl();
    private static volatile @Nullable UserPrincipal me;

    private OwnerAcl() {}

    /** Whether {@code existing}'s disk is one this applies to: ACLs kept (not FAT) and no POSIX modes. */
    public static boolean applies(Path existing) throws IOException {
        return !existing.getFileSystem().supportedFileAttributeViews().contains("posix")
                && Files.getFileStore(existing).supportsFileAttributeView(AclFileAttributeView.class);
    }

    /** {@code p}'s ACL becomes this account's alone (a folder's passed on to what's in it); nothing done if it is already. */
    public static void restrict(Path p, boolean folder) throws IOException { restrict(view(p), me(p), WINDOWS, p, folder); }

    /** Whether {@code p} is this account's alone already: its one entry, and protected. */
    public static boolean alone(Path p, boolean folder) throws IOException { return alone(view(p), me(p), WINDOWS, p, folder); }

    /** Whether {@code p}'s DACL is protected: the entries of the folders above it don't reach it, now or later. */
    public static boolean keptFromFolder(Path p) throws IOException { return WINDOWS.kept(p); }

    static void restrict(AclFileAttributeView view, UserPrincipal who, Dacl dacl, Path p, boolean folder) throws IOException {
        if (alone(view, who, dacl, p, folder)) return; // a folder's is passed on once, not at every write
        view.setAcl(List.of(entry(who, folder)));
        dacl.protect(p); // Java's setAcl can't: a later change to a folder above would bring its entries back
    }

    static boolean alone(AclFileAttributeView view, UserPrincipal who, Dacl dacl, Path p, boolean folder) throws IOException {
        return view.getAcl().equals(List.of(entry(who, folder))) && dacl.kept(p);
    }

    /** Everything, allowed to {@code who}; a folder's passed on to the files and folders made in it. */
    static AclEntry entry(UserPrincipal who, boolean folder) {
        return AclEntry.newBuilder().setType(AclEntryType.ALLOW).setPrincipal(who)
                .setPermissions(EnumSet.allOf(AclEntryPermission.class))
                .setFlags(folder ? EnumSet.of(AclEntryFlag.FILE_INHERIT, AclEntryFlag.DIRECTORY_INHERIT) : EnumSet.noneOf(AclEntryFlag.class))
                .build();
    }

    private static AclFileAttributeView view(Path p) throws IOException {
        AclFileAttributeView view = Files.getFileAttributeView(p, AclFileAttributeView.class);
        if (view == null) throw new IOException("no ACL on " + p);
        return view;
    }

    private static UserPrincipal me(Path p) throws IOException {
        UserPrincipal known = me;
        if (known == null) {
            NTSystem token = new NTSystem(); // the account this program runs as; the computer's name for a local one
            known = p.getFileSystem().getUserPrincipalLookupService().lookupPrincipalByName(token.getDomain() + "\\" + token.getName());
            me = known;
        }
        return known;
    }
}
