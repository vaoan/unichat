package app.unichat.ui;

import app.unichat.api.WindowState;
import app.unichat.api.WindowState.Sheet;
import app.unichat.model.Network;
import app.unichat.ui.settings.SettingsWindow;
import javafx.stage.Stage;
import javafx.stage.WindowEvent;
import org.jspecify.annotations.Nullable;

import java.util.function.Consumer;

/**
 * The sheet the core put over the Java window ({@link WindowState.Place#sheet}), drawn once each time it changes: new
 * chat and older chats in the window's overlay, the settings window on the page the sheet names. The person closing one
 * tells the core ({@link WindowState#closeSheet}); the core closing one closes it here.
 */
final class PlaceSheet {
    /** Where the settings window keeps what to tell when it closes. */
    private static final String CLOSED = "unichat.sheetClosed";

    /** How the window draws the sheets that go in its overlay ({@code close} tells {@link #overlayClosed} too). */
    record Overlays(Consumer<@Nullable Network> newChat, Consumer<@Nullable Network> olderChats, Runnable chatOptions, Runnable close) {}

    private final KeptPlace place;
    private final MainView view;
    private final Overlays overlays;
    /** The sheet as last drawn. */
    private Sheet shown = Sheet.NONE;
    /** True while {@link #follow} closes the overlay the last sheet drew. */
    private boolean following;

    PlaceSheet(KeptPlace place, MainView view, Overlays overlays) {
        this.place = place;
        this.view = view;
        this.overlays = overlays;
    }

    /** Draws {@code s} if it isn't the one drawn. */
    void follow(Sheet s) {
        if (s.equals(shown)) return;
        Sheet was = shown;
        shown = s;
        if (inOverlay(was)) {
            following = true; // NOPMD: UnusedAssignment, read by overlayClosed, which the close runs; the core closed it, nothing to tell
            try {
                overlays.close().run();
            } finally {
                following = false;
            }
        }
        switch (s.kind()) {
            case NONE -> {
                Stage settings = SettingsWindow.current();
                if (SettingsWindow.draws(was) && settings != null) settings.close();
            }
            case NEW_CHAT -> overlays.newChat().accept(s.network());
            case OLDER_CHATS -> overlays.olderChats().accept(s.network());
            case SETTINGS -> settings(s);
        }
    }

    /** Whether a chat's options are drawn over the window now. */
    boolean overChat() { return overChat(shown); }

    /** The person closed the overlay: a sheet the core put there goes, told to it. */
    void overlayClosed() {
        if (!following && inOverlay(shown)) closed();
    }

    private static boolean inOverlay(Sheet s) {
        return s.kind() == Sheet.Kind.NEW_CHAT || s.kind() == Sheet.Kind.OLDER_CHATS || overChat(s);
    }

    /** A chat's own options: a settings page drawn over the chat, not in the settings window. */
    private static boolean overChat(Sheet s) {
        return s.kind() == Sheet.Kind.SETTINGS && !SettingsWindow.draws(s);
    }

    private void closed() {
        shown = Sheet.NONE;
        place.move(WindowState::closeSheet);
    }

    /** The settings on {@code s}'s page; their window closing is told back once. */
    private void settings(Sheet s) {
        if (overChat(s)) {
            SettingsWindow.close(); // the core moved its sheet over the chat: the window tells it nothing (its own sheet is gone)
            overlays.chatOptions().run();
            return;
        }
        switch (s.page()) {
            case "addAccount" -> view.addAccount(s.network());
            case "" -> view.showSettings();
            default -> {
                view.showSettings();
                SettingsWindow.select(s.page());
            }
        }
        Stage window = SettingsWindow.current();
        if (window == null) return;
        boolean hooked = window.getProperties().containsKey(CLOSED);
        Runnable heard = () -> { if (SettingsWindow.draws(shown)) closed(); };
        window.getProperties().put(CLOSED, heard); // the latest view's: a view built again tells its own
        if (!hooked) window.addEventHandler(WindowEvent.WINDOW_HIDDEN, e -> {
            if (window.getProperties().get(CLOSED) instanceof Runnable r) r.run();
        });
    }
}
