package app.unichat.matrix;

import app.unichat.model.LinkPreview;
import app.unichat.model.MatrixIds;
import app.unichat.model.Message;
import app.unichat.model.MessageType;
import app.unichat.model.Network;
import app.unichat.support.I18n;
import com.fasterxml.jackson.databind.JsonNode;
import org.jspecify.annotations.Nullable;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/** Reading Matrix events and names: pure functions, no state. */
final class SyncEvents {
    private SyncEvents() {}

    /** Bridges append the network to puppet names ("Ana (WA)"); the app shows a network badge instead. */
    private static final java.util.regex.Pattern NETWORK_SUFFIX = java.util.regex.Pattern.compile(
            "\\s*\\((WA|WhatsApp|Telegram|Signal|Instagram|Facebook|Messenger|Discord|Slack|Google Messages|GMessages|SMS|Twitter|X|LinkedIn)\\)$");

    static @Nullable String cleanName(@Nullable String name) {
        if (name == null) return null;
        String n = NETWORK_SUFFIX.matcher(name).replaceFirst("");
        return n.isBlank() ? name : n;
    }

    /** Sets type, body, media fields from a message content (also used for m.new_content). */
    static void applyContent(Message m, @Nullable String msgtype, @Nullable String body, JsonNode content) {
        MessageType t = switch (msgtype == null ? "" : msgtype) {
            case "m.emote" -> MessageType.EMOTE;
            case "m.notice" -> MessageType.NOTICE;
            case "m.image" -> MessageType.IMAGE;
            case "m.video" -> MessageType.VIDEO;
            case "m.audio" -> MessageType.AUDIO;
            case "m.file" -> MessageType.FILE;
            case "m.sticker" -> MessageType.STICKER;
            default -> MessageType.TEXT;
        };
        String b = body == null ? "" : body;
        String html = MessageHtml.of(content);
        List<String> buttons = List.of();
        if (BusinessMessages.is(content)) {
            BusinessMessages.Parsed p = BusinessMessages.parse(b, html, I18n.t("business.order"));
            b = p.body();
            html = p.html();
            buttons = p.buttons();
        }
        m.setButtons(buttons);
        m.setType(t);
        if (!m.isMedia()) {
            List<LinkPreview> previews = MessageHtml.previews(content);
            String own = MessageHtml.withoutEmbedText(b, html);
            m.setBody(own);
            m.setHtml(html);
            m.setLinkPreviews(previews);
            String extra = (own.equals(b) || html == null ? "" : MessageHtml.text(html))
                    + previews.stream().map(p -> " " + p.title() + " " + p.description()).collect(java.util.stream.Collectors.joining());
            m.setHtmlText(extra.isBlank() ? null : extra.strip());
            return;
        }
        String url = text(content, "url");
        if (url == null && content.has("file")) {
            m.setType(MessageType.TEXT);
            m.setBody(I18n.t("sync.encryptedFile"));
            return;
        }
        String filename = text(content, "filename");
        if (filename != null && !filename.equals(b)) {
            m.setFileName(filename);
            m.setBody(b);
            m.setHtml(m.caption() == null ? null : html); // the caption's formatting, drawn under the file
        } else {
            m.setFileName(b.isEmpty() ? null : b);
            m.setBody("");
            m.setHtml(null);
        }
        applyMedia(m, content);
    }

    /** The file's own fields: its address, info, size, type and a voice note's waveform (the caption and name aside). */
    static void applyMedia(Message m, JsonNode content) {
        m.setMediaUrl(text(content, "url"));
        m.setExternalUrl(text(content, "external_url"));
        JsonNode info = content.path("info");
        if (info.isObject()) m.setMediaInfo(info);
        m.setMimeType(text(info, "mimetype"));
        m.setSize(info.path("w").asInt(0), info.path("h").asInt(0));
        m.setFileSize(info.path("size").asLong(0));
        m.setVoiceWaveform(m.type() == MessageType.AUDIO && content.has(VOICE) ? waveform(content.path(AUDIO).path("waveform")) : null);
    }

    /**
     * My echo shows the file from disk (a {@code file:} address, opened only as ours); once its event comes it takes the
     * server's, which is what forwarding, saving and the next start use.
     */
    static boolean takesServerMedia(Message known, JsonNode content) {
        String url = known.mediaUrl();
        return known.outgoing() && url != null && url.startsWith("file:")
                && app.unichat.model.Mxc.parse(text(content, "url")) != null;
    }

    static final String VOICE = "org.matrix.msc3245.voice";
    static final String AUDIO = "org.matrix.msc1767.audio";
    /** As many bars as any network draws: a stranger's longer list goes no further. */
    private static final int MAX_BARS = 1000;

    /** A voice note's waveform as the MSC writes it, each value 0 to 1024; anything else in it left out. */
    private static List<Integer> waveform(JsonNode wave) {
        List<Integer> bars = new ArrayList<>();
        for (JsonNode v : wave) {
            if (bars.size() == MAX_BARS) break;
            if (v.isInt()) bars.add(Math.clamp(v.asInt(), 0, 1024));
        }
        return bars;
    }

