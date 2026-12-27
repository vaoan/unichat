package app.unichat.ui.timeline;

import app.unichat.api.Writing;
import app.unichat.model.Message;
import app.unichat.service.compose.AiLooks;
import app.unichat.ui.Icons;
import app.unichat.ui.KeptPlace;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.control.TextArea;
import org.jspecify.annotations.Nullable;

import java.util.List;

/**
 * The composer's AI buttons, drawn from the core's {@link Writing}: ⌘I asks for a draft, ⌘O for what's written corrected,
 * and what the core writes lands in the box as an edit ⌘Z undoes. What to answer, what to learn and where a late answer
 * goes are the core's.
 */
final class ComposerAi {
    /** What the AI needs from the message box it writes in. */
    interface Box {
        /** The open chat; null with none. */
        @Nullable String chatId();

        void focus();
    }

    private final Writing writing;
    private final TextArea input;
    private final KeptPlace place;
    private final Box box;
    private final AiReplyButton ai;
    private final AiReplyButton fix;
    /** Holding a key repeats it, and each press after the first would cancel. */
    private app.unichat.api.@Nullable KeyAction aiKeyHeld;

    ComposerAi(Writing writing, TextArea input, KeptPlace place, Box box) {
        this.writing = writing;
        this.input = input;
        this.place = place;
        this.box = box;
        ai = new AiReplyButton("ai-button", Icons.SPARKLE, AiLooks.REPLY.idle(), () -> press(AiLooks.REPLY.id()));
        fix = new AiReplyButton("ai-fix-button", Icons.SPELLCHECK, AiLooks.FIX.idle(), () -> press(AiLooks.FIX.id()));
        writing.onText(t -> Platform.runLater(() -> put(t)));
    }

    Node replyButton() { return ai.node(); }

    Node fixButton() { return fix.node(); }

    /** What each is doing ("Writing… 4 s"), above the box. */
    List<Node> statuses() { return List.of(ai.status(), fix.status()); }

    /** Whether the AI was writing for the chat shown when last drawn: once it stops, the box has the focus again. */
    private boolean wasWorking;

    /** Draws the buttons as the core has them for the open chat; the box takes the focus back when its work ended. */
    void refresh() {
        Writing.WritingView v = writing.view(box.chatId());
        draw(ai, AiLooks.REPLY.id(), v);
        draw(fix, AiLooks.FIX.id(), v);
        boolean working = !v.working().isEmpty();
        if (wasWorking && !working && focusWasHere()) box.focus(); // done, failed or cancelled: the person goes on typing
        wasWorking = working;
    }

    /** Where the focus was when the AI was last asked (a button, a message's row with ⌃I): it may come back from there. */
    private @Nullable Node askedFrom;

    /**
     * Whether the focus is still where the AI was asked from, on a button of the AI's, or nowhere: never taken from where
     * the person went meanwhile.
     */
    private boolean focusWasHere() {
        Node owner = focusOwner();
        if (owner == null || owner == askedFrom) return true;
        for (Node at = owner; at != null; at = at.getParent()) if (at == ai.node() || at == fix.node()) return true;
        return false;
    }

    private @Nullable Node focusOwner() {
        javafx.scene.Scene scene = ai.node().getScene();
        return scene == null ? null : scene.getFocusOwner();
    }

    private static void draw(AiReplyButton b, String id, Writing.WritingView v) {
        b.draw(v.ai().stream().filter(a -> a.id().equals(id)).findFirst().orElse(null),
                v.working().stream().filter(w -> w.id().equals(id)).findFirst().orElse(null));
    }

    private void press(String id) {
        String chatId = box.chatId();
        if (chatId == null) return;
        String text = input.getText();
        askedFrom = focusOwner();
        place.call(() -> writing.pressAi(chatId, id, text));
    }

    /** Answers {@code m} with a draft built on what's in the box; the core makes it the message replied to. */
    void replyWithAi(Message m) {
        String chatId = box.chatId();
        if (chatId == null || !AiReplyButton.SHOWN.get()) return;
        String text = input.getText();
        askedFrom = focusOwner();
        place.call(() -> writing.replyWithAi(chatId, m.id(), text));
    }

    /** The core's text for the chat shown: as an edit, not setText (which forgets the undo history), so ⌘Z brings back what was there. */
    private void put(Writing.BoxText t) {
        if (!writing.applying(t, box.chatId())) return; // another chat now, or a rewrite whose edit ended: the core says so
        input.replaceText(0, input.getLength(), t.text());
        input.selectRange(t.from(), t.to());
        box.focus();
    }

    /** ⌘I writes and ⌘O corrects, from anywhere in the window. True if it's one of them, with the AI buttons on. */
    boolean keyPressed(app.unichat.api.KeyAction a) {
        if ((a != app.unichat.api.KeyAction.AI_FIX && a != app.unichat.api.KeyAction.AI_DRAFT) || !AiReplyButton.SHOWN.get()) return false;
        if (aiKeyHeld != a) (a == app.unichat.api.KeyAction.AI_FIX ? fix : ai).node().fire();
        aiKeyHeld = a;
        return true;
    }

    /** Any key let go ends a hold: held, the key repeats only presses. */
    void keyReleased() {
        aiKeyHeld = null;
    }

    /** The window goes: it hears nothing more. */
    void dispose() {
        app.unichat.ui.LetGo.quietly("The box's AI", () -> writing.onText(null));
    }
}
