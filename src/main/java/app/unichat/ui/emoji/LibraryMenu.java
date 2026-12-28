package app.unichat.ui.emoji;

import app.unichat.support.Errors;
import app.unichat.ui.chats.ChatMenus;
import app.unichat.ui.media.MediaOpening;
import app.unichat.ui.media.MediaSaver;
import app.unichat.ui.media.MediaViewer;
import app.unichat.api.Picks;
import app.unichat.model.MediaLibrary;
import app.unichat.support.I18n;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.SeparatorMenuItem;
import org.jspecify.annotations.Nullable;

import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Right-click (or the menu key / Shift+F10) on an emoji, sticker or GIF of the side panel: the core's menu for it
 * ({@link Picks#menu}), drawn; what the window does (use it, see it big, its set) is done here, the rest asked of the
 * core ({@link Picks#act}).
 */
public final class LibraryMenu {
    private LibraryMenu() {}

    /** What the window does for a tile's menu: use it, see it big ({@code svc}: where it comes from) and show its set. */
    record Doing(Runnable use, app.unichat.service.@Nullable MediaSource svc, @Nullable Consumer<String> showSet) {}

    /** An emoji's: {@code chat} is the open chat (null for none), {@code use} inserts it. */
    static void attach(Node tile, Picks picks, MediaLibrary.Item item, Supplier<@Nullable String> chat, Runnable use, Consumer<String> toast) {
        attach(tile, picks, item, chat, new Doing(use, null, null), toast);
    }

    /** A sticker's or GIF's: {@code doing} sends it, shows it big and its set (null where there's nowhere to show it). */
    static void attach(Node tile, Picks picks, MediaLibrary.Item item, Supplier<@Nullable String> chat, Doing doing, Consumer<String> toast) {
        tile.setOnContextMenuRequested(e -> {
            ContextMenu menu = menu(picks, item, chat.get(), doing, tile, toast);
            // Owned by the window, not the tile: a menu takes its owner's styles, and an emoji's (1.45 em, the emoji
            // font) made it huge, with the emoji font's wide spaces between words.
            menu.show(tile.getScene().getRoot(), e.getScreenX(), e.getScreenY());
            e.consume();
        });
    }

    /** In its own window, as big as it is, by the viewer the core says: the picture viewer, or the video one. */
    public static void enlarge(javafx.stage.Window owner, app.unichat.service.MediaSource svc, Picks picks, MediaLibrary.Item item,
                               Consumer<String> toast) {
        Picks.Viewer viewer = picks.viewer(item);
        app.unichat.model.Message m = picks.media(item); // the core's: as a chat's media
        String title = I18n.t(item.kind() == MediaLibrary.Kind.STICKER ? "library.kind.sticker" : "library.kind.gif");
        switch (viewer) {
            case VIDEO -> MediaOpening.video(owner, svc, m, title, null, toast); // a sticker or GIF: silent, nothing to pause
            case PICTURE -> MediaViewer.show(owner, svc.media(item.url(), 0, 0), title, () -> MediaSaver.save(owner, svc, m, toast));
        }
    }

    /** {@code item}'s menu as the core offers it in {@code chatId}, each item doing what it says. */
    static ContextMenu menu(Picks picks, MediaLibrary.Item item, @Nullable String chatId, Doing doing, Node from, Consumer<String> toast) {
        ContextMenu menu = new ContextMenu();
        for (Picks.ItemChoice c : picks.menu(item, chatId)) {
            if (c.separatorBefore()) menu.getItems().add(new SeparatorMenuItem());
            menu.getItems().add(ChatMenus.item(c.label(), () -> choose(picks, item, c, doing, from, toast)));
        }
        return menu;
    }

    private static void choose(Picks picks, MediaLibrary.Item item, Picks.ItemChoice c, Doing doing, Node from, Consumer<String> toast) {
        switch (c.act()) {
            case USE -> doing.use().run();
            case ENLARGE -> {
                app.unichat.service.MediaSource svc = doing.svc();
                if (svc != null) enlarge(from.getScene().getWindow(), svc, picks, item, toast);
            }
            case SHOW_SET -> {
                Consumer<String> show = doing.showSet();
                if (show != null) show.accept(c.value());
            }
            default -> {
                var _ = picks.act(item, c.act()).exceptionally(err -> { // the core says how a favourite went
                    Platform.runLater(() -> toast.accept(Errors.shown(err)));
                    return null;
                });
            }
        }
    }
}
