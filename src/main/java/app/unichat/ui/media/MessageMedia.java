package app.unichat.ui.media;

import app.unichat.api.Transcript;

import app.unichat.api.Core;

import app.unichat.support.Formats;
import app.unichat.ui.Icons;
import app.unichat.ui.emoji.MediaItems;
import app.unichat.service.MessageActions;
import app.unichat.model.Chat;
import app.unichat.support.I18n;
import app.unichat.service.MediaSource;
import app.unichat.model.MediaLibrary;
import app.unichat.model.LinkMedia;
import app.unichat.model.Message;
import app.unichat.model.Mxc;
import app.unichat.model.MessageType;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.HBox;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.Window;
import javafx.scene.shape.Rectangle;
import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import java.util.function.DoubleConsumer;
import javafx.scene.Scene;
import org.jspecify.annotations.Nullable;
import java.util.function.Supplier;
import java.util.Objects;

/** What a message shows for its media: images and stickers, file chips, voice note transcripts. */
public final class MessageMedia {
    private static final double AUDIO_WIDTH = 240;

    private final MediaSource svc;
    private final Consumer<String> openLink;
    private final Consumer<String> toast;
    /** Tells the core a sticker or GIF was seen (the library offers it again later: {@code Picks.seen}). */
    private final Consumer<MediaLibrary.Item> seen;
    private final Supplier<Scene> scene;
    private final AudioPlayback audio;

    /** {@code timeline}: the window's open chat in the core, whose pictures a photo's viewer steps through. */
    public MessageMedia(MediaSource svc, app.unichat.api.Timeline timeline, Consumer<String> openLink, Consumer<String> toast, Consumer<MediaLibrary.Item> seen,
                        Supplier<Scene> scene, AudioPlayback audio) {
        this.svc = svc;
        this.timeline = timeline;
        this.openLink = openLink;
        this.toast = toast;
        this.seen = seen;
        this.scene = scene;
        this.audio = audio;
    }

    /** The window's open chat in the core: which pictures the viewer steps through. Null until given: a picture alone. */
    private final app.unichat.api.Timeline timeline;


    private static final double DEFAULT_SHAPE = 16.0 / 9;
    private static final int MAX_LINKS_OPENED = 5;
    private static final int MAX_LINK_PLAYERS = 3;
    /** Width over height of the pictures seen so far in messages' HTML. */

    public Node imageNode(Message m) {
        boolean sticker = m.type() == MessageType.STICKER;
        MediaSizes.Size size = sticker ? MediaSizes.sticker(m.width(), m.height()) : MediaSizes.media(m.width(), m.height());
        double dw = size.width();
        double dh = size.height();
        StackPane box = mediaBox(dw, dh, sticker);
        ImageView view = new ImageView();
        view.setFitWidth(dw);
        view.setFitHeight(dh);
        view.setPreserveRatio(sticker);
        box.getChildren().add(view);
        String url = m.mediaUrl();
        if (url != null) {
            MediaLoading.track(box, progress -> loadMedia(svc, view, m, (int) (dw * 2), (int) (dh * 2), progress));
            // A link's GIF is on the web, not on the server: nothing the library could send again.
        if (MessageActions.isStickerOrGif(m) && url.startsWith(Mxc.SCHEME)) seen.accept(MediaItems.of(m));
            if (m.isReelLink()) {
                box.getChildren().add(playBadge());
                clickable(box, I18n.t("media.reelOpen"), () -> openReel(m));
                return box;
            }
            clickable(box, sticker ? I18n.t("media.stickerOpen")
                    : m.fileName() == null ? I18n.t("media.imageOpen") : I18n.t("media.imageFileOpen", m.fileName()), () -> {
                Window owner = scene.get().getWindow();
                if (sticker) MediaViewer.show(owner, svc.media(url, 0, 0), I18n.t("media.sticker"), () -> MediaSaver.save(owner, svc, m, toast));
                else Gallery.open(owner, svc, timeline, m, toast);
            });
        }
        return box;
    }

