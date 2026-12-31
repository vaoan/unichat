package app.unichat.service;

import app.unichat.api.Timeline;
import app.unichat.api.Timeline.Act;
import app.unichat.api.Timeline.Asking;
import app.unichat.api.Timeline.MessageItem;
import app.unichat.model.Chat;
import app.unichat.model.MediaLibrary;
import app.unichat.model.Message;
import app.unichat.model.MessageType;
import app.unichat.model.Network;
import app.unichat.model.RoomFeatures;
import app.unichat.support.I18n;
import app.unichat.support.ManualLater;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutionException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A message's menu and hover buttons as the core offers them to every window ({@link Timeline}), and what it does itself. */
class MessageMenusTest {
    private static final Instant NOW = Instant.parse("2026-12-26T10:00:00Z");
    private static final String WHATSAPP = "{\"id\":\"wa\",\"edit\":2,\"edit_max_age\":900,\"delete\":2,\"delete_max_age\":172800,\"reply\":2,\"reaction\":2}";
    private static final List<String> SIX = List.of("❤️", "👍", "😂", "😮", "😢", "🙏");

    /** A service whose chats hold the messages a test gives them, and which records the reactions asked. */
    static class TimelineService extends ListedService {
        final List<String> reacted = new CopyOnWriteArrayList<>();

        void say(String chatId, Message... ms) {
            messages.put(chatId, new java.util.ArrayList<>(List.of(ms)));
        }

        @Override
        public CompletableFuture<Void> toggleReaction(String chatId, String messageId, String emoji) {
            reacted.add(messageId + " " + emoji);
            return CompletableFuture.completedFuture(null);
        }
    }

    private final TimelineService svc = new TimelineService();
    @SuppressWarnings("NullAway.Init") // the @BeforeEach starts them: a constructor that throws leaves the test half made (SpotBugs)
    private WindowViews views;
    @SuppressWarnings("NullAway.Init") // the @BeforeEach starts it
    private Timeline timeline;
    @SuppressWarnings("NullAway.Init") // the @BeforeEach starts it
    private Chat chat;

    @BeforeEach
    void start() throws java.io.IOException {
        freshLibrary(); // the run's data folder: no reactions nor favourites of another test's
        views = WindowViews.start(svc, WindowStates.inMemory(), new ManualLater(), Clock.fixed(NOW, ZoneId.of("UTC")));
        timeline = views.timeline("w");
        chat = whatsapp();
    }

