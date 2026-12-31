package app.unichat.desk;

import app.unichat.support.OwnerAcl;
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
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.Locale;

/**
 * Windows' own calls for {@link OwnerAcl} (found as its service): whether a path's DACL is protected, and protecting it,
 * a folder after what it holds has the folder's one entry too. Everything is changed through a handle opened on the
 * thing itself (never through a link or junction at its name) and only when that handle's real path is inside the
 * folder: a junction swapped in mid-walk leads nowhere. Plain JNA; nothing native loads until a Windows path is asked about.
 */
public final class WindowsDacl implements OwnerAcl.Dacl {
    private static final int SE_FILE_OBJECT = 1;
    private static final int DACL_SECURITY_INFORMATION = 0x4;
    private static final int PROTECTED_DACL_SECURITY_INFORMATION = 0x80000000;
    private static final int SE_DACL_PROTECTED = 0x1000;
    private static final int READ_CONTROL = 0x20000;
    private static final int WRITE_DAC = 0x40000;
    private static final int SHARE_ALL = 0x7;
    private static final int OPEN_EXISTING = 3;
    private static final int OPEN_REPARSE_POINT_AND_FOLDERS = 0x00200000 | 0x02000000;
    private static final int FILE_ATTRIBUTE_REPARSE_POINT = 0x400;
    private static final int FILE_INFORMATION_BYTES = 52;
    private static final int ERROR_FILE_NOT_FOUND = 2;
    private static final int ERROR_PATH_NOT_FOUND = 3;
    private static final int PATH_CHARS = 32_768;

    @Override
    public boolean kept(Path p) throws IOException {
        try (Handle h = Handle.open(p)) {
            if (h == null) throw new NoSuchFileException(p.toString());
            return h.kept();
        }
    }

    /**
     * {@code p}'s DACL, as it is, protected; a folder's ({@code passOn}) given first to each thing it holds, protected
     * too (its passing-on flags mean nothing on a file), so the folder is last: a failure inside leaves it to be tried
     * again, and is said once the rest is done. Java's setAcl, then SetNamedSecurityInfoW or TreeSetNamedSecurityInfoW,
     * passed nothing on to what a folder held (2026-12-31): each thing is given the entry itself.
     */
    @Override
    public void protect(Path p, boolean passOn) throws IOException {
        try (Handle root = Handle.open(p)) {
            if (root == null) throw new NoSuchFileException(p.toString());
            if (root.reparse()) throw new IOException("a link, not restricted: " + p);
            PointerByReference dacl = new PointerByReference();
            Pointer descriptor = root.dacl(dacl);
            try {
                int failed = passOn ? passOn(p, root.realPath(), dacl.getValue()) : 0;
                root.protect(dacl.getValue());
                if (failed > 0) throw new IOException(failed + " of what " + p.getFileName() + " holds couldn't be made its owner's alone");
            } finally {
                Kernel32.LIB.LocalFree(descriptor);
            }
        }
    }

    private static int passOn(Path folder, String inside, Pointer dacl) throws IOException {
        int[] failed = {0};
        Files.walkFileTree(folder, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult preVisitDirectory(Path d, BasicFileAttributes a) {
                return d.equals(folder) || restrict(d, inside, dacl, failed) ? FileVisitResult.CONTINUE : FileVisitResult.SKIP_SUBTREE;
            }

            @Override
            public FileVisitResult visitFile(Path f, BasicFileAttributes a) {
                var _ = restrict(f, inside, dacl, failed);
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFileFailed(Path f, IOException e) {
                if (!(e instanceof NoSuchFileException)) failed[0]++;
                return FileVisitResult.CONTINUE;
            }
        });
        return failed[0];
    }

    /** {@code p} with the folder's one entry, protected; false (not entered) when it's gone, a link, or outside. */
    private static boolean restrict(Path p, String inside, Pointer dacl, int[] failed) {
        try (Handle h = Handle.open(p)) {
            if (h == null || h.reparse() || !within(h.realPath(), inside)) return false;
            h.protect(dacl);
            return true;
        } catch (IOException e) {
            failed[0]++;
            return false;
        }
    }

    /** Whether {@code real} is under the folder whose real path is {@code inside} (Windows' paths: case aside). */
    static boolean within(String real, String inside) {
        String folder = inside.endsWith("\\") ? inside : inside + "\\";
        return real.length() > folder.length() && real.regionMatches(true, 0, folder, 0, folder.length());
    }

    /** A handle on the thing itself: a link or junction is opened, not followed. */
    private static final class Handle implements AutoCloseable {
        private final Pointer h;
        private final Path p;

