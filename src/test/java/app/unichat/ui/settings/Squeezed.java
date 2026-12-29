package app.unichat.ui.settings;

import javafx.scene.Node;
import javafx.scene.control.Label;

import java.util.ArrayList;
import java.util.List;

/** How Ajustes' layout tests measure a text cut or squeezed into a column (`SettingsLayoutUiTest`, other pages' tests). */
public final class Squeezed {
    private Squeezed() {}

    /** Narrower than this, a text longer than it reads as a column. */
    private static final double MIN_EM = 12;

    /** Every option name or help under {@code root} that is cut or squeezed into a column. */
    public static List<String> under(Node root, String where) {
        List<String> out = new ArrayList<>();
        for (Node n : root.lookupAll(".settings-label")) check((Label) n, where, out);
        for (Node n : root.lookupAll(".settings-row .settings-help")) if (n instanceof Label l) check(l, where, out);
        return out;
    }

    /** Visible, and so is every node it's in: a form hidden by a choice isn't laid out, so it measures nothing. */
    private static boolean shown(Node n) {
        for (Node at = n; at != null; at = at.getParent()) if (!at.isVisible()) return false;
        return true;
    }

    private static void check(Label l, String where, List<String> out) {
        if (!shown(l) || l.getText() == null || l.getText().isBlank() || l.getScene() == null) return;
        javafx.scene.text.Text t = new javafx.scene.text.Text(l.getText());
        t.setFont(l.getFont());
        double natural = t.getLayoutBounds().getWidth();
        double em = l.getFont().getSize();
        if (l.isTextTruncated() || l.getWidth() + 1 < Math.min(natural, MIN_EM * em)) {
            out.add(where + ": \"" + l.getText().substring(0, Math.min(40, l.getText().length())) + "\" " + Math.round(l.getWidth()) + " px"
                    + String.format(java.util.Locale.ROOT, " (its text %.1f, it asks %.1f%s, %s %.1f)", natural, l.prefWidth(-1),
                            l.isTextTruncated() ? ", cut" : "", l.getFont().getName(), em));
        }
    }
}