    private Chat whatsapp() {
        Chat c = ListedService.chat("!c", Network.WHATSAPP, "Ana", NOW);
        try {
            c.setFeatures(RoomFeatures.parse(new ObjectMapper().readTree(WHATSAPP)));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
        svc.put(c);
        return c;
    }

    /** The media library every window shares, read again from nothing. */
    private static void freshLibrary() throws java.io.IOException {
        java.nio.file.Files.deleteIfExists(app.unichat.settings.Settings.dataDir().resolve("media-library.json"));
        app.unichat.service.picks.Libraries.forget();
    }

    @AfterEach
    void stop() throws java.io.IOException {
        freshLibrary();
        WindowViews.forget(svc);
        svc.stop();
    }

    private static Message text(String id, boolean mine, String body) {
        Message m = new Message(id, "!c", mine ? "@me" : "@ana", "Ana", mine, NOW.minusSeconds(60));
        m.setBody(body);
        return m;
    }

    private List<Act> acts(String id, Asking asking) {
        return timeline.menu("!c", id, asking).stream().map(MessageItem::act).toList();
    }


    @Test
    void aTextOfMineHasItsItemsInTheMenusOrder() {
        svc.say("!c", text("$1", true, "hola"));
        assertEquals(List.of(Act.REPLY, Act.COPY, Act.FORWARD, Act.PIN, Act.EDIT, Act.CAPTURE,
                Act.REACT, Act.REACT, Act.REACT, Act.REACT, Act.REACT, Act.REACT, Act.DELETE_FOR_ALL, Act.DELETE_SEVERAL),
                acts("$1", Asking.NONE));
        List<MessageItem> items = timeline.menu("!c", "$1", Asking.NONE);
        assertEquals(I18n.t("message.reply"), items.getFirst().label(), "in the person's words");
        assertEquals("hola", items.get(1).value(), "copy carries what it says");
        MessageItem firstReaction = items.get(6);
        assertTrue(firstReaction.separatorBefore(), "the reactions set apart");
        assertEquals(I18n.t("message.reactWith", "❤️"), firstReaction.label());
        MessageItem delete = items.get(12);
        assertTrue(delete.danger() && delete.separatorBefore(), "deleting is set apart, in red");
        assertEquals(items.size(), items.stream().map(MessageItem::id).distinct().count(), "every item its own id");
    }

    @Test
    void atMostFiveLinksAreOfferedEachCutToShow() {
        StringBuilder body = new StringBuilder();
        for (int i = 0; i < 7; i++) body.append("https://example.com/").append("x".repeat(40)).append(i).append(' ');
        svc.say("!c", text("$1", false, body.toString()));
        List<MessageItem> links = timeline.menu("!c", "$1", Asking.NONE).stream().filter(i -> i.act() == Act.OPEN_LINK).toList();
        assertEquals(5, links.size());
        assertTrue(links.getFirst().value().endsWith("0"), "the link whole, to open");
        assertEquals(I18n.t("message.openLink", "https://example.com/" + "x".repeat(19) + "…"), links.getFirst().label());
    }

    @Test
    void theAisItemsOnlyWithTheAiOnAndFixNotWhileFixing() {
        svc.say("!c", text("$1", true, "hola"));
        MessageMenus on = new MessageMenus(svc, svc::loaded, MessageMenus.Library.NONE, Clock.fixed(NOW, ZoneId.of("UTC")), () -> true, t -> { });
        MessageMenus off = new MessageMenus(svc, svc::loaded, MessageMenus.Library.NONE, Clock.fixed(NOW, ZoneId.of("UTC")), () -> false, t -> { });
        Message m = svc.messages("!c").getFirst();
        List<Act> withAi = on.menu(chat, m, Asking.NONE).stream().map(MessageItem::act).toList();
        assertTrue(withAi.containsAll(List.of(Act.REPLY_WITH_AI, Act.FIX)));
        List<Act> fixing = on.menu(chat, m, new Asking(true)).stream().map(MessageItem::act).toList();
        assertFalse(fixing.contains(Act.FIX), "its row already says it's being corrected");
        List<Act> without = off.menu(chat, m, Asking.NONE).stream().map(MessageItem::act).toList();
        assertFalse(without.contains(Act.REPLY_WITH_AI) || without.contains(Act.FIX));
    }

    @Test
    void aReplyGoesToWhatItAnswersAndAPhotoIsViewed() {
        Message photo = new Message("$1", "!c", "@ana", "Ana", false, NOW.minusSeconds(90));
        photo.setType(MessageType.IMAGE);
        photo.setMediaUrl("mxc://s/p");
        photo.setMimeType("image/jpeg");
        Message answer = text("$2", false, "¡qué bonita!");
        answer.setReplyToId("$1");
        svc.say("!c", photo, answer);
        assertEquals(Act.VIEW, timeline.menu("!c", "$1", Asking.NONE).getFirst().act());
        MessageItem go = timeline.menu("!c", "$2", Asking.NONE).getFirst();
        assertEquals(Act.GO_TO_REPLIED, go.act());
        assertEquals("$1", go.value());
    }

    @Test
    void aStickersFavouriteSaysWhichWayAndOffersItsSet() throws Exception {
        Message s = new Message("$1", "!c", "@ana", "Ana", false, NOW);
        s.setType(MessageType.STICKER);
        s.setMediaUrl("mxc://s/st");
        s.setMediaInfo(new ObjectMapper().readTree("{\"fi.mau.bridged_sticker\":{\"pack_url\":\"https://t.me/addstickers/cats\"}}"));
        svc.say("!c", s);
        List<MessageItem> notYet = timeline.menu("!c", "$1", Asking.NONE);
        assertTrue(notYet.stream().anyMatch(i -> i.act() == Act.ENLARGE), "a sticker can be enlarged");
        assertEquals(I18n.t("message.addFavorite"), label(notYet, Act.FAVORITE));
        MessageItem set = notYet.stream().filter(i -> i.act() == Act.SHOW_SET).findFirst().orElseThrow();
        assertEquals("https://t.me/addstickers/cats", set.value());
        assertTrue(views.composing().picks("w").toggleFavorite(MediaLibrary.of(s)), "made a favourite in the core's library");
        assertEquals(I18n.t("message.removeFavorite"), label(timeline.menu("!c", "$1", Asking.NONE), Act.FAVORITE),
                "the core's library says it's one: the window passes nothing");
    }

    private static String label(List<MessageItem> items, Act act) {
        return items.stream().filter(i -> i.act() == act).findFirst().orElseThrow().label();
    }

    @Test
    void aDeletedMessageOffersOnlyWhatItSaidAndNoReaction() {
        Message m = text("$1", false, "");
        m.setDeleted(true);
        svc.say("!c", m);
        assertEquals(List.of(Act.SAVED_TEXT), acts("$1", Asking.NONE));
        assertEquals(I18n.t("message.savedText"), timeline.menu("!c", "$1", Asking.NONE).getFirst().label());
        assertFalse(timeline.hover("!c", "$1").react());
    }

    @Test
    void theHoverOffersTheChatsReactionsAndReply() {
        svc.say("!c", text("$1", false, "hola"));
        Timeline.Hover h = timeline.hover("!c", "$1");
        assertTrue(h.react() && h.reply() && h.more());
        assertEquals(SIX, h.quick());
        assertEquals(Set.of(Act.REPLY, Act.COPY, Act.FORWARD, Act.PIN, Act.CAPTURE), timeline.offers("!c", "$1"));
    }

    /**
     * A row brings its hover bar and its pills: a window drew them asking the core for each row, and a slow core froze
     * it there (2026-12-30). What a row carries is what the core would answer for it.
     */
    @Test
    void eachRowCarriesItsHoverBarAndPills() {
        Message theirs = text("$1", false, "hola");
        theirs.addReaction("👍", "@ana");
        Message gone = text("$2", false, "");
        gone.setDeleted(true);
        svc.say("!c", theirs, gone);
        java.util.Map<String, Timeline.Look> looks = new java.util.HashMap<>();
        for (Timeline.Row r : timeline.rows("!c")) if (r instanceof Timeline.MessageRow mr) looks.put(mr.message().id(), mr.look());
        Timeline.Hover h = timeline.hover("!c", "$1");
        Timeline.Look one = app.unichat.Present.of(looks.get("$1"));
        Timeline.Look two = app.unichat.Present.of(looks.get("$2"));
        assertEquals(new Timeline.HoverBar(h.react(), h.reply()), one.hover(), "the hover's buttons, as asked on their own");
        assertEquals(timeline.reactions("!c", "$1"), one.reactions(), "its pills, as asked on their own");
        assertEquals(1, one.reactions().size());
        assertFalse(two.hover().react(), "a deleted one can't be reacted to");
        assertEquals(List.of(), two.reactions());
    }

    /**
     * A sticker a window is given rows of is seen, kept among the recents by the core building them: the window told
     * it from drawing each row, a call to the core that waited there (2026-12-30). A link's GIF, on the web, isn't kept,
     * and each message is seen once: the library's change redraws the rows, and seeing it at each build never ended.
     */
    @Test
    void theStickersOfTheRowsGivenAreKeptAmongTheRecentsEachOnce() throws Exception {
        Message sticker = text("$s", false, "");
        sticker.setType(MessageType.STICKER);
        sticker.setMediaUrl("mxc://s/sticker");
        Message web = text("$g", false, "");
        web.setType(MessageType.STICKER);
        web.setMediaUrl("https://example.org/gif.gif");
        svc.say("!c", sticker, web);
        app.unichat.api.Picks picks = views.composing().picks("w");
        assertEquals(List.of(), picks.recents(MediaLibrary.Kind.STICKER), "nothing seen yet");
        var _ = timeline.rows("!c");
        assertEquals(List.of("mxc://s/sticker"), picks.recents(MediaLibrary.Kind.STICKER).stream().map(MediaLibrary.Item::url).toList());
        picks.act(MediaLibrary.of(sticker), app.unichat.api.Picks.Act.REMOVE_RECENT).get(); // the person took it out of the recents
        var _ = timeline.rowsOf("!c", List.of("$s"));
        var _ = timeline.rows("!c");
        assertEquals(List.of(), picks.recents(MediaLibrary.Kind.STICKER), "each message seen once: a build never puts it back");
    }

    @Test
    void aChatWithMoreStickersThanAnyBoundSeesItsFirstOnesOnceToo() {
        Message[] many = new Message[4200];
        for (int i = 0; i < many.length; i++) {
            many[i] = text("$" + i, false, "");
            many[i].setType(MessageType.STICKER);
            many[i].setMediaUrl("mxc://s/sticker-" + i);
        }
        svc.say("!c", many);
        app.unichat.api.Picks picks = views.composing().picks("w");
        var _ = timeline.rows("!c");
        var _ = timeline.rows("!c"); // built again: the library's change redraws the rows
        List<String> recents = picks.recents(MediaLibrary.Kind.STICKER).stream().map(MediaLibrary.Item::url).toList();
        assertFalse(recents.contains("mxc://s/sticker-0"), "the chat's first sticker seen once, not again at each build: " + recents);
        assertEquals("mxc://s/sticker-4199", recents.getFirst(), "the latest seen first");
    }

    @Test
    void aMessageTheChatDoesntHaveOffersNothing() {
        assertEquals(List.of(), timeline.menu("!c", "$gone", Asking.NONE));
        assertEquals(Set.of(), timeline.offers("!c", "$gone"));
        assertFalse(timeline.hover("!nochat", "$1").react());
        assertEquals(List.of(), timeline.reactions("!c", "$gone"));
        assertNull(timeline.header("!nochat"), "no header for a chat the session doesn't have");
    }

    @Test
    void pinningIsTheCoresAndTheMenuSaysUnpinAfter() throws Exception {
        svc.say("!c", text("$1", false, "importante"));
        String pinId = timeline.menu("!c", "$1", Asking.NONE).stream().filter(i -> i.act() == Act.PIN).findFirst().orElseThrow().id();
        timeline.act("!c", "$1", pinId, Asking.NONE).get();
        PinnedMessages pins = PinnedMessages.get();
        try {
            assertTrue(pins.isPinned(pins.keyFor(chat), svc.messages("!c").getFirst()));
            MessageItem unpin = timeline.menu("!c", "$1", Asking.NONE).stream().filter(i -> i.act() == Act.UNPIN).findFirst().orElseThrow();
            assertEquals(I18n.t("message.unpin"), unpin.label());
            timeline.act("!c", "$1", unpin.id(), Asking.NONE).get();
            assertFalse(pins.isPinned(pins.keyFor(chat), svc.messages("!c").getFirst()));
        } finally {
            pins.unpin(pins.keyFor(chat), "$1");
        }
    }

    @Test
    void savingALinkIsTheCoresAndTellsTheWindowWhere() throws Exception {
        svc.say("!c", text("$1", false, "mira https://a.example/x"));
        List<String> saved = new CopyOnWriteArrayList<>();
        java.nio.file.Path folder = java.nio.file.Path.of("Unichat", "Ana");
        Saving saving = (Saving) java.lang.reflect.Proxy.newProxyInstance(Thread.currentThread().getContextClassLoader(), new Class<?>[] {Saving.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "folder" -> folder;
                    case "saveLink" -> {
                        saved.add(((Message) args[0]).id() + " " + args[1]);
                        yield CompletableFuture.completedFuture(true);
                    }
                    default -> method.invoke(Saving.NONE, args);
                });
        Runnable back = Savings.answer(svc, saving);
        List<String> told = new CopyOnWriteArrayList<>();
        views.toasts().listen("w", t -> told.add(t.text()));
        try {
            MessageItem item = timeline.menu("!c", "$1", Asking.NONE).stream().filter(i -> i.act() == Act.SAVE_LINK).findFirst().orElseThrow();
            assertEquals("https://a.example/x", item.value());
            timeline.act("!c", "$1", item.id(), Asking.NONE).get();
            assertEquals(List.of("$1 https://a.example/x"), saved, "what the link leads to, saved by the core");
            assertTrue(told.contains(I18n.t("message.savingLink", app.unichat.support.Folders.shown(folder))), "this window is told where: " + told);
        } finally {
            views.toasts().listen("w", null);
            back.run();
        }
    }

    @Test
    void aMenuLooksForWhatItAnswersInTheRowsDrawnWithoutCopyingTheChat() {
        java.util.concurrent.atomic.AtomicInteger copies = new java.util.concurrent.atomic.AtomicInteger();
        TimelineService counting = new TimelineService() {
            @Override public List<Message> messages(String chatId) {
                copies.incrementAndGet();
                return super.messages(chatId);
            }
        };
        counting.put(chat);
        Message original = text("$0", false, "¿vienes?");
        Message reply = text("$1", true, "sí");
        reply.setReplyToId("$0");
        counting.say("!c", original, reply);
        WindowViews own = WindowViews.start(counting, WindowStates.inMemory(), new ManualLater(), Clock.fixed(NOW, ZoneId.of("UTC")));
        try {
            Timeline t = own.timeline("w");
            var _ = t.rows("!c");
            int afterRows = copies.get();
            var _ = t.hover("!c", "$1");
            var _ = t.reactions("!c", "$1");
            assertTrue(t.menu("!c", "$1", Asking.NONE).stream().anyMatch(i -> i.act() == Act.GO_TO_REPLIED && i.value().equals("$0")));
            assertEquals(afterRows, copies.get(), "the rows' messages, never the whole chat copied again for each");
        } finally {
            WindowViews.forget(counting);
            counting.stop();
        }
    }

    @Test
    void anItemNoLongerOfferedOrAWindowsOwnIsRefused() {
        svc.say("!c", text("$1", false, "hola"));
        ExecutionException gone = assertThrows(ExecutionException.class, () -> timeline.act("!c", "$1", "UNPIN", Asking.NONE).get());
        assertEquals(I18n.t("menu.gone"), java.util.Objects.requireNonNull(gone.getCause()).getMessage(), "not pinned: nothing to unpin");
        assertThrows(ExecutionException.class, () -> timeline.act("!c", "$1", "COPY", Asking.NONE).get(), "copying is the window's");
        assertThrows(ExecutionException.class, () -> timeline.act("!c", "$gone", "PIN", Asking.NONE).get());
    }

    /** Reacting is the core's: one put on counts towards the quick ones, one taken away doesn't, the window counts nothing. */
    @Test
    void aReactionPutOnCountsTowardsTheQuickOnesAndOneTakenAwayDoesnt() throws Exception {
        Message theirs = text("$1", false, "hola");
        svc.say("!c", theirs);
        timeline.react("!c", "$1", "🫠").get();
        assertEquals(List.of("$1 🫠"), svc.reacted, "put on through the service");
        assertEquals("🫠", timeline.hover("!c", "$1").quick().getFirst(), "the one used comes first");
        assertEquals(SIX.size(), timeline.hover("!c", "$1").quick().size(), "still six");
        theirs.addReaction("🔥", MockChatService.ME);
        for (int i = 0; i < 3; i++) timeline.react("!c", "$1", "🔥").get(); // already mine: taken away, three times
        assertEquals("🫠", timeline.hover("!c", "$1").quick().getFirst(), "taking one away is no use of it");
        ExecutionException gone = assertThrows(ExecutionException.class, () -> timeline.react("!c", "$gone", "🫠").get());
        assertEquals(I18n.t("menu.gone"), java.util.Objects.requireNonNull(gone.getCause()).getMessage());
    }

    /** A reply far back: the core asks for it on its own, says it's coming, and tells the window when it came. */
    @Test
    void aReplyFarBackIsAskedForAndTheWindowToldWhenItComes() {
        CompletableFuture<@org.jspecify.annotations.Nullable Message> farOne = new CompletableFuture<>();
        java.util.concurrent.atomic.AtomicInteger asks = new java.util.concurrent.atomic.AtomicInteger();
        TimelineService far = new TimelineService() {
            @Override public CompletableFuture<@org.jspecify.annotations.Nullable Message> message(String chatId, String messageId) {
                asks.incrementAndGet();
                if ("$old".equals(messageId)) return farOne;
                return CompletableFuture.completedFuture(null);
            }
        };
        far.put(chat);
        Message reply = text("$1", false, "sí");
        reply.setReplyToId("$old");
        Message lost = text("$2", false, "también");
        lost.setReplyToId("$lost");
        far.say("!c", reply, lost);
        WindowViews own = WindowViews.start(far, WindowStates.inMemory(), new ManualLater(), Clock.fixed(NOW, ZoneId.of("UTC")));
        List<String> told = new CopyOnWriteArrayList<>();
        Timeline t = own.timeline("w");
        try {
            t.onChanged(told::add);
            assertEquals(Timeline.Quoted.LOADING, quote(t, "$1").state());
            assertEquals(I18n.t("message.loadingOriginal"), quote(t, "$1").text());
            assertEquals(Timeline.Quoted.NOT_LOADED, quote(t, "$2").state());
            var _ = t.rows("!c");
            assertTrue(told.isEmpty(), "nothing to tell while it's coming");
            Message original = text("$old", true, "¿vienes?");
            farOne.complete(original);
            assertEquals(List.of("!c"), told, "told once it came");
            Timeline.Reply came = quote(t, "$1");
            assertEquals(new Timeline.Reply("$old", Timeline.Quoted.FETCHED, I18n.t("common.you"), "¿vienes?",
                    I18n.t("a11y.replyingTo", I18n.t("a11y.toYou"))), came);
            int before = asks.get();
            var _ = t.rows("!c");
            assertEquals(before + 1, asks.get(), "one not had isn't asked again at each redraw, only the one that came is read again");
            t.opened("!c");
            var _ = t.rows("!c");
            assertEquals(before + 3, asks.get(), "opening the chat again asks again for what wasn't had");
        } finally {
            t.onChanged(null);
            WindowViews.forget(far);
            far.stop();
        }
    }

    /** Over the wire each call makes the window's Timeline again: an original not had is still not asked at each redraw. */
    @Test
    void anOriginalNotHadIsntAskedAgainByTheNextCallsTimeline() {
        java.util.concurrent.atomic.AtomicInteger asks = new java.util.concurrent.atomic.AtomicInteger();
        TimelineService far = new TimelineService() {
            @Override public CompletableFuture<@org.jspecify.annotations.Nullable Message> message(String chatId, String messageId) {
                asks.incrementAndGet();
                return CompletableFuture.completedFuture(null);
            }
        };
        far.put(chat);
        Message lost = text("$2", false, "también");
        lost.setReplyToId("$lost");
        far.say("!c", lost);
        WindowViews own = WindowViews.start(far, WindowStates.inMemory(), new ManualLater(), Clock.fixed(NOW, ZoneId.of("UTC")));
        try {
            var _ = own.timeline("w").rows("!c");
            var _ = own.timeline("w").rows("!c");
            var _ = own.timeline("w").rows("!c");
            assertEquals(1, asks.get(), "asked once, whichever Timeline the window's call has");
        } finally {
            WindowViews.forget(far);
            far.stop();
        }
    }

    private static Timeline.Reply quote(Timeline t, String id) {
        for (Timeline.Row r : t.rows("!c")) {
            if (r instanceof Timeline.MessageRow mr && mr.message().id().equals(id)) return java.util.Objects.requireNonNull(mr.look().reply());
        }
        throw new AssertionError("no row " + id);
    }
}
