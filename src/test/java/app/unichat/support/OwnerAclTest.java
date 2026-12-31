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
