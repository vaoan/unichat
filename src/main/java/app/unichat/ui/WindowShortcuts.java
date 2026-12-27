package app.unichat.ui;

import app.unichat.api.KeyAction;
import app.unichat.api.KeyState;
import app.unichat.api.KeyState.Flag;
import app.unichat.api.KeyState.Zone;
import app.unichat.ui.chats.ChatListPane;
import app.unichat.ui.chats.Rail;
import app.unichat.ui.chats.SidePanel;
import app.unichat.ui.timeline.ThreadPane;
import javafx.event.EventHandler;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.TextInputControl;
import javafx.scene.input.KeyEvent;
import org.jspecify.annotations.Nullable;

import java.util.EnumSet;
import java.util.Set;

/**
 * The keys of the whole main window: it says where the keyboard is ({@link #state}), the core says what the key does
 * ({@code Keys.action}), and this does it, or hands it to the core ({@link MainView#command}). Moving the focus between
 * the zones (F6) is the window's own.
 */
final class WindowShortcuts implements EventHandler<KeyEvent> {
    /** F6's order through the window's parts. */
    private static final java.util.List<Zone> CYCLE = java.util.List.of(Zone.RAIL, Zone.LIST, Zone.TIMELINE, Zone.COMPOSER, Zone.PANEL);
    private final MainView view;
    private final Rail rail;
    private final ChatListPane listPane;
    private final ThreadPane thread;
    private final SidePanel panel;

    WindowShortcuts(MainView view, Rail rail, ChatListPane listPane, ThreadPane thread, SidePanel panel) {
        this.view = view;
        this.rail = rail;
        this.listPane = listPane;
        this.thread = thread;
        this.panel = panel;
    }

    /**
     * Where the keyboard is now: its zone, and what is true there. The message box and the timeline say their own
     * ({@code Composer.keyState}, {@code ThreadPane.timelineState}: picking only there); the window adds what's over it.
     */
    KeyState state() {
        Node owner = focusOwner();
        Zone zone = zone(owner);
        Set<Flag> flags = EnumSet.noneOf(Flag.class);
        switch (zone) {
            case COMPOSER -> flags.addAll(thread.composer().keyState().flags());
            case TIMELINE -> flags.addAll(thread.timelineState().flags());
            default -> {
                if (thread.chat() != null) flags.add(Flag.CHAT_OPEN);
                if (thread.composer().inMode()) flags.add(Flag.REPLYING);
                if (owner instanceof TextInputControl box && !box.getText().isEmpty()) flags.add(Flag.HAS_TEXT);
            }
        }
        if (view.overlayOpen()) flags.add(Flag.OVERLAY_OPEN);
        return new KeyState(zone, flags);
    }

    private Zone zone(@Nullable Node owner) {
        if (SearchFields.isSearch(owner)) return Zone.SEARCH;
        @Nullable Zone area = area(owner);
        if (owner instanceof TextInputControl) return area == Zone.COMPOSER ? Zone.COMPOSER : Zone.TEXT; // a box is a box wherever it is
        return area == null || area == Zone.COMPOSER ? Zone.OTHER : area; // the composer's buttons are buttons
    }

    /** The part of the window {@code owner} is in (the message box's, its buttons too), or null for none. */
    private @Nullable Zone area(@Nullable Node owner) {
        for (Node n = owner; n != null; n = n.getParent()) {
            if (n == thread.composer()) return Zone.COMPOSER;
            if (n == rail) return Zone.RAIL;
            if (n == listPane) return Zone.LIST;
            if (isTimeline(n)) return Zone.TIMELINE;
            if (n == panel) return Zone.PANEL;
        }
        return null;
    }

    private static boolean isTimeline(Node n) {
        return n instanceof javafx.scene.control.ListView<?> lv && lv.getStyleClass().contains("timeline");
    }

    /** F6 / Shift+F6: rail → chat list → messages → message input (→ side panel when open). */
    private void cycleFocus(int dir) {
        @Nullable Zone area = area(focusOwner());
        int current = area == null ? -1 : CYCLE.indexOf(area);
        int zones = thread.chat() == null ? 2 : view.infoVisible() ? 5 : 4;
        int next = Math.floorMod((current < 0 ? (dir > 0 ? -1 : 0) : current) + dir, zones);
        switch (next) {
            case 0 -> {
                Node b = rail.lookup(".rail-button");
                if (b != null) b.requestFocus();
            }
            case 1 -> listPane.focusList();
            case 2 -> thread.focusTimeline();
            case 4 -> {
                Node b = panel.lookup(".chip");
                if (b != null) b.requestFocus();
            }
            default -> thread.composer().focus();
        }
    }

    /**
     * After anything else used the key: what the core says a key nobody took does, a character typed outside a box going
     * to the message box (it takes the focus, and the character lands there), ⌘V pasting there (a picture copied
     * elsewhere goes to the open chat).
     */
    void typeIntoComposer(KeyEvent e) {
        if (e.isConsumed()) return;
        KeyAction a = Shortcuts.action(e, state());
        if (a == KeyAction.PASTE_INTO_CHAT) {
            e.consume();
            thread.composer().paste();
        } else if (a == KeyAction.TYPE_INTO_COMPOSER) {
            thread.composer().takeTyping();
        }
    }

    private @Nullable Node focusOwner() {
        Scene scene = view.getScene();
        return scene == null ? null : scene.getFocusOwner();
    }

    @Override public void handle(KeyEvent e) {
        if (run(Shortcuts.action(e, state()))) e.consume();
    }

    /** Does what the core named, when it's the window's (true); the timeline's and the box's own are left to them. */
    private boolean run(KeyAction a) {
        if (a.core()) {
            view.command(a);
            return true;
        }
        switch (a) {
            case CLEAR_SEARCH -> SearchFields.clear(focusOwner()); // the next Esc closes what it's in
            case COMMAND_BAR -> view.showCommandBar();
            case CLOSE -> view.hideOverlay();
            case SETTINGS -> view.showSettings();
            case FOCUS_COMPOSER -> {
                view.hideOverlay();
                thread.composer().focus(); // straight to the message box, from anywhere
            }
            case FOCUS_SEARCH -> listPane.focusSearch();
            case PREVIOUS_CHAT, NEXT_CHAT -> listPane.move(a == KeyAction.NEXT_CHAT ? 1 : -1, false);
            case PREVIOUS_UNREAD, NEXT_UNREAD -> listPane.move(a == KeyAction.NEXT_UNREAD ? 1 : -1, true);
            case INFO -> view.toggleInfo();
            case NEXT_ZONE, PREVIOUS_ZONE -> cycleFocus(a == KeyAction.NEXT_ZONE ? 1 : -1);
            case AI_DRAFT, AI_FIX -> {
                return thread.composer().aiKeyPressed(a); // only with the AI's buttons on
            }
            default -> {
                return false;
            }
        }
        return true;
    }
}
