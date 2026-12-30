package app.unichat.matrix;

import app.unichat.api.Preferences;

import app.unichat.bridge.BridgePorts;
import app.unichat.model.VoiceNote;
import com.fasterxml.jackson.databind.node.ArrayNode;
import app.unichat.model.Chat;
import app.unichat.model.Markup;
import app.unichat.model.MediaLibrary;
import app.unichat.model.Message;
import app.unichat.model.MessageType;
import app.unichat.model.MimeTypes;
import app.unichat.model.Mxc;
import app.unichat.model.Network;
import app.unichat.model.RoomFeatures;
import app.unichat.service.ChatService.Listener;
import app.unichat.service.SendAs;
import app.unichat.service.StickerMode;
import app.unichat.settings.Settings;
import app.unichat.support.I18n;
import app.unichat.support.ImageHeaders;
import app.unichat.support.PathParts;
import app.unichat.video.SendablePhotos;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.DoubleConsumer;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

import static app.unichat.matrix.MatrixClient.CLIENT;
import static app.unichat.support.Urls.enc;

/** Everything that goes out in a chat: text, stickers, files, edits, deletions, reactions and typing. */
final class MessageSender {
    private final MatrixCore core;
    private final MatrixClient client;
    private final SyncProcessor proc;
    private final String userId;
    private final MediaDownloader media;
    private final SendAgain again;

    MessageSender(MatrixCore core, MediaDownloader media) {
        this.core = core;
        this.client = core.client;
        this.proc = core.proc;
        this.userId = core.userId;
        this.media = media;
        this.again = new SendAgain(wire(), core.io, core::newTxnId);
        proc.sendStatus.sendsAgain(again::goesAgain);
    }

    CompletableFuture<Void> sendText(String chatId, String text, @Nullable String replyToId) {
        if (text == null || text.isBlank()) return CompletableFuture.completedFuture(null);
        String txn = core.newTxnId();
        ObjectNode content = MatrixClient.JSON.createObjectNode();
        boolean emote = Message.isEmoteCommand(text);
        String body = Message.withoutEmoteCommand(text);
        content.put("msgtype", emote ? "m.emote" : "m.text");
        content.put("body", body);
        String html = formatted(content, body);
        addReply(content, replyToId);
        synchronized (proc) {
            proc.addLocalEcho(chatId, txn, m -> {
                m.setType(emote ? MessageType.EMOTE : MessageType.TEXT);
                m.setBody(body);
                m.setHtml(html);
                m.setReplyToId(replyToId);
            });
        }
        fireLocal(chatId);
        return sendEvent(chatId, "m.room.message", txn, content);
    }

    CompletableFuture<Void> sendSticker(String chatId, MediaLibrary.Item item, @Nullable String replyToId) {
        Chat c = core.chat(chatId);
        return sendStickerAs(chatId, item, c == null ? RoomFeatures.UNKNOWN : c.features(),
                c == null ? StickerMode.STICKER : StickerMode.of(c.network()), replyToId);
    }

    /**
     * {@code mode} GIF/VIDEO (the network's choice in Ajustes → Redes): an animated GIF sticker goes out as an mp4,
     * flagged as a GIF (it loops, like WhatsApp's GIFs) or as a plain video.
     */
    CompletableFuture<Void> sendStickerAs(String chatId, MediaLibrary.Item item,
                                          RoomFeatures features, StickerMode mode, @Nullable String replyToId) {
        JsonNode info = item.info();
        String mime = info != null && info.hasNonNull("mimetype") ? info.path("mimetype").asText() : item.mime();
        if (mode == StickerMode.STICKER || !"image/gif".equals(mime)) return sendStickerFor(chatId, item, features, replyToId);
        return media.media(item.url(), 0, 0).thenApplyAsync(src -> {
            try {
                return StickerConverter.toMp4(src, Settings.get().cacheDir().resolve("stickers"));
            } catch (IOException e) {
                throw new CompletionException(e);
            }
        }, core.io).thenCompose(r -> sendMedia(chatId, r.file(), replyToId, r.mime(), item.width(), item.height(),
                mode == StickerMode.GIF).whenComplete((v, err) -> {
            try {
                Files.deleteIfExists(r.file());
                Files.deleteIfExists(PathParts.parent(r.file()));
            } catch (IOException ignored) {
                // left in the cache folder
            }
        }));
    }

    /**
     * Sends {@code item}; when the chat refuses its format (a GIF on WhatsApp) a converted copy is uploaded first, and so
     * is a favourite whose copy came from another computer: its address is that computer's server's.
     */
    CompletableFuture<Void> sendStickerFor(String chatId, MediaLibrary.Item item, RoomFeatures features, @Nullable String replyToId) {
        Chat c = core.chat(chatId);
        return sendStickerEvent(chatId, item, features, (c != null && needsCopy(item.url())) || media.fromElsewhere(item.url()), replyToId);
    }