    /**
     * A picture in a message's HTML. Its size isn't known beforehand, so it takes its shape once loaded; that's
     * remembered, or the row would grow again each time it scrolls back into view.
     */
    public Node htmlPicture(String url, double width, double maxHeight, double knownShape) {
        // Its shape before it loads (the chat apps' rule: reserve the space, or the row grows and the chat moves): the
        // HTML's own size, else the one seen last time, kept across restarts (PictureShapes), else 16:9.
        double shape = knownShape > 0 ? knownShape : PictureShapes.get().shape(url, DEFAULT_SHAPE);
        StackPane box = mediaBox(width, Math.min(maxHeight, width / shape), false);
        ImageView view = new ImageView();
        view.setFitWidth(width);
        view.setFitHeight(maxHeight);
        view.setPreserveRatio(true);
        box.getChildren().add(view);
        whenLoaded(url, (int) (Math.max(width, maxHeight) * 2), img -> {
            view.setImage(img);
            double real = img.getWidth() / img.getHeight();
            PictureShapes.get().remember(url, real);
            double h = Math.min(maxHeight, width / real);
            box.setPrefHeight(h);
            box.setMinHeight(h);
            box.setMaxHeight(h);
            ((Rectangle) box.getClip()).setHeight(h);
        });
        clickable(box, I18n.t("media.imageOpen"), () -> {
            Window owner = scene.get().getWindow();
            Message holder = new Message(url, "", "", null, false, java.time.Instant.now());
            holder.setType(MessageType.IMAGE);
            holder.setMediaUrl(url);
            MediaViewer.show(owner, svc.media(url, 0, 0), I18n.t("media.image"), () -> MediaSaver.save(owner, svc, holder, toast));
        });
        return box;
    }

    /** A custom emoji or small icon, in the running text. */
    public Node inlinePicture(String url, double height, String description) {
        ImageView view = new ImageView();
        view.setFitHeight(height);
        view.setPreserveRatio(true);
        view.setAccessibleText(description);
        whenLoaded(url, (int) (height * 2), view::setImage);
        return view;
    }

    private void whenLoaded(String url, int px, Consumer<Image> show) {
        var _ = svc.media(url, px, px).thenAcceptAsync(p -> {
            try {
                Image img = AnimatedImage.still(p, px, px);
                if (img.getHeight() > 0) Platform.runLater(() -> show.accept(img));
            } catch (Exception e) {
                System.err.println("Could not decode " + p.getFileName() + ": " + e);
            }
        }, AnimatedImage.DECODER);
    }

    /**
     * Players for what a message's links hold, added as each answers. A short video plays by itself; a longer one is a
     * chip that opens it, so nothing large downloads unasked; audio has its controls.
     */
    public Node linkPlayers(java.util.List<String> links, Chat chat, double width) {
        VBox box = new VBox(4);
        box.setMaxWidth(width);
        java.util.Set<String> shown = new java.util.HashSet<>();
        for (String link : links.stream().limit(MAX_LINKS_OPENED).toList()) {
            var _ = svc.linkMedia(link).thenAcceptAsync(found -> found.ifPresent(lm -> {
                if (shown.size() < MAX_LINK_PLAYERS && shown.add(lm.url())) box.getChildren().add(player(lm, chat));
            }), Platform::runLater);
        }
        return box;
    }

    private Node player(LinkMedia lm, Chat chat) {
        return linkPlayer(lm, 0, 0, false, chat);
    }

    /** What a link's video or sound is, as a message's own would show: a GIF plays by itself, muted and looping. */
    public Node linkPlayer(LinkMedia lm, int width, int height, boolean gif, Chat chat) {
        Message m = new Message(lm.url(), chat.id(), "", null, false, java.time.Instant.now());
        m.setSize(width, height);
        m.setMediaUrl(lm.url());
        m.setMimeType(lm.mimeType());
        m.setFileSize(lm.size());
        String name = lm.url().replaceAll("[?#].*", "").replaceAll(".*/", "");
        m.setFileName(name.isBlank() ? lm.url() : java.net.URLDecoder.decode(name.replace("+", "%2B"), java.nio.charset.StandardCharsets.UTF_8));
        if (lm.kind() == LinkMedia.Kind.AUDIO) {
            m.setType(MessageType.AUDIO);
            return audioNode(m, chat);
        }
        m.setType(MessageType.VIDEO);
        m.setMediaInfo(com.fasterxml.jackson.databind.node.JsonNodeFactory.instance.objectNode().put("fi.mau.gif", gif));
        return m.playsInline() ? inlineVideoNode(m) : fileNode(m);
    }

