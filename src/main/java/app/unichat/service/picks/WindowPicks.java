package app.unichat.service.picks;

import app.unichat.api.Core;
import app.unichat.api.Picks;
import app.unichat.model.Chat;
import app.unichat.model.Gif;
import app.unichat.model.MediaLibrary;
import app.unichat.model.RoomFeatures;
import app.unichat.model.StickerPack;
import app.unichat.service.CantSend;
import app.unichat.support.I18n;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.jspecify.annotations.Nullable;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

/** One window's {@link Picks}: its GIF search and what it's told are its own; the library and the sets are the session's. */
final class WindowPicks implements Picks {
    /** The pause after the last change of the GIF search before the providers are asked. */
    static final long GIF_PAUSE_MS = 450;
    /** How long GIF results stand for the same search (trending changes, so not for ever). */
    static final long GIF_RESULTS_MS = 10 * 60_000;
    /** How many GIFs a search asks for. */
    static final int GIF_LIMIT = 24;
    private static final Set<String> EMOJI = new HashSet<>();

    static {
        for (String e : EmojiList.all()) EMOJI.add(StickerFinder.plain(e));
    }

    private final Picking session;
    private final String window;
    private volatile @Nullable Runnable listener;
    /** The GIF search: what's asked, which ask is the latest, and what was found for what, when. Guarded by this. */
    private String gifQuery = "";
    private int gifAsk;
    private boolean gifSearching;
    private @Nullable String gifsFor;
    private long gifsAt;
    private List<Gif> gifsFound = List.of();
    private @Nullable EmojiSearch names;
    private String namesLanguage = "";
    private final EmojiSections emojiLists = new EmojiSections(this, this::emoji);
    /** The sets open in this window's Stickers tab. */
    private final Set<String> openSets = java.util.concurrent.ConcurrentHashMap.newKeySet();
    private final MediaTabs tabs;

    WindowPicks(Picking session, String window) {
        this.session = session;
        this.window = window;
        this.tabs = new MediaTabs(this, openSets::contains, url -> app.unichat.service.KeptCopies.has(session.svc(), url));
    }

    private synchronized EmojiSearch names() {
        String language = I18n.locale().getLanguage();
        EmojiSearch n = names;
        if (n == null || !language.equals(namesLanguage)) {
            n = EmojiSearch.forLanguage(language);
            names = n;
            namesLanguage = language;
        }
        return n;
    }

    @Override
    public List<Group> groups() {
        List<Group> out = new ArrayList<>();
        EmojiList.groups().forEach((key, emoji) -> out.add(new Group(I18n.t(key), emoji)));
        return List.copyOf(out);
    }

    @Override public List<String> findEmoji(String query) { return names().find(query, EmojiList.all()); }

    @Override
    public List<EmojiSection> emojiSections(EmojiMode mode, String query, boolean catchUp) {
        return emojiLists.of(mode, query, catchUp);
    }

    @Override public MediaTab stickerTab(@Nullable String chatId, String query) { return tabs.stickers(chatId, query); }

    @Override public MediaTab gifTab(@Nullable String chatId, String query) { return tabs.gifs(chatId, query); }

    @Override public MediaTab favoritesTab(@Nullable String chatId) { return tabs.favorites(chatId); }

    @Override public app.unichat.model.Message media(MediaLibrary.Item item) { return app.unichat.service.MediaStandIns.library(item); }

    @Override
    public Emoji emoji(String glyph) {
        String name = names().name(glyph);
        return new Emoji(glyph, I18n.t("emoji.named", name == null ? glyph : name));
    }

    @Override public List<String> quickReactions(int count) { return session.library().mostReacted(count, EmojiList.QUICK); }

    @Override public List<String> reactedMost(int count) { return session.library().mostReacted(count, List.of()); }

    @Override public void reacted(String emoji) { if (isEmoji(emoji)) session.library().reacted(emoji); }

    /** The most favourites of a kind kept: past it, one more is refused, said. */
    static final int MOST_FAVORITES = 200;
    /** The most of a sticker's or GIF's info kept with it (its size, its set, its emoji). */
    static final int MOST_INFO = 8 * 1024;

    /** Whether {@code e} is one emoji of the list, maybe with a skin tone: nothing else is counted as a reaction. */
    static boolean isEmoji(@Nullable String e) {
        if (e == null) return false;
        String plain = StickerFinder.plain(e);
        return EMOJI.contains(plain) || EMOJI.contains(plain.replaceAll("[\\x{1F3FB}-\\x{1F3FF}]", ""));
    }