        private Handle(Pointer h, Path p) {
            this.h = h;
            this.p = p;
        }

        /** Null when it isn't there (gone meanwhile). */
        static @Nullable Handle open(Path p) throws IOException {
            Pointer h = Kernel32.LIB.CreateFileW(new WString(p.toAbsolutePath().toString()), READ_CONTROL | WRITE_DAC, SHARE_ALL, null,
                    OPEN_EXISTING, OPEN_REPARSE_POINT_AND_FOLDERS, null);
            if (h == null || Pointer.nativeValue(h) == -1) {
                int error = Native.getLastError();
                if (error == ERROR_FILE_NOT_FOUND || error == ERROR_PATH_NOT_FOUND) return null;
                throw new IOException("CreateFileW " + error + " on " + p);
            }
            return new Handle(h, p);
        }

        boolean reparse() throws IOException {
            try (Memory info = new Memory(FILE_INFORMATION_BYTES)) {
                if (!Kernel32.LIB.GetFileInformationByHandle(h, info)) throw new IOException("GetFileInformationByHandle " + Native.getLastError() + " on " + p);
                return (info.getInt(0) & FILE_ATTRIBUTE_REPARSE_POINT) != 0;
            }
        }

        String realPath() throws IOException {
            char[] path = new char[PATH_CHARS];
            int n = Kernel32.LIB.GetFinalPathNameByHandleW(h, path, path.length, 0);
            if (n <= 0 || n >= path.length) throw new IOException("GetFinalPathNameByHandleW " + Native.getLastError() + " on " + p);
            return new String(path, 0, n).toLowerCase(Locale.ROOT);
        }

        /** Its security descriptor, with its DACL into {@code dacl}; the caller frees it. */
        Pointer dacl(PointerByReference dacl) throws IOException {
            PointerByReference descriptor = new PointerByReference();
            check(Advapi32.LIB.GetSecurityInfo(h, SE_FILE_OBJECT, DACL_SECURITY_INFORMATION, null, null, dacl, null, descriptor), "GetSecurityInfo");
            return descriptor.getValue();
        }

        boolean kept() throws IOException {
            Pointer descriptor = dacl(new PointerByReference());
            try {
                ShortByReference control = new ShortByReference();
                if (!Advapi32.LIB.GetSecurityDescriptorControl(descriptor, control, new IntByReference())) {
                    throw new IOException("GetSecurityDescriptorControl " + Native.getLastError() + " on " + p);
                }
                return (control.getValue() & SE_DACL_PROTECTED) != 0;
            } finally {
                Kernel32.LIB.LocalFree(descriptor);
            }
        }

        void protect(Pointer dacl) throws IOException {
            check(Advapi32.LIB.SetSecurityInfo(h, SE_FILE_OBJECT, DACL_SECURITY_INFORMATION | PROTECTED_DACL_SECURITY_INFORMATION,
                    null, null, dacl, null), "SetSecurityInfo");
        }

        private void check(int error, String call) throws IOException {
            if (error != 0) throw new IOException(call + " " + error + " on " + p);
        }

        @Override
        public void close() { Kernel32.LIB.CloseHandle(h); }
    }

    @SuppressWarnings({"PMD.MethodNamingConventions", "checkstyle:MethodName"}) // JNA binds each by its Win32 name
    interface Advapi32 extends StdCallLibrary {
        Advapi32 LIB = Native.load("advapi32", Advapi32.class);

        int GetSecurityInfo(Pointer handle, int type, int info, @Nullable Pointer owner, @Nullable Pointer group,
                            PointerByReference dacl, @Nullable Pointer sacl, PointerByReference descriptor);

        int SetSecurityInfo(Pointer handle, int type, int info, @Nullable Pointer owner, @Nullable Pointer group,
                            Pointer dacl, @Nullable Pointer sacl);

        boolean GetSecurityDescriptorControl(Pointer descriptor, ShortByReference control, IntByReference revision);
    }

    @SuppressWarnings({"PMD.MethodNamingConventions", "checkstyle:MethodName"}) // JNA binds each by its Win32 name
    interface Kernel32 extends StdCallLibrary {
        Kernel32 LIB = Native.load("kernel32", Kernel32.class);

        @Nullable Pointer CreateFileW(WString name, int access, int share, @Nullable Pointer security, int disposition, int flags,
                                      @Nullable Pointer template);

        boolean GetFileInformationByHandle(Pointer handle, Pointer info);

        int GetFinalPathNameByHandleW(Pointer handle, char[] path, int length, int flags);

        boolean CloseHandle(Pointer handle);

        @Nullable Pointer LocalFree(Pointer memory);
    }
}
