package app.unichat.ui.timeline;

import app.unichat.api.Timeline;
import app.unichat.model.Message;
import app.unichat.support.I18n;
import javafx.css.PseudoClass;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import org.jspecify.annotations.Nullable;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Picking several messages to forward, delete or capture at once, drawn from the core's {@link Timeline#picking}: a click
 * (or Space, Enter) tells it the message, Shift+click with those in between, Esc ends. "Reenviar…", "Eliminar varios…" or
 * "Capturar conversación…" in a message's menu starts it with that one, for that ({@link Timeline.PickFor}). While it lasts,
 * a click on a message only picks it (no photo opens, no link), and a bar in the header's buttons' place says what the core
 * says (how many, the button) and forwards, deletes or captures them, in the chat's order, or cancels. What can be picked,
 * what stays picked, a stretch's ends and what's refused are the core's.
 */
final class MessageSelection {
    static final PseudoClass PICKED = PseudoClass.getPseudoClass("picked");

    /** The two ends of a range, on its first and last rows: their ✕ takes one away. */
    static final PseudoClass RANGE_START = PseudoClass.getPseudoClass("range-start");
    static final PseudoClass RANGE_END = PseudoClass.getPseudoClass("range-end");
    /**
     * Under the header while picking a range: each end, said, with its ✕ (the keyboard's way to take one away). Its own
     * strip: in the bar beside the buttons it cut them all to "Ca…".
     */
    private final HBox ends = new HBox(16);

    private final ListView<Timeline.Row> list;
    private final Consumer<Boolean> showBar;
    private final Timeline timeline;
    private final Supplier<@Nullable String> chatId;
    /** What's done with the messages picked, by what for. */
    private final Map<Timeline.PickFor, Consumer<List<Message>>> acts = new EnumMap<>(Timeline.PickFor.class);
    /** Where a refusal is said. */
    private final Consumer<String> toast;
    private Timeline.Picking view = Timeline.Picking.OFF;
    /** The chat picking is in: the core's view is of it. */
    private @Nullable String pickingIn;
    private final Label count = new Label();
    private final Button send = new Button();
    private final HBox bar;

    /** A row of the list that shows whether its message is picked (its look and what a screen reader says). */
    @FunctionalInterface
    interface Shows {
        void showPicked();
    }

    /**
     * {@code showBar}: the bar in the header's buttons' place (true) or the buttons back (false); {@code chatId} the chat
     * open; {@code toast} where a refusal is said.
     */
    MessageSelection(ListView<Timeline.Row> list, Consumer<Boolean> showBar, Timeline timeline, Supplier<@Nullable String> chatId,
                     Consumer<String> toast) {
        this.list = list;
        this.showBar = showBar;
        this.timeline = timeline;
        this.chatId = chatId;
        this.toast = toast;
        count.getStyleClass().add("selection-count");
        send.setOnAction(e -> go());
        Button cancel = new Button(I18n.t("select.cancel"));
        cancel.getStyleClass().add("secondary-button");
        cancel.setOnAction(e -> end());
        Region grow = new Region();
        HBox.setHgrow(grow, Priority.ALWAYS);
        ends.setAlignment(Pos.CENTER_LEFT);
        ends.getStyleClass().add("range-ends");
        app.unichat.ui.Nodes.show(ends, false);
        for (Button b : List.of(cancel, send)) b.setMinWidth(Region.USE_PREF_SIZE);
        count.setMinWidth(0);
        bar = new HBox(10, count, grow, cancel, send);
        bar.setAlignment(Pos.CENTER_LEFT);
        bar.getStyleClass().add("selection-bar");
        for (var type : List.of(MouseEvent.MOUSE_PRESSED, MouseEvent.MOUSE_RELEASED, MouseEvent.MOUSE_CLICKED)) {
            list.addEventFilter(type, this::mouse);
        }
        // A message's menu while picking would answer, edit or start over with what's picked.
        list.addEventFilter(javafx.scene.input.ContextMenuEvent.CONTEXT_MENU_REQUESTED, e -> {
            if (active()) e.consume();
        });
        // A message deleted or gone meanwhile no longer counts: the core says so when asked again.
        list.getItems().addListener((javafx.collections.ListChangeListener<Timeline.Row>) c -> {
            if (active()) show(timeline.picking(in()));
        });
    }

    /** What's done with the messages picked for {@code purpose}. */
    void onGo(Timeline.PickFor purpose, Consumer<List<Message>> act) { acts.put(purpose, act); }

    Node bar() { return bar; }

    /** The strip under the header that says a range's ends (shown only while picking one). */
    Node ends() { return ends; }

    boolean active() { return view.on(); }

    boolean picked(Message m) { return view.on() && view.picked().contains(m.id()); }

    /** Whether {@code m} is the range's start (true) or end, as its row shows a marker. */
    boolean rangeStart(Message m) { return view.on() && m.id().equals(view.start()); }

    boolean rangeEnd(Message m) { return view.on() && m.id().equals(view.end()); }

    /** Takes the range's start (or end) away: the range is the other alone, and the next click puts it back. */
    void removeRangeEnd(boolean start) {
        if (active()) show(timeline.removePickEnd(in(), start));
    }