    /**
     * {@code given} as the library may keep it, or null: an emoji of the list, a sticker on the server ({@code mxc://}),
     * a GIF there or one a provider gave the core (then the core's own, {@link #own}), with no more info than a sticker
     * carries and never a stranger's mark ({@link #unmarked}). A window hands what it likes.
     */
    private MediaLibrary.@Nullable Item kept(MediaLibrary.Item given) {
        MediaLibrary.Item item = unmarked(given);
        String url = item.url();
        MediaLibrary.Item kept = switch (item.kind()) {
            case EMOJI -> isEmoji(url) ? item : null;
            case STICKER -> url.startsWith("mxc://") ? item : null;
            case GIF -> url.startsWith("mxc://") ? item : own(item); // a provider's: as the core found it, not as handed
        };
        if (kept == null || url.length() > 2048) return null;
        com.fasterxml.jackson.databind.JsonNode info = kept.info();
        return info == null || info.toString().length() <= MOST_INFO ? kept : null;
    }

    /** {@code item} as the library keeps it: a mark naming another sticker ({@link MediaLibrary#ORIGINAL}) is a stranger's. */
    static MediaLibrary.Item unmarked(MediaLibrary.Item item) {
        if (!(item.info() instanceof ObjectNode o) || !o.has(MediaLibrary.ORIGINAL)) return item;
        return new MediaLibrary.Item(item.kind(), item.url(), item.mime(), item.width(), item.height(), o.deepCopy().without(MediaLibrary.ORIGINAL));
    }

    @Override public List<MediaLibrary.Item> favorites(MediaLibrary.Kind kind) { return session.library().favorites(kind); }

    @Override public List<MediaLibrary.Item> recents(MediaLibrary.Kind kind) { return session.library().recents(kind); }

    @Override public boolean isFavorite(MediaLibrary.Item item) { return session.library().isFavorite(item); }

    @Override
    public boolean toggleFavorite(MediaLibrary.Item item) {
        MediaLibrary library = session.library();
        String what = I18n.t("library.kind." + item.kind().name().toLowerCase(java.util.Locale.ROOT));
        if (library.isFavorite(item)) { // taking one away always goes
            boolean now = library.toggleFavorite(item);
            say(I18n.t(now ? "library.added" : "library.removed", what));
            return now;
        }
        MediaLibrary.Item kept = kept(item);
        if (kept == null) {
            say(I18n.t("library.notKept", what));
            return false;
        }
        if (library.favorites(item.kind()).size() >= MOST_FAVORITES) {
            say(I18n.t("library.favoritesFull", MOST_FAVORITES));
            return false;
        }
        boolean now = library.toggleFavorite(kept);
        say(I18n.t(now ? "library.added" : "library.removed", what));
        return now;
    }

    @Override
    public List<ItemChoice> menu(MediaLibrary.Item item, @Nullable String chatId) {
        return ItemMenus.menu(this, session.library(), item, chatId);
    }

    @Override public CompletableFuture<Void> act(MediaLibrary.Item item, Act act) { return ItemMenus.act(this, session.library(), item, act); }

    @Override public Viewer viewer(MediaLibrary.Item item) { return ItemMenus.viewer(item); }

    @Override
    public void used(MediaLibrary.Item item) {
        MediaLibrary.Item kept = kept(item);
        if (kept != null) session.library().addRecent(kept);
    }

    @Override
    public void seen(MediaLibrary.Item item) {
        MediaLibrary.Item kept = kept(item);
        if (kept != null) session.library().rememberSeen(kept);
    }

    @Override
    public boolean takes(@Nullable String chatId, MediaLibrary.Kind kind) {
        Chat c = chatId == null ? null : session.svc().chat(chatId);
        if (c == null) return true;
        return switch (kind) {
            case STICKER -> c.features().accepts(RoomFeatures.STICKER);
            case GIF -> c.features().accepts(RoomFeatures.GIF);
            case EMOJI -> true;
        };
    }

    @Override public List<StickerSet> sets() { return session.shelf().sets(); }

    @Override
    public void openSet(String url) {
        openSets.add(url);
        session.shelf().open(url);
    }

    @Override public void closeSet(String url) { openSets.remove(url); }

