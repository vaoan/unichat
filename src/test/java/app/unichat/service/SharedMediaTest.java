package app.unichat.service;

import app.unichat.api.Timeline;
import app.unichat.api.Timeline.SharedItem;
import app.unichat.api.Timeline.Shelf;
import app.unichat.api.Timeline.ShelfKind;
import app.unichat.model.Message;
import app.unichat.model.MessageType;
import app.unichat.model.Network;
import app.unichat.support.I18n;
import app.unichat.support.ManualLater;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** What was shared in a chat, by kind, as every window's profile shows it ({@link Timeline#shared}). */
class SharedMediaTest {
    private static final ZoneId UTC = ZoneId.of("UTC");

    private static Message m(String id, MessageType type, @Nullable String body, boolean media) {
        Message x = new Message(id, "!c", "@a", "Ana", false, Instant.parse("2026-11-10T10:00:00Z"));
        x.setType(type);
        x.setBody(body);
        if (media) x.setMediaUrl("mxc://s/" + id);
        return x;
    }

    private static List<String> ids(Shelf s) { return s.items().stream().map(SharedItem::messageId).toList(); }

    private static Shelf shelf(Timeline.SharedView v, ShelfKind k) {
        return v.shelves().stream().filter(s -> s.kind() == k).findFirst().orElseThrow();
    }

    @Test
    void eachThingOnItsShelfNewestFirstWithoutStickersNorDeleted() {
        Message gone = m("p0", MessageType.IMAGE, null, true);
        gone.setDeleted(true);
        Timeline.SharedView v = SharedMedia.of(List.of(
                m("p1", MessageType.IMAGE, null, true), gone, m("v1", MessageType.VIDEO, null, true),
                m("s1", MessageType.STICKER, null, true), m("t1", MessageType.TEXT, "mira https://a.org/x y https://b.org", false),
                m("f1", MessageType.FILE, null, true), m("a1", MessageType.AUDIO, null, true), m("p2", MessageType.IMAGE, null, true)), UTC);
        assertEquals(List.of(ShelfKind.PHOTOS, ShelfKind.VIDEOS, ShelfKind.AUDIOS, ShelfKind.LINKS, ShelfKind.FILES),
                v.shelves().stream().map(Shelf::kind).toList());
        assertEquals(List.of("p2", "p1"), ids(shelf(v, ShelfKind.PHOTOS)));
        assertEquals(List.of("v1"), ids(shelf(v, ShelfKind.VIDEOS)));
        assertEquals(List.of("a1"), ids(shelf(v, ShelfKind.AUDIOS)), "audio on its own shelf");
        assertEquals(List.of("f1"), ids(shelf(v, ShelfKind.FILES)), "and documents on theirs");
        assertEquals(List.of("https://a.org/x", "https://b.org"), shelf(v, ShelfKind.LINKS).items().stream().map(SharedItem::url).toList());
        assertEquals(I18n.t("info.shelf.PHOTOS", 2), shelf(v, ShelfKind.PHOTOS).label(), "its name with its count");
        assertEquals(I18n.t("info.voiceNote"), shelf(v, ShelfKind.AUDIOS).items().getFirst().title());
        assertEquals("Ana · " + java.time.format.DateTimeFormatter.ofPattern("d MMM yyyy", java.util.Locale.ROOT).withLocale(I18n.locale())
                .format(Instant.parse("2026-11-10T10:00:00Z").atZone(UTC)), shelf(v, ShelfKind.PHOTOS).items().getFirst().detail());
    }

    @Test
    void atMostSixtyOfEachKind() {
        List<Message> many = new ArrayList<>();
        for (int i = 0; i < 70; i++) many.add(m("p" + i, MessageType.IMAGE, null, true));
        assertEquals(SharedMedia.MAX, shelf(SharedMedia.of(many, UTC), ShelfKind.PHOTOS).count());
    }

    @Test
    void aChatThatHidesItSharesNothingAndTheGalleryStepsThroughPictures() {
        java.util.concurrent.atomic.AtomicBoolean hidden = new java.util.concurrent.atomic.AtomicBoolean();
        MessageMenusTest.TimelineService svc = new MessageMenusTest.TimelineService() {
            @Override public boolean mediaHidden(String id) { return hidden.get(); }
        };
        WindowViews views = WindowViews.start(svc, WindowStates.inMemory(), new ManualLater(), Clock.systemUTC());
        try {
            svc.put(ListedService.chat("!c", Network.TELEGRAM, "Ana", Instant.EPOCH));
            Message doc = m("d1", MessageType.FILE, null, true);
            doc.setFileName("IMG_1.jpg");
            svc.say("!c", m("p1", MessageType.IMAGE, null, true), m("v1", MessageType.VIDEO, null, true), doc);
            Timeline t = views.timeline("w");
            assertEquals(List.of("p1", "d1"), t.gallery("!c", "d1"), "photos and pictures sent as documents, in order");
            assertEquals(List.of("v1"), t.gallery("!c", "v1"), "anything else alone");
            assertEquals(3, t.shared("!c").shelves().size());
            hidden.set(true);
            assertEquals(List.of(), t.shared("!c").shelves(), "hidden by the chat's options");
        } finally {
            WindowViews.forget(svc);
            svc.stop();
        }
    }
}