    /**
     * Whether {@code info} names a sticker of {@code network}'s own packs: a converted copy keeps that name, so Telegram's
     * bridge sends the original from the pack, animated. Without it the bridge passes the file through its ffmpeg, and one
     * without a WebP encoder (Homebrew's) fails. The format still has to be one the chat takes: the bridge checks the
     * declared type before looking for the original.
     */
    static boolean ownSticker(JsonNode info, Network network) {
        JsonNode s = info == null ? null : info.get("fi.mau.bridged_sticker");
        return s != null && network.protocolId() != null && network.protocolId().equals(s.path("network").asText())
                && !s.path("pack_url").asText().isEmpty();
    }

    /**
     * A bridge's direct media (mxc://media-<bridge>.localhost/…) is served by that bridge alone, and our server can't reach
     * it (no federation): a bridge that asks the server for it gets "Remote media not found" and the sticker is lost.
     * Telegram's reads its own, Discord's (the older mautrix-discord) doesn't, and any other network's never can, so it
     * always goes as a copy on our server, whatever the chat: no guessing which bridge reads what. A network's own sticker
     * is still known by its {@code fi.mau.bridged_sticker} mark, not by its address.
     */
    static boolean needsCopy(@Nullable String url) {
        Mxc mxc = Mxc.parse(url);
        return mxc != null && BridgePorts.directMediaBase(mxc.server()) != null;
    }

    /** {@code copy}: uploads the file to our server first, whatever the chat accepts ({@link #needsCopy}). */
    CompletableFuture<Void> sendStickerEvent(String chatId, MediaLibrary.Item item, RoomFeatures features, boolean copy, @Nullable String replyToId) {
        String txn = core.newTxnId();
        ObjectNode content = MatrixClient.JSON.createObjectNode();
        addReply(content, replyToId);
        content.put("body", "sticker");
        content.put("url", item.url());
        ObjectNode info = item.info() instanceof ObjectNode o ? o.deepCopy() : MatrixClient.JSON.createObjectNode();
        if (!info.has("mimetype") && item.mime() != null) info.put("mimetype", item.mime());
        if (!info.has("w") && item.width() > 0) info.put("w", item.width());
        if (!info.has("h") && item.height() > 0) info.put("h", item.height());
        content.set("info", info);
        synchronized (proc) {
            proc.addLocalEcho(chatId, txn, m -> {
                m.setType(MessageType.STICKER);
                m.setMediaUrl(item.url());
                m.setMimeType(item.mime());
                m.setSize(item.width(), item.height());
                m.setMediaInfo(info.deepCopy());
                m.setReplyToId(replyToId);
            });
        }
        fireLocal(chatId);
        String mimeType = info.path("mimetype").asText(null);
        Chat chat = core.chat(chatId);
        Network network = chat == null ? null : chat.network();
        boolean own = network != null && ownSticker(info, network);
        // Whether it may change (NetworkFormats decides with the file, once downloaded); a copy goes up anyway.
        String may = network == null ? NetworkFormats.byFeatures(mimeType, features) : NetworkFormats.sticker(network, mimeType, null, own, features);
        if (may == null && !copy) return sendEvent(chatId, "m.sticker", txn, content);
        return sendWhenPrepared(chatId, txn, "m.sticker", "Sticker conversion", media.media(item.url(), 0, 0).thenApplyAsync(src -> {
            try {
                Path dir = Settings.get().cacheDir().resolve("stickers");
                StickerConverter.Result r = StickerConverter.forChat(src, mimeType, network, own, features, dir);
                if (r == null) {
                    String mime = info.path("mimetype").asText("application/octet-stream");
                    content.put("url", client.upload(src, mime, "sticker." + mime.substring(mime.lastIndexOf('/') + 1)));
                } else {
                    content.put("url", client.upload(r.file(), r.mime(), "sticker" + StickerConverter.extension(r.mime())));
                    info.put("mimetype", r.mime());
                    info.put("size", Files.size(r.file()));
                    Files.deleteIfExists(r.file());
                }
                info.remove(List.of("thumbnail_url", "thumbnail_info")); // on the same bridge as the sticker
                if (!own) info.remove("fi.mau.bridged_sticker"); // no longer that network's own sticker
                info.set(MediaLibrary.ORIGINAL, MediaLibrary.json(item)); // seen back, it's still this sticker
                return content;
            } catch (IOException e) {
                throw new CompletionException(e);
            }
        }, core.io));
    }