    /** Where stickers are looked for, in order: favourites, recents, then every set (those not here yet are brought). */
    private List<List<MediaLibrary.Item>> sources() {
        session.shelf().loadAll();
        List<MediaLibrary.Item> fromSets = new ArrayList<>();
        for (StickerPack p : session.shelf().loaded()) fromSets.addAll(p.stickers());
        return List.of(favorites(MediaLibrary.Kind.STICKER), recents(MediaLibrary.Kind.STICKER), fromSets);
    }

    @Override
    public Found findStickers(String query) {
        List<MediaLibrary.Item> hits = StickerFinder.find(StickerFinder.wanted(query, names(), EmojiList.all()), sources());
        List<StickerSet> named = new ArrayList<>();
        for (StickerPack p : StickerFinder.setsNamed(query, session.shelf().loaded())) {
            named.add(StickerShelf.set(p.url(), p.title(), new StickerPack(p.title(), p.url(),
                    p.stickers().subList(0, Math.min(MOST_FOUND, p.stickers().size()))), false, false));
        }
        String notice = hits.isEmpty() && named.isEmpty() ? I18n.t("sticker.searchNone", query.strip())
                : hits.size() > MOST_FOUND ? I18n.t("sticker.searchMore", MOST_FOUND, hits.size()) : "";
        return new Found(notice, said(hits.subList(0, Math.min(MOST_FOUND, hits.size())), "library.stickerFound"), List.copyOf(named));
    }

    /** {@code items}, each said by {@code key} with its emoji. */
    private static List<Sticker> said(List<MediaLibrary.Item> items, String key) {
        List<Sticker> out = new ArrayList<>();
        for (MediaLibrary.Item i : items) out.add(new Sticker(i, StickerFinder.says(key, i)));
        return List.copyOf(out);
    }

    /** The one emoji {@code text} is, or null when it's anything else (more emoji, a word, nothing). */
    static @Nullable String oneEmoji(@Nullable String text) {
        String t = StickerFinder.plain(text == null ? "" : text);
        return EMOJI.contains(t) ? t : null;
    }

    @Override
    public Suggested suggestions(String chatId, String text) {
        if (!Core.preferences().suggestStickers()) return Suggested.NONE;
        String emoji = oneEmoji(text);
        if (emoji == null || editing(chatId)) return Suggested.NONE;
        List<MediaLibrary.Item> found = StickerFinder.find(Set.of(emoji), sources());
        if (found.isEmpty()) return Suggested.NONE;
        List<Sticker> offered = said(found.subList(0, Math.min(MOST_SUGGESTED, found.size())), "library.stickerSuggested");
        return new Suggested(emoji, I18n.t("sticker.suggestions", emoji), offered, tabs.said(chatId, offered));
    }

    private boolean editing(String chatId) {
        return session.editing(window, chatId);
    }

    @Override
    public CompletableFuture<Void> sendSticker(String chatId, MediaLibrary.Item item) {
        if (!takes(chatId, MediaLibrary.Kind.STICKER)) {
            say(I18n.t("library.stickerNotAccepted"));
            return CompletableFuture.completedFuture(null);
        }
        MediaLibrary.Item sticker = item.kind() == MediaLibrary.Kind.STICKER ? kept(item) : null;
        if (sticker == null) { // the person's own event carries what's given
            say(I18n.t("sticker.sendFailed"));
            return CompletableFuture.completedFuture(null);
        }
        return session.svc().sendSticker(chatId, sticker, session.takeReply(window, chatId)).handle((v, err) -> {
            if (err != null) say(I18n.t("sticker.sendFailed"));
            else session.library().addRecent(sticker);
            return null;
        });
    }

    @Override public void rebuildFavorites() { session.rebuild(window); }

    @Override
    public void searchGifs(String query) {
        int ask;
        synchronized (this) {
            gifQuery = query.strip();
            ask = ++gifAsk;
        }
        session.later().after(GIF_PAUSE_MS, () -> search(ask));
    }