    /** Starts picking for {@code why}, with {@code first} picked. */
    void start(Message first, Timeline.PickFor why) {
        String c = chatId.get();
        if (c == null) return;
        pickingIn = c;
        Timeline.Picking started = timeline.startPicking(c, why, first.id());
        if (!started.on()) return;
        send.getStyleClass().removeAll("primary-button", "danger-button");
        send.getStyleClass().add(why == Timeline.PickFor.DELETE ? "danger-button" : "primary-button");
        // Said before the rows are drawn picking: drawn first, the row selected or under the pointer kept its message's
        // buttons while a click there only picks.
        app.unichat.ui.Nodes.style(list, "picking", true);
        show(started);
        showBar.accept(true);
        list.requestFocus();
    }

    /** The chat picking is in. */
    private String in() { return java.util.Objects.requireNonNull(pickingIn, "picking begins only with start(), in a chat"); }

    /** Picks or unpicks {@code m}, as a click does. */
    void toggle(Message m) { toggle(m, false); }

    void end() {
        if (!active()) return;
        timeline.endPicking(in());
        view = Timeline.Picking.OFF;
        pickingIn = null;
        list.getSelectionModel().clearSelection(); // the row picking moved through kept its ring, and looked still picked
        app.unichat.ui.Nodes.style(list, "picking", false);
        showBar.accept(false);
        sync();
    }

    /** The messages the core says are picked, as this window's rows have them, in the chat's order. */
    List<Message> messages() {
        List<String> ids = view.picked();
        return list.getItems().stream().filter(r -> r instanceof Timeline.MessageRow mr && ids.contains(mr.message().id()))
                .map(r -> ((Timeline.MessageRow) r).message()).toList();
    }

    /** The bar's button: what's picked goes on, unless the core refuses it (a capture too long), which is said. */
    private void go() {
        if (!active()) return;
        if (!view.refusal().isEmpty()) {
            toast.accept(view.refusal());
            return;
        }
        Consumer<List<Message>> act = acts.get(view.purpose());
        if (act != null) act.accept(messages());
    }

    /** The timeline's keys while picking, as the core names them ({@code a}): true when it was one of them. */
    boolean key(app.unichat.api.KeyAction a, @Nullable Message selected) {
        if (!active()) return false;
        switch (a) {
            case END_PICKING -> end();
            case PICK, PICK_RANGE -> {
                if (selected != null) toggle(selected, a == app.unichat.api.KeyAction.PICK_RANGE);
            }
            default -> {
                return false; // the ones that move move; the message's own keys and typing are the core's to refuse while picking
            }
        }
        return true;
    }

    private void mouse(MouseEvent e) {
        if (!active() || e.getButton() != MouseButton.PRIMARY) return;
        if (e.getTarget() instanceof Node n && inMarker(n)) return; // its ✕ takes that end away
        ListCell<?> cell = e.getTarget() instanceof Node n ? cellOf(n) : null;
        if (cell == null || !(cell.getItem() instanceof Timeline.MessageRow mr)) return;
        if (e.getEventType() == MouseEvent.MOUSE_CLICKED) {
            list.requestFocus(); // the press that would have is taken: Space and Enter go on from here
            list.getSelectionModel().select(cell.getIndex());
            toggle(mr.message(), e.isShiftDown());
        }
        e.consume(); // the message's own buttons, pictures and links wait until picking ends
    }

    private static boolean inMarker(Node n) {
        for (Node at = n; at != null; at = at.getParent()) if (at.getStyleClass().contains("range-marker")) return true;
        return false;
    }

    private static @Nullable ListCell<?> cellOf(Node n) {
        for (Node at = n; at != null; at = at.getParent()) if (at instanceof ListCell<?> c) return c;
        return null;
    }

    /** Tells the core {@code m} was picked; {@code extend}: with those in between. */
    private void toggle(Message m, boolean extend) {
        if (active()) show(timeline.pickMessage(in(), m.id(), extend));
    }

    /** Draws what the core says is picked now. */
    private void show(Timeline.Picking now) {
        view = now;
        sync();
    }

    /** In the strip, while picking a range: "Desde: …" and "Hasta: …", each with its ✕, as the core says them. */
    private void showEnds() {
        ends.getChildren().clear();
        boolean shown = active() && view.purpose() == Timeline.PickFor.CAPTURE;
        app.unichat.ui.Nodes.show(ends, shown);
        if (!shown) return;
        for (Timeline.PickEnd end : view.ends()) {
            Label l = new Label(end.label());
            l.getStyleClass().add("range-end-label");
            Button x = app.unichat.ui.Icons.iconButton(app.unichat.ui.Icons.CLOSE, end.remove(), () -> {
                removeRangeEnd(end.start());
                list.requestFocus(); // its button is rebuilt: the keyboard goes on from the list, not from nowhere
            });
            ends.getChildren().add(new HBox(2, l, x));
        }
    }

    /** The bar's count and button and the rows on screen as picked now; the rest show it when drawn. */
    private void sync() {
        count.setText(view.count());
        send.setText(view.go());
        send.setDisable(!view.goEnabled());
        showEnds();
        for (Node row : list.lookupAll(".row-cell")) if (row instanceof Shows s) s.showPicked();
    }
}
