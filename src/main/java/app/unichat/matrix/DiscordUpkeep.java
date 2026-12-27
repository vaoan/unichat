package app.unichat.matrix;

import java.util.concurrent.ExecutorService;

/**
 * What keeps Discord's servers as the person wants them at the bridge, after each sync and each change to the archive:
 * none bringing everything ({@link DiscordModes}), and archived ones' rooms removed in time ({@link DiscordRemovals}).
 * Their commands go one at a time, on a thread of their own.
 */
final class DiscordUpkeep {
    private final ExecutorService runner;
    private final DiscordModes modes;
    private final DiscordRemovals removals;
    private final MatrixCore core;

    /** {@code runner}: the one thread its commands go on, ended by {@link #stop}. */
    DiscordUpkeep(MatrixCore core, DiscordServers discord, BotChat bots, ExecutorService runner) {
        this.core = core;
        this.runner = runner;
        this.modes = DiscordModes.of(discord, bots, runner);
        this.removals = DiscordRemovals.of(core, discord, bots, runner);
    }

    /**
     * Nothing before the first sync and the cloud's first round are in: until then a server not seen yet may be archived,
     * or one archived here unarchived elsewhere.
     */
    void tick() {
        if (!core.initialSyncDone || !core.preferencesSettled || runner.isShutdown()) return;
        try {
            modes.check();
            removals.tick();
        } catch (java.util.concurrent.RejectedExecutionException e) {
            // the session ended meanwhile: nothing more goes to its bridge
        }
    }

    DiscordRemovals removals() { return removals; }

    void stop() {
        runner.shutdownNow();
        removals.ended();
    }
}
