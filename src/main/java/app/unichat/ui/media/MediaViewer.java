package app.unichat.ui.media;

import app.unichat.api.KeyAction;
import app.unichat.api.KeyState;
import app.unichat.ui.Icons;
import app.unichat.ui.Nodes;
import app.unichat.ui.Shortcuts;
import app.unichat.ui.Theme;
import app.unichat.support.I18n;

import javafx.application.Platform;
import javafx.beans.binding.Bindings;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.Tooltip;
import javafx.scene.image.Image;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.StackPane;
import javafx.stage.Stage;
import javafx.stage.Window;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;

/**
 * Full-size image viewer window with zoom, turn and save controls; Esc or a click beside the picture closes it. It
 * opens at once with a spinner while the full image downloads (a click that showed nothing for seconds looked like
 * it didn't work), and plays animated WebP too.
 */
public final class MediaViewer {
    private static final double ARROW_STEP = 60;

    private MediaViewer() {}

    /** One picture the viewer can show: its name, how to get the file (only when shown), and how to save it. */
    record Item(String title, java.util.function.Supplier<CompletableFuture<Path>> file, Runnable onSave) {}

    /** {@code onSave}: the "Guardar como…" button. */
    public static void show(Window owner, CompletableFuture<Path> file, @Nullable String title, Runnable onSave) {
        show(owner, java.util.List.of(new Item(title == null ? I18n.t("media.image") : title, () -> file, onSave)), 0);
    }

