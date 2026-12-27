package app.unichat.server;

import app.unichat.bridge.BridgeStates;
import app.unichat.support.HttpClients;
import app.unichat.support.Storage;
import org.jspecify.annotations.Nullable;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Brings the local server back by itself: every 30 s it asks the server and each bridge whether they answer, and
 * restarts one that doesn't (a bridge hung in write() sat a day alive but deaf), one whose accounts stay
 * disconnected too long, or one that keeps dropping its connection (mautrix-discord piles up guild subscriptions
 * on every reconnect until Discord rate-limits it, which makes it reconnect again). Accounts that need a new login
 * aren't restarted: nothing but the person can fix those. Times are awake time ({@link BridgeStates#now}).
 *
 * <p>Without internet a disconnected bridge is doing nothing wrong: restarting it only made things worse (mautrix-discord
 * started offline fails once and never tries again, and every restart lengthened the wait for the next one). So those
 * restarts wait, and when the internet returns every bridge starts again at once, with a fresh connection and its catch-up.
 *
 * <p>A full disk is nobody's fault either, but it doesn't heal by itself: tuwunel and the bridges couldn't write and stayed
 * so after there was room again (2026-11-12: hours with nothing new, every process answering). Nor is the server left to
 * reach a full disk: while it's low the bridges, then tuwunel, are stopped cleanly (tuwunel's write-ahead log hit "No space
 * left on device" on 2026-11-12 and -24, and a kill after that lost writes it had answered, tuwunel issue 649); once there's
 * room tuwunel starts first, then the bridges, and one whose output said a write failed ({@link Storage#failing}) starts
 * over as soon as there's room, even if the 30 s rounds never saw the disk low.
 */
final class Watchdog {
    static final long PROBE_EVERY_MS = 30_000;
    /** Unanswered probes in a row before a restart (90 s: a busy bridge after waking isn't hung). */
    static final int PROBE_FAILURES = 3;
    /** An account disconnected this long gets its bridge restarted. */
    static final long STUCK_MS = 10 * 60_000;
    /** This many disconnections within {@link #FLAP_WINDOW_MS} also mean a restart. */
    static final int FLAPS = 5;
    static final long FLAP_WINDOW_MS = 10 * 60_000;
    /** Wait after a restart before another one; doubles for each restart in a row, up to an hour. */
    static final long COOLDOWN_MS = 5 * 60_000;
    static final long MAX_COOLDOWN_MS = 60 * 60_000;
    static final String HOMESERVER = LocalServer.HOMESERVER;
    /**
     * After the computer's network changed (the phone's hotspot to the Wi-Fi), a bridge still reconnecting this long
     * after the change starts over: its connections were on the old network, and mautrix-discord's own reconnecting
     * waits up to 10 min.
     */
    static final long NETWORK_GRACE_MS = 30_000;
    /** How long after a change of network a bridge still reconnecting is taken as hit by it. */
    static final long NETWORK_WINDOW_MS = 5 * 60_000;
    /** A bridge started over for a change of network isn't again for this long: a flapping Wi-Fi changes every minute. */
    static final long NETWORK_MIN_GAP_MS = COOLDOWN_MS;

    /** Sessions a restart can cost (MetaSessions), and bringing back the ones already lost. */
    interface SessionKeeper {
        /** A bridge that's only restarted for its own troubles, not just because the internet returned. */
        boolean fragile(String bridge);

        boolean safeToRestart(String bridge);

        void tick(boolean online, long now);
    }

    private static final SessionKeeper NO_KEEPER = new SessionKeeper() {
        @Override public boolean fragile(String bridge) { return false; }
        @Override public boolean safeToRestart(String bridge) { return true; }
        @Override public void tick(boolean online, long now) { /* not needed here */ }
    };

    /** What's known about one process. {@code troubledSince}: -1 when every account is fine. */
    record Health(int probeFailures, long troubledSince, int drops) {}

    /** Why to restart, or null to leave it alone. */
    static @Nullable String reason(Health h, long now) {
        if (h.probeFailures() >= PROBE_FAILURES) return "not responding";
        if (h.drops() >= FLAPS) return h.drops() + " disconnections in 10 min";
        if (h.troubledSince() >= 0 && now - h.troubledSince() >= STUCK_MS) return "disconnected for over 10 min";
        return null;
    }

    /** {@link #reason(Health, long)} knowing whether there's internet: without it, only a hung process counts. */
    static @Nullable String reason(Health h, long now, boolean online) {
        return online || h.probeFailures() >= PROBE_FAILURES ? reason(h, now) : null;
    }

    /** Wait after the {@code restartsInARow}-th restart in a row. */
    static long cooldown(int restartsInARow) {
        return Math.min(MAX_COOLDOWN_MS, COOLDOWN_MS << Math.min(Math.max(0, restartsInARow - 1), 8));
    }

    private final Map<String, Integer> ports;
    private final Supplier<Iterable<String>> running;
    private final BridgeStates states;
    private final BiConsumer<String, String> restart;
    private final Consumer<List<String>> pause;
    /** Held by a round, so {@link #stop} returns only once the round in progress is over. */
    private final ReentrantLock rounds = new ReentrantLock();
    /** At most this long {@link #stop} waits for a round in progress, which may be waiting for a lock its caller holds. */
    static final Duration ROUND_WAIT = Duration.ofSeconds(5);
    private volatile Duration roundWait = ROUND_WAIT;
    private final BooleanSupplier internet;
    private final SessionKeeper keeper;
    private final Storage storage;
    private boolean wasOnline = true;
    /** This computer's addresses: a change is a change of network ({@link Internet#addresses}); tests set theirs. */
    private Supplier<Set<String>> addresses = Set::of;
    private @Nullable Set<String> lastAddresses;
    private long networkChangedAt = -1;
    /** Awake time, in milliseconds ({@link BridgeStates#now}); tests set theirs. */
    private java.util.function.LongSupplier clock = BridgeStates::now;
    private boolean wasLow;
    /** The server is stopped for the disk ({@link Storage#serverStopped}). */
    private volatile boolean holding;
    /** Stopped: a round still going (its wait for it ran out) holds nothing for the disk after it. */
    private volatile boolean stopped;
    private final Map<String, Integer> failures = new HashMap<>();
    private final Map<String, Long> lastRestart = new HashMap<>();
    private final Map<String, Integer> inARow = new HashMap<>();
    private final HttpClient http = HttpClients.Kind.LOCAL.client();
    private @Nullable ScheduledExecutorService timer;

    /**
     * @param ports   process name → port it answers HTTP on ("tuwunel" and every bridge)
     * @param running names of the processes that should be up now
     * @param restart (name, reason) kills and restarts a process
     * @param internet whether this computer reaches the internet now
     */
    Watchdog(Map<String, Integer> ports, Supplier<Iterable<String>> running, BridgeStates states,
             BiConsumer<String, String> restart, BooleanSupplier internet) {
        this(ports, running, states, restart, names -> { }, internet, NO_KEEPER, Storage.SHARED);
    }

    Watchdog(Map<String, Integer> ports, Supplier<Iterable<String>> running, BridgeStates states,
             BiConsumer<String, String> restart, Consumer<List<String>> pause, BooleanSupplier internet, Storage storage) {
        this(ports, running, states, restart, pause, internet, NO_KEEPER, storage);
    }

    Watchdog(Map<String, Integer> ports, Supplier<Iterable<String>> running, BridgeStates states,
             BiConsumer<String, String> restart, BooleanSupplier internet, SessionKeeper keeper) {
        this(ports, running, states, restart, names -> { }, internet, keeper, Storage.SHARED);
    }

    /**
     * @param pause stops these processes cleanly (the bridges, then the homeserver) and keeps them stopped until
     *              {@code restart}; returns once they're gone
     */
    Watchdog(Map<String, Integer> ports, Supplier<Iterable<String>> running, BridgeStates states, BiConsumer<String, String> restart,
             Consumer<List<String>> pause, BooleanSupplier internet, SessionKeeper keeper, Storage storage) {
        this.storage = storage;
        this.ports = ports;
        this.running = running;
        this.states = states;
        this.restart = restart;
        this.pause = pause;
        this.internet = internet;
        this.keeper = keeper;
    }

    void addresses(Supplier<Set<String>> a) { this.addresses = a; }

    /** The computer's addresses as this watchdog reads them (the wiring's test). */
    Set<String> addressesNow() { return addresses.get(); }

    void clock(java.util.function.LongSupplier c) { this.clock = c; }

    synchronized void start() {
        if (timer != null) return;
        stopped = false;
        timer = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "watchdog");
            t.setDaemon(true);
            return t;
        });
        var _ = timer.scheduleWithFixedDelay(this::check, PROBE_EVERY_MS, PROBE_EVERY_MS, TimeUnit.MILLISECONDS);
    }

    /**
     * No more rounds, and returns once the one in progress is over (the shutdown hook stops the processes next: a round
     * restarting one meanwhile would leave it running). The server held for the disk is no longer said to be.
     */
    void stop() {
        cancel();
        // Not holding this watchdog: the shutdown hook stops it too, and must not wait for a quit that waits here.
        boolean over = false;
        try {
            over = rounds.tryLock(roundWait.toMillis(), TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        try {
            if (!over) System.err.println("Watchdog: stopped with a round still going (it waits for something)");
            if (holding) storage.serverStopped(false);
            holding = false;
        } finally {
            if (over) rounds.unlock();
        }
    }

    /** No more rounds, without waiting for one in progress: safe while holding any lock. */
    void cancel() {
        stopped = true;
        synchronized (this) {
            if (timer != null) timer.shutdownNow();
            timer = null;
        }
    }

    boolean started() {
        synchronized (this) {
            return timer != null;
        }
    }

    /** Tests: how long {@link #stop} waits for a round in progress. */
    void waitForARoundAtMost(Duration wait) {
        roundWait = wait;
    }

    /** What one round of checks knows of the computer. */
    private record Round(long now, boolean online, boolean internetBack, boolean low, boolean roomBack, Set<String> failing) {}

    /** Why to restart {@code name} this round. */
    private static @Nullable String why(String name, Health h, Round r) {
        if (r.failing().contains(name)) return "it couldn't write to the disk";
        return reason(h, r.now(), r.online());
    }

    void check() {
        rounds.lock();
        try {
            round();
        } finally {
            rounds.unlock();
        }
    }

    private void round() {
        try {
            long now = clock.getAsLong();
            boolean online = internet.getAsBoolean();
            Set<String> here = addresses.get();
            // No address at all is no network to compare (between two, or the interfaces unreadable): it's skipped.
            if (!here.isEmpty()) {
                if (lastAddresses != null && !here.equals(lastAddresses)) networkChangedAt = now;
                lastAddresses = here;
            }
            storage.check();
            Round round = new Round(now, online, online && !wasOnline, storage.low(), !storage.low() && wasLow, storage.failing());
            wasOnline = online;
            wasLow = round.low();
            List<String> names = homeserverFirst(running.get());
            if (round.low()) {
                if (stopped) return;
                hold(names);
            } else {
                if (holding) storage.serverStopped(false); // started again below, the homeserver first
                holding = false;
                for (String name : names) checkProcess(name, Objects.requireNonNull(ports.get(name)), round);
                // Not while held: bringing a session back starts its bridge again.
                keeper.tick(online, now);
            }
            states.tick();
        } catch (InterruptedException e) {
            // Stopping: an unanswered probe now says nothing about the process, so nothing is restarted.
            Thread.currentThread().interrupt();
        } catch (Throwable t) {
            // The watchdog itself must never stop.
            System.err.println("Watchdog check failed: " + t);
        }
    }

    /** The processes with a port, the homeserver first (the bridges need it up), then the others as given. */
    private List<String> homeserverFirst(Iterable<String> given) {
        List<String> out = new ArrayList<>();
        for (String name : given) {
            if (!ports.containsKey(name) || out.contains(name)) continue;
            if (name.equals(HOMESERVER)) {
                out.addFirst(name);
            } else {
                out.add(name);
            }
        }
        return out;
    }

    /**
     * The disk is low: the server is stopped cleanly (the bridges, then the homeserver) before a write of theirs fails, and
     * not probed (they don't answer on purpose). Asked every round, as one may have been started meanwhile; a stopped one
     * is left as it is. What reaches a network meanwhile comes later, through each bridge's catch-up.
     */
    private void hold(List<String> names) {
        for (String name : names) failures.put(name, 0);
        if (stopped) return;
        if (!holding) {
            System.err.println("Watchdog: stopping the server (" + (storage.free() >> 20) + " MB free on the disk)");
            holding = true;
            storage.serverStopped(true);
        }
        pause.accept(names);
    }

    /**
     * Things that happen once (the internet, the network or room on the disk back): no waiting after the last restart.
     * Never the homeserver but for room back. While the disk is low the rounds don't get here at all (they hold the
     * server); the low and held checks only keep a change of network from counting if that ever changes.
     */
    private @Nullable String once(String name, Health h, @Nullable Long last, Round round) {
        if (round.roomBack()) return "the disk has room again";
        if (name.equals(HOMESERVER) || keeper.fragile(name) || round.low() || holding) return null;
        if (round.internetBack()) return "internet is back";
        return round.online() && hitByTheNetworkChange(h, last, round.now()) ? "the network changed" : null;
    }

    /**
     * Still reconnecting a while after the network changed (the grace counts from the change), and not started over
     * since, nor within the gap for this. A move on IPv6 alone, or to a network handing out the same address, goes
     * unnoticed ({@link Internet#addresses}); the other rounds still catch it.
     */
    private boolean hitByTheNetworkChange(Health h, @Nullable Long last, long now) {
        long changed = networkChangedAt;
        return changed >= 0 && now - changed >= NETWORK_GRACE_MS && now - changed <= NETWORK_WINDOW_MS
                && h.troubledSince() >= 0 && (last == null || (last < changed && now - last >= NETWORK_MIN_GAP_MS));
    }

    /** One process this round: probed, and started over when it should be. */
    private void checkProcess(String name, int port, Round round) throws InterruptedException {
        long now = round.now();
        int f = HttpProbe.answers(http, port, Duration.ofSeconds(10), HttpProbe.Up.ALIVE) ? 0 : failures.getOrDefault(name, 0) + 1;
        failures.put(name, f);
        boolean bridge = !name.equals(HOMESERVER);
        Health h = bridge ? new Health(f, states.troubledSince(name), states.dropsWithin(name, FLAP_WINDOW_MS, now))
                : new Health(f, -1, 0);
        Long last = lastRestart.get(name);
        String once = once(name, h, last, round);
        String why = once != null ? once : why(name, h, round);
        int row = inARow.getOrDefault(name, 0);
        // Once, or a long quiet run since the last restart: the next one starts with a short wait again.
        if (once != null || (last != null && why == null && now - last > MAX_COOLDOWN_MS)) {
            row = 0;
            inARow.put(name, row);
        }
        if (once == null && (why == null || (last != null && now - last < cooldown(row)))) return;
        // A hung process can't lose more than it has; anything else waits until a restart can't cost its session.
        if (h.probeFailures() < PROBE_FAILURES && !keeper.safeToRestart(name)) return;
        System.err.println("Watchdog: restarting " + name + " (" + why + ")");
        lastRestart.put(name, now);
        inARow.put(name, row + 1);
        failures.put(name, 0);
        if (bridge) states.restarting(name, now);
        storage.startedOver(name);
        restart.accept(name, why);
    }
}
