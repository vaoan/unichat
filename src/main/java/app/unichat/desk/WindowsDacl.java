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
import com.sun.security.auth.module.NTSystem;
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
 * Windows' own calls for {@link OwnerAcl} (found as its service): whether a path's DACL is protected, and making a path
 * this account's alone, a folder after what it holds. Everything is changed through a handle opened on the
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
    private static final int FILE_ATTRIBUTE_DIRECTORY = 0x10;
    private static final int FILE_INFORMATION_BYTES = 52;
    private static final int LINKS_OFFSET = 40;
    private static final int FILE_ATTRIBUTE_TAG_INFO = 9;
    private static final int ATTRIBUTE_TAG_BYTES = 8;
    private static final int IO_REPARSE_TAG_MOUNT_POINT = 0xA0000003;
    private static final int IO_REPARSE_TAG_SYMLINK = 0xA000000C;
    private static final int ERROR_FILE_NOT_FOUND = 2;
    private static final int ERROR_PATH_NOT_FOUND = 3;
    private static final int PATH_CHARS = 32_768;
    private static final int ACL_REVISION = 2;
    private static final int ACL_HEADER = 8;
    private static final int ACE_HEADER_AND_MASK = 8;
    private static final int INHERITED = 0x1 | 0x2; // OBJECT_INHERIT_ACE | CONTAINER_INHERIT_ACE
    private static final int FILE_ALL_ACCESS = 0x1F01FF; // every AclEntryPermission

    @Override
    public boolean kept(Path p) throws IOException {
        try (Handle h = Handle.open(p)) {
            if (h == null) throw new NoSuchFileException(p.toString());
            return h.kept();
        }
    }

    /**
     * {@code p} with one ALLOW entry, everything, for the account this program runs as (its token's SID), protected; a
     * folder's passes it on to what's made in it and, with {@code passOn}, is given first to everything it holds, so the
     * folder is last. Java's setAcl changed it by name (a junction swapped in led elsewhere) and passed nothing on to
     * what a folder held, neither did SetNamedSecurityInfoW nor TreeSetNamedSecurityInfoW (2026-12-31): each thing is
     * given its entry itself, on a handle. A folder whose contents weren't all its owner's alone keeps the entry without
     * passing it on (not taken as done: tried again next time), and says so.
     */
    @Override
    public void only(Path p, boolean folder, boolean passOn) throws IOException {
        try (Handle root = Handle.open(p); Sid me = Sid.mine(); Memory file = me.acl(0); Memory inherited = me.acl(INHERITED)) {
            if (root == null) throw new NoSuchFileException(p.toString());
            // OwnerAcl passes its real path: one that's a link now, or leads elsewhere, was swapped since.
            if (root.link() || !same(root.realPath(), p)) throw new IOException("not the folder it was a moment ago: " + p);
            int failed = passOn ? passOn(p, root.realPath(), file, inherited) : 0;
            root.protect(folder && failed == 0 ? inherited : file);
            if (failed > 0) throw new IOException(failed + " of what " + p.getFileName() + " holds couldn't be made its owner's alone");
        }
    }

    private static int passOn(Path folder, String inside, Pointer file, Pointer inherited) throws IOException {
        int[] failed = {0};
        Files.walkFileTree(folder, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult preVisitDirectory(Path d, BasicFileAttributes a) {
                return d.equals(folder) || restrict(d, inside, inherited, failed) ? FileVisitResult.CONTINUE : FileVisitResult.SKIP_SUBTREE;
            }

            @Override
            public FileVisitResult visitFile(Path f, BasicFileAttributes a) {
                var _ = restrict(f, inside, a.isDirectory() ? inherited : file, failed); // a junction is a directory to Java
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

    /**
     * {@code p} with {@code acl}, protected; false (not entered) when it's gone, a link, outside, or a file with other
     * names elsewhere (a hard link: not the folder's alone).
     */
    private static boolean restrict(Path p, String inside, Pointer acl, int[] failed) {
        try (Handle h = Handle.open(p)) {
            if (h == null || h.link() || h.otherNames() || !within(h.realPath(), inside)) return false;
            h.protect(acl);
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

    /** Whether Windows' real path of a handle ({@code \\?\C:\...}, {@code \\?\UNC\server\...}) is {@code p}'s. */
    static boolean same(String real, Path p) {
        String plain = real.regionMatches(true, 0, "\\\\?\\unc\\", 0, 8) ? "\\\\" + real.substring(8)
                : real.startsWith("\\\\?\\") ? real.substring(4) : real;
        return plain.equalsIgnoreCase(p.toString());
    }

    /** This program's account's SID, from its token; freed when closed. */
    private static final class Sid implements AutoCloseable {
        private final Pointer sid;

        private Sid(Pointer sid) { this.sid = sid; }

        static Sid mine() throws IOException {
            PointerByReference sid = new PointerByReference();
            if (!Advapi32.LIB.ConvertStringSidToSidW(new WString(new NTSystem().getUserSID()), sid)) {
                throw new IOException("ConvertStringSidToSidW " + Native.getLastError());
            }
            return new Sid(sid.getValue());
        }

        /** An ACL of one ALLOW entry, everything ({@code OwnerAcl.entry}'s), for this SID, with these inheritance flags. */
        Memory acl(int flags) throws IOException {
            int size = ACL_HEADER + ACE_HEADER_AND_MASK + Advapi32.LIB.GetLengthSid(sid);
            Memory acl = new Memory(size);
            if (!Advapi32.LIB.InitializeAcl(acl, size, ACL_REVISION) || !Advapi32.LIB.AddAccessAllowedAceEx(acl, ACL_REVISION, flags, FILE_ALL_ACCESS, sid)) {
                acl.close();
                throw new IOException("an ACL of one entry: " + Native.getLastError());
            }
            return acl;
        }

        @Override
        public void close() { Kernel32.LIB.LocalFree(sid); }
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

        /** A symbolic link or a junction (a OneDrive placeholder is a reparse point too, but the thing itself). */
        boolean link() throws IOException {
            if ((information().getInt(0) & FILE_ATTRIBUTE_REPARSE_POINT) == 0) return false;
            try (Memory tag = new Memory(ATTRIBUTE_TAG_BYTES)) {
                if (!Kernel32.LIB.GetFileInformationByHandleEx(h, FILE_ATTRIBUTE_TAG_INFO, tag, ATTRIBUTE_TAG_BYTES)) {
                    throw new IOException("GetFileInformationByHandleEx " + Native.getLastError() + " on " + p);
                }
                int kind = tag.getInt(4);
                return kind == IO_REPARSE_TAG_SYMLINK || kind == IO_REPARSE_TAG_MOUNT_POINT;
            }
        }

        /** A file with more than one name (hard links): what it is isn't only the folder's. */
        boolean otherNames() throws IOException {
            Memory info = information();
            return (info.getInt(0) & FILE_ATTRIBUTE_DIRECTORY) == 0 && info.getInt(LINKS_OFFSET) > 1;
        }

        private Memory information() throws IOException {
            Memory info = new Memory(FILE_INFORMATION_BYTES);
            if (!Kernel32.LIB.GetFileInformationByHandle(h, info)) throw new IOException("GetFileInformationByHandle " + Native.getLastError() + " on " + p);
            return info;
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

        boolean ConvertStringSidToSidW(WString text, PointerByReference sid);

        int GetLengthSid(Pointer sid);

        boolean InitializeAcl(Pointer acl, int length, int revision);

        boolean AddAccessAllowedAceEx(Pointer acl, int revision, int flags, int mask, Pointer sid);
    }

    @SuppressWarnings({"PMD.MethodNamingConventions", "checkstyle:MethodName"}) // JNA binds each by its Win32 name
    interface Kernel32 extends StdCallLibrary {
        Kernel32 LIB = Native.load("kernel32", Kernel32.class);

        @Nullable Pointer CreateFileW(WString name, int access, int share, @Nullable Pointer security, int disposition, int flags,
                                      @Nullable Pointer template);

        boolean GetFileInformationByHandle(Pointer handle, Pointer info);

        boolean GetFileInformationByHandleEx(Pointer handle, int kind, Pointer info, int length);

        int GetFinalPathNameByHandleW(Pointer handle, char[] path, int length, int flags);

        boolean CloseHandle(Pointer handle);

        @Nullable Pointer LocalFree(Pointer memory);
    }
}
