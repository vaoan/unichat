package app.unichat.ui;

import javafx.scene.control.Label;

/** Labels with a look of their own. */
public final class Labels {
    private Labels() {}

    /** The small explaining text under settings and in login steps. */
    public static Label help(String text) {
        Label l = new Label(text);
        l.setWrapText(true);
        l.getStyleClass().add("settings-help");
        return l;
    }

    /**
     * A name across the whole width it's in, wrapping there (a card's title, a form's field): at its own width, a short
     * one ("X") was cut to "…" on Linux at 160 % ({@code SignInPaneUiTest.itFitsAt160PercentText}).
     */
    public static Label wide(String text) {
        Label l = new Label(text);
        l.getStyleClass().add("settings-label");
        l.setWrapText(true);
        l.setMaxWidth(Double.MAX_VALUE);
        return l;
    }
}
