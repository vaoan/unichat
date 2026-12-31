package app.unichat.ui.timeline;

import app.unichat.api.Transcript;

import app.unichat.api.Timeline;

import app.unichat.ui.A11yText;
import app.unichat.ui.Icons;
import app.unichat.ui.Theme;
import app.unichat.ui.chats.Avatar;
import app.unichat.ui.emoji.EmojiInline;
import app.unichat.ui.media.MessageMedia;
import app.unichat.model.Chat;
import app.unichat.model.LinkPreview;
import app.unichat.model.Member;
import app.unichat.model.Message;
import app.unichat.model.MessageStatus;
import app.unichat.model.MessageType;
import app.unichat.service.ChatService;
import app.unichat.support.I18n;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.text.TextFlow;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;

/** Draws one message of the timeline as the core's row says: what it says and what's around it (its sender, its quote, its meta line). */
final class MessageRowView {
    private final ChatService svc;
    private final MessageMedia media;
    private final MessageActionsUi actions;
    private final Consumer<String> openLink;
    private final Supplier<@Nullable Chat> chat;
    private final Function<String, @Nullable Member> member;
    private final Consumer<String> jumpTo;
    private final HeldTranscripts transcripts;
    /** A message's n-th veil pressed: the core's to show ({@code Timeline.reveal}). */
    private final java.util.function.ObjIntConsumer<String> reveal;

    MessageRowView(ChatService svc, MessageMedia media, MessageActionsUi actions, Consumer<String> openLink, Supplier<@Nullable Chat> chat,
                   Function<String, @Nullable Member> member, Consumer<String> jumpTo, HeldTranscripts transcripts,
                   java.util.function.ObjIntConsumer<String> reveal) {
        this.transcripts = transcripts;
        this.svc = svc;
        this.media = media;
        this.actions = actions;
        this.openLink = openLink;
        this.chat = chat;
        this.member = member;
        this.jumpTo = jumpTo;
        this.reveal = reveal;
    }

    /** The quote of what a message answers, above it, as the core says it: a click goes to it once it's loaded. */
    private static VBox replyQuote(Timeline.Reply reply, double maxWidth, Consumer<String> jumpTo) {
        VBox quote = new VBox(1);
        quote.getStyleClass().add("reply-quote");
        Label who = new Label(reply.who());
        who.getStyleClass().add("reply-sender");
        Label text = new Label(reply.text());
        text.getStyleClass().add("reply-text");
        text.setMaxWidth(maxWidth - 30);
        quote.getChildren().addAll(who, text);
        if (reply.state() == Timeline.Quoted.LOADED) quote.setOnMouseClicked(e -> jumpTo.accept(reply.messageId()));
        return quote;
    }

    /** What a screen reader says for a message row. */
    String describe(Timeline.MessageRow row) {
        Message m = row.message();
        String transcript = m.type() == MessageType.AUDIO && transcripts.state(m.mediaUrl()) instanceof Transcript.Done d ? d.text() : null;
        Timeline.Reply reply = row.look().reply();
        return A11yText.message(m, reply == null ? "" : reply.a11y(), transcript, row.look().time()); // the core's time, in its zone
    }

    /** A caption under a small picture still reads as lines, not a word each. */
    private static final double MIN_CAPTION_WIDTH = 200;

    /** How wide a bubble may be in a list this wide: within 200 and 560, so most widths change nothing. */
    static double bubbleWidth(double listWidth) {
        return Math.max(200, Math.min(560, listWidth * 0.68));
    }

    /** A day's line between messages ("Hoy", "Ayer", a date), as the chat and a capture of it draw it. */
    static Node dayRow(Timeline.DayRow d) {
        Label l = new Label(d.label());
        l.getStyleClass().add("day-separator");
        HBox box = new HBox(l);
        box.setAlignment(Pos.CENTER);
        box.getStyleClass().add("day-row");
        return box;
    }

    Node node(Timeline.MessageRow row, double width) {
        Message m = row.message();
        if (m.type() == MessageType.SYSTEM) {
            Label l = new Label(m.body());
            l.getStyleClass().add("system-message");
            l.setWrapText(true);
            HBox box = new HBox(l);
            box.setAlignment(Pos.CENTER);
            return box;
        }
        boolean out = m.outgoing();
        Timeline.Look look = row.look();
        double maxBubble = bubbleWidth(width);

        VBox column = new VBox(2);
        column.setAlignment(out ? Pos.TOP_RIGHT : Pos.TOP_LEFT);
        if (look.showSender()) {
            Label name = new Label(m.senderName());
            name.getStyleClass().add("sender-name");
            name.setStyle("-fx-text-fill: " + look.senderColor() + ";");
            column.getChildren().add(name);
        }

        Node bubble = bubble(m, row, maxBubble);
        column.getChildren().add(bubble);
        if (!look.reactions().isEmpty()) column.getChildren().add(actions.reactions(m, look.reactions()));

        HBox hover = actions.hoverActions(m, look.hover()); // sent with the row: drawing never asks the core
        MessageLine line = new MessageLine(hover);
        if (out) {
            Region grow = new Region();
            HBox.setHgrow(grow, Priority.ALWAYS);
            line.getChildren().addAll(grow, hover, column);
        } else {
            if (look.avatarColumn()) {
                if (look.avatar()) {
                    Avatar a = new Avatar(28);
                    Member mem = member.apply(m.senderId());
                    a.set(m.senderName(), m.senderId(), mem == null ? null : mem.avatarUrl(), svc);
                    a.setAlignment(Pos.BOTTOM_CENTER);
                    VBox av = new VBox(a);
                    av.setAlignment(Pos.BOTTOM_CENTER);
                    line.getChildren().add(av);
                } else {
                    Region spacer = new Region();
                    spacer.setMinWidth(28);
                    line.getChildren().add(spacer);
                }
            }
            line.getChildren().addAll(column, hover);
        }
        line.setAlignment(Pos.BOTTOM_LEFT);
        line.getStyleClass().add("message-line");
        if (row.last()) line.getStyleClass().add("group-last");
        return line;
    }

