package app.unichat.ui.timeline;

import app.unichat.api.Core;
import app.unichat.support.I18n;

import javafx.scene.control.Hyperlink;

import java.util.function.Consumer;

/** A link in a message's running text, shortened to fit, saying where it leads when its words don't. */
public final class RichText {
    private RichText() {}

    private static final int MAX_SHOWN_URL = 60;
    private static final int MIN_SHOWN_URL = 20;
    /** A generous average for an address at normal text size, in pixels: it can't be measured before it's on screen. */
    private static final double URL_CHAR_WIDTH = 7.5;

    /** What a long address shows: it doesn't wrap, and would be cut at the bubble's edge. */
    static String shown(String text, int limit) {
        return app.unichat.support.Lines.cut(text, limit - 1); // with its "…", limit: never half an emoji
    }

    private static int urlLimit(double width) {
        double chars = width / (URL_CHAR_WIDTH * Core.preferences().fontScale());
        return (int) Math.max(MIN_SHOWN_URL, Math.min(MAX_SHOWN_URL, chars));
    }

    /** A link in the running text. When its text doesn't say where it leads, it says so on hover and to a screen reader. */
    public static Hyperlink link(String label, String url, Consumer<String> openLink, double width) {
        Hyperlink h = new Hyperlink(shown(label, urlLimit(width)));
        h.getStyleClass().add("msg-link");
        h.setOnAction(e -> openLink.accept(url));
        if (!h.getText().equals(url)) {
            h.setTooltip(new javafx.scene.control.Tooltip(url));
            h.setAccessibleText(I18n.t("richText.linkTo", h.getText(), url));
        }
        return h;
    }
}
