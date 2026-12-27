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

    /** The stickers offered over the box for the one emoji it holds (12 at most), and what a screen reader says of them. */
    record Suggested(String emoji, String a11y, List<Sticker> stickers) {
        /** Nothing to offer. */
        public static final Suggested NONE = new Suggested("", "", List.of());
    }

    /**
     * The GIF tab's results as they are now: its title (trending or results), whether it's searching, the GIFs found,
     * a notice ("" for none: no provider is on, none found), and whether any provider is on (none: the tab is only the
     * notice, no results section).
     */
    record Gifs(String title, boolean searching, List<Gif> found, String notice, boolean providers) {}

    /** The emoji groups, in the picker's order. */
    List<Group> groups();

    /** The emoji whose name or keywords {@code query} fits, in the language in use; every one for a blank query. */
    List<String> findEmoji(String query);

    /** {@code emoji}'s name, for a screen reader or a tooltip; null when it has none. */
    @Nullable String emojiName(String emoji);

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

    boolean isRecent(MediaLibrary.Item item);

    void removeRecent(MediaLibrary.Item item);

    /** {@code item} was used (an emoji written, a sticker or GIF sent): it goes first among the recents. */
    void used(MediaLibrary.Item item);

    /** A sticker or GIF of one's own seen in a chat: kept among the recents as the original it came from. */
    void seen(MediaLibrary.Item item);

    /** Whether {@code chatId} takes {@code kind} (null: no chat open, any). */
    boolean takes(@Nullable String chatId, MediaLibrary.Kind kind);

    /** The sticker sets: one's own (Telegram's), then those opened from a sticker; each set is brought as it's opened. */
    List<StickerSet> sets();

    /** Brings {@code url}'s set (opened in the tab, or from a sticker's menu: it's listed then). */
    void openSet(String url);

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