    private Node bubble(Message m, Timeline.MessageRow row, double maxWidth) {
        boolean out = m.outgoing();
        VBox bubble = new VBox(4);
        bubble.getStyleClass().addAll("bubble", out ? "out" : "in");
        if (!Theme.highContrast()) { // the core's look, held: drawing never asks it
            if (!row.first()) bubble.getStyleClass().add("cont-top");
            if (!row.last()) bubble.getStyleClass().add("cont-bottom");
        }
        bubble.setMaxWidth(maxWidth);
        bubble.setFillWidth(false);
        // What's narrower than the bubble (a sticker under a longer quote) keeps to the chat's side, not the quote's text.
        if (out) bubble.setAlignment(Pos.TOP_RIGHT);

        Timeline.Look look = row.look();
        Timeline.Reply reply = look.reply();
        if (reply != null) bubble.getChildren().add(replyQuote(reply, maxWidth, jumpTo));

        content(m, row.content(), bubble, maxWidth);

        if (!look.buttons().isEmpty()) bubble.getChildren().add(BusinessButtons.of(look.buttons(), maxWidth - 24));

        bubble.getChildren().add(metaRow(m, look));
        bubble.setFillWidth(true);

        // Over the window, not the bubble: a menu closes when the node it's shown on leaves the scene, and the row can be
        // drawn again right after the press (the newest, just after its chat opened), a new bubble in its place.
        bubble.setOnContextMenuRequested(e -> actions.messageMenu(m).show(bubble.getScene().getWindow(), e.getScreenX(), e.getScreenY()));
        return bubble;
    }

    /** What the message is, drawn as the core says: deleted, a video or picture, a voice note, a file, big emoji or words. */
    private void content(Message m, Timeline.Content c, VBox bubble, double maxWidth) {
        List<Node> into = bubble.getChildren();
        switch (c.shape()) {
            case DELETED -> {
                Label l = new Label(I18n.t("message.deleted"));
                l.getStyleClass().add("deleted-text");
                into.add(l);
            }
            // Each its own case: CodeQL's missing-case-in-switch reads only a case's first label.
            case INLINE_VIDEO -> shown(m, c, bubble, media.inlineVideoNode(m), maxWidth);
            case PICTURE -> shown(m, c, bubble, media.imageNode(m), maxWidth);
            case AUDIO -> {
                into.add(media.audioNode(m, chat.get()));
                // Held as the core said it; one not known yet is asked for, and drawn once it comes.
                into.add(transcripts.known(m.mediaUrl()) ? media.transcriptNode(m, transcripts.state(m.mediaUrl()), maxWidth) : new Region());
                caption(m, c, into, maxWidth - 24);
            }
            case FILE -> {
                into.add(media.fileNode(m));
                caption(m, c, into, maxWidth - 24);
            }
            case JUMBO -> {
                bubble.getStyleClass().add("jumbo");
                into.add(jumbo(m));
            }
            case WORDS -> text(m, c, into, maxWidth - 24);
        }
    }

    /** A video or picture {@code shown} in the bubble, its caption under it as wide as it is. */
    private void shown(Message m, Timeline.Content c, VBox bubble, Node shown, double maxWidth) {
        bubble.getStyleClass().add(m.type() == MessageType.STICKER ? "sticker" : "media");
        bubble.getChildren().add(shown);
        if (m.caption() != null) caption(m, c, bubble.getChildren(), Math.min(maxWidth, Math.max(MIN_CAPTION_WIDTH, shown.prefWidth(-1))));
    }

    /** Big, and whole: a flag or joined emoji as its picture (EmojiInline), the rest as text. */
    private static Node jumbo(Message m) {
        HBox big = new HBox();
        big.setAlignment(Pos.CENTER_LEFT);
        for (Node n : EmojiInline.nodes(m.body().strip(), Label::new)) {
            n.getStyleClass().add("jumbo-emoji");
            big.getChildren().add(n);
        }
        return big;
    }

