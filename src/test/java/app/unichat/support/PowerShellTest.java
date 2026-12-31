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
        Map<String, String> env = new HashMap<>(Map.of("PSModulePath", "C:\\Program Files\\PowerShell\\7\\Modules", "Psmodulepath", "x",
                "PATH", "C:\\Windows"));
        PowerShell.ownModules(env);
        assertEquals(Map.of("PATH", "C:\\Windows"), env, "only its modules' path goes");
        assertFalse(PowerShell.process(PowerShell.command("Get-Acl")).environment().keySet().stream()
                .anyMatch(k -> k.equalsIgnoreCase("PSModulePath")));
    }

    @Test
    void anythingElseKeepsTheEnvironment() {
        Map<String, String> mine = System.getenv();
        assertEquals(mine, PowerShell.process(List.of("say", "-f", "-")).environment());
        assertEquals(List.of("powershell", "-NoProfile", "-NonInteractive", "-Command", "Get-Acl"), PowerShell.command("Get-Acl"));
    }
}