    /** Sends what {@code prepared} makes once it's ready, or fails the echo saying why ({@link #sendPrepared}). */
    @SuppressWarnings("FutureReturnValueIgnored") // handle's result holds the send's future only until thenCompose unwraps it
    private CompletableFuture<Void> sendWhenPrepared(String chatId, String txn, String type, String what, CompletableFuture<ObjectNode> prepared) {
        return prepared.handle((c, err) -> sendPrepared(chatId, txn, type, c, err, what)).thenCompose(f -> f);
    }

    /** {@code content} once its file is ready, or the echo failed with why, for the log. */
    private CompletableFuture<Void> sendPrepared(String chatId, String txn, String type, @Nullable ObjectNode content,
                                                 @Nullable Throwable err, String what) {
        if (err == null) return sendEvent(chatId, type, txn, Objects.requireNonNull(content, "handle gives the content when there's no error"));
        Throwable root = err instanceof CompletionException && err.getCause() != null ? err.getCause() : err;
        System.err.println(what + " failed: " + root.getClass().getSimpleName() + ": " + root.getMessage());
        synchronized (proc) {
            proc.failLocalEcho(chatId, txn);
        }
        fireLocal(chatId);
        return CompletableFuture.failedFuture(root);
    }

    /**
     * A copy of {@code m} as one's own ({@link ForwardedContent}). A sticker goes as stickers do, converted for the chat;
     * a file on another bridge's direct media goes as a copy on our server ({@link #needsCopy}).
     */
    CompletableFuture<Void> forward(String chatId, Message m, boolean gifs) {
        // Only a media address goes on: a stranger's message may name any other (a file: one, a web page).
        String url = m.mediaUrl();
        if (m.isMedia() && Mxc.parse(url) == null) return CompletableFuture.failedFuture(new MatrixException(0, null, I18n.t("error.noUrl")));
        if (m.type() == MessageType.STICKER) {
            JsonNode info = m.mediaInfo();
            if (!m.outgoing() && info instanceof ObjectNode o && o.has(MediaLibrary.ORIGINAL)) {
                info = o.deepCopy().without(MediaLibrary.ORIGINAL); // a stranger's mark would be trusted once it's mine
            }
            MediaLibrary.Item item = new MediaLibrary.Item(MediaLibrary.Kind.STICKER,
                    Objects.requireNonNull(url, "a sticker is media, and its address was checked above"), m.mimeType(), m.width(), m.height(), info);
            return sendSticker(chatId, m.outgoing() ? MediaLibrary.original(item) : item, null);
        }
        Chat chat = core.chat(chatId);
        boolean gif = gifs && chat != null && !NetworkFormats.of(chat.network()).gifVideosAsIs() && app.unichat.video.GifVideos.fits(m);
        // A GIF video where the bridge sends one on as it is must be an MP4, told by its bytes, not its label (a stranger's
        // WebM may say video/mp4): one that isn't is made one, else it goes as it is.
        @Nullable Network mp4For = chat != null && NetworkFormats.of(chat.network()).gifVideosAsIs() && app.unichat.video.GifVideos.is(m)
                ? chat.network() : null;
        boolean copy = m.isMedia() && (gif || needsCopy(url));
        ObjectNode content = ForwardedContent.of(m, copy);
        keepVoice(content, m, chat);
        String txn = core.newTxnId();
        synchronized (proc) {
            proc.addLocalEcho(chatId, txn, echo -> app.unichat.service.Forwarding.copy(m, echo));
        }
        fireLocal(chatId);
        if (!copy && mp4For == null) return sendEvent(chatId, "m.room.message", txn, content);
        String copied = Objects.requireNonNull(url, "only media is copied or read, and its address was checked above");
        return sendWhenPrepared(chatId, txn, "m.room.message", "Forward", media.media(copied, 0, 0).thenApplyAsync(src -> {
            try {
                // An animated WebP, as small as it takes to fit (Discord: 10 MB without Nitro), else the video, which still plays.
                Path file = gif ? app.unichat.video.GifVideos.webpUnder(src, app.unichat.video.GifVideos.maxBytes()) : src;
                Path mp4 = mp4For == null ? src : gifAsMp4(src, mp4For);
                if (mp4 != src) {
                    ForwardedContent.becomeMp4(content, Files.size(mp4));
                    content.put("url", client.upload(mp4, MP4, content.path("filename").asText(GIF_MP4_NAME)));
                } else if (!copy) {
                    return content; // an MP4 already, at its own address
                } else if (file != src) {
                    ForwardedContent.becomeWebp(content, Files.size(file));
                    content.put("url", client.upload(file, StickerConverter.WEBP, content.path("filename").asText("gif.webp")));
                } else {
                    String mime = m.mimeType();
                    content.put("url", client.upload(src, mime != null ? mime : "application/octet-stream", ForwardedContent.fileName(m)));
                }
                return content;
            } catch (IOException e) {
                throw new CompletionException(e);
            }
        }, core.io));
    }

