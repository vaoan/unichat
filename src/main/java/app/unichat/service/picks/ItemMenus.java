package app.unichat.service.picks;

import app.unichat.api.Picks;
import app.unichat.model.MediaLibrary;
import app.unichat.model.StickerPack;
import app.unichat.support.I18n;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/** A library tile's menu ({@link Picks#menu}) and the core's part of it ({@link Picks#act}), and how a tile is seen big. */
final class ItemMenus {
    private ItemMenus() {}

    static List<Picks.ItemChoice> menu(Picks picks, MediaLibrary library, MediaLibrary.Item item, @Nullable String chatId) {
        List<Picks.ItemChoice> out = new ArrayList<>();
        boolean emoji = item.kind() == MediaLibrary.Kind.EMOJI;
        if (picks.takes(chatId, item.kind())) {
            out.add(new Picks.ItemChoice(Picks.Act.USE, "", I18n.t(emoji ? "library.insert" : "library.send"), false));
        }
        if (!emoji) out.add(new Picks.ItemChoice(Picks.Act.ENLARGE, "", I18n.t("library.enlarge"), false));
        String set = StickerPack.urlOf(item.info());
        if (item.kind() == MediaLibrary.Kind.STICKER && set != null) {
            out.add(new Picks.ItemChoice(Picks.Act.SHOW_SET, set, I18n.t("sticker.showSet"), false));
        }
        out.add(new Picks.ItemChoice(Picks.Act.FAVORITE, "",
                I18n.t(picks.isFavorite(item) ? "message.removeFavorite" : "message.addFavorite"), false));
        if (library.isRecent(item)) {
            out.add(new Picks.ItemChoice(Picks.Act.REMOVE_RECENT, "", I18n.t("library.removeRecent"), true));
        }
        return List.copyOf(out);
    }

    /** The core's acts, offered now; anything else is refused with "menu.gone". */
    static CompletableFuture<Void> act(Picks picks, MediaLibrary library, MediaLibrary.Item item, Picks.Act act) {
        boolean offered = !act.windows() && menu(picks, library, item, null).stream().anyMatch(c -> c.act() == act);
        if (!offered) return CompletableFuture.failedFuture(new IllegalStateException(I18n.t("menu.gone")));
        switch (act) {
            case FAVORITE -> picks.toggleFavorite(item); // the core says how it went
            case REMOVE_RECENT -> library.removeRecent(item);
            default -> throw new IllegalStateException(act.name()); // a window's own: refused above
        }
        return CompletableFuture.completedFuture(null);
    }

    static Picks.Viewer viewer(MediaLibrary.Item item) {
        String mime = item.mime();
        return mime != null && mime.startsWith("video/") ? Picks.Viewer.VIDEO : Picks.Viewer.PICTURE;
    }
}