    /** Under a picture, video, voice note or file: the text sent with it, whole, as X and WhatsApp show it. */
    private void caption(Message m, Timeline.Content c, List<Node> into, double width) {
        if (m.caption() == null) return;
        Node text = words(m, c, width);
        text.getStyleClass().add("media-caption");
        into.add(text);
    }

    /** A message's words as the core's tree: its HTML's blocks, or its text with its links in one line. */
    private Node words(Message m, Timeline.Content c, double textWidth) {
        if (c.blocks()) return HtmlView.of(c.words(), textWidth, media, openLink, veil -> reveal.accept(m.id(), veil));
        TextFlow flow = new TextFlow();
        flow.getChildren().addAll(HtmlView.line(c.words(), openLink, textWidth));
        flow.getStyleClass().add("message-text");
        flow.setLineSpacing(Theme.lineSpacing());
        if (m.type() == MessageType.NOTICE) flow.getStyleClass().add("notice");
        flow.setMaxWidth(textWidth);
        return flow;
    }

    /** A text message: its HTML or text, its link preview, and players for the videos its links lead to. */
    private void text(Message m, Timeline.Content c, List<Node> into, double textWidth) {
        into.add(words(m, c, textWidth));
        for (LinkPreview p : m.linkPreviews()) into.add(cardWithItsVideo(p, c.ownMedia(), textWidth));
        String card = c.card();
        if (c.players()) into.add(media.linkPlayers(c.links(), chat.get(), textWidth));
        else if (card != null) into.add(fetchedCard(card, textWidth));
    }

    /** A bridge's card has the page's picture only: the video it leads to takes its place once found. */
    private Node cardWithItsVideo(LinkPreview p, boolean ownMedia, double width) {
        VBox box = new VBox(LinkPreviewCard.of(p, width, media, openLink, chat.get()));
        if (ownMedia || p.url().isEmpty()) return box;
        var _ = svc.linkMedia(p.url()).thenAcceptAsync(found -> found.ifPresent(v ->
                box.getChildren().setAll(LinkPreviewCard.of(p.withVideo(v, false), width, media, openLink, chat.get()))), Platform::runLater);
        return box;
    }

    /** A link no bridge described: Unichat reads the page, as Telegram's server does for its apps. */
    private Node fetchedCard(String link, double width) {
        VBox box = new VBox();
        var _ = svc.linkPreview(link).thenAcceptAsync(found -> found.ifPresent(p ->
                box.getChildren().setAll(LinkPreviewCard.of(p, width, media, openLink, chat.get()))), Platform::runLater);
        return box;
    }

    /** "Edited", the time and, on one's own, whether it went; on the bubble's right. */
    private Node metaRow(Message m, Timeline.Look look) {
        HBox meta = new HBox(4);
        meta.getStyleClass().add("bubble-meta");
        meta.setAlignment(Pos.CENTER_RIGHT);
        if (actions.fixing(m)) meta.getChildren().add(fixingNote());
        if (!look.edited().isEmpty()) meta.getChildren().add(new Label(look.edited()));
        meta.getChildren().add(new Label(look.time()));
        String note = m.sendNote();
        if (m.outgoing() && note != null) {
            // Why it's still going or didn't go ("Waiting for connection…"), in the person's words.
            Label why = new Label(note);
            why.getStyleClass().add("send-note");
            if (m.status() == MessageStatus.FAILED) why.getStyleClass().add("send-note-failed");
            // Wraps within the bubble at any text size rather than widening it.
            why.setWrapText(true);
            why.setMinWidth(0);
            meta.getChildren().add(why);
            HBox.setHgrow(why, Priority.SOMETIMES);
        }
        if (m.outgoing()) meta.getChildren().add(statusIcon(m.status()));
        HBox metaRow = new HBox(meta);
        metaRow.setAlignment(Pos.CENTER_RIGHT);
        metaRow.setMaxWidth(Double.MAX_VALUE);
        return metaRow;
    }

    /** "Corrigiendo con IA…" with a turning wheel, on the message being corrected (and only on it). */
    private static Node fixingNote() {
        javafx.scene.control.ProgressIndicator wheel = new javafx.scene.control.ProgressIndicator();
        wheel.getStyleClass().add("message-fixing-wheel"); // as big as the text (app.css)
        Label l = new Label(I18n.t("messageFix.working"), wheel);
        l.getStyleClass().addAll("transcript-status", "message-fixing");
        return l;
    }

    /** The icon's style class, as app.css names it ("status-failed"), whatever the computer's language. */
    static String statusClass(MessageStatus s) {
        return "status-" + s.name().toLowerCase(Locale.ROOT);
    }

    private Node statusIcon(MessageStatus s) {
        Node icon = switch (s) {
            case SENDING -> Icons.icon(Icons.CLOCK, 12);
            case SENT -> Icons.icon(Icons.CHECK, 13);
            case DELIVERED, READ -> Icons.icon(Icons.CHECK_DOUBLE, 14);
            case FAILED -> Icons.icon(Icons.ERROR, 13);
        };
        icon.getStyleClass().add(statusClass(s));
        return icon;
    }
}