    /**
     * The marks in {@code text} (*bold*, _italic_… {@link Markup}) as HTML, which each bridge writes its network's way;
     * the body keeps them as written. Returns the HTML, or null when there are none (plain text, as always).
     */
    private static @Nullable String formatted(ObjectNode content, String text) {
        String html = Markup.html(text);
        if (html != null) content.put("format", "org.matrix.custom.html").put("formatted_body", html);
        return html;
    }

    /**
     * Adds m.relates_to. No "> quote" in the body: Matrix dropped that fallback (v1.13) and bridges pass the body on as
     * it is, so the network would show the quote, Matrix ids included, under the real reply.
     */
    private static void addReply(ObjectNode content, @Nullable String replyToId) {
        if (replyToId == null || replyToId.startsWith(SyncProcessor.LOCAL_PREFIX)) return;
        content.putObject("m.relates_to").putObject("m.in_reply_to").put("event_id", replyToId);
    }

    private CompletableFuture<Void> sendEvent(String chatId, String type, String txn, ObjectNode content) {
        return sendEventId(chatId, type, txn, content, true).thenApply(id -> null);
    }

    /**
     * As {@link #sendEvent}, giving the event's id. {@code goesAgain}: whether {@link SendAgain} sends it again if its
     * bridge couldn't yet; not what the upload queue sends, which tries again its own way (two would send it twice).
     */
    private CompletableFuture<@Nullable String> sendEventId(String chatId, String type, String txn, ObjectNode content, boolean goesAgain) {
        return CompletableFuture.supplyAsync(() -> {
            readOnReply(chatId);
            try {
                JsonNode resp = client.sendEvent(chatId, type, txn, content);
                String id = resp.path("event_id").asText(null);
                if (id != null && goesAgain) again.sent(id, chatId, type, content);
                synchronized (proc) {
                    proc.confirmLocalEcho(chatId, txn, id);
                }
                fireLocal(chatId);
                return id;
            } catch (Exception e) {
                synchronized (proc) {
                    proc.failLocalEcho(chatId, txn);
                }
                fireLocal(chatId);
                throw new CompletionException(e);
            }
        }, core.io);
    }

    /** Sends again what a bridge couldn't send yet (not connected, no network); the sync tells it which. */
    SendAgain again() { return again; }

    /**
     * What the bridges said about our sends in one sync: their own errors to the log only; a success takes back any
     * sending again; one that goes again is no failure to whoever waits on it (a file from the box: it shows as
     * sending, and the success or failure of its next try is the message's own).
     */
    void heard(SyncProcessor.Result r) {
        r.sendErrors.forEach((id, error) -> System.err.println("A bridge couldn't send " + id + ": " + error));
        r.sendStatuses.forEach((id, status) -> {
            if ("SUCCESS".equals(status)) again.cancel(id);
            if (!r.sendAgain.containsKey(id)) core.statuses.heard(id, status);
        });
        r.sendAgain.forEach((id, why) -> { var _ = sendAgainWhenReady(id, why); });
    }

    /** {@code eventId}, refused by its bridge only for now, goes again ({@link SendAgain}). */
    CompletableFuture<Void> sendAgainWhenReady(String eventId, SendFailure why) {
        return again.sendAgainWhenReady(eventId, why);
    }

    private SendAgain.Wire wire() {
        return new SendAgain.Wire() {
            @Override public @Nullable String send(String chatId, String type, String txn, ObjectNode content) throws IOException {
                return client.sendEvent(chatId, type, txn, content).path("event_id").asText(null);
            }

            // Gone from the chat even when the server didn't take the redaction: it went again, it isn't still going.
            @Override public void redact(String chatId, String eventId) throws IOException {
                try {
                    redactEvent(chatId, eventId);
                } finally {
                    synchronized (proc) {
                        MatrixRoom r = proc.room(chatId);
                        if (r != null) proc.redact(r, eventId, new SyncProcessor.Result());
                    }
                    fireLocal(chatId);
                }
            }

            @Override public @Nullable String wentAnyway(String chatId, String eventId, String body) {
                if (core.statuses.succeeded(eventId)) return eventId;
                synchronized (proc) {
                    MatrixRoom r = proc.room(chatId);
                    return r == null ? null : r.broughtBack(eventId, body);
                }
            }

            @Override public void gaveUp(String chatId, String eventId, boolean loggedOut) {
                synchronized (proc) {
                    MatrixRoom r = proc.room(chatId);
                    Message m = r == null ? null : r.byId.get(eventId);
                    if (r == null || m == null || m.status() != app.unichat.model.MessageStatus.SENDING) return;
                    Network n = r.chat.network();
                    m.setStatus(app.unichat.model.MessageStatus.FAILED, loggedOut ? SendFailure.loggedOut(n) : SendFailure.noConnection(n));
                }
                fireLocal(chatId);
            }
        };
    }