    /** Removes the "> quoted" reply fallback that precedes the real body. */
    static @Nullable String stripReplyFallback(@Nullable String body) {
        if (body == null || !body.startsWith(">")) return body;
        String[] lines = body.split("\n", -1);
        int i = 0;
        while (i < lines.length && lines[i].startsWith(">")) i++;
        if (i < lines.length && lines[i].isEmpty()) i++;
        if (i >= lines.length) return body;
        return String.join("\n", java.util.Arrays.copyOfRange(lines, i, lines.length));
    }

    /** Rooms with a room (or per-room override) push rule that does not notify. */
    static Set<String> mutedRoomsFrom(JsonNode pushRules) {
        Set<String> muted = new HashSet<>();
        JsonNode global = pushRules.path("global");
        for (JsonNode rule : global.path("room")) {
            if (rule.path("enabled").asBoolean(true) && isSilent(rule.path("actions"))) {
                String id = text(rule, "rule_id");
                if (id != null) muted.add(id);
            }
        }
        for (JsonNode rule : global.path("override")) {
            String id = text(rule, "rule_id");
            if (id == null || !id.startsWith("!") || !rule.path("enabled").asBoolean(true)) continue;
            if (isSilent(rule.path("actions"))) muted.add(id);
        }
        return muted;
    }

    static boolean isSilent(JsonNode actions) {
        if (!actions.isArray() || actions.isEmpty()) return true;
        for (JsonNode a : actions) if ("dont_notify".equals(a.asText())) return true;
        return false;
    }

    /** Name for a user whose profile isn't known yet: "+57300…" for phone puppets, else "Contacto de WhatsApp". */
    static String fallbackName(String userId) {
        String local = MatrixIds.localpart(userId);
        Network n = Network.fromUserId(userId);
        String prefix = n == null ? null : n.puppetPrefix();
        if (n == null || prefix == null || !local.startsWith(prefix)) return local;
        String rest = local.substring(prefix.length());
        if (rest.matches("\\d{6,15}")) return "+" + rest;
        return I18n.t("sync.contactOf", n.displayName());
    }

    /** True if {@code userId} is a bridge bot (e.g. {@code @whatsappbot:server}). */
    static boolean isBot(@Nullable String userId) {
        Network n = Network.fromUserId(userId);
        return n != null && Objects.equals(MatrixIds.localpart(userId), n.botLocalpart());
    }

    /**
     * True if {@code userId} is one's own bridge's bot: named as one ({@link #isBot}) and on {@code me}'s server, where only
     * the bridge can make it. A {@code @whatsappbot:} elsewhere is a stranger, never the chat login commands go through.
     */
    static boolean isOwnBot(@Nullable String userId, String me) {
        return userId != null && isBot(userId) && MatrixIds.server(userId).equals(MatrixIds.server(me));
    }

    /**
     * The bot chat's rule, for the model ({@code RoomFields}) and for a room as it came ({@link BotChatShape}): not a space
     * nor a portal ({@code bridged}: a bridge's own info, {@link #bridgeSpeaksFor}), the others all one's own bridges'
     * bots, two in it at most.
     */
    static boolean isBotChat(boolean space, boolean bridged, java.util.Collection<String> others, int members, String me) {
        if (space || bridged || others.isEmpty()) return false;
        for (String u : others) if (!isOwnBot(u, me)) return false;
        return members <= 2;
    }

    /**
     * Whether a bridge info event ({@code m.bridge}) from {@code sender} is the bridge's own: sent by its bot or one of
     * its puppets on the person's own server (only the bridge's appservice can be those users), for the network the
     * event names. Any member with the power to send state could send one, and make a room look like any network's.
     */
    static boolean bridgeSpeaksFor(@Nullable String sender, @Nullable String protocol, String me) {
        Network n = Network.fromUserId(sender);
        return n != null && sender != null && MatrixIds.server(sender).equals(MatrixIds.server(me))
            && (protocol == null || Network.fromProtocolId(protocol) == n);
    }

    static JsonNode prevContent(JsonNode ev) {
        JsonNode p = ev.path("unsigned").path("prev_content");
        return p.isMissingNode() ? ev.path("prev_content") : p;
    }

    static @Nullable String text(@Nullable JsonNode node, String field) {
        if (node == null) return null;
        JsonNode v = node.get(field);
        return v != null && v.isTextual() ? v.asText() : null;
    }

    static @Nullable String blankToNull(@Nullable String s) { return s == null || s.isBlank() ? null : s; }

    static List<String> strings(JsonNode arr) {
        List<String> out = new ArrayList<>();
        for (JsonNode n : arr) if (n.isTextual()) out.add(n.asText());
        return List.copyOf(out);
    }

    /** Who's in it, from the sync's summary: the heroes and how many joined and are invited. */
    static void applySummary(MatrixRoom room, JsonNode summary) {
        if (summary.has("m.heroes")) room.heroes = strings(summary.get("m.heroes"));
        if (summary.has("m.joined_member_count")) room.joinedCount = summary.get("m.joined_member_count").asInt();
        if (summary.has("m.invited_member_count")) room.invitedCount = summary.get("m.invited_member_count").asInt();
    }

    /** The server's unread and mention counts, when it sent them. */
    static void applyUnread(MatrixRoom room, JsonNode un) {
        if (un.has("notification_count")) room.chat.setUnreadCount(un.get("notification_count").asInt());
        if (un.has("highlight_count")) room.chat.setMentionCount(un.get("highlight_count").asInt());
    }
}