    /** A video that plays by itself (Message.playsInline), and opens big like a picture. */
    public Node inlineVideoNode(Message m) {
        boolean sticker = m.type() == MessageType.STICKER;
        MediaSizes.Size size = sticker ? MediaSizes.sticker(m.width(), m.height()) : MediaSizes.media(m.width(), m.height());
        double dw = size.width();
        double dh = size.height();
        StackPane box = mediaBox(dw, dh, sticker);
        if (isWebm(m)) showAnimated(box, m, dw, dh);
        else box.getChildren().add(new InlineVideo(svc, m.mediaUrl(), dw, dh, () -> fileNode(m)));
        // A link's GIF is on the web, not on the server: nothing the library could send again.
        String url = m.mediaUrl(); // there: it plays inline
        if (MessageActions.isStickerOrGif(m) && url != null && url.startsWith(Mxc.SCHEME)) seen.accept(MediaItems.of(m));
        clickable(box, I18n.t(sticker ? "media.stickerOpen" : "media.videoOpen"), () -> openVideo(m));
        return box;
    }

    private static boolean isWebm(Message m) {
        String mime = m.mimeType();
        return mime != null && mime.startsWith("video/webm");
    }

    /**
     * Labelled WebM, which JavaFX can't play: its frames decoded as an animation ({@link AnimatedImage#decode}: ffmpeg
     * straight into memory, or what the file really is, since bridges may deliver a GIF and still call it video/webm),
     * and a file chip when it can't be.
     */
    private void showAnimated(StackPane box, Message m, double width, double height) {
        ImageView view = new ImageView();
        view.setFitWidth(width);
        view.setFitHeight(height);
        view.setPreserveRatio(true);
        box.getChildren().add(view);
        int px = (int) (Math.max(width, height) * 2);
        MediaLoading.track(box, progress -> playing(svc.media(m.mediaUrl(), 0, 0, arriving(progress)), view, px, px, progress)
                .exceptionally(err -> {
                    Platform.runLater(() -> box.getChildren().setAll(fileNode(m)));
                    return null;
                }));
    }

    private static StackPane mediaBox(double w, double h, boolean sticker) {
        StackPane box = new StackPane();
        box.getStyleClass().add(sticker ? "sticker-box" : "media-box");
        box.setPrefSize(w, h);
        box.setMinSize(w, h);
        box.setMaxSize(w, h);
        if (!sticker) {
            Rectangle clip = new Rectangle(w, h);
            clip.setArcWidth(24);
            clip.setArcHeight(24);
            box.setClip(clip);
        }
        return box;
    }

    private static Node playBadge() {
        StackPane badge = new StackPane(Icons.icon(Icons.PLAY, 26));
        badge.getStyleClass().add("video-badge");
        badge.setMaxSize(48, 48);
        badge.setMouseTransparent(true);
        return badge;
    }

    /**
     * On release, not click: the first press selects the message and may scroll the list, and a press and release over
     * different spots is no "click" (it took a second click to open).
     */
    private void clickable(StackPane box, String accessibleText, Runnable open) {
        box.setOnMouseReleased(e -> {
            if (e.getButton() == MouseButton.PRIMARY && e.isStillSincePress() && scene.get() != null) open.run();
        });
        box.setCursor(javafx.scene.Cursor.HAND);
        box.setAccessibleRole(javafx.scene.AccessibleRole.BUTTON);
        box.setAccessibleText(accessibleText);
    }

    /** A reel that came only as its picture: its video in the player, fetched from its page; the page if that fails. */
    private void openReel(Message m) {
        MediaOpening.reel(scene.get().getWindow(), Objects.requireNonNull(m.externalUrl(), "a reel link has its page (Message.isReelLink)"),
                audio, openLink);
    }

    private void openVideo(Message m) {
        MediaOpening.video(scene.get().getWindow(), svc, m, m.fileName(), audio, toast);
    }

    /** Stickers, GIFs and WebP may be animated: those load the original file, never a (static) thumbnail. */
    static boolean mayBeAnimated(Message m) {
        String mime = m.mimeType() == null ? "" : m.mimeType();
        // video/mp4: a saved GIF that came as one (only the sticker and GIF panels ask for a video here).
        return m.type() == MessageType.STICKER || mime.equals("image/gif") || mime.equals("image/webp") || mime.equals("video/mp4");
    }

