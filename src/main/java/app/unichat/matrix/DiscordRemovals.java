package app.unichat.matrix;

import app.unichat.api.Preferences;
import app.unichat.model.Network;
import app.unichat.service.DiscordArchive;
import app.unichat.settings.Settings;
import org.jspecify.annotations.Nullable;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.IntSupplier;
import java.util.function.Supplier;

/**
 * Archived Discord servers' rooms go through the bridge ({@code guilds unbridge}, which deletes every portal of the
 * server and its space) once the server has been archived for the days the person chose, or all at once when they
 * ask. When each was archived is kept ({@link ArchiveMoments}), so a restart doesn't start the days again;
 * unarchived before, the moment goes and nothing is removed. A removal the bridge refused is tried again
 * ({@link Retry}), at most {@link #MOST_TRIES} times in a session (the moment stays kept: the next start tries again).
 * Commands go one at a time on {@code runner}.
 */
final class DiscordRemovals implements DiscordArchive {
    /** A Discord server as its rooms say now: its space, whether it's archived, and how many rooms it has here. */
    record Server(String guild, String space, boolean archived, int rooms) {}

    /** The bridge bot: its answer to a command, null when none came in time. */
    @FunctionalInterface
    interface Bot {
        @Nullable String ask(String command) throws Exception; // NOPMD: SignatureDeclareThrowsException, a failure of any kind is one to retry
    }

    /** Removals the bridge refused or didn't answer are given up for the session after this many. */
    static final int MOST_TRIES = 8;
    /**
     * How long the bot is waited for (it answers once every portal is gone): Discord's other commands (a pause, a sign-in)
     * wait behind it, so not long; a big server's answer that comes later is taken as done the next time.
     */
    static final Duration PATIENCE = Duration.ofSeconds(60);
    /**
     * After the bot didn't answer, nothing more is sent for this long: its late answer would be taken as the next
     * command's (another server marked removed when it wasn't).
     */
    static final Duration HUSH = Duration.ofMinutes(10);

    private final Supplier<List<Server>> servers;
    private final Bot bot;
    private final BooleanSupplier connected;
    /**
     * The rooms are all here (the first sync is in) and the choices are as the cloud has them (its first round is in):
     * before, a server archived here may be one unarchived on another computer.
     */
    private final BooleanSupplier ready;
    private final IntSupplier days;
    private final Supplier<Instant> clock;
    private final Executor runner;
    /** Told each guild whose rooms went. */
    private final Consumer<String> removed;
    private final ArchiveMoments moments;

    // Guarded by this.
    private final Map<String, Retry> retries = new HashMap<>();
    /** Queued or being removed. */
    private final Set<String> busy = new HashSet<>();
    /** Removed in this session: their rooms may still be leaving. */
    private final Set<String> gone = new HashSet<>();
    private @Nullable CompletableFuture<Freed> freeing;
    /** Nothing is sent before this ({@link #HUSH}). */
    private Instant hushUntil = Instant.EPOCH;

    @SuppressWarnings("checkstyle:ParameterNumber") // each a seam the tests set
    DiscordRemovals(Supplier<List<Server>> servers, Bot bot, BooleanSupplier connected, BooleanSupplier ready, IntSupplier days,
                    Preferences store, Supplier<Instant> clock, Executor runner, Consumer<String> removed) {
        this.servers = servers;
        this.bot = bot;
        this.connected = connected;
        this.ready = ready;
        this.days = days;
        this.moments = new ArchiveMoments(store);
        this.clock = clock;
        this.runner = runner;
        this.removed = removed;
    }

    /** The session's: over {@code discord}'s rooms and its bot, kept in the settings, on a thread of its own. */
    static DiscordRemovals of(MatrixCore core, DiscordServers discord, BotChat bots, Executor runner) {
        Bot bot = command -> {
            try {
                return bots.query(Network.DISCORD, command, PATIENCE);
            } catch (MatrixException e) {
                if (BotChat.noReply(e)) return null;
                throw e;
            }
        };
        return new DiscordRemovals(discord::servers, bot, discord::connected, () -> core.initialSyncDone && core.preferencesSettled,
                () -> Settings.get().discordArchiveDays(), Settings.get(), Instant::now, runner, discord::forgetGuild);
    }

    /**
     * Notes when servers were archived (and forgets those unarchived), then removes the rooms of those whose days have
     * passed. Asked after each sync and whenever what's archived changes; nothing before the first sync is in.
     */
    synchronized void tick() {
        if (!ready.getAsBoolean()) return;
        Instant now = clock.get();
        Map<String, Instant> at = moments.read();
        Map<String, Instant> before = Map.copyOf(at);
        Set<String> archived = new HashSet<>();
        Set<String> here = new HashSet<>();
        for (Server s : servers.get()) {
            if (!BridgeProtocol.guildId(s.guild())) continue; // never kept nor sent: it could carry more words to the bot
            here.add(s.guild());
            if (s.archived()) {
                archived.add(s.guild());
                at.putIfAbsent(s.guild(), now);
            } else if (at.remove(s.guild()) != null) {
                retries.remove(s.guild());
            }
        }
        // A server no longer here (left, or removed elsewhere) has nothing left to remove; one back is removed again.
        at.keySet().removeIf(g -> !here.contains(g) && !busy.contains(g));
        gone.retainAll(here);
        if (!at.equals(before)) moments.write(at);
        if (!connected.getAsBoolean() || now.isBefore(hushUntil)) return;
        int d = days.getAsInt();
        Duration wait = Duration.ofDays(d);
        Instant from = moments.daysFrom(d, now);
        for (Map.Entry<String, Instant> e : at.entrySet()) {
            String g = e.getKey();
            Instant start = e.getValue().isBefore(from) && !Instant.EPOCH.equals(e.getValue()) ? from : e.getValue();
            if (!archived.contains(g) || busy.contains(g) || gone.contains(g) || now.isBefore(start.plus(wait))) continue;
            Retry r = retries.get(g);
            if (r != null && (r.failures() >= MOST_TRIES || !r.due(now))) continue;
            busy.add(g);
            runner.execute(() -> remove(g));
        }
    }

