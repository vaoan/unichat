package app.unichat.ui.settings;

import app.unichat.api.SettingsPages.Item;
import app.unichat.api.SettingsPages.Option;
import app.unichat.support.I18n;
import app.unichat.support.SafeFile;
import app.unichat.ui.Labels;
import app.unichat.ui.Nodes;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TextArea;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;
import javafx.stage.Window;
import org.jspecify.annotations.Nullable;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.function.BiPredicate;
import java.util.function.BiFunction;

/**
 * The Java window's {@code CODE} item: a recovery code shown (non-editable, selectable, two lines so 160 % text keeps it
 * whole), copied, saved as a text file or printed through the system's own dialogs. However it goes (kept, cancelled,
 * the page drawn again or closed), the code doesn't stay on the clipboard if it still holds it.
 */
final class CodeActions {
    /** Where "Save as .txt" writes: the file the system's save dialog gives, offered the name given (null: cancelled). Tests give one. */
    static BiFunction<@Nullable Window, String, @Nullable File> saveTo = CodeActions::chooseFile; // NOPMD: MutableStaticState, a seam tests swap
    /** "Print": through the system's print dialog; whether it was printed. Tests replace it. */
    static BiPredicate<@Nullable Window, String> printer = CodeActions::print; // NOPMD: MutableStaticState, a seam tests swap

    /** The system's clipboard as "Copy" uses it: the code put there, and emptied after while it still holds it. */
    interface Clip {
        void put(String text);

        /** What it holds as text now; null for none. */
        @Nullable String now();

        void clear();
    }

    /** The system's clipboard; tests give one of their own. */
    static Clip clipboard = new Clip() { // NOPMD: MutableStaticState, a seam tests swap
        @Override public void put(String text) {
            var c = new ClipboardContent();
            c.putString(text);
            Clipboard.getSystemClipboard().setContent(c);
        }

        @Override public @Nullable String now() {
            return Clipboard.getSystemClipboard().getString();
        }

        @Override public void clear() {
            Clipboard.getSystemClipboard().clear();
        }
    };

    private CodeActions() {}

    /** The code's control: the code, its three actions, and what the last one did. */
    static ItemControls.Control of(Item it) {
        String code = it.value();
        TextArea field = new TextArea(lines(code));
        field.setEditable(false); // selectable, never changed by a stray key
        field.setPrefRowCount(2);
        field.setWrapText(false);
        field.getStyleClass().add("vault-code");
        Label said = Labels.help("");
        Nodes.show(said, false);
        FlowPane actions = new FlowPane(8, 6);
        VBox box = new VBox(8, field, actions, said);
        for (Option o : it.options()) {
            Button b = new Button(o.label());
            b.getStyleClass().add("secondary-button");
            b.setAccessibleText(o.label());
            b.setUserData(o.id());
            b.setOnAction(e -> say(said, act(o, it, Nodes.window(box))));
            actions.getChildren().add(b);
        }
        box.sceneProperty().addListener((o, was, now) -> { if (now == null) forgetCopy(code); });
        return new ItemControls.Control(box, now -> { });
    }

    /** What option {@code o} did, said under the code. */
    private static String act(Option o, Item it, @Nullable Window owner) {
        return switch (o.id()) {
            case "copy" -> {
                clipboard.put(it.value());
                yield I18n.t("settings.vault.code.copied");
            }
            case "save" -> save(owner, o.a11y(), it.detail());
            case "print" -> I18n.t(printer.test(owner, it.detail()) ? "settings.vault.code.printed" : "settings.vault.code.notPrinted");
            default -> "";
        };
    }

    /** The clipboard emptied if it still holds the code: something the person copied since is theirs. */
    private static void forgetCopy(String code) {
        if (code.equals(clipboard.now())) clipboard.clear();
    }

    /** The code as two lines of its groups; typed back, the line break is forgiven as a space is. */
    static String lines(String code) {
        String[] groups = code.split("-");
        int half = groups.length / 2;
        return String.join("-", java.util.Arrays.copyOfRange(groups, 0, half)) + "-\n"
                + String.join("-", java.util.Arrays.copyOfRange(groups, half, groups.length));
    }

    private static String save(@Nullable Window owner, String name, String text) {
        File file = saveTo.apply(owner, name);
        if (file == null) return "";
        try {
            SafeFile.replace(file.toPath(), text.getBytes(StandardCharsets.UTF_8), true); // the code: nobody else reads it
            return I18n.t("settings.vault.code.saved", file.getName());
        } catch (IOException e) {
            return I18n.t("settings.vault.code.notSaved");
        }
    }

    private static @Nullable File chooseFile(@Nullable Window owner, String name) {
        FileChooser chooser = new FileChooser();
        chooser.setTitle(I18n.t("settings.vault.code.save"));
        chooser.setInitialFileName(name);
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter(I18n.t("settings.vault.code.fileType"), "*.txt"));
        return chooser.showSaveDialog(owner);
    }

    private static boolean print(@Nullable Window owner, String text) {
        javafx.print.PrinterJob job = javafx.print.PrinterJob.createPrinterJob();
        if (job == null) return false;
        if (!job.showPrintDialog(owner)) {
            job.cancelJob();
            return false;
        }
        // A Text lays itself out: a Label outside a scene has no skin, and printed nothing.
        javafx.scene.text.Text page = new javafx.scene.text.Text(text);
        page.setFont(javafx.scene.text.Font.font("monospace", 14));
        page.setWrappingWidth(job.getJobSettings().getPageLayout().getPrintableWidth());
        boolean printed = job.printPage(page);
        return printed && job.endJob();
    }

    private static void say(Label said, String text) {
        said.setText(text);
        Nodes.show(said, !text.isEmpty());
    }
}
