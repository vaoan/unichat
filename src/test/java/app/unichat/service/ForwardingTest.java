package app.unichat.service;

import app.unichat.Present;
import app.unichat.model.Message;
import app.unichat.model.MessageType;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Forwarding: copies of the messages, in their order, to every chat chosen, saying where they came from only if asked. */
class ForwardingTest {
    private static final String FROM = "!family:demo";
    private static final String TO = "!mom:demo";
    private static final String ALSO = "!andres:demo";

    private static MockChatService svc() {
        MockChatService svc = new MockChatService();
        svc.noAutoReplies();
        return svc;
    }

    private static List<Message> sentTo(MockChatService svc, String chatId, int before) {
        List<Message> all = svc.messages(chatId);
        return all.subList(before, all.size());
    }

    @Test
    void copiesGoInOrderToEveryChatAndSayNothingByDefault() throws Exception {
        MockChatService svc = svc();
        List<Message> picked = svc.messages(FROM).stream().filter(m -> !m.isMedia() && m.type() == MessageType.TEXT).limit(3).toList();
        int to = svc.messages(TO).size();
        int also = svc.messages(ALSO).size();
        Forwarding.Job job = Forwarding.send(svc, picked, List.of(TO, ALSO), m -> null, true);
        job.done().get();
        assertEquals(List.of(6, 6, 0), List.of(job.total(), job.sent(), job.failed()), "each message to each chat, counted");
        for (List<Message> sent : List.of(sentTo(svc, TO, to), sentTo(svc, ALSO, also))) {
            assertEquals(picked.stream().map(Message::body).toList(), sent.stream().map(Message::body).toList());
            assertTrue(sent.stream().allMatch(Message::outgoing), "they go as mine");
            assertTrue(sent.stream().allMatch(m -> m.replyToId() == null), "a forward answers nothing");
        }
    }

    @Test
    void aNoteGoesBeforeEachRunOfMessagesItDescribes() throws Exception {
        MockChatService svc = svc();
        List<Message> picked = svc.messages(FROM).stream().filter(m -> m.type() == MessageType.TEXT).limit(4).toList();
        Function<Message, @Nullable String> bySender = m -> "↪ " + m.senderName();
        int to = svc.messages(TO).size();
        Forwarding.send(svc, picked, List.of(TO), bySender, true).done().get();
        List<String> expected = new java.util.ArrayList<>();
        String last = null;
        for (Message m : picked) {
            String line = Present.of(bySender.apply(m));
            if (!line.equals(last)) {
                last = line;
                expected.add(line);
            }
            expected.add(m.body());
        }
        assertEquals(expected, sentTo(svc, TO, to).stream().map(Message::body).toList());
    }

    @Test
    void theNoteIsPlainTextWhateverNameItHolds() throws Exception {
        MockChatService svc = svc();
        Message m = svc.messages(FROM).stream().filter(x -> x.type() == MessageType.TEXT).findFirst().orElseThrow();
        int to = svc.messages(TO).size();
        Forwarding.send(svc, List.of(m), List.of(TO), x -> "↪ Forwarded from *Ana*", true).done().get();
        Message note = sentTo(svc, TO, to).getFirst();
        assertEquals("↪ Forwarded from *Ana*", note.body());
        assertNull(note.html(), "a stranger's name with marks isn't formatted");
    }

    @Test
    void aWindowsCopyWithoutItsHtmlIsForwardedAsTheCoresOwn() throws Exception {
        MockChatService svc = svc();
        Message own = svc.messages(FROM).stream().filter(m -> !m.isMedia() && m.type() == MessageType.TEXT).findFirst().orElseThrow();
        own.setHtml("<b>" + own.body() + "</b>");
        // As it comes over the wire: its HTML never crosses (Message.html is transient).
        Message windows = new Message(own.id(), own.chatId(), own.senderId(), own.senderName(), own.outgoing(), own.timestamp());
        windows.setBody(own.body());
        assertNull(windows.html());
        svc.forward(TO, windows, false).get();
        assertEquals("<b>" + own.body() + "</b>", svc.messages(TO).getLast().html(), "the core's own copy, with its formatting");
        Message unknown = new Message("$nowhere", FROM, "@a:demo", "A", false, java.time.Instant.EPOCH);
        assertSame(unknown, Forwarding.own(svc, unknown), "one the core hasn't loaded goes as it came");
    }