    /** Thumbnail first, then the (possibly animated) original; shared with the sticker and GIF grids. */
    public static CompletableFuture<Void> loadMedia(MediaSource svc, ImageView view, Message m, int pxW, int pxH) {
        return loadMedia(svc, view, m, pxW, pxH, p -> { });
    }

    /**
     * The same, telling {@code progress} how far it is (0 to 1): an animation's download is {@link #DOWNLOAD_SHARE} of it
     * and reading its frames the rest (all of it when the file was already here). The future is done once the picture
     * is drawn, and fails when it couldn't be downloaded or opened ({@link MediaLoading} offers to try again).
     */
    public static CompletableFuture<Void> loadMedia(MediaSource svc, ImageView view, Message m, int pxW, int pxH,
                                                    DoubleConsumer progress) {
        CompletableFuture<Void> shown = new CompletableFuture<>();
        if (!mayBeAnimated(m)) {
            Image known = Platform.isFxApplicationThread() ? Stills.get(m.mediaUrl(), pxW, pxH) : null;
            if (known != null) { // decoded before: no blank while it's decoded again
                view.setImage(known);
                return CompletableFuture.completedFuture(null);
            }
            svc.media(m.mediaUrl(), pxW, pxH, progress)
                    .thenAcceptAsync(p -> showStill(view, m.mediaUrl(), p, pxW, pxH, false, shown), AnimatedImage.DECODER)
                    .exceptionally(e -> failed(shown, e));
            return shown;
        }
        // A sticker comes from the stickers' own room, so photos and videos never push the chats' stickers out.
        boolean sticker = m.type() == MessageType.STICKER;
        CompletableFuture<Path> original = sticker ? svc.sticker(m.mediaUrl(), arriving(progress))
                : svc.media(m.mediaUrl(), 0, 0, arriving(progress));
        if (Platform.isFxApplicationThread() && original.isDone() && !original.isCompletedExceptionally()) {
            AnimatedImage.Frames ready = AnimatedImage.decoded(original.join(), pxW, pxH);
            if (ready != null) {
                AnimatedImage.play(view, ready);
                return CompletableFuture.completedFuture(null);
            }
        }
        String url = m.mediaUrl();
        Path known = sticker && url != null && Platform.isFxApplicationThread() ? StickerFiles.get(url) : null;
        AnimatedImage.Frames playing = known == null ? null : AnimatedImage.decoded(known, pxW, pxH);
        if (playing != null) { // its file comes later (from the core over the wire), but where it is was told before
            AnimatedImage.play(view, playing);
            return CompletableFuture.completedFuture(null);
        }
        if (sticker && url != null) {
            var _ = original.thenAccept(p -> StickerFiles.put(url, p));
        }
        // Placeholder: a still picture shows at once; decoding a long animation takes seconds. (With direct media
        // the "thumbnail" is the original file, maybe an animated GIF: only its first frame is used.)
        CompletableFuture<Path> placeholder = sticker ? original : svc.media(m.mediaUrl(), pxW, pxH);
        var _ = placeholder.thenAcceptAsync(p -> showStill(view, m.mediaUrl(), p, pxW, pxH, true, null), AnimatedImage.DECODER);
        return playing(original, view, pxW, pxH, progress);
    }

    /** How much of an animation's ring its download fills, the rest being its frames read: a guess, the network being the slower. */
    private static final double DOWNLOAD_SHARE = 0.8;

    /** Where an animation's download tells how much has arrived: its share of {@code progress}. */
    private static DoubleConsumer arriving(DoubleConsumer progress) {
        return p -> progress.accept(p * DOWNLOAD_SHARE);
    }

    /**
     * {@code file}'s frames read ({@link AnimatedImage#decode}: whatever it really is, a WebM or a plain PNG too) and
     * playing in {@code view}; done then, failed when it couldn't be downloaded or read.
     */
    private static CompletableFuture<Void> playing(CompletableFuture<Path> file, ImageView view, int pxW, int pxH, DoubleConsumer progress) {
        CompletableFuture<Void> shown = new CompletableFuture<>();
        double before = file.isDone() ? 0 : DOWNLOAD_SHARE; // already here: its frames are all there is to wait for
        file.thenAcceptAsync(p -> {
            try {
                AnimatedImage.Frames frames = AnimatedImage.decode(p, pxW, pxH, read -> progress.accept(before + (1 - before) * read));
                Platform.runLater(() -> {
                    AnimatedImage.play(view, frames);
                    shown.complete(null);
                });
            } catch (Exception e) {
                System.err.println("Could not decode " + p.getFileName() + ": " + e);
                shown.completeExceptionally(e);
            }
        }, AnimatedImage.DECODER).exceptionally(e -> failed(shown, e));
        return shown;
    }

