package app.unichat.api;

import app.unichat.model.Gif;
import app.unichat.model.MediaLibrary;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * What one window offers to pick, as the core decides it: the emoji (their groups, a search by name in the language in
 * use, the quick reactions), the media library every window shares (favourites and recents of emoji, stickers and
 * GIFs), stickers (the sets, a search, the suggestions over the box) and GIFs (a search, then sending). Whether a chat
 * takes a sticker or a GIF is the core's; one it refuses is said, never sent. A window draws the tiles and says what was
 * picked.
 */
public interface Picks {
    /** The most a sticker search shows (each tile loads its picture): a few screens; more words narrow it. */
    int MOST_FOUND = 60;
    /** How many stickers are suggested over the box: a row's worth. */
    int MOST_SUGGESTED = 12;

    /** A sticker offered, and what it is for a screen reader ("Sticker 😂 of Cats"). */
    record Sticker(MediaLibrary.Item item, String what) {}

    /** A group of emoji: its title and its emoji, in the picker's order. */
    record Group(String title, List<String> emoji) {}

    /**
     * A sticker set as the Stickers tab lists it: its link and name, whether it's brought ({@code stickers} then holds
     * them), being brought, or couldn't be brought (try again by opening it).
     */
    record StickerSet(String url, String title, boolean loaded, boolean loading, boolean failed, List<Sticker> stickers) {}

    /** What a sticker search found: "" or what it says (none found, 60 of 85), at most 60 stickers, and the sets it names. */
    record Found(String notice, List<Sticker> stickers, List<StickerSet> sets) {}

    /**
     * The stickers offered over the box for the one emoji it holds (12 at most), what a screen reader says of them, and
     * each as its tile is drawn in that chat ({@code tiles}).
     */
    record Suggested(String emoji, String a11y, List<Sticker> stickers, List<Tile> tiles) {
        /** Nothing to offer. */
        public static final Suggested NONE = new Suggested("", "", List.of(), List.of());
    }

    /**
     * The GIF tab's results as they are now: its title (trending or results), whether it's searching, the GIFs found,
     * a notice ("" for none: no provider is on, none found), and whether any provider is on (none: the tab is only the
     * notice, no results section).
     */
    record Gifs(String title, boolean searching, List<Gif> found, String notice, boolean providers) {}

    /**
     * What an emoji list starts with: the side panel's tab (favourites, then recents), the reaction picker (the ones
     * reacted with most), or nothing before the groups.
     */
    enum EmojiMode { PANEL, REACTIONS, PLAIN }

    /** An emoji offered, and what a screen reader says of it ("Emoji red heart"; its glyph when it has no name). */
    record Emoji(String glyph, String a11y) {}

    /** A section of an emoji list: its id, its title, its emoji, and what shows while it has none (null: then it isn't shown). */
    record EmojiSection(String id, String title, List<Emoji> emoji, @Nullable String hint) {}

    /**
     * What an item of a library tile's menu does. A window does {@code USE} (writes the emoji, sends the sticker or
     * GIF), {@code ENLARGE} (as {@link #viewer} says) and {@code SHOW_SET} ({@code value}: the set's link); the core
     * does the others ({@link #act}).
     */
    enum Act {
        USE, ENLARGE, SHOW_SET, FAVORITE, REMOVE_RECENT;

        /** Whether a window does it itself; the others it asks of {@link #act}. */
        public boolean windows() { return this == USE || this == ENLARGE || this == SHOW_SET; }
    }

    /** One item of a library tile's menu: what it does, the value it does it with ("" for none), its label, a line before it. */
    record ItemChoice(Act act, String value, String label, boolean separatorBefore) {}

    /** How a sticker or GIF is seen big: a picture, or a silent video (an MP4 GIF, a WebM sticker). */
    enum Viewer { PICTURE, VIDEO }

    /**
     * A tile of the sticker, GIF or favourites tab: its item, what a screen reader says of it in the open chat, and what
     * it loads as a chat's media would ({@code picture}: a provider's GIF its preview, anything else itself), and
     * the address of the very small preview the core keeps of it ({@code preview}, a favourite's: asked of
     * {@code MediaSource.preview}; null for none), drawn at once until its picture is read. The same tile by its item,
     * words and preview: its picture follows from its item.
     */
    record Tile(MediaLibrary.Item item, String a11y, app.unichat.model.Message picture, @Nullable String preview) {
        @Override
        public boolean equals(Object o) {
            return o instanceof Tile t && item.equals(t.item) && a11y.equals(t.a11y) && java.util.Objects.equals(preview, t.preview);
        }

        @Override
        public int hashCode() {
            return java.util.Objects.hash(item, a11y, preview);
        }
    }

    /**
     * A sticker set of the Stickers tab as the core draws it for this window: its link and name, whether it's open, what
     * a screen reader says of its header, whether it's still being brought, what's said in it ("" for nothing: being
     * brought, couldn't be), and its stickers' tiles once open and brought.
     */
    record SetSection(String url, String title, boolean open, String a11y, boolean loading, String notice, List<Tile> tiles) {}

    /**
     * A section of a sticker, GIF or favourites tab, in the core's order: its id ({@code favorites}, {@code recents},
     * {@code found}, {@code results}, a set's link, or a kind's name), its title ("" for none), what's said under it ("" for
     * nothing: searching, none found), its tiles, and whether it offers to rebuild the favourites.
     */
    record TileSection(String id, String title, String notice, List<Tile> tiles, boolean rebuild) {}