    @Test
    void aCopyKeepsWhatItShowsButNotWhoOrWhatItAnswered() {
        Message from = new Message("$1", FROM, "@ana:demo", "Ana", false, java.time.Instant.EPOCH);
        from.setType(MessageType.IMAGE);
        from.setBody("la foto");
        from.setFileName("foto.jpg");
        from.setMediaUrl("mxc://s/foto");
        from.setMimeType("image/jpeg");
        from.setSize(800, 600);
        from.setFileSize(1234);
        from.setReplyToId("$0");
        Message into = new Message("~1", TO, "@me:demo", "Yo", true, java.time.Instant.now());
        Forwarding.copy(from, into);
        assertEquals(List.of(MessageType.IMAGE, "la foto", "foto.jpg", "mxc://s/foto", "image/jpeg", 800, 600, 1234L),
                List.of(into.type(), into.body(), into.fileName(), into.mediaUrl(), into.mimeType(), into.width(), into.height(), into.fileSize()));
        assertNull(into.replyToId());
    }

    @Test
    void cancelledWhatsLeftDoesntGo() throws Exception {
        CompletableFuture<Void> held = new CompletableFuture<>();
        int[] asked = {0};
        MockChatService slow = new MockChatService() {
            @Override public CompletableFuture<Void> forward(String chatId, Message message, boolean gifs) {
                asked[0]++;
                return held.thenCompose(v -> super.forward(chatId, message, gifs));
            }
        };
        slow.noAutoReplies();
        List<Message> picked = slow.messages(FROM).stream().filter(m -> m.type() == MessageType.TEXT).limit(3).toList();
        Forwarding.Job job = Forwarding.send(slow, picked, List.of(TO), m -> null, true);
        assertEquals(picked.getFirst(), job.current(), "says which one is going");
        job.cancel();
        held.complete(null);
        job.done().get();
        assertEquals(1, asked[0], "only the one going when cancelled");
        assertEquals(1, job.sent());
        assertTrue(job.finished() && job.cancelled());
    }

    /** A GIF no MP4 could be made of for Telegram: the job keeps why, for the forward bar; any other failure says nothing. */
    @Test
    void oneThatCantGoAsItIsSaysWhy() throws Exception {
        String why = "This GIF can't go to Telegram";
        Forwarding.Job job = Forwarding.send(failing(new CantSend(why)), first(2), List.of(TO), m -> null, true);
        job.done().get();
        assertEquals(List.of(0, 2), List.of(job.sent(), job.failed()));
        assertEquals(why, job.refused());

        Forwarding.Job other = Forwarding.send(failing(new java.io.IOException("connection reset")), first(1), List.of(TO), m -> null, true);
        other.done().get();
        assertEquals(1, other.failed());
        assertNull(other.refused(), "nothing to say but that it failed");
    }

    /** A service whose every forward fails with {@code err}, as the matrix one does, wrapped. */
    static MockChatService failing(Exception err) {
        MockChatService svc = new MockChatService() {
            @Override public CompletableFuture<Void> forward(String chatId, Message message, boolean gifs) {
                return CompletableFuture.failedFuture(new java.util.concurrent.CompletionException(err));
            }
        };
        svc.noAutoReplies();
        return svc;
    }

    private static List<Message> first(int n) {
        return svc().messages(FROM).stream().filter(m -> m.type() == MessageType.TEXT).limit(n).toList();
    }
}
