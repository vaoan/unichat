package app.unichat.support;

import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.WString;
import com.sun.jna.ptr.IntByReference;
import com.sun.jna.ptr.PointerByReference;
import com.sun.jna.ptr.ShortByReference;
import com.sun.jna.win32.StdCallLibrary;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;

/**
 * Windows' word on a path's DACL for {@link OwnerAcl}: whether it's protected (SE_DACL_PROTECTED), and protecting it as
 * it is (SetNamedSecurityInfoW; for a folder TreeSetNamedSecurityInfoW, which passes its entry on to what's in it). The Win32 calls
 * are bound here with plain JNA; nothing native loads until a Windows path is asked about.
 */
final class WindowsDacl implements OwnerAcl.Dacl {
    private static final int SE_FILE_OBJECT = 1;
    private static final int DACL_SECURITY_INFORMATION = 0x4;
    private static final int PROTECTED_DACL_SECURITY_INFORMATION = 0x80000000;
    private static final int SE_DACL_PROTECTED = 0x1000;
    private static final int TREE_SEC_INFO_SET = 1;
    private static final int PROGRESS_INVOKE_NEVER = 1;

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

    @Override
    public void protect(Path p) throws IOException {
        PointerByReference dacl = new PointerByReference();
        PointerByReference descriptor = daclOf(p, dacl);
        try {
            int info = DACL_SECURITY_INFORMATION | PROTECTED_DACL_SECURITY_INFORMATION;
            // A folder's whole tree: SetNamedSecurityInfoW passes nothing on once Java's setAcl already set the entry,
            // so what the folder held would keep its old folder's entries.
            check(Files.isDirectory(p, LinkOption.NOFOLLOW_LINKS)
                    ? Advapi32.LIB.TreeSetNamedSecurityInfoW(name(p), SE_FILE_OBJECT, info, null, null, dacl.getValue(), null,
                            TREE_SEC_INFO_SET, null, PROGRESS_INVOKE_NEVER, null)
                    : Advapi32.LIB.SetNamedSecurityInfoW(name(p), SE_FILE_OBJECT, info, null, null, dacl.getValue(), null),
                    "SetNamedSecurityInfoW", p);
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

    @SuppressWarnings({"PMD.MethodNamingConventions", "checkstyle:MethodName", "PMD.ExcessiveParameterList"}) // JNA binds each by its Win32 name and signature
    interface Advapi32 extends StdCallLibrary {
        Advapi32 LIB = Native.load("advapi32", Advapi32.class);

        int GetNamedSecurityInfoW(WString name, int type, int info, @Nullable Pointer owner, @Nullable Pointer group,
                                  PointerByReference dacl, @Nullable Pointer sacl, PointerByReference descriptor);

        int SetNamedSecurityInfoW(WString name, int type, int info, @Nullable Pointer owner, @Nullable Pointer group,
                                  Pointer dacl, @Nullable Pointer sacl);

        int TreeSetNamedSecurityInfoW(WString name, int type, int info, @Nullable Pointer owner, @Nullable Pointer group,
                                      Pointer dacl, @Nullable Pointer sacl, int action, @Nullable Pointer progress,
                                      int invoke, @Nullable Pointer args);

        boolean GetSecurityDescriptorControl(Pointer descriptor, ShortByReference control, IntByReference revision);
    }

    @SuppressWarnings({"PMD.MethodNamingConventions", "checkstyle:MethodName", "PMD.ImplicitFunctionalInterface"}) // JNA binds it by its Win32 name: a library, not a lambda
    interface Kernel32 extends StdCallLibrary {
        Kernel32 LIB = Native.load("kernel32", Kernel32.class);

        @Nullable Pointer LocalFree(Pointer memory);
    }
}