    /**
     * Shows {@code items.get(start)}; ← and → (or the side buttons, Page Up and Page Down) go to the one before and
     * after, the arrows pan instead while the picture is zoomed in. F or the button: full screen; Esc leaves it, then closes.
     */
    static void show(Window owner, java.util.List<Item> items, int start) {
        ProgressIndicator spin = new ProgressIndicator();
        spin.setMaxSize(40, 40);
        StackPane area = new StackPane(spin);
        Stage stage = new Stage();
        PhotoPane photo = new PhotoPane(items.get(start).title(), stage::close);
        int[] at = {start};
        long[] generation = {0};
        Label counter = new Label();
        counter.getStyleClass().add("media-viewer-percent");
        Button full = Icons.iconButton(Icons.FULLSCREEN, I18n.t("video.fullScreen"), () -> stage.setFullScreen(!stage.isFullScreen()));
        Runnable[] go = new Runnable[1];
        Button prev = Icons.iconButton(Icons.CHEVRON_LEFT, I18n.t("viewer.previous"), () -> go(items, at, -1, go[0]));
        Button next = Icons.iconButton(Icons.CHEVRON_RIGHT, I18n.t("viewer.next"), () -> go(items, at, 1, go[0]));
        for (Button b : java.util.List.of(prev, next)) {
            b.getStyleClass().add("viewer-nav");
            Nodes.show(b, items.size() > 1);
        }
        StackPane.setAlignment(prev, Pos.CENTER_LEFT);
        StackPane.setAlignment(next, Pos.CENTER_RIGHT);
        StackPane.setMargin(prev, new javafx.geometry.Insets(0, 0, 0, 12));
        StackPane.setMargin(next, new javafx.geometry.Insets(0, 12, 0, 0));
        FlowPane bar = bar(photo, () -> items.get(at[0]).onSave().run(), counter, full);
        Nodes.show(counter, items.size() > 1);
        StackPane middle = new StackPane(area, prev, next);
        BorderPane root = new BorderPane(middle);
        root.setBottom(bar);
        root.getStyleClass().add("media-viewer");
        // Not owned by the main window: macOS gives an owned window no full screen of its own, and JavaFX hung on
        // setFullScreen. Its own window, then, with the app's icon (Windows shows it in the taskbar).
        if (owner instanceof Stage main) stage.getIcons().setAll(main.getIcons());
        Scene scene = new Scene(root, Math.min(900, owner.getWidth() * 0.8), Math.min(700, owner.getHeight() * 0.8));
        Theme.register(scene);
        stage.setFullScreenExitKeyCombination(javafx.scene.input.KeyCombination.NO_MATCH); // Esc is ours, below
        stage.setFullScreenExitHint(I18n.t("video.fullScreenHint"));
        stage.fullScreenProperty().addListener((o, a, on) -> {
            full.setGraphic(Icons.icon(on ? Icons.FULLSCREEN_EXIT : Icons.FULLSCREEN, 18));
            full.setAccessibleText(I18n.t(on ? "video.exitFullScreen" : "video.fullScreen"));
            full.getTooltip().setText(full.getAccessibleText());
        });
        // A filter: the arrows would otherwise move the focus between the buttons.
        scene.addEventFilter(KeyEvent.KEY_PRESSED, e -> {
            KeyAction a = Shortcuts.action(e, state(photo));
            if (a == KeyAction.CLOSE) {
                if (stage.isFullScreen()) stage.setFullScreen(false);
                else stage.close();
            } else if (a == KeyAction.FULL_SCREEN) {
                stage.setFullScreen(!stage.isFullScreen());
                e.consume();
            } else if (navigation(a, items, at, go[0]) || (area.getChildren().contains(photo) && key(photo, a))) {
                e.consume();
            }
        });
        area.setOnMouseClicked(e -> { if (e.getClickCount() == 1 && e.getTarget() == area) stage.close(); });
        stage.setScene(scene);

        go[0] = () -> {
            long mine = ++generation[0];
            Item item = items.get(at[0]);
            stage.setTitle(item.title());
            counter.setText(I18n.t("viewer.position", at[0] + 1, items.size()));
            prev.setDisable(at[0] == 0);
            next.setDisable(at[0] == items.size() - 1);
            photo.setAccessibleText(item.title());
            area.getChildren().setAll(spin);
            var _ = item.file().get().whenComplete((p, err) -> {
                try {
                    if (err != null || p == null) throw new IOException("no file", err);
                    load(p, () -> {
                        if (generation[0] != mine) return false;
                        photo.view().setImage(null); // a new picture: fitted and unturned, even if the last one was the same size
                        area.getChildren().setAll(photo);
                        return true;
                    }, photo);
                } catch (Exception e) { // NOPMD: ExceptionAsFlowControl, one failure path for no file and a file that won't load
                    Platform.runLater(() -> {
                        if (generation[0] != mine) return;
                        Label l = new Label(I18n.t("viewer.openFailed"));
                        l.getStyleClass().add("settings-help");
                        area.getChildren().setAll(l);
                    });
                }
            });
            // The next one starts downloading now: stepping through a chat shouldn't wait on each.
            if (at[0] + 1 < items.size()) {
                var _ = items.get(at[0] + 1).file().get();
            }
        };
        stage.show();
        go[0].run();
    }

    /** One picture before ({@code by} -1) or after (1), if there is one. */
    private static void go(java.util.List<Item> items, int[] at, int by, Runnable show) {
        int to = at[0] + by;
        if (to < 0 || to >= items.size()) return;
        at[0] = to;
        show.run();
    }

    /** Where the keyboard is: the viewer, its picture zoomed in so the arrows move it or not. */
    static KeyState state(PhotoPane photo) {
        return !photo.zoom().isFitted() && photo.zoom().canPan() ? KeyState.of(KeyState.Zone.VIEWER, KeyState.Flag.ZOOMED)
                : KeyState.of(KeyState.Zone.VIEWER);
    }

    /**
     * The core's keys that step through the pictures (← and → only while the picture isn't zoomed in): taken with one
     * picture too, where they go nowhere, so the arrows never move the focus between the viewer's buttons.
     */
    private static boolean navigation(KeyAction a, java.util.List<Item> items, int[] at, Runnable show) {
        boolean steps = a == KeyAction.PREVIOUS || a == KeyAction.NEXT || a == KeyAction.FIRST || a == KeyAction.LAST;
        if (!steps || items.size() < 2) return steps;
        switch (a) {
            case PREVIOUS -> go(items, at, -1, show);
            case NEXT -> go(items, at, 1, show);
            case FIRST -> go(items, at, -at[0], show);
            case LAST -> go(items, at, items.size() - 1 - at[0], show);
            default -> { return false; }
        }
        return true;
    }

