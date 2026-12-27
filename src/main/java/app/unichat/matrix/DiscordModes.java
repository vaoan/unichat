package app.unichat.matrix;

import app.unichat.model.Network;
import org.jspecify.annotations.Nullable;

import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executor;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/**
 * No Discord server brings everything ({@code everything}: a room for every channel, made at once, nearly all empty):
 * once a session, with Discord connected, those the bridge has so (added with {@code --entire} by older versions) go to
 * {@code create-on-message}, or to {@code nothing} if archived. A server in use is never missed: a message in a
 * channel without a room makes it. A status the bot didn't give (a failure, or an answer that isn't one) is asked
 * again later ({@link Retry}), never at every sync.
 */
final class DiscordModes {
    private final DiscordRemovals.Bot bot;
    private final BooleanSupplier connected;
    private final Supplier<List<DiscordRemovals.Server>> servers;
    /** Sets a server paused (bringing nothing) or not, retried if the bridge refuses ({@link DiscordServers#setGuildPaused}). */
    private final BiConsumer<String, Boolean> setPaused;
    private final Executor runner;
    private final Supplier<Instant> clock;
    /** Guarded by this: checked, or being checked. */
    private boolean checked;
    /** Guarded by this: when to ask again after a status that wasn't given. */
    private @Nullable Retry retry;

    DiscordModes(DiscordRemovals.Bot bot, BooleanSupplier connected, Supplier<List<DiscordRemovals.Server>> servers,
                 BiConsumer<String, Boolean> setPaused, Executor runner, Supplier<Instant> clock) {
        this.clock = clock;
        this.bot = bot;
        this.connected = connected;
        this.servers = servers;
        this.setPaused = setPaused;
        this.runner = runner;
    }

    static DiscordModes of(DiscordServers discord, BotChat bots, Executor runner) {
        return new DiscordModes(command -> bots.query(Network.DISCORD, command), discord::connected, discord::servers,
                discord::setGuildPaused, runner, Instant::now);
    }

    /** Checks the servers' modes, once a session, when Discord is connected. */
    synchronized void check() {
        if (checked || !connected.getAsBoolean() || (retry != null && !retry.due(clock.get()))) return;
        checked = true;
        runner.execute(this::run);
    }

    private void run() {
        try {
            String reply = bot.ask("guilds status");
            if (reply != null && BridgeProtocol.guildStatus(reply)) {
                Map<String, Boolean> archived = new HashMap<>();
                for (DiscordRemovals.Server s : servers.get()) archived.put(s.guild(), s.archived());
                for (String g : BridgeProtocol.proactiveGuilds(reply)) setPaused.accept(g, archived.getOrDefault(g, false));
                return;
            }
            System.err.println("Discord servers' modes not checked (the answer wasn't a status), asked again later");
        } catch (Exception e) { // any failure is asked again later
            if (e instanceof InterruptedException) Thread.currentThread().interrupt(); // NOPMD: AvoidInstanceofChecksInCatchClause, an interrupt is kept
            System.err.println("Discord servers' modes not checked, asked again later: " + e);
        }
        synchronized (this) {
            checked = false;
            retry = Retry.after(retry, clock.get());
        }
    }
}
