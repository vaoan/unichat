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
import java.util.ServiceLoader;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Owner-only where a file has an ACL and no POSIX mode (Windows): one entry, allowing everything to this account alone,
 * and the folder's entries neither copied in nor let back later (the DACL is protected), so nobody
 * the folder lets in (other accounts, Users) reads it. A folder's entry passes on to what's made in it, what tools write
 * there included, and what's in it already that took the folder's entries takes this one instead. "This account" is
 * the one this program runs as, from its token, never from the environment. SYSTEM and Administrators get no entry:
 * they can take any file anyway, and nothing Unichat runs is theirs.
 */
public final class OwnerAcl {
    /**
     * Whether a path's DACL is protected, and protecting it as it is: Windows' own calls ({@code desk/WindowsDacl},
     * found as this interface's service, so this package needs no native code), a fake in tests.
     */
    public interface Dacl {
        boolean kept(Path p) throws IOException;

        /**
         * {@code p} with {@code OwnerAcl.entry} alone, protected, set on the thing itself (never through a link at its name); a
         * folder's given first to everything it holds when {@code passOn}; how many of those couldn't be (the folder then
         * isn't {@code alone}: tried again next run).
         */
        int only(Path p, boolean folder, boolean passOn) throws IOException;
    }

    private static volatile @Nullable UserPrincipal me;
    /** Folders with something inside that couldn't be changed this run: not walked again until the next. */
    private static final Set<Path> PARTLY = ConcurrentHashMap.newKeySet();

    private OwnerAcl() {}

    /** Whether {@code existing}'s disk is one this applies to: ACLs kept (not FAT) and no POSIX modes. */
    public static boolean applies(Path existing) throws IOException {
        return !existing.getFileSystem().supportedFileAttributeViews().contains("posix")
                && Files.getFileStore(existing).supportsFileAttributeView(AclFileAttributeView.class);
    }

    /** {@code p}'s ACL becomes this account's alone (a folder's, and what it holds); nothing done if it is already. */
    public static void restrict(Path p, boolean folder) throws IOException {
        Path real = p.toRealPath(); // a folder moved behind a junction is restricted where it is, never through the link
        restrict(view(real), me(real), windows(), real, folder, folder);
    }

    /** A folder this program has just made: its own entry, nothing in it to pass it on to (nor anyone else's to trust). */
    public static void restrictMade(Path folder) throws IOException {
        Path real = folder.toRealPath();
        restrict(view(real), me(real), windows(), real, true, false);
    }

    /** Whether {@code p} is this account's alone already: its one entry, and protected. */
    public static boolean alone(Path p, boolean folder) throws IOException { return alone(view(p), me(p), windows(), p, folder); }

    /** Whether {@code p}'s DACL is protected: the entries of the folders above it don't reach it, now or later. */
    public static boolean keptFromFolder(Path p) throws IOException { return windows().kept(p); }

    static void restrict(AclFileAttributeView view, UserPrincipal who, Dacl dacl, Path p, boolean folder, boolean passOn) throws IOException {
        if (PARTLY.contains(p) || alone(view, who, dacl, p, folder)) return; // a folder's is passed on once, not at every write
        int refused = dacl.only(p, folder, passOn); // not Java's setAcl: by name, unprotected (a folder above's would come back)
        // what's inside only guards more: said once a run, never a save's failure (a file an old profile still owns)
        if (refused > 0 && PARTLY.add(p)) System.err.println(refused + " of what " + p.getFileName() + " holds couldn't be kept to its owner alone");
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

    /** Windows' calls, found once; none in a build without them is an error, never a file left open to others. */
    private static Dacl windows() throws IOException {
        Dacl found = Found.DACL;
        if (found == null) throw new IOException("this build has no Windows DACL calls (desk/WindowsDacl)");
        return found;
    }

    /** Looked for when first needed (on Windows), not when the class loads. */
    private static final class Found {
        static final @Nullable Dacl DACL = ServiceLoader.load(Dacl.class).findFirst().orElse(null);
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