    private static Void failed(CompletableFuture<Void> shown, Throwable e) {
        shown.completeExceptionally(e);
        return null;
    }

    /**
     * Decodes {@code p} as a still picture (off the FX thread) and shows it; {@code ifEmpty}: only if nothing's shown.
     * {@code shown}, when given, hears how it went.
     */
    private static void showStill(ImageView view, @Nullable String url, Path p, int pxW, int pxH, boolean ifEmpty,
                                  @Nullable CompletableFuture<Void> shown) {
        try {
            Image img = AnimatedImage.still(p, pxW, pxH);
            Stills.put(url, pxW, pxH, img);
            Platform.runLater(() -> {
                if (!ifEmpty || view.getImage() == null) view.setImage(img);
                if (shown != null) shown.complete(null);
            });
        } catch (Exception e) {
            System.err.println("Could not decode " + p.getFileName() + ": " + e);
            if (shown != null) shown.completeExceptionally(e);
        }
    }

    public Node fileNode(Message m) {
        String icon = switch (m.type()) {
            case VIDEO, AUDIO -> Icons.PLAY;
            default -> Icons.FILE;
        };
        StackPane ic = new StackPane(Icons.icon(icon, 18));
        ic.getStyleClass().add("file-icon");
        String preview = app.unichat.service.FilePreview.url(m);
        if (preview != null) showFilePreview(ic, preview, app.unichat.service.FilePreview.key(m), m.type() == MessageType.VIDEO);
        Label name = new Label(m.fileName() == null ? m.body() : m.fileName());
        name.getStyleClass().add("file-name");
        Label size = new Label(I18n.t(m.type() == MessageType.AUDIO ? "media.kind.audio" : m.type() == MessageType.VIDEO ? "media.kind.video"
                : m.type() == MessageType.STICKER ? "media.kind.videoSticker" : "media.kind.file")
                + (m.fileSize() > 0 ? " · " + Formats.fileSize(m.fileSize()) : ""));
        size.getStyleClass().add("file-size");
        VBox text = new VBox(1, name, size);
        HBox box = new HBox(10, ic, text, Icons.icon(Icons.DOWNLOAD, 16));
        box.setAlignment(Pos.CENTER_LEFT);
        box.getStyleClass().add("file-chip");
        box.setCursor(javafx.scene.Cursor.HAND);
        box.setOnMouseClicked(e -> {
            if ((m.type() == MessageType.VIDEO || m.type() == MessageType.STICKER) && m.mediaUrl() != null && scene.get() != null) openVideo(m);
            else if (app.unichat.service.Viewing.isPicture(m) && scene.get() != null) Gallery.open(scene.get().getWindow(), svc, timeline, m, toast); // a photo sent as a document
            else openFile(m);
        });
        box.setAccessibleRole(javafx.scene.AccessibleRole.BUTTON);
        box.setAccessibleText(I18n.t("media.fileOpen", size.getText(), name.getText()));
        return box;
    }

    private static final int FILE_THUMB = 38; // the icon's size, so names line up whether there is a picture or not

    /**
     * Previews already made, by file (name and size): the message we send shows first as our own copy, then as the
     * server's, and without this its picture vanished and came back each time (downloading the file again to make it).
     */
    static final java.util.Map<String, Image> FILE_PREVIEWS = java.util.Collections.synchronizedMap(
            app.unichat.support.BoundedMap.byUse(300)); // 300 of about the square's side (a few dozen px, a screen's scale): a few MB at most

    /** The picture in place of the icon once it's here (a video keeps its play mark on top); the icon if it never comes. */
    private void showFilePreview(StackPane ic, String url, String key, boolean video) {
        Image known = FILE_PREVIEWS.get(key);
        if (known != null) {
            setFilePreview(ic, known, video);
            return;
        }
        int px = FILE_THUMB * 2;
        int side = (int) Math.ceil(FILE_THUMB * ScreenScale.max()); // read here: the screens are the FX thread's
        var _ = svc.media(url, px, px).thenAcceptAsync(p -> {
            Image img;
            try {
                int[] size = app.unichat.support.ImageHeaders.size(p); // the header's word, no decoding
                int[] box = MediaSizes.coverBox(size[0], size[1], side);
                img = AnimatedImage.still(p, box[0], box[1]);
            } catch (Exception e) {
                return;
            }
            if (img.isError() || img.getWidth() <= 0) return;
            FILE_PREVIEWS.put(key, img);
            Platform.runLater(() -> setFilePreview(ic, img, video));
        }, AnimatedImage.DECODER);
    }

