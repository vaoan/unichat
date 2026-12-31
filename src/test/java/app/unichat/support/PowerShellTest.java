package app.unichat.support;

import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

/** Windows PowerShell never gets PowerShell 7's modules (Get-Acl failed to load on the person's PC, from pwsh). */
class PowerShellTest {
    @Test
    void windowsPowerShellFindsItsOwnModules() {
        Map<String, String> env = new HashMap<>(Map.of("PSModulePath", "C:\\Program Files\\PowerShell\\7\\Modules", "PATH", "C:\\Windows"));
        Map<String, String> fromMaven = new HashMap<>(Map.of("PSMODULEPATH", "C:\\Program Files\\PowerShell\\7\\Modules", "PATH", "C:\\Windows"));
        PowerShell.ownModules(fromMaven);
        assertEquals(Map.of("PATH", "C:\\Windows"), fromMaven, "as surefire's fork has it on Windows: upper case");
        PowerShell.ownModules(env);
        assertEquals(Map.of("PATH", "C:\\Windows"), env, "only its modules' path goes");
        assertFalse(PowerShell.process(PowerShell.command("Get-Acl")).environment().containsKey("PSModulePath"));
    }

    @Test
    void anythingElseKeepsTheEnvironment() {
        Map<String, String> mine = System.getenv();
        assertEquals(mine, PowerShell.process(List.of("say", "-f", "-")).environment());
        assertEquals(List.of("powershell", "-NoProfile", "-NonInteractive", "-Command", "Get-Acl"), PowerShell.command("Get-Acl"));
    }
}
