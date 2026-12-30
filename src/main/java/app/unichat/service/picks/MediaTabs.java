package app.unichat.service.picks;

import app.unichat.api.Picks;
import app.unichat.model.Gif;
import app.unichat.model.MediaLibrary;
import app.unichat.service.MediaStandIns;
import app.unichat.support.I18n;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

/**
 * The sticker, GIF and favourites tabs as every window draws them ({@link Picks#stickerTab}, {@link Picks#gifTab},
 * {@link Picks#favoritesTab}): what comes first (favourites, then recents, then the sets), each section's title, which
 * sets are open and what's said in them, what's said when a chat refuses them or there's nothing, what a screen reader
 * says of each tile and what it loads. The tabs only draw it.
 */
final class MediaTabs {
    private final Picks picks;
    /** Whether a set is open in this window's tab. */
    private final Predicate<String> open;
    /** Whether a favourite has its own copy here ({@code service.KeptCopies}): one without has no preview yet. */
    private final Predicate<String> copied;

    MediaTabs(Picks picks, Predicate<String> open, Predicate<String> copied) {
        this.picks = picks;
        this.open = open;
        this.copied = copied;
    }

    Picks.MediaTab stickers(@Nullable String chatId, String query) {
        boolean accepted = picks.takes(chatId, MediaLibrary.Kind.STICKER);
        List<String> notices = new ArrayList<>();
        if (!accepted) notices.add(I18n.t("sticker.networkRefuses"));
        List<Picks.TileSection> sections = new ArrayList<>();
        if (!query.isBlank()) {
            Picks.Found found = picks.findStickers(query);
            if (!found.notice().isEmpty()) notices.add(found.notice());
            add(sections, "found", I18n.t("sticker.searchFound"), "", said(chatId, found.stickers()), false);
            for (Picks.StickerSet p : found.sets()) add(sections, p.url(), p.title(), "", said(chatId, p.stickers()), false);
            return new Picks.MediaTab(accepted, List.copyOf(notices), List.copyOf(sections), "", List.of());
        }
        add(sections, "favorites", I18n.t("library.favorites"), "",
                favorites(chatId, MediaLibrary.Kind.STICKER, I18n.t("library.stickerFavorite")), true);
        add(sections, "recents", I18n.t("library.recents"), "",
                tiles(chatId, picks.recents(MediaLibrary.Kind.STICKER), I18n.t("library.stickerRecent")), false);
        List<Picks.SetSection> sets = sets(chatId);
        if (sections.isEmpty() && sets.isEmpty()) notices.add(I18n.t("sticker.none"));
        return new Picks.MediaTab(accepted, List.copyOf(notices), List.copyOf(sections), sets.isEmpty() ? "" : I18n.t("sticker.sets"), sets);
    }

    /** The sets as this window's tab shows them: each open one with its stickers, or why they aren't there yet (it's asked for). */
    private List<Picks.SetSection> sets(@Nullable String chatId) {
        List<Picks.SetSection> out = new ArrayList<>();
        for (Picks.StickerSet s : picks.sets()) {
            boolean isOpen = open.test(s.url());
            if (isOpen && !s.loaded() && !s.loading() && !s.failed()) picks.openSet(s.url()); // the core answers what it keeps at once
            String notice = !isOpen || s.loaded() ? "" : I18n.t(s.failed() ? "sticker.setFailed" : "sticker.setLoading");
            List<Picks.Tile> tiles = isOpen && s.loaded() ? said(chatId, s.stickers()) : List.of();
            out.add(new Picks.SetSection(s.url(), s.title(), isOpen, I18n.t(isOpen ? "sticker.setOpenA11y" : "sticker.setClosedA11y", s.title()),
                    isOpen && !s.loaded() && !s.failed(), notice, List.copyOf(tiles)));
        }
        return List.copyOf(out);
    }

    Picks.MediaTab gifs(@Nullable String chatId, String query) {
        boolean accepted = picks.takes(chatId, MediaLibrary.Kind.GIF);
        List<String> notices = accepted ? List.of() : List.of(I18n.t("gif.networkRefuses"));
        List<Picks.TileSection> sections = new ArrayList<>();
        if (query.isBlank()) {
            add(sections, "favorites", I18n.t("library.favorites"), "",
                    favorites(chatId, MediaLibrary.Kind.GIF, I18n.t("library.gifFavorite")), false);
            add(sections, "recents", I18n.t("library.recents"), "",
                    tiles(chatId, picks.recents(MediaLibrary.Kind.GIF), I18n.t("library.gifRecent")), false);
        }
        Picks.Gifs gifs = picks.gifs();
        if (!gifs.providers()) { // only what to turn on: no results section
            sections.add(new Picks.TileSection("results", "", gifs.notice(), List.of(), false));
        } else {
            List<Picks.Tile> found = new ArrayList<>();
            for (Gif g : gifs.found()) found.add(tile(g.item(), tileText(chatId, MediaLibrary.Kind.GIF, g.title().isBlank() ? "GIF" : g.title())));
            sections.add(new Picks.TileSection("results", gifs.title(), gifs.searching() ? I18n.t("gif.searching") : gifs.notice(),
                    List.copyOf(found), false));
        }
        return new Picks.MediaTab(accepted, notices, List.copyOf(sections), "", List.of());
    }