    @Override
    public synchronized Archived archived() {
        int count = 0;
        int rooms = 0;
        for (Server s : servers.get()) {
            if (!archivedHere(s)) continue;
            count++;
            rooms += s.rooms();
        }
        return new Archived(count, rooms);
    }

    @Override
    public synchronized boolean freeing() { return freeing != null; }

    @Override
    public synchronized boolean isServer(String chatId) {
        return servers.get().stream().anyMatch(s -> s.space().equals(chatId) && BridgeProtocol.guildId(s.guild()));
    }

    @Override
    public synchronized CompletableFuture<Freed> freeNow() {
        CompletableFuture<Freed> running = freeing;
        if (running != null) return running;
        if (!connected.getAsBoolean()) return CompletableFuture.failedFuture(new NotConnected());
        if (!ready.getAsBoolean()) return CompletableFuture.failedFuture(new NotReady());
        List<String> all = new ArrayList<>();
        Map<String, Instant> at = moments.read();
        for (Server s : servers.get()) {
            if (!archivedHere(s)) continue;
            all.add(s.guild());
            // Due whatever the days: one that fails now is tried again as any other, after a restart too.
            at.put(s.guild(), Instant.EPOCH);
            retries.remove(s.guild());
        }
        moments.write(at);
        busy.addAll(all);
        CompletableFuture<Freed> run = new CompletableFuture<>();
        freeing = run;
        try {
            runner.execute(() -> {
                int ok = 0;
                int failed = 0;
                for (String g : all) {
                    Outcome o = remove(g);
                    if (o == Outcome.REMOVED) ok++;
                    else if (o == Outcome.FAILED || o == Outcome.LATER) failed++;
                }
                synchronized (this) {
                    freeing = null;
                }
                run.complete(new Freed(ok, failed));
            });
        } catch (java.util.concurrent.RejectedExecutionException e) { // the session ended: what was marked goes at the next start
            freeing = null;
            busy.removeAll(all);
            return CompletableFuture.failedFuture(e);
        }
        return run;
    }

    /**
     * The session ended ({@code runner} stopped): a "free space now" that hadn't run is over, failed (what it marked goes
     * at the next start), so no window waits on it.
     */
    synchronized void ended() {
        CompletableFuture<Freed> run = freeing;
        freeing = null;
        busy.clear();
        if (run != null) run.completeExceptionally(new java.util.concurrent.CancellationException("the session ended"));
    }

    /** Archived, a server's id, and its rooms not removed already. Caller holds this. */
    private boolean archivedHere(Server s) {
        return s.archived() && BridgeProtocol.guildId(s.guild()) && !gone.contains(s.guild());
    }

    /** Removed; not archived any more; the bridge refused or failed; not sent now (the bot is still busy: {@link #HUSH}). */
    private enum Outcome { REMOVED, SKIPPED, FAILED, LATER }

    /** Removes {@code guild}'s rooms if it's still archived. On the runner; never throws. */
    private Outcome remove(String guild) {
        try {
            synchronized (this) {
                if (gone.contains(guild)) return Outcome.REMOVED;
                if (servers.get().stream().noneMatch(s -> s.guild().equals(guild) && s.archived())) return Outcome.SKIPPED; // unarchived meanwhile
                if (clock.get().isBefore(hushUntil)) return Outcome.LATER;
            }
            if (!BridgeProtocol.guildId(guild)) throw new IllegalArgumentException("not a guild id");
            String reply = bot.ask("guilds unbridge " + guild);
            if (reply == null) {
                synchronized (this) {
                    hushUntil = clock.get().plus(HUSH);
                }
                throw new MatrixException(0, null, "no answer in " + PATIENCE.toSeconds() + " s");
            }
            if (!BridgeProtocol.unbridged(reply)) throw new MatrixException(0, null, reply);
            synchronized (this) {
                gone.add(guild);
                retries.remove(guild);
                Map<String, Instant> at = moments.read();
                if (at.remove(guild) != null) moments.write(at);
            }
            removed.accept(guild);
            return Outcome.REMOVED;
        } catch (Exception e) { // NOPMD: AvoidCatchingGenericException, whatever failed is tried again later
            if (e instanceof InterruptedException) Thread.currentThread().interrupt(); // NOPMD: AvoidInstanceofChecksInCatchClause, kept
            System.err.println("Discord archive: removing server " + guild + "'s rooms failed, will retry: " + e);
            synchronized (this) {
                retries.put(guild, Retry.after(retries.get(guild), clock.get()));
            }
            return Outcome.FAILED;
        } finally {
            synchronized (this) {
                busy.remove(guild);
            }
        }
    }
}
