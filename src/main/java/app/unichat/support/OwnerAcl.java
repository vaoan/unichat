package app.unichat.support;

import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.WString;
import com.sun.jna.ptr.IntByReference;
import com.sun.jna.ptr.PointerByReference;
import com.sun.jna.ptr.ShortByReference;
import com.sun.jna.win32.StdCallLibrary;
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
 * and the folder's entries neither copied in nor let back later (the DACL is protected), so nobody the folder lets in
 * (other accounts, Users) reads it. A folder's entry passes on to what's made in it, what tools write there included,
 * and what's in it already that took the folder's entries takes this one instead. "This account" is the one this
 * program runs as, from its token, never from the environment. SYSTEM and Administrators get no entry: they can take
 * any file anyway, and nothing Unichat runs is theirs. The Win32 calls are bound here with plain JNA; nothing native
 * loads until a Windows path is restricted.
 */
public final class OwnerAcl {
    private static final int SE_FILE_OBJECT = 1;
    private static final int DACL_SECURITY_INFORMATION = 0x4;
    private static final int PROTECTED_DACL_SECURITY_INFORMATION = 0x80000000;
    private static final int SE_DACL_PROTECTED = 0x1000;
    private static volatile @Nullable UserPrincipal me;

    private OwnerAcl() {}

    /** Whether {@code existing}'s disk is one this applies to: ACLs kept (not FAT) and no POSIX modes. */
    public static boolean applies(Path existing) throws IOException {
        return !existing.getFileSystem().supportedFileAttributeViews().contains("posix")
                && Files.getFileStore(existing).supportsFileAttributeView(AclFileAttributeView.class);
    }

    /** {@code p}'s ACL becomes this account's alone (a folder's passed on to what's in it); nothing done if it is already. */
    public static void restrict(Path p, boolean folder) throws IOException {
        AclFileAttributeView view = Files.getFileAttributeView(p, AclFileAttributeView.class);
        if (view == null) throw new IOException("no ACL on " + p);
        List<AclEntry> alone = List.of(entry(me(p), folder));
        if (view.getAcl().equals(alone) && keptFromFolder(p)) return; // a folder's is passed on once, not at every write
        view.setAcl(alone);
        protect(p);
    }

    /** Everything, allowed to {@code who}; a folder's passed on to the files and folders made in it. */
    static AclEntry entry(UserPrincipal who, boolean folder) {
        return AclEntry.newBuilder().setType(AclEntryType.ALLOW).setPrincipal(who)
                .setPermissions(EnumSet.allOf(AclEntryPermission.class))
                .setFlags(folder ? EnumSet.of(AclEntryFlag.FILE_INHERIT, AclEntryFlag.DIRECTORY_INHERIT) : EnumSet.noneOf(AclEntryFlag.class))
                .build();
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

    /** Whether {@code p}'s DACL is protected: the entries of the folders above it don't reach it, now or later. */
    public static boolean keptFromFolder(Path p) throws IOException {
        PointerByReference dacl = new PointerByReference();
        PointerByReference descriptor = daclOf(p, dacl);
        try {
            ShortByReference control = new ShortByReference();
            if (!Advapi32.LIB.GetSecurityDescriptorControl(descriptor.getValue(), control, new IntByReference())) {
                throw new IOException("GetSecurityDescriptorControl " + Native.getLastError() + " on " + p);
            }
            return (control.getValue() & SE_DACL_PROTECTED) != 0;
        } finally {
            Kernel32.LIB.LocalFree(descriptor.getValue());
        }
    }

    /** Its DACL, as it is, protected: Java's setAcl can't, so a later change to a folder above would bring its entries back. */
    private static void protect(Path p) throws IOException {
        PointerByReference dacl = new PointerByReference();
        PointerByReference descriptor = daclOf(p, dacl);
        try {
            check(Advapi32.LIB.SetNamedSecurityInfoW(name(p), SE_FILE_OBJECT, DACL_SECURITY_INFORMATION | PROTECTED_DACL_SECURITY_INFORMATION,
                    null, null, dacl.getValue(), null), "SetNamedSecurityInfoW", p);
        } finally {
            Kernel32.LIB.LocalFree(descriptor.getValue());
        }
    }

    /** {@code p}'s security descriptor with its DACL, into {@code dacl}; the caller frees the descriptor. */
    private static PointerByReference daclOf(Path p, PointerByReference dacl) throws IOException {
        PointerByReference descriptor = new PointerByReference();
        check(Advapi32.LIB.GetNamedSecurityInfoW(name(p), SE_FILE_OBJECT, DACL_SECURITY_INFORMATION, null, null, dacl, null, descriptor),
                "GetNamedSecurityInfoW", p);
        return descriptor;
    }

    private static WString name(Path p) { return new WString(p.toAbsolutePath().toString()); }

    private static void check(int error, String call, Path p) throws IOException {
        if (error != 0) throw new IOException(call + " " + error + " on " + p);
    }

    @SuppressWarnings({"PMD.MethodNamingConventions", "checkstyle:MethodName"}) // JNA binds each by its Win32 name
    interface Advapi32 extends StdCallLibrary {
        Advapi32 LIB = Native.load("advapi32", Advapi32.class);

        int GetNamedSecurityInfoW(WString name, int type, int info, @Nullable Pointer owner, @Nullable Pointer group,
                                  PointerByReference dacl, @Nullable Pointer sacl, PointerByReference descriptor);

        int SetNamedSecurityInfoW(WString name, int type, int info, @Nullable Pointer owner, @Nullable Pointer group,
                                  Pointer dacl, @Nullable Pointer sacl);

        boolean GetSecurityDescriptorControl(Pointer descriptor, ShortByReference control, IntByReference revision);
    }

    @SuppressWarnings({"PMD.MethodNamingConventions", "checkstyle:MethodName", "PMD.ImplicitFunctionalInterface"}) // JNA binds it by its Win32 name: a library, not a lambda
    interface Kernel32 extends StdCallLibrary {
        Kernel32 LIB = Native.load("kernel32", Kernel32.class);

        @Nullable Pointer LocalFree(Pointer memory);
    }
}