    /**
     * A sticker, GIF or favourites tab as the core lays it out for the open chat: whether that chat takes what it holds,
     * what's said first (that the chat refuses them, what a search found, that there's nothing yet), then its sections.
     */
    record MediaTab(boolean accepted, List<String> notices, List<TileSection> sections, String setsTitle, List<SetSection> sets) {}

    /**
     * The Stickers tab for {@code chatId} (null: none open) and {@code query}: blank, the favourites, the recents, then the
     * sets ({@code setsTitle} "" when there are none; an open one not brought is asked for); else what the search found
     * and the sets it names, no others.
     */
    MediaTab stickerTab(@Nullable String chatId, String query);

    /** The GIFs tab for {@code chatId} and {@code query}: the favourites and recents with no search, then the results ({@link #gifs}). */
    MediaTab gifTab(@Nullable String chatId, String query);

    /** The Favoritos tab for {@code chatId}: the favourite emoji, stickers and GIFs, each kind a section named by it. */
    MediaTab favoritesTab(@Nullable String chatId);

    /** {@code item} as a chat's media (a {@code Message}): how it's seen big, played and saved. */
    app.unichat.model.Message media(MediaLibrary.Item item);

    /** The emoji groups, in the picker's order. */
    List<Group> groups();

    /**
     * The emoji list of {@code mode} for {@code query}: only what it finds when it isn't blank; else what {@code mode}
     * starts with, then every group. The panel's recents (24 at most) are those of its last ask with {@code catchUp}
     * (the tab shown), so nothing moves under the pointer; the reaction picker starts with the 18 reacted with most.
     */
    List<EmojiSection> emojiSections(EmojiMode mode, String query, boolean catchUp);

    /** {@code glyph} as an emoji offered, with what a screen reader says of it. */
    Emoji emoji(String glyph);

    /** The emoji whose name or keywords {@code query} fits, in the language in use; every one for a blank query. */
    List<String> findEmoji(String query);

    /** The {@code count} emoji reacted with most, the usual ones filling in until there's history. */
    List<String> quickReactions(int count);

    /** The {@code count} emoji reacted with most, without filling in: the reaction picker's first row. */
    List<String> reactedMost(int count);

    /** {@code emoji} was reacted with (taking a reaction away isn't a use). */
    void reacted(String emoji);

    /** Favourites of {@code kind}, newest first. */
    List<MediaLibrary.Item> favorites(MediaLibrary.Kind kind);

    /** Recents of {@code kind}, newest first. */
    List<MediaLibrary.Item> recents(MediaLibrary.Kind kind);

    boolean isFavorite(MediaLibrary.Item item);

    /** Adds or takes away a favourite, said to the window (added, removed, refused, full); whether it's one now. */
    boolean toggleFavorite(MediaLibrary.Item item);

    /**
     * {@code item}'s menu as the core offers it now, in the open chat {@code chatId} (null: none): using it when the chat
     * takes it, seeing it big (a sticker or GIF), its set (a sticker that names one), the favourite, and taking it from
     * the recents when it's one.
     */
    List<ItemChoice> menu(MediaLibrary.Item item, @Nullable String chatId);

    /**
     * Does {@code act} of {@code item}'s menu, worked out again first: one no longer offered, or a window's own, fails
     * with the reason to show ("menu.gone"). A favourite's change is said by the core.
     */
    CompletableFuture<Void> act(MediaLibrary.Item item, Act act);

    /** How {@code item} is seen big. */
    Viewer viewer(MediaLibrary.Item item);

    /** {@code item} was used (an emoji written, a sticker or GIF sent): it goes first among the recents. */
    void used(MediaLibrary.Item item);

    /** A sticker or GIF of one's own seen in a chat: kept among the recents as the original it came from. */
    void seen(MediaLibrary.Item item);

    /** Whether {@code chatId} takes {@code kind} (null: no chat open, any). */
    boolean takes(@Nullable String chatId, MediaLibrary.Kind kind);

    /** The sticker sets: one's own (Telegram's), then those opened from a sticker; each set is brought as it's opened. */
    List<StickerSet> sets();

    /** Opens {@code url}'s set in this window's tab and brings it (opened there, or from a sticker's menu: it's listed then). */
    void openSet(String url);

    /** Closes {@code url}'s set in this window's tab. */
    void closeSet(String url);

    /**
     * What {@code query} finds among the stickers (favourites, recents, then every set, brought one after another): those
     * of the emoji it names or holds, and the sets whose name it has.
     */
    Found findStickers(String query);

    /** The stickers to offer over {@code chatId}'s box holding {@code text}: only for one emoji alone, not while editing. */
    Suggested suggestions(String chatId, String text);

    /**
     * Sends {@code item} to {@code chatId}, answering what the box replies to: refused (said) when the chat doesn't take
     * stickers; then among the recents.
     */
    CompletableFuture<Void> sendSticker(String chatId, MediaLibrary.Item item);

    /** Rebuilds the favourite stickers from their sets as the bridge gives them now; says how it went. */
    void rebuildFavorites();

    /** Searches GIFs for {@code query} (blank: trending) 450 ms after the last change; results stand for 10 minutes. */
    void searchGifs(String query);

    /** The GIF tab's results. */
    Gifs gifs();

    /**
     * Sends a GIF (a provider's or a saved one) to {@code chatId}, answering what the box replies to: refused (said)
     * when the chat doesn't take GIFs; then among the recents.
     */
    CompletableFuture<Void> sendGif(String chatId, MediaLibrary.Item item);

    /** Hears that the library, the sets or the GIF results changed; null stops. */
    void onChanged(@Nullable Runnable listener);
}
