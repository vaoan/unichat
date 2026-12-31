package app.unichat.support;

import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.List;

/** Deleting whole folders. A link inside is removed, never followed. */
public final class Folders {
    private Folders() {}

    /**
     * Removes what's in {@code root} (files and folders) last changed longer than {@code keep} ago: a folder of things
     * made for a while (to send, to copy) that mustn't stay for good. No folder is fine.
     */
    public static void deleteOlderThan(Path root, java.time.Duration keep) {
        deleteOlderThan(root, keep, java.time.Clock.systemUTC());
    }

    /**
     * The same by {@code clock}'s time. Each entry on its own: one that can't be read or removed doesn't keep the ones
     * after it; a link's own time counts, never what it points to.
     */
    public static void deleteOlderThan(Path root, java.time.Duration keep, java.time.Clock clock) {
        deleteOlderThan(root, keep, clock, p -> true);
    }

    /** The same, of the entries {@code which} names only (a folder shared with others, as the system's temp). */
    public static void deleteOlderThan(Path root, java.time.Duration keep, java.time.Clock clock,
                                       java.util.function.Predicate<Path> which) {
        if (!Files.isDirectory(root)) return;
        java.time.Instant before = clock.instant().minus(keep);
        try (java.nio.file.DirectoryStream<Path> items = Files.newDirectoryStream(root)) {
            for (Path d : items) if (which.test(d) && changedBefore(d, before)) deleteQuietly(d);
        } catch (IOException | java.nio.file.DirectoryIteratorException e) {
            // next time
        }
    }

    private static boolean changedBefore(Path p, java.time.Instant before) {
        try {
            return Files.getLastModifiedTime(p, java.nio.file.LinkOption.NOFOLLOW_LINKS).toInstant().isBefore(before);
        } catch (IOException e) {
            return false; // gone meanwhile, or unreadable: it stays this time
        }
    }

    /**
     * {@code dir}, made if missing, readable by its owner alone (POSIX: {@code rwx------}; Windows: {@link OwnerAcl}, passed on to what's
     * made in it), so another account on the computer can't list or read it: for what's private, as a copy of what chats said.
     */
    public static Path ownerOnly(Path dir) throws IOException {
        Files.createDirectories(dir);
        if (dir.getFileSystem().supportedFileAttributeViews().contains("posix")) {
            Files.setPosixFilePermissions(dir, java.nio.file.attribute.PosixFilePermissions.fromString("rwx------"));
        } else if (OwnerAcl.applies(dir)) {
            OwnerAcl.restrict(dir, true);
        }
        return dir;
    }

    /**
     * {@link #ownerOnly} where what goes in the folder is kept private by itself as well (the secrets {@link SafeFile}
     * writes): a failure (a file in it this account can't change) is said by its class and stops nothing.
     */
    public static void ownerOnlyIfItCan(Path dir) {
        try {
            ownerOnly(dir);
        } catch (IOException | RuntimeException e) {
            System.err.println("Could not keep " + dir.getFileName() + " to its owner alone: " + e.getClass().getSimpleName());
        }
    }

    /** Removes {@code dir} and all it holds; nothing there is fine. Whatever can go goes, then the first failure is thrown. */
    public static void delete(Path dir) throws IOException {
        List<IOException> failures = sweep(dir);
        if (!failures.isEmpty()) throw failures.get(0);
    }

    /** Removes as much of {@code dir} as it can: a file that resists doesn't save the ones after it. Null is fine. */
    public static void deleteQuietly(@Nullable Path dir) {
        if (dir != null) sweep(dir);
    }

    private static List<IOException> sweep(Path dir) {
        List<IOException> failures = new ArrayList<>();
        try {
            Files.walkFileTree(dir, new SimpleFileVisitor<>() {
                @Override public FileVisitResult visitFile(Path f, BasicFileAttributes a) {
                    remove(f, failures);
                    return FileVisitResult.CONTINUE;
                }

                @Override public FileVisitResult visitFileFailed(Path f, IOException e) {
                    if (!(e instanceof NoSuchFileException)) failures.add(e);
                    return FileVisitResult.CONTINUE;
                }

                @Override public FileVisitResult postVisitDirectory(Path d, IOException e) {
                    if (e != null) failures.add(e);
                    remove(d, failures);
                    return FileVisitResult.CONTINUE;
                }
            });
        } catch (IOException e) {
            failures.add(e);
        }
        return failures;
    }

    private static void remove(Path p, List<IOException> failures) {
        try {
            Files.deleteIfExists(p);
        } catch (IOException e) {
            failures.add(e);
        }
    }

    /** {@code folder} as a person reads it: under their home, "~/…". */
    public static String shown(Path folder) {
        Path home = Path.of(System.getProperty("user.home"));
        return folder.startsWith(home) ? "~" + java.io.File.separator + home.relativize(folder) : folder.toString();
    }
}
