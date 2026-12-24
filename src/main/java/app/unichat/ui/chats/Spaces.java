package app.unichat.ui.chats;

import app.unichat.model.Chat;
import app.unichat.service.ChatService;
import app.unichat.support.I18n;
import javafx.application.Platform;
import org.jspecify.annotations.Nullable;

import java.util.function.Consumer;

/**
 * Joining a channel you aren't in from the chat list: it opens when the bridge has it ready (or just shows up later,
 * after {@link #joinWaitMs}). Changes are reported through {@code onChanged} on the FX thread.
 */
final class Spaces {
    /** How long a joined channel may take to arrive before we stop waiting to open it (tests shorten it). */
    static long joinWaitMs = 30_000; // NOPMD: MutableStaticState, a seam tests swap

    private final ChatService svc;
    private final Consumer<Chat> onOpen;
    private @Nullable String pendingOpen;
    private javafx.animation.@Nullable PauseTransition pendingTimeout;
    private Consumer<String> toast = t -> { };
    private Runnable onChanged = () -> { };

    Spaces(ChatService svc, Consumer<Chat> onOpen) {
        this.svc = svc;
        this.onOpen = onOpen;
    }

    void setToast(Consumer<String> toast) {
        this.toast = toast;
    }

    void setOnChanged(Runnable r) {
        this.onChanged = r;
    }

    /** Opens a channel you just joined once the bridge has it ready; call on every list refresh. */
    void checkPending() {
        String id = pendingOpen;
        if (id == null) return;
        Chat joined = svc.chat(id);
        if (joined != null && !joined.space()) {
            pendingOpen = null;
            javafx.animation.PauseTransition wait = pendingTimeout;
            if (wait != null) wait.stop();
            onOpen.accept(joined);
        }
    }

    /** Joins a channel you aren't in, with feedback; it opens when the bridge has it (or just shows up later). */
    void join(String id, String name) {
        if (pendingOpen != null) return;
        pendingOpen = id;
        toast.accept(I18n.t("spaces.joining", name));
        var _ = svc.joinChat(id).whenComplete((v, err) -> Platform.runLater(() -> {
            if (err != null) {
                if (id.equals(pendingOpen)) pendingOpen = null;
                toast.accept(I18n.t("spaces.joinFailed", name));
                return;
            }
            onChanged.run();
        }));
        // Don't open it by surprise minutes later: after the wait it just shows up in the list.
        javafx.animation.PauseTransition was = pendingTimeout;
        if (was != null) was.stop();
        javafx.animation.PauseTransition wait = new javafx.animation.PauseTransition(javafx.util.Duration.millis((double) joinWaitMs));
        pendingTimeout = wait;
        wait.setOnFinished(e -> {
            if (!id.equals(pendingOpen)) return;
            pendingOpen = null;
            toast.accept(I18n.t("spaces.joined", name));
        });
        wait.play();
    }
}
