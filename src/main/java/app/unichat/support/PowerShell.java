package app.unichat.support;

import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;

import java.util.List;
import java.util.Map;

/**
 * Windows PowerShell (5.1), as Windows has it. A Unichat (or Maven) started from PowerShell 7 hands its children
 * PowerShell 7's {@code PSModulePath}, and Windows PowerShell then can't load its own modules ({@code Get-Acl},
 * {@code Add-Type}): without it, it makes its own.
 */
public final class PowerShell {
    private PowerShell() {}

    /** {@code script} run by Windows PowerShell, without a profile or questions. */
    public static List<String> command(String script) {
        return List.of("powershell", "-NoProfile", "-NonInteractive", "-Command", script);
    }

    /** A process for {@code command}: when it's Windows PowerShell, with an environment of its own. */
    @SuppressFBWarnings(value = "COMMAND_INJECTION", justification = "fixed commands (Windows PowerShell's own script, say, spd-say, espeak); what's said goes on stdin, never in an argument")
    public static ProcessBuilder process(List<String> command) {
        ProcessBuilder pb = new ProcessBuilder(command);
        if (!command.isEmpty() && command.getFirst().equals("powershell")) ownModules(pb.environment());
        return pb;
    }

    /**
     * {@code env} without what another PowerShell set for its own modules, whatever its case: a JVM Maven started
     * (surefire's fork) has it as {@code PSMODULEPATH}, and {@code ProcessBuilder.environment()} is a plain map.
     */
    @SuppressFBWarnings(value = "IMPROPER_UNICODE", justification = "an environment variable's name, ASCII, compared without case as Windows does")
    static void ownModules(Map<String, String> env) {
        env.keySet().removeIf(k -> k.equalsIgnoreCase("PSModulePath"));
    }
}
