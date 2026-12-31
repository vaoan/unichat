package app.unichat.model;

import app.unichat.support.I18n;
import org.jspecify.annotations.Nullable;

import java.time.Instant;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * One message of a chat. Mutable: services update it in place (edits, reactions, status)
 * and then fire {@link app.unichat.service.ChatService.Listener#messagesChanged}.
 */
public final class Message {
    private final String id;
    private final String chatId;
    private final String senderId;
    private final @Nullable String senderName;
    private final boolean outgoing;
    private final Instant timestamp;
    private MessageType type = MessageType.TEXT;
    private String body = "";
    private @Nullable String mediaUrl;
    private @Nullable String fileName;
    private @Nullable String mimeType;
    private long fileSize;
    private int width;
    private int height;
    private @Nullable String replyToId;
    private boolean edited;
    private boolean deleted;
    private MessageStatus status = MessageStatus.SENT;
    /** Why it's still going or didn't go, in the person's words ("Waiting for connection…"), or null. */
    private @Nullable String sendNote;
    /** emoji -> user ids that reacted with it, in insertion order. Never changed: replaced whole, so the UI can read it while the sync thread writes. */
    private volatile Map<String, Set<String>> reactions = Map.of();

    private static final String EMOTE_COMMAND = "/me ";

    public Message(String id, String chatId, String senderId, @Nullable String senderName, boolean outgoing, Instant timestamp) {
        this.id = id;
        this.chatId = chatId;
        this.senderId = senderId;
        this.senderName = senderName;
        this.outgoing = outgoing;
        this.timestamp = timestamp;
    }

    public String id() { return id; }
    public String chatId() { return chatId; }
    public String senderId() { return senderId; }
    public String senderName() { return senderName == null || senderName.isBlank() ? senderId : senderName; }
    public boolean outgoing() { return outgoing; }
    public Instant timestamp() { return timestamp; }
    public MessageType type() { return type; }
    public void setType(MessageType type) { this.type = type; }
    public String body() { return body; }
    /** A stranger's text, cleaned of what breaks how it's drawn ({@link StrangerText}). */
    public void setBody(@Nullable String body) { this.body = body == null ? "" : StrangerText.clean(body); }
    public @Nullable String mediaUrl() { return mediaUrl; }
    public void setMediaUrl(@Nullable String mediaUrl) { this.mediaUrl = mediaUrl; }
    /** The event's original {@code info} (e.g. fi.mau.bridged_sticker), kept so a sticker can be sent again natively. */
    private @Nullable String externalUrl;
    /** Where the message lives on its network, when the bridge says (an Instagram reel's page). */
    public @Nullable String externalUrl() { return externalUrl; }
    public void setExternalUrl(@Nullable String url) { this.externalUrl = url; }

    /** Past this, a video waits to be opened: it may be a whole clip, and it would download by itself. */
    private static final long INLINE_MAX_BYTES = 2L * 1024 * 1024;
    private static final long INLINE_MAX_MS = 15_000;

    /**
     * Whether a video plays in the timeline by itself (muted, looping), like a GIF: GIFs that bridges deliver as video,
     * stickers that came as video, and short clips, going by the size and duration the bridge reports.
     */
    public boolean playsInline() {
        if (mediaUrl == null) return false;
        // Lottie (video/lottie+json, Telegram's animated stickers) is drawn as an animation, not played.
        if (type == MessageType.STICKER) return mimeType != null && mimeType.startsWith("video/") && !mimeType.contains("lottie");
        if (type != MessageType.VIDEO || mediaInfo == null) return false;
        if (mediaInfo.path("fi.mau.gif").asBoolean(false)) return true;
        long ms = mediaInfo.path("duration").asLong(0);
        return fileSize > 0 && fileSize <= INLINE_MAX_BYTES && ms <= INLINE_MAX_MS;
    }

    /** A GIF, however it came: a picture of that type, or a video the bridge marks as one (WhatsApp, Telegram). */
    public boolean isGif() {
        if ("image/gif".equals(mimeType)) return type == MessageType.IMAGE;
        return mediaInfo != null && mediaInfo.path("fi.mau.gif").asBoolean(false) && type != MessageType.STICKER;
    }

    /**
     * A moving picture rather than a clip: a GIF however it came, or a sticker that came as a video. It loops silently
     * in the timeline and in the viewer, with no video controls, as chat apps show them.
     */
    public boolean isMovingPicture() {
        return isGif() || (type == MessageType.STICKER && playsInline());
    }

    /**
     * Whether a video that plays by itself is drawn frame by frame, never by the window's native player: a moving picture
     * (JavaFX's player on Windows ended or failed about half the time on the same MP4 GIF that ffmpeg reads) and a WebM
     * (JavaFX can't play it).
     */
    public boolean playsAsFrames() {
        return playsInline() && (isMovingPicture() || isWebm());
    }

    /** Labelled a WebM, which JavaFX can't play. */
    public boolean isWebm() {
        return mimeType != null && mimeType.startsWith("video/webm");
    }

    /** Stickers, GIFs and WebP may be animated: those load the original file, never a (static) thumbnail. */
    public boolean mayBeAnimated() {
        String mime = mimeType == null ? "" : mimeType;
        // video/mp4: a saved GIF that came as one (only the sticker and GIF panels ask for a video as a picture).
        return type == MessageType.STICKER || mime.equals("image/gif") || mime.equals("image/webp") || mime.equals("video/mp4");
    }

    /** A voice note: audio recorded as Ogg (Opus), which every network's voice messages are; music and such keep their name. */
    public boolean isVoiceNote() {
        return type == MessageType.AUDIO && mimeType != null && mimeType.toLowerCase(java.util.Locale.ROOT).startsWith("audio/ogg");
    }

    /** The name an audio shows (a song's, a recording's), or null for none: a voice note, or one that came without. */
    public @Nullable String audioName() {
        return isVoiceNote() ? null : fileName;
    }

    /** A reel that came only as its picture and a link: the bridge has no video to give, its page does. */
    public boolean isReelLink() {
        return type == MessageType.IMAGE && externalUrl != null
                && externalUrl.matches("https://(www\\.)?(instagram|facebook)\\.com/(reel|reels)/.*");
    }

    /** How long the audio or video lasts, as the bridge reports it; 0 when it doesn't. */
    public long durationMs() {
        return mediaInfo == null ? 0 : mediaInfo.path("duration").asLong(0);
    }

    private com.fasterxml.jackson.databind.@Nullable JsonNode mediaInfo;
    public com.fasterxml.jackson.databind.@Nullable JsonNode mediaInfo() { return mediaInfo; }
    public void setMediaInfo(com.fasterxml.jackson.databind.@Nullable JsonNode info) { this.mediaInfo = info; }

    private @Nullable List<Integer> voiceWaveform;
    /** A voice note's waveform (empty when it came without one), or null when the audio isn't a voice note. */
    public @Nullable List<Integer> voiceWaveform() { return voiceWaveform; }
    public void setVoiceWaveform(@Nullable List<Integer> waveform) { this.voiceWaveform = waveform == null ? null : List.copyOf(waveform); }

    public @Nullable String fileName() { return fileName; }
    public void setFileName(@Nullable String fileName) { this.fileName = fileName; }
    /** MIME type of the media (e.g. {@code image/webp}), or null when unknown. */
    public @Nullable String mimeType() { return mimeType; }
    public void setMimeType(@Nullable String mimeType) { this.mimeType = mimeType; }
    public long fileSize() { return fileSize; }
    public void setFileSize(long fileSize) { this.fileSize = fileSize; }
    public int width() { return width; }
    public int height() { return height; }
    public void setSize(int w, int h) {
        this.width = w;
        this.height = h;
    }
    public @Nullable String replyToId() { return replyToId; }
    public void setReplyToId(@Nullable String replyToId) { this.replyToId = replyToId; }
    public boolean edited() { return edited; }
    public void setEdited(boolean edited) { this.edited = edited; }
    public boolean deleted() { return deleted; }
    public void setDeleted(boolean deleted) { this.deleted = deleted; }

    /** Redacted: what it said and its reactions are gone, the row stays. */
    public void markDeleted() {
        deleted = true;
        setBody("");
        reactions = Map.of();
    }

    /** Whether typed text is the {@code /me waves} command, sent as an emote. */
    public static boolean isEmoteCommand(String text) {
        return text.startsWith(EMOTE_COMMAND);
    }

    /** Typed text without the {@code /me} command. */
    public static String withoutEmoteCommand(String text) {
        return isEmoteCommand(text) ? text.substring(EMOTE_COMMAND.length()) : text;
    }

    public MessageStatus status() { return status; }
    /** A new status without a note. */
    public void setStatus(MessageStatus next) { setStatus(next, null); }
    public @Nullable String sendNote() { return sendNote; }
    /** A status with its note: one changes with the other, so an old note never stays under a new status. */
    public void setStatus(MessageStatus next, @Nullable String note) {
        this.status = next;
        this.sendNote = note;
    }
    /** A snapshot: later reactions don't change it. */
    public Map<String, Set<String>> reactions() { return reactions; } // lgtm[java/internal-representation-exposure] unmodifiable all through, a window's copy too (ModelCollectionsOverTheWireTest): MessageTest's change is it throwing

    /** Changes when anything drawn from this message does. Rows ask it for every message each time one arrives, so it stays cheap. */
    public int revision() {
        return java.util.Objects.hash(type, body, senderName, mediaUrl, fileName, mimeType, fileSize, width, height, replyToId, edited,
                deleted, status, sendNote, reactions, reactionNames, html, linkPreviews, htmlText, externalUrl, mediaInfo, buttons);
    }

    /** The same message under another id, the way a local echo becomes the event the server gave it. */
    public Message withId(String newId) {
        return copy(newId, timestamp);
    }

    /** The same message at another time: a confirmed echo taking the server's, which says where it really is. */
    public Message withTimestamp(Instant at) {
        return copy(id, at);
    }

    private Message copy(String newId, Instant at) {
        Message m = new Message(newId, chatId, senderId, senderName, outgoing, at);
        m.type = type;
        m.body = body;
        m.mediaUrl = mediaUrl;
        m.externalUrl = externalUrl;
        m.mediaInfo = mediaInfo;
        m.voiceWaveform = voiceWaveform;
        m.fileName = fileName;
        m.mimeType = mimeType;
        m.fileSize = fileSize;
        m.width = width;
        m.height = height;
        m.replyToId = replyToId;
        m.edited = edited;
        m.deleted = deleted;
        m.status = status;
        m.sendNote = sendNote;
        m.reactions = reactions;
        m.reactionNames = reactionNames;
        m.html = html;
        m.linkPreviews = linkPreviews;
        m.htmlText = htmlText;
        m.buttons = buttons;
        return m;
    }

    private List<String> buttons = List.of();

    /**
     * A WhatsApp Business message's buttons (pay an order, open a link, a template's replies), as the bridge names
     * them: only the phone's app can press them.
     */
    public List<String> buttons() { return buttons; }
    public void setButtons(List<String> buttons) { this.buttons = List.copyOf(buttons); }

    private volatile Map<String, String> reactionNames = Map.of();

    /** Custom emoji reactions have a picture's address for a key, and maybe a name (Discord's ":orclove:"). */
    public void setReactionName(String key, String name) {
        Map<String, String> names = new java.util.HashMap<>(reactionNames);
        names.put(key, name);
        reactionNames = names;
    }

    /** What to call a reaction in words; never its address. */
    public String reactionLabel(String key) {
        if (!isCustomReaction(key)) return key;
        return reactionNames.getOrDefault(key, I18n.t("message.customEmoji"));
    }

    public static boolean isCustomReaction(@Nullable String key) { return key != null && key.startsWith("mxc://"); }

    /**
     * Transient: never crosses to a window, which draws the core's tree of it ({@code Timeline.Content}), so a stranger's
     * HTML never reaches a page that could run it. What a window hands back is the core's own again ({@code Forwarding.own}).
     */
    private transient @Nullable String html;
    private List<LinkPreview> linkPreviews = List.of();
    private @Nullable String htmlText;
    /** The message as HTML, when it came so ({@code ui.HtmlView} draws it); {@link #body()} remains its plain text. */
    public @Nullable String html() { return html; }
    public void setHtml(@Nullable String html) { this.html = html == null ? null : StrangerText.clean(html); }
    /** The link previews its bridge sent, each a card under the message. */
    public List<LinkPreview> linkPreviews() { return linkPreviews; }
    public void setLinkPreviews(List<LinkPreview> linkPreviews) { this.linkPreviews = List.copyOf(linkPreviews); }
    /** In words, what the HTML shows that the body doesn't say (an embed); null if nothing. */
    public @Nullable String htmlText() { return htmlText; }
    public void setHtmlText(@Nullable String htmlText) { this.htmlText = htmlText == null ? null : StrangerText.clean(htmlText); }

    public boolean isMedia() {
        return type == MessageType.IMAGE || type == MessageType.VIDEO || type == MessageType.AUDIO
                || type == MessageType.FILE || type == MessageType.STICKER;
    }

    /**
     * The text sent with a picture, video, audio or file, or null when none: a media event's {@code body} is its caption
     * when a {@code filename} is also given (MSC2530), as X's and WhatsApp's bridges send a photo and its text in one event.
     * A sticker's body only describes it.
     */
    public @Nullable String caption() {
        if (!isMedia() || type == MessageType.STICKER || fileName == null || body.isBlank() || body.equals(fileName)) return null;
        return body;
    }

    /** Adds {@code userId}'s reaction, if it isn't there. */
    public void addReaction(String emoji, String userId) {
        Map<String, Set<String>> all = new LinkedHashMap<>(reactions);
        Set<String> users = new LinkedHashSet<>(all.getOrDefault(emoji, Set.of()));
        users.add(userId);
        all.put(emoji, Collections.unmodifiableSet(users));
        reactions = Collections.unmodifiableMap(all);
    }

    /** Takes back {@code userId}'s reaction; an emoji nobody uses any more goes with it. */
    public void removeReaction(String emoji, String userId) {
        Set<String> had = reactions.get(emoji);
        if (had == null || !had.contains(userId)) return;
        Map<String, Set<String>> all = new LinkedHashMap<>(reactions);
        Set<String> users = new LinkedHashSet<>(had);
        users.remove(userId);
        if (users.isEmpty()) all.remove(emoji);
        else all.put(emoji, Collections.unmodifiableSet(users));
        reactions = Collections.unmodifiableMap(all);
    }

    /** Adds or removes {@code userId}'s reaction; returns true if it is now present. */
    public boolean toggleReaction(String emoji, String userId) {
        boolean add = !reactions.getOrDefault(emoji, Set.of()).contains(userId);
        if (add) addReaction(emoji, userId);
        else removeReaction(emoji, userId);
        return add;
    }

    /** One-line text for chat list previews and notifications. */
    public String preview() {
        if (deleted) return I18n.t("message.deleted");
        String caption = caption();
        return caption == null ? kindPreview() : I18n.t("message.previewCaption", kindPreview(), caption.replace('\n', ' '));
    }

    private String kindPreview() {
        return switch (type) {
            case IMAGE -> I18n.t("message.previewPhoto");
            case VIDEO -> I18n.t("message.previewVideo");
            case AUDIO -> I18n.t("message.previewAudio");
            case FILE -> I18n.t("message.previewFile", fileName == null ? I18n.t("message.previewFileDefault") : fileName);
            case STICKER -> I18n.t("media.sticker");
            case EMOTE -> "* " + senderName() + " " + body;
            default -> body.isBlank() && htmlText != null ? htmlText : body.replace('\n', ' ');
        };
    }
}