    /** The search {@code ask} once its pause is over, unless another change came meanwhile or its results still stand. */
    private void search(int ask) {
        String q;
        String key;
        synchronized (this) {
            if (ask != gifAsk) return; // typed again since
            q = gifQuery;
            key = q + "|" + Core.gifs().active();
            if (key.equals(gifsFor) && session.clock().millis() - gifsAt < GIF_RESULTS_MS) return;
            gifSearching = Core.gifs().active() > 0;
            gifsFound = List.of();
            gifsFor = null;
        }
        changed();
        if (Core.gifs().active() == 0) return;
        var _ = CompletableFuture.supplyAsync(() -> q.isEmpty() ? Core.gifs().trending(GIF_LIMIT) : Core.gifs().search(q, GIF_LIMIT),
                session.work()).whenComplete((gifs, err) -> {
            synchronized (this) {
                if (ask != gifAsk) return; // a newer search replaced this one
                gifSearching = false;
                gifsFound = gifs == null ? List.of() : List.copyOf(gifs);
                if (!gifsFound.isEmpty()) {
                    gifsFor = key;
                    gifsAt = session.clock().millis();
                }
            }
            changed();
        });
    }

    @Override
    public synchronized Gifs gifs() {
        String title = I18n.t(gifQuery.isEmpty() ? "gif.trending" : "gif.results");
        String notice = Core.gifs().active() == 0 ? I18n.t("gif.needProvider")
                : !gifSearching && gifsFound.isEmpty() && gifsFor == null && gifAsk > 0 ? I18n.t("gif.noneFound") : "";
        return new Gifs(title, gifSearching, gifsFound, notice, Core.gifs().active() > 0);
    }

    @Override
    public CompletableFuture<Void> sendGif(String chatId, MediaLibrary.Item item) {
        if (!takes(chatId, MediaLibrary.Kind.GIF)) {
            say(I18n.t("library.gifNotAccepted"));
            return CompletableFuture.completedFuture(null);
        }
        boolean onServer = item.url().startsWith("mxc://");
        MediaLibrary.Item gif = onServer ? item : own(item); // a provider's: the core's own, never the window's copy
        if (gif == null) { // a provider's address the core never gave: nothing is fetched from it
            say(I18n.t("gif.sendFailed"));
            return CompletableFuture.completedFuture(null);
        }
        say(I18n.t("gif.sending"));
        String reply = session.takeReply(window, chatId);
        CompletableFuture<Path> file = onServer ? session.svc().media(gif.url(), 0, 0)
                : CompletableFuture.supplyAsync(() -> download(gif), session.work());
        return file.thenCompose(p -> session.svc().sendGif(chatId, p, gif.mime() == null ? "image/gif" : gif.mime(), gif.width(),
                gif.height(), reply)).handle((v, err) -> {
                    if (err != null) say(failure(err));
                    else if (onServer) used(gif);
                    else session.library().addRecent(gif); // the core's own, checked before: its search may have moved on
                    return null;
                });
    }

    /**
     * The provider's GIF the core gave at {@code item}'s address, exactly: found by this window's search, or kept in the
     * library (only what was found gets there); null when the core never gave it.
     */
    private MediaLibrary.@Nullable Item own(MediaLibrary.Item item) {
        if (item.kind() != MediaLibrary.Kind.GIF) return null;
        String url = item.url();
        synchronized (this) {
            for (Gif g : gifsFound) if (g.item().url().equals(url)) return g.item();
        }
        MediaLibrary library = session.library();
        for (MediaLibrary.Item kept : library.favorites(MediaLibrary.Kind.GIF)) if (kept.url().equals(url)) return kept;
        for (MediaLibrary.Item kept : library.recents(MediaLibrary.Kind.GIF)) if (kept.url().equals(url)) return kept;
        return null;
    }

    /** A provider's file (an MP4 when there's one: smaller, and every bridge takes it). */
    private static Path download(MediaLibrary.Item item) {
        if (!item.url().regionMatches(true, 0, "https://", 0, "https://".length())) throw new CompletionException(new java.io.IOException("not a provider's GIF"));
        try {
            return Core.gifs().download(item.url(), "video/mp4".equals(item.mime()) ? ".mp4" : ".gif");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new CompletionException(e);
        } catch (Exception e) {
            throw new CompletionException(e);
        }
    }

    /** What's said when a GIF didn't go: why, when it can't go as it is ({@link CantSend}), else that it failed. */
    static String failure(Throwable err) {
        CantSend cant = CantSend.behind(err);
        String why = cant == null ? null : cant.getMessage();
        return why != null ? why : I18n.t("gif.sendFailed");
    }

    private void say(String text) {
        session.toasts().tell(window, text);
    }

    private void changed() {
        Runnable l = listener;
        if (l != null) l.run();
    }

    @Override
    public void onChanged(@Nullable Runnable l) {
        Runnable before = listener;
        if (before != null) session.removeListener(before);
        listener = l;
        if (l != null) session.addListener(l);
    }
}
