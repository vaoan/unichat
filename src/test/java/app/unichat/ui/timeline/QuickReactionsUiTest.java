package app.unichat.ui.timeline;

import app.unichat.Present;
import app.unichat.ui.FxWait;
import app.unichat.ui.MainView;
import app.unichat.ui.emoji.EmojiPicker;
import app.unichat.model.Message;
import app.unichat.service.MockChatService;
import app.unichat.settings.Settings;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.jspecify.annotations.Nullable;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CountDownLatch;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The quick reactions are the ones the person reacts with most; taking a reaction away doesn't count. */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class QuickReactionsUiTest {
    /** The network refused it: said on screen, from the quick reactions and from a reaction already under the message. */
    @Test
    void aRefusedReactionIsSaid() throws Exception {
        try {
            CountDownLatch started = new CountDownLatch(1);
            Platform.startup(started::countDown);
            started.await();
        } catch (IllegalStateException alreadyRunning) {
            // another UI test started the toolkit
        }
        Platform.setImplicitExit(false);
        java.util.concurrent.atomic.AtomicInteger asked = new java.util.concurrent.atomic.AtomicInteger();
        MockChatService svc = new MockChatService() {
            @Override public java.util.concurrent.CompletableFuture<Void> toggleReaction(String chatId, String messageId, String emoji) {
                return java.util.concurrent.CompletableFuture.failedFuture(new IllegalStateException("refused " + asked.incrementAndGet()));
            }
        };
        Stage[] window = new Stage[1];
        MainView view = FxWait.fx(() -> {
            window[0] = new Stage();
            MainView v = new MainView(svc, window[0], () -> { }, url -> { });
            window[0].setScene(new Scene(v, 1000, 700));
            window[0].show();
            v.openChatId("!family:demo");
            return v;
        });
        try {
            Message last = svc.messages("!family:demo").getLast();
            FxWait.onFx(() -> Present.of(find(view)).actions().react(last, "🔥"));
            FxWait.until("the quick one's refusal", () -> view.lookup(".toast") instanceof javafx.scene.control.Label t && "refused 1".equals(t.getText()));
            FxWait.until("a reaction under a message", () -> view.lookup(".reaction-pill") != null);
            FxWait.onFx(() -> ((javafx.scene.control.Button) view.lookup(".reaction-pill")).fire());
            FxWait.until("the pill's refusal", () -> view.lookup(".toast") instanceof javafx.scene.control.Label t && "refused 2".equals(t.getText()));
        } finally {
            svc.stop();
            FxWait.onFx(() -> {
                view.dispose();
                window[0].close();
            });
            Files.deleteIfExists(Settings.dataDir().resolve("media-library.json"));
            app.unichat.service.picks.Libraries.forget();
        }
    }

    @Test
    void theEmojiReactedWithMostComesFirst() throws Exception {
        try {
            CountDownLatch started = new CountDownLatch(1);
            Platform.startup(started::countDown);
            started.await();
        } catch (IllegalStateException alreadyRunning) {
            // another UI test started the toolkit
        }
        Platform.setImplicitExit(false);
        // The data folder is the whole run's: no history in, none left for the next test.
        Path library = Settings.dataDir().resolve("media-library.json");
        Files.deleteIfExists(library);
        app.unichat.service.picks.Libraries.forget(); // the one every window shares, read again from nothing
        try {
            MockChatService svc = new MockChatService();
            Stage[] window = new Stage[1];
            ThreadPane thread = FxWait.fx(() -> {
                window[0] = new Stage();
                Stage stage = window[0];
                MainView view = new MainView(svc, stage, () -> { }, url -> { });
                stage.setScene(new Scene(view, 1100, 700));
                stage.show();
                view.openChatId("!family:demo");
                return Present.of(find(view));
            });
            MessageActionsUi actions = thread.actions();
            List<Message> msgs = svc.messages("!family:demo");
            Message a = msgs.get(msgs.size() - 1);
            Message b = msgs.get(msgs.size() - 2);
            assertEquals(EmojiPicker.QUICK, FxWait.fx(() -> actions.hover(a).quick()), "no history: the usual six");
            FxWait.onFx(() -> {
                actions.react(a, "🔥"); // added: counts
                actions.react(a, "🔥"); // taken away: doesn't
                actions.react(b, "🫠");
                actions.react(b, "🫠");
                actions.react(a, "🫠"); // 🫠 added twice, 🔥 once
            });
            List<String> quick = FxWait.fx(() -> actions.hover(a).quick());
            assertEquals(List.of("🫠", "🔥"), quick.subList(0, 2), "most first; a removal isn't a use");
            assertEquals(EmojiPicker.QUICK.size(), quick.size(), "still six");
            svc.stop();
            FxWait.onFx(window[0]::close);
        } finally {
            Files.deleteIfExists(library);
            app.unichat.service.picks.Libraries.forget();
        }
    }

    /** A sticker made a favourite from its message's menu is the core's: every window's picks have it (review). */
    @Test
    void aFavouriteFromTheMessagesMenuIsTheCoresForEveryWindow() throws Exception {
        try {
            CountDownLatch started = new CountDownLatch(1);
            Platform.startup(started::countDown);
            started.await();
        } catch (IllegalStateException alreadyRunning) {
            // another UI test started the toolkit
        }
        Platform.setImplicitExit(false);
        Path library = Settings.dataDir().resolve("media-library.json");
        Files.deleteIfExists(library);
        app.unichat.service.picks.Libraries.forget();
        try {
            MockChatService svc = new MockChatService();
            svc.noAutoReplies();
            var item = new app.unichat.model.MediaLibrary.Item(app.unichat.model.MediaLibrary.Kind.STICKER, "mxc://demo/fav",
                    "image/png", 64, 64, null);
            svc.sendSticker("!family:demo", item, null).get();
            List<String> told = new java.util.concurrent.CopyOnWriteArrayList<>();
            app.unichat.api.WindowRoles roles = toldOfFavourites(svc, told);
            Stage[] window = new Stage[1];
            ThreadPane thread = FxWait.fx(() -> {
                window[0] = new Stage();
                window[0].setOpacity(0);
                MainView view = new MainView(svc, window[0], roles, () -> { }, url -> { });
                window[0].setScene(new Scene(view, 1100, 700));
                window[0].show();
                view.openChatId("!family:demo");
                return Present.of(find(view));
            });
            Message sticker = svc.messages("!family:demo").getLast();
            List<String> shown = new java.util.concurrent.CopyOnWriteArrayList<>(); // every text the window's toast takes
            FxWait.onFx(() -> ((javafx.scene.control.Label) Present.of(window[0].getScene().getRoot().lookup(".toast")))
                    .textProperty().addListener((o, was, now) -> shown.add(now)));
            FxWait.onFx(() -> {
                var menu = thread.actions().messageMenu(sticker);
                menu.getItems().stream().filter(i -> app.unichat.support.I18n.t("message.addFavorite").equals(i.getText()))
                        .findFirst().orElseThrow().fire();
            });
            FxWait.settled();
            assertEquals(List.of(item.url()), told, "asked of the window's picks, never kept by the window itself");
            String added = app.unichat.support.I18n.t("library.added", app.unichat.support.I18n.t("library.kind.sticker"));
            FxWait.until("the core's word shows", () -> shown.contains(added));
            assertEquals(List.of(added), shown, "the core's alone: the window says nothing of its own");
            var other = app.unichat.service.WindowViews.ofItsOwn(svc).composing().picks("another-window");
            assertTrue(other.favorites(app.unichat.model.MediaLibrary.Kind.STICKER).stream().anyMatch(i -> i.url().equals(item.url())),
                    "another window's picks have it");
            svc.stop();
            FxWait.onFx(window[0]::close);
        } finally {
            Files.deleteIfExists(library);
            app.unichat.service.picks.Libraries.forget();
        }
    }

    /** The window's roles, its picks telling {@code told} each favourite asked of them. */
    private static app.unichat.api.WindowRoles toldOfFavourites(MockChatService svc, List<String> told) throws ReflectiveOperationException {
        app.unichat.service.WindowViews.ofItsOwn(svc);
        app.unichat.api.WindowRoles roles = app.unichat.service.WindowSide.roles(svc, "favourites-window");
        app.unichat.api.Picks real = roles.picks();
        app.unichat.api.Picks picks = (app.unichat.api.Picks) java.lang.reflect.Proxy.newProxyInstance(
                Thread.currentThread().getContextClassLoader(), new Class<?>[] {app.unichat.api.Picks.class}, (p, m, args) -> {
                    if (m.getName().equals("toggleFavorite")) told.add(((app.unichat.model.MediaLibrary.Item) args[0]).url());
                    try {
                        return m.invoke(real, args);
                    } catch (java.lang.reflect.InvocationTargetException e) {
                        throw e.getCause();
                    }
                });
        var parts = app.unichat.api.WindowRoles.class.getRecordComponents();
        Object[] values = new Object[parts.length];
        Class<?>[] types = new Class<?>[parts.length];
        for (int i = 0; i < parts.length; i++) {
            types[i] = parts[i].getType();
            values[i] = parts[i].getType() == app.unichat.api.Picks.class ? picks : parts[i].getAccessor().invoke(roles);
        }
        return app.unichat.api.WindowRoles.class.getDeclaredConstructor(types).newInstance(values);
    }

    private static @Nullable ThreadPane find(Node n) {
        if (n instanceof ThreadPane t) return t;
        if (n instanceof Parent p) for (Node c : p.getChildrenUnmodifiable()) {
            ThreadPane t = find(c);
            if (t != null) return t;
        }
        return null;
    }
}