    /** Per chat, the last message a public receipt went out for when sending, so a batch of files sends one. */
    private final Map<String, String> readOnReply = new ConcurrentHashMap<>();

    /**
     * With {@link Preferences.ReadReceipts#ON_REPLY}, others see you read their messages once you write or react: a public m.read
     * for the newest one of theirs, before the message goes. A failure only costs the receipt.
     */
    private void readOnReply(String chatId) {
        if (Settings.get().readReceipts() != Preferences.ReadReceipts.ON_REPLY) return;
        String last;
        synchronized (proc) {
            last = proc.lastIncomingEventId(chatId);
        }
        if (last == null || last.equals(readOnReply.get(chatId))) return;
        try {
            client.post(CLIENT + "/rooms/" + enc(chatId) + "/receipt/m.read/" + enc(last), MatrixClient.JSON.createObjectNode());
            readOnReply.put(chatId, last);
        } catch (Exception e) {
            System.err.println("Read receipt on reply failed: " + e);
        }
    }

    private void fireLocal(String chatId) {
        core.fire(l -> l.messagesChanged(chatId));
        core.fire(Listener::chatsChanged);
    }

    /**
     * {@code as}: DOCUMENT sends m.file whatever it is, so the network sends the original instead of a photo; PHOTO
     * makes a picture one the network shows as a photo first, MOVING a video or GIF an animated WebP picture
     * ({@link OutgoingPhotos}).
     */
    CompletableFuture<Void> sendFile(String chatId, Path file, @Nullable String replyToId, SendAs as, DoubleConsumer progress) {
        return sendFile(chatId, file, replyToId, as, progress, true);
    }

    /** {@code goesAgain}: false for the upload queue's, which it sends again itself ({@link #sendEventId}). */
    CompletableFuture<Void> sendFile(String chatId, Path file, @Nullable String replyToId, SendAs as, DoubleConsumer progress,
                                     boolean goesAgain) {
        String mime = MimeTypes.of(file);
        CompletableFuture<@Nullable String> sent = as == SendAs.MOVING
                ? CompletableFuture.supplyAsync(() -> moving(file), core.io).thenCompose(p ->
                        sendMedia(chatId, p.file(), replyToId, new Kind(p.mime(), p.width(), p.height(), 0, false, progress), content -> { }, goesAgain))
                : as == SendAs.PHOTO && SendablePhotos.convertible(mime)
                ? CompletableFuture.supplyAsync(() -> OutgoingPhotos.prepare(file, mime), core.io).thenCompose(p ->
                        sendMedia(chatId, p.file(), replyToId, new Kind(p.mime(), p.width(), p.height(), 0, false, progress), content -> { }, goesAgain))
                : sendMedia(chatId, file, replyToId, new Kind(mime, 0, 0, 0, as == SendAs.DOCUMENT, progress), content -> { }, goesAgain);
        return sent.thenCompose(id -> networkHas(chatId, id));
    }

    /**
     * Done when the network has {@code eventId} (a batch sends the next file only then), or failed if it refused it; at
     * once in a chat with no bridge, or with nothing sent.
     */
    private CompletableFuture<Void> networkHas(String chatId, @Nullable String eventId) {
        Chat c = core.chat(chatId);
        if (eventId == null || c == null || c.network() == Network.MATRIX) return CompletableFuture.completedFuture(null);
        return core.statuses.await(eventId, NETWORK_PATIENCE);
    }

