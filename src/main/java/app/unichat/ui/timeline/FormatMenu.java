package app.unichat.ui.timeline;

import app.unichat.api.MessageBox;
import app.unichat.support.I18n;
import app.unichat.ui.chats.ChatMenus;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.TextArea;
import javafx.scene.input.KeyCombination;
import org.jspecify.annotations.Nullable;

/**
 * The message box's right-click menu: the usual edits, then Format with what the core says the chat's network shows. A
 * format is the core's edit of the text ({@link MessageBox#format}); this draws the menu and puts the result in the box.
 */
final class FormatMenu {
    private FormatMenu() {}

    /** What a format does to the box: the open chat, and the core's box to ask. */
    interface Formats {
        /** The box as the core draws it now (its formats). */
        MessageBox.BoxView view();

        /** {@code formatId} applied to {@code box}'s text and selection, in one step (⌘Z takes it back whole). */
        void apply(TextArea box, String formatId);
    }

    static ContextMenu of(TextArea box, Formats formats) {
        MenuItem undo = ChatMenus.item(I18n.t("composer.menu.undo"), box::undo);
        MenuItem redo = ChatMenus.item(I18n.t("composer.menu.redo"), box::redo);
        MenuItem cut = ChatMenus.item(I18n.t("composer.menu.cut"), box::cut);
        MenuItem copy = ChatMenus.item(I18n.t("composer.menu.copy"), box::copy);
        MenuItem paste = ChatMenus.item(I18n.t("composer.menu.paste"), box::paste);
        MenuItem delete = ChatMenus.item(I18n.t("composer.menu.delete"), () -> box.replaceSelection(""));
        MenuItem all = ChatMenus.item(I18n.t("composer.menu.selectAll"), box::selectAll);
        Menu format = new Menu(I18n.t("composer.menu.format"));
        ContextMenu menu = new ContextMenu(undo, redo, new SeparatorMenuItem(), cut, copy, paste, delete,
                new SeparatorMenuItem(), all, new SeparatorMenuItem(), format);
        menu.setOnShowing(e -> {
            boolean selected = !box.getSelectedText().isEmpty();
            undo.setDisable(!box.isUndoable());
            redo.setDisable(!box.isRedoable());
            cut.setDisable(!selected || !box.isEditable());
            copy.setDisable(!selected);
            delete.setDisable(!selected || !box.isEditable());
            format.getItems().clear();
            for (MessageBox.Format f : formats.view().formats()) {
                MenuItem m = ChatMenus.item(f.label(), () -> formats.apply(box, f.id()));
                m.setAccelerator(accelerator(f.combo())); // shown; the box's key handler does it (the core's keys)
                format.getItems().add(m);
            }
            format.setDisable(format.getItems().isEmpty() || !box.isEditable());
        });
        return menu;
    }

    /** The core's combo as JavaFX shows it ("Shortcut+B"), or none. */
    static @Nullable KeyCombination accelerator(String combo) {
        return combo.isEmpty() ? null : KeyCombination.valueOf(combo);
    }

    /** {@code edit} in the box, in one step, its selection as the core says. */
    static void put(TextArea box, MessageBox.FormatEdit edit) {
        box.replaceText(0, box.getLength(), edit.text());
        box.selectRange(edit.from(), edit.to());
    }
}
