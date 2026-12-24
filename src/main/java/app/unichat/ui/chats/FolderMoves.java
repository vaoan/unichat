package app.unichat.ui.chats;

import javafx.application.Platform;

import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

/** After a save folder changed: shows the new one and says what moved with it, or why nothing could. */
public final class FolderMoves {
    private FolderMoves() {}

    public static void tell(CompletableFuture<Integer> moving, Runnable redraw, Consumer<String> toast) {
        var _ = moving.whenComplete((moved, err) -> Platform.runLater(() -> {
            redraw.run();
            String said = app.unichat.service.FolderMoveWords.of(moved, err);
            if (said != null) toast.accept(said);
        }));
    }
}
