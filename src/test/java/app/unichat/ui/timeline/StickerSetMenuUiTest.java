package app.unichat.ui.timeline;

import app.unichat.Present;
import app.unichat.model.MediaLibrary;
import app.unichat.model.Message;
import app.unichat.model.StickerPack;
import app.unichat.service.ChatService;
import app.unichat.service.MockChatService;
import app.unichat.ui.FxWait;
import app.unichat.ui.MainView;
import app.unichat.ui.chats.SidePanel;
import com.fasterxml.jackson.databind.ObjectMapper;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.MenuItem;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A Telegram sticker in the chat opens its set in the side panel's Stickers tab from its menu. */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class StickerSetMenuUiTest {
    private static void toolkit() throws InterruptedException {
        try {
            CountDownLatch started = new CountDownLatch(1);
            Platform.startup(started::countDown);
            started.await();
        } catch (IllegalStateException alreadyRunning) {
            // another UI test started the toolkit
        }
        Platform.setImplicitExit(false);
    }

    @Test
    void aStickersMenuOpensItsSet() throws Exception {
        toolkit();
        MockChatService svc = new MockChatService();
        var info = new ObjectMapper().readTree("""
                {"mimetype":"image/webp","fi.mau.bridged_sticker":{"network":"telegram","id":"7","pack_url":"https://t.me/addstickers/gatitos"}}""");
        svc.sendSticker("!family:demo", new MediaLibrary.Item(MediaLibrary.Kind.STICKER, "mxc://demo/s1", "image/webp", 64, 64, info), null).get();
        Stage[] window = new Stage[1];
        MainView view = FxWait.fx(() -> {
            window[0] = new Stage();
            window[0].setOpacity(0);
            MainView v = new MainView(svc, window[0], () -> { }, url -> { });
            window[0].setScene(new Scene(v, 1000, 700));
            window[0].show();
            v.openChatId("!family:demo");
            return v;
        });
        try {
            List<Message> msgs = svc.messages("!family:demo");
            Message sticker = msgs.get(msgs.size() - 1);
            ThreadPane thread = Present.of(FxWait.fx(() -> find(view, ThreadPane.class)));
            MenuItem show = FxWait.fx(() -> thread.actions().messageMenu(sticker).getItems().stream()
                    .filter(i -> "Ver el set de este sticker".equals(i.getText())).findFirst().orElseThrow());
            FxWait.onFx(show::fire);
            SidePanel panel = Present.of(FxWait.fx(() -> find(view, SidePanel.class)));
            FxWait.until("the Stickers tab", () -> FxWait.fx(panel::current) == SidePanel.Tab.STICKERS);
            FxWait.until("that set, open", () -> FxWait.fx(() -> find(panel, Button.class, "gatitos")) != null);
            // The demo has no Telegram: the set says it couldn't be fetched rather than loading for ever.
            FxWait.until("why it's not there", () -> FxWait.fx(() -> text(panel)).contains("No se pudo traer este set"));
            assertTrue(FxWait.fx(() -> text(panel)).contains("Sets de Telegram"));
            assertEquals(SidePanel.Tab.STICKERS, FxWait.fx(panel::current));

            // "Ver en grande" was only in the side panel's menus, never in the chat's: a sticker's menu has it too.
            MenuItem big = FxWait.fx(() -> thread.actions().messageMenu(sticker).getItems().stream()
                    .filter(i -> "Ver en grande".equals(i.getText())).findFirst().orElse(null));
            assertNotNull(big, "the chat's sticker menu offers Ver en grande");
            FxWait.onFx(big::fire);
            // The viewer is a window of its own (no owner, by design): found by its title.
            FxWait.until("the viewer", () -> FxWait.fx(() -> viewer() != null));
            FxWait.onFx(() -> Present.of(viewer()).close());
        } finally {
            svc.stop();
            FxWait.onFx(window[0]::close);
        }
    }

    /** A set open in the window's Stickers tab shows the stickers the core says were added, without being opened again. */
    @Test
    void aSetOpenInTheWindowShowsTheStickersTheCoreSaysWereAdded() throws Exception {
        toolkit();
        String url = "https://t.me/addstickers/gatitos";
        java.util.concurrent.atomic.AtomicReference<StickerPack> now = new java.util.concurrent.atomic.AtomicReference<>(set(url, 1));
        List<ChatService.Listener> listening = new java.util.concurrent.CopyOnWriteArrayList<>();
        MockChatService svc = new MockChatService() {
            @Override public CompletableFuture<StickerPack> stickerPack(String u) {
                return url.equals(u) ? CompletableFuture.completedFuture(now.get()) : super.stickerPack(u);
            }

            @Override public void addListener(Listener l) {
                super.addListener(l);
                listening.add(l);
            }
        };
        var info = new ObjectMapper().readTree("""
                {"mimetype":"image/webp","fi.mau.bridged_sticker":{"network":"telegram","id":"7","pack_url":"https://t.me/addstickers/gatitos"}}""");
        svc.sendSticker("!family:demo", new MediaLibrary.Item(MediaLibrary.Kind.STICKER, "mxc://demo/s1", "image/webp", 64, 64, info), null).get();
        Stage[] window = new Stage[1];
        MainView view = FxWait.fx(() -> {
            window[0] = new Stage();
            window[0].setOpacity(0);
            MainView v = new MainView(svc, window[0], () -> { }, u -> { });
            window[0].setScene(new Scene(v, 1000, 700));
            window[0].show();
            v.openChatId("!family:demo");
            return v;
        });
        try {
            List<Message> msgs = svc.messages("!family:demo");
            Message sticker = msgs.get(msgs.size() - 1);
            ThreadPane thread = Present.of(FxWait.fx(() -> find(view, ThreadPane.class)));
            FxWait.onFx(() -> thread.actions().messageMenu(sticker).getItems().stream()
                    .filter(i -> "Ver el set de este sticker".equals(i.getText())).findFirst().orElseThrow().fire());
            SidePanel panel = Present.of(FxWait.fx(() -> find(view, SidePanel.class)));
            FxWait.until("the set open with its one sticker", () -> FxWait.fx(() -> tilesOf(panel, "Gatos nuevos")) == 1);
            now.set(set(url, 2));
            CompletableFuture.runAsync(() -> listening.forEach(l -> l.stickerPackChanged(url))).get(); // the core, on a thread of its own
            FxWait.until("the sticker added, the set still open", () -> FxWait.fx(() -> tilesOf(panel, "Gatos nuevos")) == 2);
        } finally {
            svc.stop();
            FxWait.onFx(window[0]::close);
        }
    }

    /** The set "Gatos nuevos" at {@code url} with {@code count} stickers. */
    private static StickerPack set(String url, int count) {
        List<MediaLibrary.Item> items = new java.util.ArrayList<>();
        for (int i = 0; i < count; i++) items.add(new MediaLibrary.Item(MediaLibrary.Kind.STICKER, "mxc://demo/g" + i, "image/png", 8, 8, null));
        return new StickerPack("Gatos nuevos", url, items);
    }

    /** How many tiles say they're a sticker of the set {@code title}. */
    private static int tilesOf(Node n, String title) {
        int found = n.getStyleClass().contains("sticker-tile") && n.getAccessibleText() != null && n.getAccessibleText().contains(title) ? 1 : 0;
        if (n instanceof javafx.scene.control.ScrollPane sp) return found + (sp.getContent() == null ? 0 : tilesOf(sp.getContent(), title));
        if (n instanceof Parent p) for (Node c : p.getChildrenUnmodifiable()) found += tilesOf(c, title);
        return found;
    }

    private static @Nullable Stage viewer() {
        return javafx.stage.Window.getWindows().stream()
                .filter(w -> w instanceof Stage st && st.isShowing() && "Sticker".equals(st.getTitle()))
                .map(Stage.class::cast).findFirst().orElse(null);
    }

    private static <T> @Nullable T find(Node n, Class<T> type) {
        if (type.isInstance(n)) return type.cast(n);
        if (n instanceof Parent p) for (Node c : p.getChildrenUnmodifiable()) {
            T t = find(c, type);
            if (t != null) return t;
        }
        return null;
    }

    private static @Nullable Button find(Node n, Class<Button> type, String text) {
        if (n instanceof Button b && text.equals(b.getText())) return b;
        if (n instanceof javafx.scene.control.ScrollPane s && s.getContent() != null) return find(s.getContent(), type, text);
        if (n instanceof Parent p) for (Node c : p.getChildrenUnmodifiable()) {
            Button t = find(c, type, text);
            if (t != null) return t;
        }
        return null;
    }

    private static String text(Node n) {
        StringBuilder s = new StringBuilder();
        if (n instanceof javafx.scene.control.Labeled l) s.append(l.getText()).append('\n');
        if (n instanceof javafx.scene.text.Text t) s.append(t.getText()).append('\n');
        if (n instanceof javafx.scene.control.ScrollPane sp && sp.getContent() != null) s.append(text(sp.getContent()));
        if (n instanceof Parent p) for (Node c : p.getChildrenUnmodifiable()) s.append(text(c));
        return s.toString();
    }
}
