package app.unichat.support;

import app.unichat.OwnerOnly;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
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
import java.util.Locale;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** Windows' owner-only: one entry for this account, protected; what the entry is is checked anywhere, the ACL where there are ACLs. */
class OwnerAclTest {
    @TempDir Path dir;

    @Test
    void oneEntryAllowsEverythingAndAFoldersPassesOn() {
        UserPrincipal ana = () -> "PORTATIL\\ana";
        AclEntry file = OwnerAcl.entry(ana, false);
        assertEquals(AclEntryType.ALLOW, file.type());
        assertEquals(ana, file.principal());
        assertEquals(EnumSet.allOf(AclEntryPermission.class), file.permissions());
        assertEquals(Set.of(), file.flags());
        assertEquals(Set.of(AclEntryFlag.FILE_INHERIT, AclEntryFlag.DIRECTORY_INHERIT), OwnerAcl.entry(ana, true).flags());
    }

    /** The rule, on any system: one entry set and protected; a path that's so already is left as it is. */
    @Test
    void aPathBecomesTheAccountsAloneOnceAndThenIsLeftAsItIs() throws IOException {
        UserPrincipal ana = () -> "PORTATIL\\ana";
        UserPrincipal users = () -> "BUILTIN\\Users";
        MemoryAcl view = new MemoryAcl(List.of(AclEntry.newBuilder().setType(AclEntryType.ALLOW).setPrincipal(users)
                .setPermissions(AclEntryPermission.READ_DATA).build()));
        MemoryDacl dacl = new MemoryDacl(view, ana);
        Path p = dir.resolve("texts");
        assertFalse(OwnerAcl.alone(view, ana, dacl, p, true), "Users can read it");
        OwnerAcl.restrict(view, ana, dacl, p, true, true);
        assertEquals(List.of(OwnerAcl.entry(ana, true)), view.acl);
        assertEquals(List.of(p), dacl.protectedOnes);
        assertTrue(OwnerAcl.alone(view, ana, dacl, p, true));
        OwnerAcl.restrict(view, ana, dacl, p, true, true);
        assertEquals(1, view.sets, "so already: not set again (a folder's is passed on once)");
        assertFalse(OwnerAcl.alone(view, ana, dacl, p, false), "a file's entry passes nothing on");
        dacl.protectedOnes.clear();
        OwnerAcl.restrict(view, ana, dacl, p, true, true);
        assertEquals(List.of(p), dacl.protectedOnes, "its entry, but its folder's could come back: protected again");
    }

    /** Something inside that couldn't be changed: no failure, the folder not taken as done, and not walked again this run. */
    @Test
    void aFolderPartlyRestrictedIsWalkedOnceARun() throws IOException {
        UserPrincipal ana = () -> "PORTATIL\\ana";
        MemoryAcl view = new MemoryAcl(List.of());
        MemoryDacl dacl = new MemoryDacl(view, ana);
        dacl.refused = 1;
        Path p = dir.resolve("texts-" + System.nanoTime());
        OwnerAcl.restrict(view, ana, dacl, p, true, true);
        assertFalse(OwnerAcl.alone(view, ana, dacl, p, true), "not done: tried again next run");
        OwnerAcl.restrict(view, ana, dacl, p, true, true);
        assertEquals(1, dacl.walks, "once a run: every save would walk it");
    }

    /** Asked of a path with no ACL (POSIX), it says so rather than leave it as it was without a word. */
    @Test
    void aPathWithoutAnAclIsAnError() throws IOException {
        assumeTrue(OwnerOnly.posix(dir), "POSIX: no ACL view");
        Path file = Files.writeString(dir.resolve("secrets.properties"), "");
        IOException e = org.junit.jupiter.api.Assertions.assertThrows(IOException.class, () -> OwnerAcl.restrict(file, false));
        assertTrue(String.valueOf(e.getMessage()).startsWith("no ACL on "), e.getMessage());
        org.junit.jupiter.api.Assertions.assertThrows(IOException.class, () -> OwnerAcl.alone(file, false));
    }

    /** An ACL in memory. */
    private static final class MemoryAcl implements AclFileAttributeView {
        List<AclEntry> acl;
        int sets;

        MemoryAcl(List<AclEntry> acl) { this.acl = acl; }

        @Override public String name() { return "acl"; }
        @Override public List<AclEntry> getAcl() { return acl; }
        @Override
        public void setAcl(List<AclEntry> next) {
            acl = List.copyOf(next);
            sets++;
        }
        @Override public UserPrincipal getOwner() { throw new UnsupportedOperationException(); }
        @Override public void setOwner(UserPrincipal owner) { throw new UnsupportedOperationException(); }
    }

