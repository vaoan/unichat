package app.unichat.service;

import java.util.concurrent.CompletableFuture;

/**
 * Archived Discord servers' rooms, removed through the bridge: by themselves once a server has been archived for
 * {@link app.unichat.api.Preferences#discordArchiveDays} days, or all at once when the person asks ("Free space now",
 * Ajustes → Redes). A {@link ChatService} backed by a Discord bridge has it; the demo has none.
 */
public interface DiscordArchive {
    /** Archived Discord servers whose rooms are still here, and how many rooms they hold in all. */
    record Archived(int servers, int rooms) {}

    /** What a "free space now" did: servers whose rooms went, and those that failed (tried again later by themselves). */
    record Freed(int servers, int failed) {}

    /** Discord's bridge isn't connected: nothing was removed. */
    final class NotConnected extends IllegalStateException {
        private static final long serialVersionUID = 1L;

        public NotConnected() { super("Discord's bridge isn't connected"); }
    }

    /**
     * Unichat hasn't caught up yet (the first sync, or the cloud's first round, isn't in): a server archived here may be
     * one unarchived elsewhere, so nothing was removed.
     */
    final class NotReady extends IllegalStateException {
        private static final long serialVersionUID = 1L;

        public NotReady() { super("Unichat hasn't caught up yet"); }
    }

    /** Whether chat {@code chatId} is a whole Discord server (its space) whose rooms go once it has been archived its days. */
    boolean isServer(String chatId);

    /** The archived servers whose rooms are here now. */
    Archived archived();

    /** Whether a "free space now" is running. */
    boolean freeing();

    /**
     * Removes now the rooms of every archived Discord server, one after another; while a run goes, the same run. Fails
     * with {@link NotConnected}, doing nothing, while Discord isn't connected, and with {@link NotReady} before Unichat has
     * caught up.
     */
    CompletableFuture<Freed> freeNow();
}