    private static void setFilePreview(StackPane ic, Image img, boolean video) {
        ImageView view = new ImageView(img);
        double side = Math.min(img.getWidth(), img.getHeight()); // the middle square, as Telegram crops it
        view.setViewport(new javafx.geometry.Rectangle2D((img.getWidth() - side) / 2, (img.getHeight() - side) / 2, side, side));
        view.setFitWidth(FILE_THUMB);
        view.setFitHeight(FILE_THUMB);
        view.setSmooth(true);
        Rectangle clip = new Rectangle(FILE_THUMB, FILE_THUMB);
        clip.setArcWidth(16);
        clip.setArcHeight(16);
        view.setClip(clip);
        ic.getChildren().setAll(view);
        if (video) ic.getChildren().add(Icons.icon(Icons.PLAY, 18));
        ic.getStyleClass().add("has-preview");
    }

    public void transcribe(Message m) {
        String url = Objects.requireNonNull(m.mediaUrl(), "transcribing is offered only for audio with its address (MessageActions)");
        Core.transcription().request(url);
    }

    /** The player inside the message; music and such keep their name, a voice note needs none. */
    public Node audioNode(Message m, Chat chat) {
        AudioControls controls = new AudioControls(audio, () -> m, () -> audio.toggle(m, chat));
        controls.leaveTabOrder();
        controls.setPrefWidth(AUDIO_WIDTH);
        String mime = m.mimeType();
        boolean voiceNote = mime != null && mime.startsWith("audio/ogg");
        String file = m.fileName();
        if (voiceNote || file == null) return controls;
        Label name = new Label(file);
        name.getStyleClass().add("file-name");
        return new VBox(2, name, controls);
    }

    /** Under a voice note: "Transcribir", the progress, the text, or the error with "Reintentar". */
    public Node transcriptNode(Message m, double maxWidth) {
        Transcript st = Core.transcription().state(m.mediaUrl());
        if (st instanceof Transcript.Done d) {
            Label text = new Label(d.text().isEmpty() ? I18n.t("media.noSpeech") : d.text());
            text.getStyleClass().add("transcript");
            if (d.text().isEmpty()) text.getStyleClass().add("empty");
            text.setWrapText(true);
            text.setMaxWidth(maxWidth - 24);
            return text;
        }
        if (st instanceof Transcript.Working w) {
            Label l = new Label(w.what());
            l.getStyleClass().add("transcript-status");
            return l;
        }
        Hyperlink action = new Hyperlink(I18n.t(st instanceof Transcript.Failed ? "media.retry" : "media.transcribe"));
        action.getStyleClass().add("transcript-action");
        // Keyboard: T or the message's menu (rows are navigated as a whole, like reactions).
        action.setFocusTraversable(false);
        action.setAccessibleText(I18n.t("media.transcribeVoice"));
        action.setOnAction(e -> transcribe(m));
        if (st instanceof Transcript.Failed f) {
            Label err = new Label(I18n.t("media.transcribeFailed", f.error()));
            err.getStyleClass().add("transcript-status");
            err.setWrapText(true);
            err.setMaxWidth(maxWidth - 24);
            return new VBox(2, err, action);
        }
        return action;
    }

    /** Whether {@link #view} has something to open for {@code m}: a photo, a video or a reel. */
    public boolean canView(Message m) {
        return app.unichat.service.Viewing.viewable(m);
    }

    /** What a click on {@code m}'s picture or video opens; for the keyboard, through the message's menu. */
    public void view(Message m) {
        if (!canView(m) || scene.get() == null) return;
        if (m.isReelLink()) openReel(m);
        else if (m.type() == MessageType.VIDEO) openVideo(m);
        else Gallery.open(scene.get().getWindow(), svc, timeline, m, toast);
    }

    public void openLink(String url) { openLink.accept(url); }

    public void openFile(Message m) {
        MediaOpening.file(svc, m, toast);
    }
}
