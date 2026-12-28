package app.unichat.service.picks;

import app.unichat.api.Picks;
import app.unichat.model.Gif;
import app.unichat.model.MediaLibrary;
import app.unichat.support.I18n;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * The sticker, GIF and favourites tabs as every window draws them ({@link Picks#stickerTab}, {@link Picks#gifTab},
 * {@link Picks#favoritesTab}): what comes first (favourites, then recents), each section's title, what's said when a chat
 * refuses them or there's nothing, and what a screen reader says of each tile. The tabs only draw it.
 */
final class MediaTabs {
    private final Picks picks;

    MediaTabs(Picks picks) {
        this.picks = picks;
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
            return new Picks.MediaTab(accepted, List.copyOf(notices), List.copyOf(sections));
        }
        add(sections, "favorites", I18n.t("library.favorites"), "",
                tiles(chatId, picks.favorites(MediaLibrary.Kind.STICKER), I18n.t("library.stickerFavorite")), true);
        add(sections, "recents", I18n.t("library.recents"), "",
                tiles(chatId, picks.recents(MediaLibrary.Kind.STICKER), I18n.t("library.stickerRecent")), false);
        if (sections.isEmpty() && picks.sets().isEmpty()) notices.add(I18n.t("sticker.none"));
        return new Picks.MediaTab(accepted, List.copyOf(notices), List.copyOf(sections));
    }

    Picks.MediaTab gifs(@Nullable String chatId, String query) {
        boolean accepted = picks.takes(chatId, MediaLibrary.Kind.GIF);
        List<String> notices = accepted ? List.of() : List.of(I18n.t("gif.networkRefuses"));
        List<Picks.TileSection> sections = new ArrayList<>();
        if (query.isBlank()) {
            add(sections, "favorites", I18n.t("library.favorites"), "",
                    tiles(chatId, picks.favorites(MediaLibrary.Kind.GIF), I18n.t("library.gifFavorite")), false);
            add(sections, "recents", I18n.t("library.recents"), "",
                    tiles(chatId, picks.recents(MediaLibrary.Kind.GIF), I18n.t("library.gifRecent")), false);
        }
        Picks.Gifs gifs = picks.gifs();
        if (!gifs.providers()) { // only what to turn on: no results section
            sections.add(new Picks.TileSection("results", "", gifs.notice(), List.of(), false));
        } else {
            List<Picks.Tile> found = new ArrayList<>();
            for (Gif g : gifs.found()) found.add(new Picks.Tile(g.item(), tileText(chatId, MediaLibrary.Kind.GIF, g.title().isBlank() ? "GIF" : g.title())));
            sections.add(new Picks.TileSection("results", gifs.title(), gifs.searching() ? I18n.t("gif.searching") : gifs.notice(),
                    List.copyOf(found), false));
        }
        return new Picks.MediaTab(accepted, notices, List.copyOf(sections));
    }

    Picks.MediaTab favorites(@Nullable String chatId) {
        List<Picks.TileSection> sections = new ArrayList<>();
        List<Picks.Tile> emoji = new ArrayList<>();
        for (MediaLibrary.Item i : picks.favorites(MediaLibrary.Kind.EMOJI)) emoji.add(new Picks.Tile(i, picks.emoji(i.url()).a11y()));
        add(sections, "emoji", I18n.t("favorites.emojis"), "", emoji, false);
        add(sections, "stickers", I18n.t("favorites.stickers"), "",
                tiles(chatId, picks.favorites(MediaLibrary.Kind.STICKER), I18n.t("library.stickerFavorite")), false);
        add(sections, "gifs", I18n.t("favorites.gifs"), "", tiles(chatId, picks.favorites(MediaLibrary.Kind.GIF), I18n.t("library.gifFavorite")), false);
        boolean accepted = picks.takes(chatId, MediaLibrary.Kind.STICKER) || picks.takes(chatId, MediaLibrary.Kind.GIF);
        return new Picks.MediaTab(accepted, sections.isEmpty() ? List.of(I18n.t("favorites.none")) : List.of(), List.copyOf(sections));
    }

    String tileText(@Nullable String chatId, MediaLibrary.Kind kind, String what) {
        if (picks.takes(chatId, kind)) return I18n.t("library.tileSend", what);
        return I18n.t(kind == MediaLibrary.Kind.GIF ? "library.gifTileRefused" : "library.stickerTileRefused", what);
    }

    private List<Picks.Tile> tiles(@Nullable String chatId, List<MediaLibrary.Item> items, String what) {
        List<Picks.Tile> out = new ArrayList<>();
        for (MediaLibrary.Item i : items) out.add(new Picks.Tile(i, tileText(chatId, i.kind(), what)));
        return out;
    }

    private List<Picks.Tile> said(@Nullable String chatId, List<Picks.Sticker> stickers) {
        List<Picks.Tile> out = new ArrayList<>();
        for (Picks.Sticker s : stickers) out.add(new Picks.Tile(s.item(), tileText(chatId, MediaLibrary.Kind.STICKER, s.what())));
        return out;
    }

    /** A section with tiles; none is left out (a tab shows no empty header). */
    private static void add(List<Picks.TileSection> to, String id, String title, String notice, List<Picks.Tile> tiles, boolean rebuild) {
        if (!tiles.isEmpty()) to.add(new Picks.TileSection(id, title, notice, List.copyOf(tiles), rebuild));
    }
}