    private static OutgoingPhotos.Photo moving(Path file) {
        try {
            return OutgoingPhotos.moving(file);
        } catch (IOException e) {
            throw new CompletionException(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new CompletionException(e);
        }
    }

    /** How long a file may take to reach the network before it's taken as sent anyway (a bridge that doesn't report). */
    private static final java.time.Duration NETWORK_PATIENCE = java.time.Duration.ofMinutes(5);

    /**
     * A GIF from the GIF tab: m.video (mp4) or m.image (gif) flagged {@code fi.mau.gif}, so bridges send a GIF. One that's
     * an MP4 (a provider's, a favourite from Telegram or WhatsApp) goes where the bridge would show a video (Discord) as
     * the animated WebP a forward makes ({@code video/GifVideos}), else as it is. Where the bridge sends a GIF video on
     * (Telegram, WhatsApp) it must be an MP4: one that isn't (a WebM from Discord or a provider) is made one first.
     */
    CompletableFuture<Void> sendGif(String chatId, Path file, String mime, int width, int height, @Nullable String replyToId) {
        Chat chat = core.chat(chatId);
        boolean video = mime != null && mime.startsWith("video/");
        if (!video || chat == null) return sendMedia(chatId, file, replyToId, mime, width, height, true);
        Network network = chat.network();
        if (NetworkFormats.of(network).gifVideosAsIs()) {
            return CompletableFuture.supplyAsync(() -> gifAsMp4(file, network), core.io)
                    .thenCompose(p -> sendMedia(chatId, p, replyToId, MP4, width, height, true, p == file ? null : GIF_MP4_NAME));
        }
        return CompletableFuture.supplyAsync(() -> app.unichat.video.GifVideos.webpUnder(file, app.unichat.video.GifVideos.maxBytes()), core.io)
                .thenCompose(p -> p == file ? sendMedia(chatId, file, replyToId, mime, width, height, true)
                        : sendMedia(chatId, p, replyToId, StickerConverter.WEBP, width, height, true));
    }

    private static final String MP4 = "video/mp4";
    /** The name a GIF made an MP4 goes under: its file's is the cache's ({@code converted-<hash>.gif.mp4}). */
    private static final String GIF_MP4_NAME = "gif.mp4";

    /**
     * {@code file} as an MP4 for {@code network}'s bridge, which takes a video marked {@code fi.mau.gif} only as video/mp4
     * ("unsupported media type (video/webm in fi.mau.gif)"): itself when its bytes are one, else the silent H.264 MP4
     * ffmpeg makes of it. Without ffmpeg, or when it fails, nothing the bridge would refuse goes: a {@code CantSend}
     * saying why (an animated WebP is no GIF there: WhatsApp makes it a still JPEG). Blocking.
     */
    private static Path gifAsMp4(Path file, Network network) {
        try {
            if (ImageHeaders.isMp4(file)) return file;
            return app.unichat.codec.VideoTranscoder.toGifMp4(file, p -> { });
        } catch (IOException e) {
            System.err.println("GIF to MP4 for " + network.displayName() + " failed (" + e.getClass().getSimpleName() + ": " + e.getMessage() + ")");
            throw new CompletionException(new app.unichat.service.CantSend(I18n.t("gif.cantMakeMp4", network.displayName()), e));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new CompletionException(e);
        }
    }

    /**
     * As a voice note where the chat has them: the flag and the waveform are what make a network show a player instead
     * of a file.
     */
    CompletableFuture<Void> sendVoice(String chatId, VoiceNote note, @Nullable String replyToId) {
        Chat c = core.chat(chatId);
        RoomFeatures.VoiceSend how = (c == null ? RoomFeatures.UNKNOWN : c.features()).voiceSend();
        if (how == null) return CompletableFuture.failedFuture(new MatrixException(0, null, I18n.t("send.noVoice")));
        return sendMedia(chatId, note.file(), replyToId, new Kind(how.mime(), 0, 0, note.durationMs(), false, p -> { }), content -> {
            content.withObjectProperty("info").put("duration", note.durationMs());
            if (how.voice()) markVoice(content, note.durationMs(), note.waveform());
        }).thenApply(id -> null);
    }

    /** The flag and the waveform that make a network show a voice note's player instead of a file. */
    private static void markVoice(ObjectNode content, long durationMs, List<Integer> waveform) {
        content.putObject(SyncEvents.VOICE);
        ObjectNode audio = content.putObject(SyncEvents.AUDIO);
        audio.put("duration", durationMs);
        ArrayNode wave = audio.putArray("waveform");
        waveform.forEach(wave::add);
    }

    /**
     * A forwarded voice note goes as one where the chat has them: Telegram's bridge takes Ogg only as a voice note, and
     * refused it as a plain audio file.
     */
    private static void keepVoice(ObjectNode content, Message m, @Nullable Chat chat) {
        List<Integer> waveform = m.voiceWaveform();
        if (waveform == null) return;
        RoomFeatures.VoiceSend how = (chat == null ? RoomFeatures.UNKNOWN : chat.features()).voiceSend();
        if (how == null || !how.voice()) return;
        String mime = m.mimeType();
        if (mime != null && mime.startsWith("audio/ogg")) content.withObjectProperty("info").put("mimetype", how.mime());
        markVoice(content, m.durationMs(), waveform);
    }

    private CompletableFuture<Void> sendMedia(String chatId, Path file, @Nullable String replyToId, String mime, int width, int height,
                                              boolean gif) {
        return sendMedia(chatId, file, replyToId, mime, width, height, gif, null);
    }

    /** {@code name}: what the other person sees it called, null for the file's own name. */
    private CompletableFuture<Void> sendMedia(String chatId, Path file, @Nullable String replyToId, String mime, int width, int height,
                                              boolean gif, @Nullable String name) {
        return sendMedia(chatId, file, replyToId, new Kind(mime, width, height, 0, false, p -> { }, name), content -> {
            if (gif) content.withObjectProperty("info").put("fi.mau.gif", true);
        }).thenApply(id -> null);
    }

    /**
     * What a file is sent as: its MIME, size and length if known, whether as a plain document, who hears the upload,
     * and the name it goes under (null: the file's own; a converted copy's is the cache's, {@code converted-<hash>}).
     */
    private record Kind(String mime, int width, int height, long durationMs, boolean document, DoubleConsumer progress,
                        @Nullable String name) {
        Kind(String mime, int width, int height, long durationMs, boolean document, DoubleConsumer progress) {
            this(mime, width, height, durationMs, document, progress, null);
        }

        MessageType type() {
            return document ? MessageType.FILE : MessageType.ofMime(mime);
        }
    }

    /**
     * @param extra adds what's particular to this kind of media to the event's content
     * @return the event's id once our server has it
     */
    private CompletableFuture<@Nullable String> sendMedia(String chatId, Path file, @Nullable String replyToId, Kind kind,
                                                java.util.function.Consumer<ObjectNode> extra) {
        return sendMedia(chatId, file, replyToId, kind, extra, true);
    }

    private CompletableFuture<@Nullable String> sendMedia(String chatId, Path file, @Nullable String replyToId, Kind kind,
                                                java.util.function.Consumer<ObjectNode> extra, boolean goesAgain) {
        String mime = kind.mime();
        long durationMs = kind.durationMs();
        String txn = core.newTxnId();
        String given = kind.name();
        String name = given != null ? given : PathParts.name(file);
        MessageType type = kind.type();
        long size;
        try {
            size = Files.size(file);
        } catch (IOException e) {
            return CompletableFuture.failedFuture(new MatrixException(0, null, I18n.t("send.unreadableFile")));
        }
        int[] wh = kind.width() > 0 ? new int[]{kind.width(), kind.height()} : type == MessageType.IMAGE ? imageSize(file) : new int[]{0, 0};
        media.ownFile(file);
        synchronized (proc) {
            proc.addLocalEcho(chatId, txn, m -> {
                m.setType(type);
                m.setMediaUrl(file.toUri().toString());
                m.setFileName(name);
                m.setFileSize(size);
                m.setSize(wh[0], wh[1]);
                m.setReplyToId(replyToId);
                m.setMimeType(mime);
                if (durationMs > 0) m.setMediaInfo(MatrixClient.JSON.createObjectNode().put("duration", durationMs));
            });
        }
        fireLocal(chatId);
        return CompletableFuture.supplyAsync(() -> {
            try {
                return client.upload(file, mime, name, kind.progress());
            } catch (Exception e) {
                synchronized (proc) {
                    proc.failLocalEcho(chatId, txn);
                }
                fireLocal(chatId);
                throw new CompletionException(e);
            }
        }, core.io).thenCompose(uri -> {
            media.uploaded(uri, file);
            ObjectNode content = MatrixClient.JSON.createObjectNode();
            content.put("msgtype", switch (type) {
                case IMAGE -> "m.image";
                case VIDEO -> "m.video";
                case AUDIO -> "m.audio";
                default -> "m.file";
            });
            content.put("body", name);
            content.put("filename", name);
            content.put("url", uri);
            ObjectNode info = content.putObject("info");
            info.put("mimetype", mime);
            info.put("size", size);
            if (wh[0] > 0) {
                info.put("w", wh[0]);
                info.put("h", wh[1]);
            }
            extra.accept(content);
            addReply(content, replyToId);
            return sendEventId(chatId, "m.room.message", txn, content, goesAgain);
        });
    }

    /** From the header: decoding a phone's photo only to learn its size took 600 MB and more. */
    private static int[] imageSize(Path file) {
        return ImageHeaders.size(file);
    }

    CompletableFuture<Void> editMessage(String chatId, String messageId, String newText) {
        if (messageId.startsWith(SyncProcessor.LOCAL_PREFIX)) return notSentYet();
        ObjectNode content = editOf(chatId, messageId, newText);
        // Waiting to go again, or going: an edit would race the try (and the copy the network may have). The menu doesn't
        // offer it; anything else asking is told so, and nothing changes. Looked at and kept in one step: a failure heard
        // after it sends it again as edited, never as it was (the edit lost without a word).
        if (!again.edited(messageId, (ObjectNode) content.get("m.new_content"))) return notSentYet();
        Message target;
        synchronized (proc) {
            MatrixRoom r = proc.room(chatId);
            target = r == null ? null : r.byId.get(messageId);
            if (target != null) {
                if (!target.isMedia()) {
                    target.setBody(newText);
                    target.setHtml(Markup.html(newText));
                }
                target.setEdited(true);
            }
        }
        fireLocal(chatId);
        return core.run(() -> client.sendEvent(chatId, "m.room.message", core.newTxnId(), content));
    }

    /** An m.replace of {@code messageId} saying {@code newText}. */
    private ObjectNode editOf(String chatId, String messageId, String newText) {
        Message target;
        synchronized (proc) {
            MatrixRoom r = proc.room(chatId);
            target = r == null ? null : r.byId.get(messageId);
        }
        ObjectNode content = MatrixClient.JSON.createObjectNode();
        String msgtype = target != null && target.type() == MessageType.EMOTE ? "m.emote" : "m.text";
        content.put("msgtype", msgtype);
        content.put("body", "* " + newText);
        var _ = formatted(content, "* " + newText);
        var _ = formatted(content.putObject("m.new_content").put("msgtype", msgtype).put("body", newText), newText);
        content.putObject("m.relates_to").put("rel_type", "m.replace").put("event_id", messageId);
        return content;
    }

    CompletableFuture<Void> deleteMessage(String chatId, String messageId) {
        again.cancel(messageId); // deleted while waiting to go again: it never goes
        if (messageId.startsWith(SyncProcessor.LOCAL_PREFIX)) {
            synchronized (proc) {
                proc.removeLocal(chatId, messageId);
            }
            fireLocal(chatId);
            return CompletableFuture.completedFuture(null);
        }
        return core.run(() -> {
            redactEvent(chatId, messageId);
            synchronized (proc) {
                MatrixRoom r = proc.room(chatId);
                if (r != null) proc.redact(r, messageId, new SyncProcessor.Result());
            }
            fireLocal(chatId);
        });
    }

    private void redactEvent(String chatId, String eventId) throws IOException {
        client.put(CLIENT + "/rooms/" + enc(chatId) + "/redact/" + enc(eventId) + "/" + enc(core.newTxnId()), null);
    }

    CompletableFuture<Void> toggleReaction(String chatId, String messageId, String emoji) {
        if (messageId.startsWith(SyncProcessor.LOCAL_PREFIX)) return notSentYet();
        return core.<@Nullable String>call(() -> {
            String own;
            String refused;
            String sent = null;
            synchronized (proc) {
                own = proc.ownReactionEvent(chatId, messageId, emoji);
                refused = own == null ? proc.forgetRefusedReaction(chatId, messageId, emoji) : null;
            }
            if (refused != null) redactEvent(chatId, refused);
            if (own != null) {
                redactEvent(chatId, own);
                synchronized (proc) {
                    MatrixRoom r = proc.room(chatId);
                    if (r != null) proc.redact(r, own, new SyncProcessor.Result());
                }
            } else {
                ObjectNode content = MatrixClient.JSON.createObjectNode();
                content.putObject("m.relates_to").put("rel_type", "m.annotation").put("event_id", messageId).put("key", emoji);
                readOnReply(chatId); // reacting is answering: with "Al responder", they see it was read
                sent = client.sendEvent(chatId, "m.reaction", core.newTxnId(), content).path("event_id").asText(null);
                synchronized (proc) {
                    proc.registerOwnReaction(chatId, sent, messageId, emoji);
                }
            }
            core.fire(l -> l.messagesChanged(chatId));
            return sent;
        }).thenCompose(id -> networkHas(chatId, id).exceptionallyCompose(_ -> reactionLost(chatId, id)));
    }

    /** Why the reaction {@code id} isn't there, in the person's words; nothing when they took it off themselves meanwhile. */
    private CompletableFuture<Void> reactionLost(String chatId, @Nullable String id) {
        Chat c = core.chat(chatId);
        SendFailure why;
        synchronized (proc) {
            why = id == null ? null : proc.refusedReaction(chatId, id);
        }
        if (c == null || why == null) return CompletableFuture.completedFuture(null);
        return CompletableFuture.failedFuture(new MatrixException(0, null, why.goesAgain() ? SendFailure.noConnection(c.network())
                : I18n.t("message.reactionRefused", c.network().displayName())));
    }

    private static CompletableFuture<Void> notSentYet() {
        return CompletableFuture.failedFuture(new MatrixException(0, null, I18n.t("send.notSentYet")));
    }

    void sendTyping(String chatId, boolean typing) {
        if (!Settings.get().sendTypingNotifications()) return;
        ObjectNode body = MatrixClient.JSON.createObjectNode().put("typing", typing);
        if (typing) body.put("timeout", 5000);
        core.io.execute(() -> {
            try {
                client.put(CLIENT + "/rooms/" + enc(chatId) + "/typing/" + enc(userId), body);
            } catch (Exception ignored) {
                // best effort
            }
        });
    }
}