    /** Windows' calls in memory: the entry set on {@code view}, and what was protected (forgotten when cleared). */
    private static final class MemoryDacl implements OwnerAcl.Dacl {
        final List<Path> protectedOnes = new java.util.ArrayList<>();
        int refused;
        int walks;
        private final MemoryAcl view;
        private final UserPrincipal who;

        MemoryDacl(MemoryAcl view, UserPrincipal who) {
            this.view = view;
            this.who = who;
        }

        @Override public boolean kept(Path p) { return protectedOnes.contains(p); }

        @Override
        public int only(Path p, boolean folder, boolean passOn) {
            view.setAcl(List.of(OwnerAcl.entry(who, refused == 0 && folder)));
            protectedOnes.add(p);
            if (passOn) walks++;
            return refused;
        }
    }

    /** POSIX systems keep their modes; Windows' NTFS keeps ACLs (a FAT disk wouldn't, and there it isn't tried). */
    @Test
    void itAppliesWhereADiskKeepsAclsAndThereAreNoModes() throws IOException {
        assertEquals(!OwnerOnly.posix(dir) && Files.getFileStore(dir).supportsFileAttributeView(AclFileAttributeView.class), OwnerAcl.applies(dir));
        assertEquals(Os.windows(), OwnerAcl.applies(dir), "a temp folder: NTFS on Windows, modes elsewhere");
    }

    /** Where it applies (Windows): a file and a folder that took their folder's entries keep only this account's. */
    @Test
    void aFileAndAFolderBecomeThisAccountsAloneAndStaySo() throws Exception {
        assumeTrue(OwnerAcl.applies(dir), "ACLs without POSIX modes: Windows");
        Path file = Files.writeString(dir.resolve("secrets.properties"), "");
        Path folder = Files.createDirectories(dir.resolve("texts"));
        assertFalse(OwnerAcl.keptFromFolder(file), "a new file takes its folder's entries");
        OwnerAcl.restrict(file, false);
        OwnerAcl.restrict(folder, true);
        OwnerOnly.file(file);
        OwnerOnly.folder(folder);
        OwnerOnly.tookItsFolders(Files.writeString(folder.resolve("made-in-it.txt"), "")); // passed on, as the one entry
        OwnerAcl.restrict(file, false); // already so: left as it is
        OwnerOnly.file(file);
    }

    /** What was in a folder before it was restricted, having taken the folder's entries, takes its one entry instead. */
    @Test
    void whatAFolderHeldAlreadyBecomesTheAccountsAloneWithIt() throws Exception {
        assumeTrue(OwnerAcl.applies(dir), "ACLs without POSIX modes: Windows");
        Path folder = Files.createDirectories(dir.resolve("server").resolve("whatsapp"));
        Path old = Files.writeString(folder.resolve("whatsapp.db"), "a bridge's keys");
        OwnerAcl.restrict(dir.resolve("server"), true);
        OwnerOnly.tookItsFolders(old);
        OwnerOnly.tookItsFolders(folder);
    }

    /** What OwnerOnly asserts with, against Windows' own word (PowerShell): the account, and whether a DACL is protected. */
    @Test
    void theAccountAndTheProtectionAreWhatWindowsSays() throws Exception {
        assumeTrue(OwnerAcl.applies(dir), "ACLs without POSIX modes: Windows");
        Path kept = Files.writeString(dir.resolve("kept.txt"), "");
        Path open = Files.writeString(dir.resolve("open.txt"), "");
        OwnerAcl.restrict(kept, false);
        String said = powershell("[Security.Principal.WindowsIdentity]::GetCurrent().Name;"
                + "(Get-Acl -LiteralPath $env:KEPT).AreAccessRulesProtected;(Get-Acl -LiteralPath $env:OPEN).AreAccessRulesProtected",
                kept, open);
        assertEquals(List.of(OwnerOnly.account().toLowerCase(Locale.ROOT), "true", "false"), said.toLowerCase(Locale.ROOT).lines().toList());
        assertTrue(OwnerAcl.keptFromFolder(kept));
        assertFalse(OwnerAcl.keptFromFolder(open));
    }

    @SuppressFBWarnings(value = "COMMAND_INJECTION", justification = "the test's own script; the paths reach it as environment variables, not code")
    private static String powershell(String script, Path kept, Path open) throws IOException, InterruptedException {
        ProcessBuilder pb = new ProcessBuilder("powershell", "-NoProfile", "-NonInteractive", "-Command", script).redirectErrorStream(true);
        pb.environment().put("KEPT", kept.toString());
        pb.environment().put("OPEN", open.toString());
        Process p = pb.start();
        p.getOutputStream().close();
        byte[] out = p.getInputStream().readAllBytes();
        String said = new String(out, StandardCharsets.UTF_8).strip();
        assertEquals(0, p.waitFor(), said);
        return said;
    }
}
