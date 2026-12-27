package app.unichat.service.picks;

import app.unichat.api.Picks;
import app.unichat.model.StickerPack;
import app.unichat.service.StickerSets;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.LongSupplier;

/**
 * A session's sticker sets (Telegram's, through its bridge): one's own, then any opened from one of its stickers. A set
 * is asked of the core's keeper each time it opens (which answers the copy it keeps at once); one the core says changed
 * is dropped and asked again. For searching every set is brought, one after another (each is Telegram asked sticker by
 * sticker, so never all at once); one that couldn't be brought is tried again after a minute (the bridge may not have
 * been ready), and an empty list of one's own (no Telegram yet) is asked again after a minute too.
 */
final class StickerShelf {
    /** How long a failure or an empty list stands before asking again. */
    static final long ASK_AGAIN_MS = 60_000;
    /** The most sets opened from stickers kept listed (a stranger's chat can carry any number): the oldest goes. */
    static final int MOST_OPENED = 50;

    private final StickerSets svc;
    private final LongSupplier clock;
    private final Runnable changed;
    /** All guarded by this. */
    private @Nullable List<StickerPack.Ref> yours;
    private long askedAt;
    private boolean asking;
    private final List<StickerPack.Ref> others = new ArrayList<>();
    private final Map<String, StickerPack> packs = new HashMap<>();
    private final Set<String> loading = new HashSet<>();
    private final Set<String> changedWhileAsked = new HashSet<>();
    private final Map<String, Long> failed = new HashMap<>();
    private boolean bringingAll;

    StickerShelf(StickerSets svc, LongSupplier clock, Runnable changed) {
        this.svc = svc;
        this.clock = clock;
        this.changed = changed;
    }

    /** The sets listed, as the tab shows them: those opened from a sticker first, then one's own. */
    List<Picks.StickerSet> sets() {
        askForYours();
        List<Picks.StickerSet> out = new ArrayList<>();
        synchronized (this) {
            for (StickerPack.Ref r : listed()) {
                StickerPack p = packs.get(r.url());
                out.add(set(r.url(), p != null ? p.title() : r.title(), p, loading.contains(r.url()), p == null && failed.containsKey(r.url())));
            }
        }
        return List.copyOf(out);
    }

    /** A set as the tab shows it, each sticker said as one of the set. */
    static Picks.StickerSet set(String url, String title, @Nullable StickerPack p, boolean loading, boolean failed) {
        List<Picks.Sticker> stickers = new ArrayList<>();
        if (p != null) for (var i : p.stickers()) stickers.add(new Picks.Sticker(i, StickerFinder.says("library.stickerInSet", i, title)));
        return new Picks.StickerSet(url, title, p != null, loading, failed, List.copyOf(stickers));
    }

    private List<StickerPack.Ref> listed() {
        List<StickerPack.Ref> shown = new ArrayList<>(others);
        if (yours != null) for (StickerPack.Ref r : yours) if (shown.stream().noneMatch(s -> s.url().equals(r.url()))) shown.add(r);
        return shown;
    }

    /** How many sets' answers (brought or failed) are kept. */
    synchronized int held() {
        return packs.size() + failed.size();
    }

    /** The sets brought so far: one's own first, then others opened. */
    synchronized List<StickerPack> loaded() {
        List<StickerPack> out = new ArrayList<>();
        List<StickerPack.Ref> refs = new ArrayList<>(yours == null ? List.of() : yours);
        refs.addAll(others);
        for (StickerPack.Ref r : refs) {
            StickerPack p = packs.get(r.url());
            if (p != null && !out.contains(p)) out.add(p);
        }
        return out;
    }

    /** Opens {@code url}'s set: listed if it isn't one's own, then asked for. */
    void open(String url) {
        if (!StickerPack.isLink(url)) return;
        synchronized (this) {
            failed.remove(url);
            boolean yoursHasIt = yours != null && yours.stream().anyMatch(r -> r.url().equals(url));
            if (!yoursHasIt && others.stream().noneMatch(r -> r.url().equals(url))) {
                others.add(0, new StickerPack.Ref(url.substring(url.lastIndexOf('/') + 1), url));
                while (others.size() > MOST_OPENED) {
                    String gone = others.removeLast().url();
                    packs.remove(gone); // with what was brought of it
                    failed.remove(gone);
                }
            }
        }
        load(url, () -> { });
        changed.run();
    }

    /** The core says {@code url}'s set changed: its answer goes, and it's asked again as it shows. */
    void changed(String url) {
        boolean dropped;
        synchronized (this) {
            if (loading.contains(url)) changedWhileAsked.add(url);
            dropped = packs.remove(url) != null;
        }
        if (dropped) changed.run();
    }

    /** Brings every set listed not here yet, one after another; each tells as it comes. */
    void loadAll() {
        askForYours();
        String next;
        synchronized (this) {
            if (bringingAll) return;
            next = missing();
            if (next == null) return;
            bringingAll = true;
        }
        load(next, () -> {
            synchronized (this) {
                bringingAll = false;
            }
            loadAll();
        });
    }

    private @Nullable String missing() {
        long now = clock.getAsLong();
        for (StickerPack.Ref r : listed()) {
            Long at = failed.get(r.url());
            if (!packs.containsKey(r.url()) && !loading.contains(r.url()) && (at == null || now - at >= ASK_AGAIN_MS)) return r.url();
        }
        return null;
    }

    private void load(String url, Runnable then) {
        synchronized (this) {
            if (!loading.add(url)) {
                then.run();
                return;
            }
        }
        var _ = svc.stickerPack(url).whenComplete((p, err) -> {
            boolean again;
            synchronized (this) {
                loading.remove(url);
                again = changedWhileAsked.remove(url);
                boolean stillListed = listed().stream().anyMatch(r -> r.url().equals(url)); // else let go for room meanwhile
                if (!again && stillListed) {
                    if (err != null || p == null) {
                        failed.put(url, clock.getAsLong());
                    } else {
                        failed.remove(url);
                        packs.put(url, p);
                    }
                }
            }
            if (again) {
                load(url, then);
                return;
            }
            if (err != null) System.err.println("Sticker set not fetched: " + err);
            changed.run();
            then.run();
        });
    }

    private void askForYours() {
        synchronized (this) {
            if (asking || (yours != null && (!yours.isEmpty() || clock.getAsLong() - askedAt < ASK_AGAIN_MS))) return;
            asking = true;
        }
        var _ = svc.stickerPacks().whenComplete((l, err) -> {
            if (err != null) System.err.println("Sticker sets not listed: " + err);
            boolean some = l != null && !l.isEmpty();
            synchronized (this) {
                asking = false;
                askedAt = clock.getAsLong();
                yours = l == null ? List.of() : List.copyOf(l);
            }
            if (some) changed.run();
        });
    }
}
