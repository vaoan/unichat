package app.unichat.support;

import com.sun.jna.Memory;
import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.WString;
import com.sun.jna.ptr.IntByReference;
import com.sun.jna.ptr.PointerByReference;
import com.sun.jna.ptr.ShortByReference;
import com.sun.jna.win32.StdCallLibrary;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;

/**
 * Windows' word on a path's DACL for {@link OwnerAcl}: whether it's protected (SE_DACL_PROTECTED), and protecting it as
 * it is (SetNamedSecurityInfoW), a folder after what it holds has taken its entry. The Win32 calls are bound here with
 * plain JNA; nothing native loads until a Windows path is asked about.
 */
final class WindowsDacl implements OwnerAcl.Dacl {
    private static final int SE_FILE_OBJECT = 1;
    private static final int DACL_SECURITY_INFORMATION = 0x4;
    private static final int PROTECTED_DACL_SECURITY_INFORMATION = 0x80000000;
    private static final int UNPROTECTED_DACL_SECURITY_INFORMATION = 0x20000000;
    private static final int SE_DACL_PROTECTED = 0x1000;
    private static final int ACL_REVISION = 2;
    private static final int EMPTY_ACL_BYTES = 8;
    private static final int FILE_ATTRIBUTE_REPARSE_POINT = 0x400;

    @Override
    public boolean kept(Path p) throws IOException {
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

    /**
     * A folder: what it holds takes its entry first (SetNamedSecurityInfoW passes nothing on once Java's setAcl put the
     * entry in, 2026-12-31), then it's protected, so a failure inside leaves it unprotected and tried again next time.
     */
    @Override
    public void protect(Path p) throws IOException {
        if (Files.isDirectory(p, LinkOption.NOFOLLOW_LINKS)) passOn(p);
        PointerByReference dacl = new PointerByReference();
        PointerByReference descriptor = daclOf(p, dacl);
        try {
            check(Advapi32.LIB.SetNamedSecurityInfoW(name(p), SE_FILE_OBJECT, DACL_SECURITY_INFORMATION | PROTECTED_DACL_SECURITY_INFORMATION,
                    null, null, dacl.getValue(), null), "SetNamedSecurityInfoW", p);
        } finally {
            Kernel32.LIB.LocalFree(descriptor.getValue());
        }
    }

    /**
     * Each thing in {@code folder} that takes its folder's entries (not one kept from them, as a secret SafeFile wrote)
     * gets them anew and nothing of its own: an empty DACL, unprotected. A link or junction is neither changed nor
     * entered: what it points to isn't the folder's.
     */
    private void passOn(Path folder) throws IOException {
        Files.walkFileTree(folder, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult preVisitDirectory(Path d, BasicFileAttributes a) throws IOException {
                if (d.equals(folder)) return FileVisitResult.CONTINUE;
                if (reparse(d, a) || kept(d)) return FileVisitResult.SKIP_SUBTREE;
                inherit(d);
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path f, BasicFileAttributes a) throws IOException {
                if (!reparse(f, a) && !kept(f)) inherit(f);
                return FileVisitResult.CONTINUE;
            }
        });
    }

    private static boolean reparse(Path p, BasicFileAttributes a) throws IOException {
        return a.isSymbolicLink() || a.isOther() || ((Integer) Files.getAttribute(p, "dos:attributes", LinkOption.NOFOLLOW_LINKS) & FILE_ATTRIBUTE_REPARSE_POINT) != 0;
    }

    private static void inherit(Path p) throws IOException {
        try (Memory empty = new Memory(EMPTY_ACL_BYTES)) {
            if (!Advapi32.LIB.InitializeAcl(empty, EMPTY_ACL_BYTES, ACL_REVISION)) {
                throw new IOException("InitializeAcl " + Native.getLastError());
            }
            check(Advapi32.LIB.SetNamedSecurityInfoW(name(p), SE_FILE_OBJECT, DACL_SECURITY_INFORMATION | UNPROTECTED_DACL_SECURITY_INFORMATION,
                    null, null, empty, null), "SetNamedSecurityInfoW", p);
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

        boolean InitializeAcl(Pointer acl, int length, int revision);
    }

    @SuppressWarnings({"PMD.MethodNamingConventions", "checkstyle:MethodName", "PMD.ImplicitFunctionalInterface"}) // JNA binds it by its Win32 name: a library, not a lambda
    interface Kernel32 extends StdCallLibrary {
        Kernel32 LIB = Native.load("kernel32", Kernel32.class);

        @Nullable Pointer LocalFree(Pointer memory);
    }
}
