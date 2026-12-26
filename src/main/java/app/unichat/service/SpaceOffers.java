package app.unichat.service;

import app.unichat.model.Network;
import app.unichat.support.I18n;
import app.unichat.support.Later;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * What the chat lists show of servers beyond the chats themselves, for every window of a session: the names of channels
 * you aren't in (from each server's hierarchy, asked once), the servers you're in that don't come into Unichat yet
 * (Discord's, asked again every {@link #RECHECK_MS}: they arrive one by one) and bringing one in. Each change is told to
 * {@code changed}.
 */
final class SpaceOffers {
    /** List ids of servers you could add ({@link ChatService#groupOffers}). */
    static final String OFFER_PREFIX = "offer:";
    /** Servers keep arriving: the list of those to add is asked again once it's this old. */
    static final long RECHECK_MS = 15_000;

    private final ChatService svc;
    private final Later later;
    private final Toasts toasts;
    private final Runnable changed;
    private final Map<String, String> names = new ConcurrentHashMap<>();
    private final Set<String> namesAsked = ConcurrentHashMap.newKeySet();
    private final Map<Network, List<ChatService.GroupOffer>> offers = new ConcurrentHashMap<>();
    /** The networks asked lately (or being asked): not again until {@link #RECHECK_MS} after. */
    private final Set<Network> fresh = ConcurrentHashMap.newKeySet();
    private final Set<String> adding = ConcurrentHashMap.newKeySet();
    /** Each network's "ask again" timer, kept to cancel when the session ends. */
    private final Map<Network, Runnable> rechecks = new ConcurrentHashMap<>();
    private volatile boolean stopped;
    /** Whether a list listens: the servers are asked again by themselves only then (an idle window asks nothing). */
    private final java.util.function.BooleanSupplier listened;

    SpaceOffers(ChatService svc, Later later, Toasts toasts, Runnable changed, java.util.function.BooleanSupplier listened) {
        this.svc = svc;
        this.later = later;
        this.toasts = toasts;
        this.changed = changed;
        this.listened = listened;
    }

    /** Names of channels not joined yet (room id → name), as far as they've been asked. */
    Map<String, String> names() {
        return names;
    }

    /**
     * Server {@code spaceId} is open in a window: its channels are all asked for (Discord brings them as people write in
     * them) and its hierarchy for the names of those you aren't in, once each.
     */
    void opened(String spaceId) {
        if (stopped || !namesAsked.add(spaceId)) return;
        var _ = svc.loadAllChannels(spaceId).exceptionally(e -> null);
        var _ = svc.spaceNames(spaceId).thenAccept(m -> {
            names.putAll(m);
            if (!m.isEmpty()) changed.run();
        });
    }

    /** Servers of {@code n} you could add, as last heard: asked now if not lately, empty until the bridge answers. */
    List<ChatService.GroupOffer> offers(Network n) {
        if (!stopped && fresh.add(n)) ask(n, false);
        return offers.getOrDefault(n, List.of());
    }

    /**
     * Asks {@code n}'s bridge. A window's ask is asked {@code again} after {@link #RECHECK_MS} while a list listens (an
     * idle window asks nothing), and so on while the answer still changes: once it's the same, a window's next ask does,
     * {@link #RECHECK_MS} after the last.
     */
    private void ask(Network n, boolean again) {
        var _ = svc.groupOffers(n).whenComplete((l, err) -> {
            if (stopped) return;
            boolean same = err == null && l.equals(offers.put(n, List.copyOf(l)));
            boolean settled = again && (same || err != null); // the timer then only lets a window's next ask through
            rechecks.put(n, later.after(RECHECK_MS, () -> {
                rechecks.remove(n);
                fresh.remove(n);
                if (!settled && listened.getAsBoolean() && !stopped && fresh.add(n)) ask(n, true);
            }));
            if (stopped) { // it ended as the answer came in: its stop found no timer to cancel
                Runnable cancel = rechecks.remove(n);
                if (cancel != null) cancel.run();
                return;
            }
            if (err != null) {
                System.err.println("Group offers for " + n + " failed: " + err.getClass().getSimpleName());
                return;
            }
            if (!same) changed.run();
        });
    }

    /** Servers of {@code n} you could add, as last heard, asking nothing: what a list would show, looked at. */
    List<ChatService.GroupOffer> heard(Network n) {
        return offers.getOrDefault(n, List.of());
    }

    /** The session ended: nothing more is asked of its bridges, and no timer waits. */
    void stop() {
        stopped = true;
        for (Network n : List.copyOf(rechecks.keySet())) {
            Runnable cancel = rechecks.remove(n);
            if (cancel != null) cancel.run();
        }
    }

    /** Whether server {@code offerId} is being brought in. */
    boolean adding(String offerId) {
        return adding.contains(offerId);
    }

    /**
     * Brings server {@code offerId} (one of those offered) into Unichat (a big one takes minutes: the bridge makes a room per
     * channel), saying so in {@code window}'s toasts; once at a time.
     */
    void add(String window, String offerId) {
        for (Map.Entry<Network, List<ChatService.GroupOffer>> e : offers.entrySet()) {
            for (ChatService.GroupOffer o : e.getValue()) if (o.id().equals(offerId)) add(window, e.getKey(), offerId, o.name());
        }
    }

    private void add(String window, Network n, String offerId, String name) {
        if (stopped || !adding.add(offerId)) return;
        toasts.tell(window, I18n.t("spaces.adding", name));
        changed.run();
        var _ = svc.addGroup(n, offerId).whenComplete((v, err) -> {
            adding.remove(offerId);
            if (err != null) {
                toasts.tell(window, I18n.t("spaces.addFailed", name));
            } else {
                offers.computeIfPresent(n, (k, l) -> l.stream().filter(o -> !o.id().equals(offerId)).toList());
                toasts.tell(window, I18n.t("spaces.alreadyIn", name));
            }
            changed.run();
        });
    }
}