    /** Decodes here, off the UI thread, then shows it, unless {@code reveal} says another picture was asked for meanwhile. */
    private static void load(Path p, java.util.function.BooleanSupplier reveal, PhotoPane photo) throws IOException {
        if (AnimatedImage.isWebp(p) || AnimatedImage.isGif(p)) {
            // WebP JavaFX can't read; GIFs it animates forever, leaking every frame (AnimatedImage).
            AnimatedImage.Frames frames = AnimatedImage.decodeForViewer(p);
            Platform.runLater(() -> {
                if (reveal.getAsBoolean()) AnimatedImage.playInViewer(photo.view(), frames);
            });
        } else {
            Image img = new Image(p.toUri().toString());
            if (img.isError()) throw new IOException("unreadable image", img.getException());
            Platform.runLater(() -> {
                if (reveal.getAsBoolean()) photo.view().setImage(img);
            });
        }
    }

    private static FlowPane bar(PhotoPane photo, Runnable onSave, Label counter, Button full) {
        Label percent = new Label();
        percent.getStyleClass().add("media-viewer-percent");
        percent.textProperty().bind(Bindings.format("%d %%", photo.percentProperty()));
        Button save = new Button(I18n.t("message.saveAs"));
        save.getStyleClass().add("secondary-button");
        save.setOnAction(e -> onSave.run());
        FlowPane bar = new FlowPane(6, 6,
                Icons.iconButton(Icons.MINUS, I18n.t("viewer.zoomOut"), () -> photo.change(z -> z.zoomBy(1 / PhotoPane.STEP))),
                percent,
                Icons.iconButton(Icons.PLUS, I18n.t("viewer.zoomIn"), () -> photo.change(z -> z.zoomBy(PhotoPane.STEP))),
                textButton(I18n.t("viewer.fit"), I18n.t("viewer.fitHelp"), () -> photo.change(PhotoZoom::fit)),
                textButton("100 %", I18n.t("viewer.actualSize"), () -> photo.change(PhotoZoom::actualSize)),
                Icons.iconButton(Icons.ROTATE, I18n.t("viewer.rotate"), () -> photo.change(PhotoZoom::rotate)),
                save, counter, full);
        bar.setAlignment(Pos.CENTER);
        bar.setRowValignment(javafx.geometry.VPos.CENTER);
        bar.getStyleClass().add("media-viewer-bar");
        return bar;
    }

    private static Button textButton(String text, String help, Runnable action) {
        Button b = new Button(text);
        b.getStyleClass().add("secondary-button");
        b.setTooltip(new Tooltip(help));
        b.setAccessibleText(help);
        b.setOnAction(e -> action.run());
        return b;
    }

    /** True if {@code a} was one of the picture's: moving it, its size, turning it. */
    private static boolean key(PhotoPane photo, KeyAction a) {
        switch (a) {
            case PAN_LEFT -> photo.change(z -> z.pan(ARROW_STEP, 0));
            case PAN_RIGHT -> photo.change(z -> z.pan(-ARROW_STEP, 0));
            case PAN_UP -> photo.change(z -> z.pan(0, ARROW_STEP));
            case PAN_DOWN -> photo.change(z -> z.pan(0, -ARROW_STEP));
            case PICTURE_BIGGER -> photo.change(z -> z.zoomBy(PhotoPane.STEP));
            case PICTURE_SMALLER -> photo.change(z -> z.zoomBy(1 / PhotoPane.STEP));
            case FIT -> photo.change(PhotoZoom::fit);
            case ACTUAL_SIZE -> photo.change(PhotoZoom::actualSize);
            case ROTATE -> photo.change(PhotoZoom::rotate);
            default -> { return false; }
        }
        return true;
    }
}
