package app.unichat.server;

import app.unichat.bridge.BridgeStates;
import app.unichat.support.Storage;
import org.jspecify.annotations.Nullable;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;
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
 * so after there was room again (2026-11-12: hours with nothing new, every process answering). While the disk is low only
 * a hung process is restarted; once there's room every process starts over, the server too, and one whose output said
 * a write failed ({@link Storage#failing}) starts over as soon as there's room, even if the 30 s rounds never saw the disk low.
 * The homeserver isn't left to reach a full disk: while it's low tuwunel is stopped cleanly (its write-ahead log hit "No
 * space left on device" on 2026-11-12 and -24, and a kill after that lost writes it had answered, tuwunel issue 649), and
 * it starts again with the rest once there's room.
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
    static final String HOMESERVER = "tuwunel";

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
    private final BiConsumer<String, String> pause;
    private final BooleanSupplier internet;
    private final SessionKeeper keeper;
    private final Storage storage;
    private boolean wasOnline = true;
    private boolean wasLow;
    /** The homeserver is stopped for the disk ({@link Storage#serverStopped}). */
    private boolean holding;
    private final Map<String, Integer> failures = new HashMap<>();
    private final Map<String, Long> lastRestart = new HashMap<>();
    private final Map<String, Integer> inARow = new HashMap<>();
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    private @Nullable ScheduledExecutorService timer;

    /**
     * @param ports   process name → port it answers HTTP on ("tuwunel" and every bridge)
     * @param running names of the processes that should be up now
     * @param restart (name, reason) kills and restarts a process
     * @param internet whether this computer reaches the internet now
     */
    Watchdog(Map<String, Integer> ports, Supplier<Iterable<String>> running, BridgeStates states,
             BiConsumer<String, String> restart, BooleanSupplier internet) {
        this(ports, running, states, restart, (name, why) -> { }, internet, NO_KEEPER, Storage.SHARED);
    }

    Watchdog(Map<String, Integer> ports, Supplier<Iterable<String>> running, BridgeStates states,
             BiConsumer<String, String> restart, BiConsumer<String, String> pause, BooleanSupplier internet, Storage storage) {
        this(ports, running, states, restart, pause, internet, NO_KEEPER, storage);
    }

    Watchdog(Map<String, Integer> ports, Supplier<Iterable<String>> running, BridgeStates states,
             BiConsumer<String, String> restart, BooleanSupplier internet, SessionKeeper keeper) {
        this(ports, running, states, restart, (name, why) -> { }, internet, keeper, Storage.SHARED);
    }

    /** @param pause (name, reason) stops the homeserver cleanly and keeps it stopped until {@code restart} */
    Watchdog(Map<String, Integer> ports, Supplier<Iterable<String>> running, BridgeStates states, BiConsumer<String, String> restart,
             BiConsumer<String, String> pause, BooleanSupplier internet, SessionKeeper keeper, Storage storage) {
        this.storage = storage;
        this.ports = ports;
        this.running = running;
        this.states = states;
        this.restart = restart;
        this.pause = pause;
        this.internet = internet;
        this.keeper = keeper;
    }

    synchronized void start() {
        if (timer != null) return;
        timer = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "watchdog");
            t.setDaemon(true);
            return t;
        });
        var _ = timer.scheduleWithFixedDelay(this::check, PROBE_EVERY_MS, PROBE_EVERY_MS, TimeUnit.MILLISECONDS);
    }

    synchronized void stop() {
        if (timer != null) timer.shutdownNow();
        timer = null;
    }

    /** What one round of checks knows of the computer. */
    private record Round(long now, boolean online, boolean internetBack, boolean low, boolean roomBack, Set<String> failing) {}

    /** Why to restart {@code name} this round: with the disk low only a hung one, as a restart can't help the rest. */
    private static @Nullable String why(String name, Health h, Round r) {
        if (r.low()) return h.probeFailures() >= PROBE_FAILURES ? reason(h, r.now(), r.online()) : null;
        if (r.failing().contains(name)) return "it couldn't write to the disk";
        return reason(h, r.now(), r.online());
    }

    void check() {
        try {
            long now = BridgeStates.now();
            boolean online = internet.getAsBoolean();
            storage.check();
            Round round = new Round(now, online, online && !wasOnline, storage.low(), !storage.low() && wasLow, storage.failing());
            wasOnline = online;
            wasLow = round.low();
            if (!round.low() && holding) {
                holding = false;
                storage.serverStopped(false); // started again below, with the rest ("the disk has room again")
            }
            for (String name : running.get()) {
                Integer port = ports.get(name);
                if (port == null) continue;
                if (round.low() && name.equals(HOMESERVER)) {
                    holdHomeserver();
                } else {
                    checkProcess(name, port, round);
                }
            }
            keeper.tick(online, now);
            states.tick();
        } catch (InterruptedException e) {
            // Stopping: an unanswered probe now says nothing about the process, so nothing is restarted.
            Thread.currentThread().interrupt();
        } catch (Throwable t) {
            // The watchdog itself must never stop.
            System.err.println("Watchdog check failed: " + t);
        }
    }

    /**
     * The disk is low: the homeserver is stopped cleanly before a write of its fails, and not probed (it doesn't answer on
     * purpose). Asked every round, as it may have been started meanwhile (a sign-in restarts it); a stopped one is left as it is.
     */
    private void holdHomeserver() {
        failures.put(HOMESERVER, 0);
        if (!holding) {
            System.err.println("Watchdog: stopping " + HOMESERVER + " (" + (storage.free() >> 20) + " MB free on the disk)");
            holding = true;
            storage.serverStopped(true);
        }
        pause.accept(HOMESERVER, "the disk is nearly full");
    }

    /** One process this round: probed, and started over when it should be. */
    private void checkProcess(String name, int port, Round round) throws InterruptedException {
        long now = round.now();
        int f = HttpProbe.answers(http, port, Duration.ofSeconds(10), HttpProbe.Up.ALIVE) ? 0 : failures.getOrDefault(name, 0) + 1;
        failures.put(name, f);
        boolean bridge = !name.equals(HOMESERVER);
        Health h = bridge ? new Health(f, states.troubledSince(name), states.dropsWithin(name, FLAP_WINDOW_MS, now))
                : new Health(f, -1, 0);
        // Things that happen once (the internet or room on the disk back): no waiting after the last restart.
        String once = round.roomBack() ? "the disk has room again"
                : round.internetBack() && bridge && !keeper.fragile(name) ? "internet is back" : null;
        String why = once != null ? once : why(name, h, round);
        Long last = lastRestart.get(name);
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