    Picks.MediaTab favorites(@Nullable String chatId) {
        List<Picks.TileSection> sections = new ArrayList<>();
        List<Picks.Tile> emoji = new ArrayList<>();
        for (MediaLibrary.Item i : picks.favorites(MediaLibrary.Kind.EMOJI)) emoji.add(tile(i, picks.emoji(i.url()).a11y()));
        add(sections, "emoji", I18n.t("favorites.emojis"), "", emoji, false);
        add(sections, "stickers", I18n.t("favorites.stickers"), "",
                favorites(chatId, MediaLibrary.Kind.STICKER, I18n.t("library.stickerFavorite")), false);
        add(sections, "gifs", I18n.t("favorites.gifs"), "", favorites(chatId, MediaLibrary.Kind.GIF, I18n.t("library.gifFavorite")), false);
        boolean accepted = picks.takes(chatId, MediaLibrary.Kind.STICKER) || picks.takes(chatId, MediaLibrary.Kind.GIF);
        return new Picks.MediaTab(accepted, sections.isEmpty() ? List.of(I18n.t("favorites.none")) : List.of(), List.copyOf(sections), "", List.of());
    }

    /** What a screen reader says of a sticker's or GIF's tile in {@code chatId}: sending {@code what}, or that the chat refuses it. */
    String tileText(@Nullable String chatId, MediaLibrary.Kind kind, String what) {
        if (picks.takes(chatId, kind)) return I18n.t("library.tileSend", what);
        return I18n.t(kind == MediaLibrary.Kind.GIF ? "library.gifTileRefused" : "library.stickerTileRefused", what);
    }

    private List<Picks.Tile> tiles(@Nullable String chatId, List<MediaLibrary.Item> items, String what) {
        return tiles(chatId, items, what, false);
    }

    /**
     * The favourite stickers or GIFs' tiles, each with the very small preview the core keeps of its copy, once it has
     * one: a favourite whose copy is still to come (saved on another computer) is another tile once it's here, so a
     * window that drew it failing draws it again.
     */
    private List<Picks.Tile> favorites(@Nullable String chatId, MediaLibrary.Kind kind, String what) {
        return tiles(chatId, picks.favorites(kind), what, true);
    }

    private List<Picks.Tile> tiles(@Nullable String chatId, List<MediaLibrary.Item> items, String what, boolean previews) {
        List<Picks.Tile> out = new ArrayList<>();
        for (MediaLibrary.Item i : items) out.add(tile(i, tileText(chatId, i.kind(), what), previews ? previewOf(i) : null));
        return out;
    }

    /**
     * {@code stickers}' tiles in {@code chatId}, each said by what the core said it is; a favourite among them (found,
     * suggested) with its preview as in the tabs ({@link #previewOf}).
     */
    List<Picks.Tile> said(@Nullable String chatId, List<Picks.Sticker> stickers) {
        java.util.Set<String> favourites = new java.util.HashSet<>();
        for (MediaLibrary.Item f : picks.favorites(MediaLibrary.Kind.STICKER)) favourites.add(f.url());
        List<Picks.Tile> out = new ArrayList<>();
        for (Picks.Sticker s : stickers) {
            MediaLibrary.Item i = s.item();
            out.add(tile(i, tileText(chatId, MediaLibrary.Kind.STICKER, s.what()), favourites.contains(i.url()) ? previewOf(i) : null));
        }
        return out;
    }

    /** A favourite's preview: its address once its copy is here, none while it's still to come. */
    private @Nullable String previewOf(MediaLibrary.Item favourite) {
        return copied.test(favourite.url()) ? favourite.url() : null;
    }

    /** A tile with what it loads ({@link MediaStandIns#tile}). */
    private static Picks.Tile tile(MediaLibrary.Item i, String a11y) {
        return tile(i, a11y, null);
    }

    private static Picks.Tile tile(MediaLibrary.Item i, String a11y, @Nullable String preview) {
        return new Picks.Tile(i, a11y, MediaStandIns.tile(i), preview);
    }

    /** A section with tiles; none is left out (a tab shows no empty header). */
    private static void add(List<Picks.TileSection> to, String id, String title, String notice, List<Picks.Tile> tiles, boolean rebuild) {
        if (!tiles.isEmpty()) to.add(new Picks.TileSection(id, title, notice, List.copyOf(tiles), rebuild));
    }
}
