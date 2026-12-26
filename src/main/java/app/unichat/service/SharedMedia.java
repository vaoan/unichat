package app.unichat.service;

import app.unichat.api.Timeline.SharedItem;
import app.unichat.api.Timeline.SharedView;
import app.unichat.api.Timeline.Shelf;
import app.unichat.api.Timeline.ShelfKind;
import app.unichat.model.FileNames;
import app.unichat.model.Message;
import app.unichat.model.MessageType;
import app.unichat.support.Formats;
import app.unichat.support.I18n;
import app.unichat.support.Urls;

import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * What was shared in a chat, by kind (photos, videos, audio, links, files), newest first, as every window's profile
 * shows it: what each thing says and who sent it when. Stickers aren't shared things, nor what was deleted. Pure, tested.
 */
public final class SharedMedia {
    /** At most this many of each kind. */
    static final int MAX = 60;
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("d MMM yyyy", java.util.Locale.ROOT);

    private SharedMedia() {}

    /** {@code messages}' shared things (oldest first, as a chat holds them), said in {@code zone}. */
    public static SharedView of(List<Message> messages, ZoneId zone) {
        Map<ShelfKind, List<SharedItem>> by = new EnumMap<>(ShelfKind.class);
        for (ShelfKind k : ShelfKind.values()) by.put(k, new ArrayList<>());
        for (int i = messages.size() - 1; i >= 0; i--) {
            Message m = messages.get(i);
            if (m.deleted()) continue;
            if (m.mediaUrl() != null) {
                switch (m.type()) {
                    case IMAGE -> add(on(by, ShelfKind.PHOTOS), new SharedItem(m.id(), m.mediaUrl(), "", byWhom(m, zone)));
                    case VIDEO -> add(on(by, ShelfKind.VIDEOS), new SharedItem(m.id(), thumbnail(m), "", byWhom(m, zone)));
                    case AUDIO -> add(on(by, ShelfKind.AUDIOS), audio(m, zone)); // voice notes and music: heard there, not opened elsewhere
                    case FILE -> add(on(by, ShelfKind.FILES), file(m, zone));
                    default -> { } // stickers aren't shared things
                }
            }
            for (String url : Urls.in(m.body())) add(on(by, ShelfKind.LINKS), new SharedItem(m.id(), url, url, byWhom(m, zone)));
        }
        List<Shelf> shelves = new ArrayList<>();
        for (ShelfKind k : ShelfKind.values()) {
            List<SharedItem> items = on(by, k);
            if (!items.isEmpty()) shelves.add(new Shelf(k, items.size(), I18n.t("info.shelf." + k.name(), items.size()), List.copyOf(items)));
        }
        return new SharedView(List.copyOf(shelves));
    }

    private static List<SharedItem> on(Map<ShelfKind, List<SharedItem>> by, ShelfKind k) {
        return java.util.Objects.requireNonNull(by.get(k), "every kind has its list");
    }

    private static void add(List<SharedItem> to, SharedItem item) {
        if (to.size() < MAX) to.add(item);
    }

    /** The picture the sender attached to a video, "" for none (a play sign then). */
    private static String thumbnail(Message m) {
        com.fasterxml.jackson.databind.JsonNode info = m.mediaInfo();
        String thumb = info == null ? "" : info.path("thumbnail_url").asText("");
        return thumb.startsWith("mxc://") ? thumb : "";
    }

    /** A voice note, or a song by its name. */
    private static SharedItem audio(Message m, ZoneId zone) {
        String mime = m.mimeType();
        boolean voiceNote = mime != null && mime.startsWith("audio/ogg");
        String file = m.fileName();
        return new SharedItem(m.id(), "", voiceNote || file == null ? I18n.t("info.voiceNote") : file, byWhom(m, zone));
    }

    /** Its name (a safe one made up when it came without), its size, who and when. */
    private static SharedItem file(Message m, ZoneId zone) {
        String given = m.fileName();
        String name = given == null || given.isBlank() ? FileNames.forMessage(m, zone) : given;
        return new SharedItem(m.id(), "", name, (m.fileSize() > 0 ? Formats.fileSize(m.fileSize()) + " · " : "") + byWhom(m, zone));
    }

    private static String byWhom(Message m, ZoneId zone) {
        String who = m.outgoing() ? I18n.t("common.you") : java.util.Objects.requireNonNullElse(m.senderName(), "");
        return who + " · " + DAY.withLocale(I18n.locale()).format(m.timestamp().atZone(zone));
    }
}
