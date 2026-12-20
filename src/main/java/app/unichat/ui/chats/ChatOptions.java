package app.unichat.ui.chats;

import app.unichat.service.Savings;

import app.unichat.service.Saving;

import app.unichat.support.Folders;

import app.unichat.ui.Browser;
import app.unichat.ui.Icons;
import app.unichat.ui.Labels;
import app.unichat.ui.Nodes;
import app.unichat.ui.Showing;
import app.unichat.autosave.AutoSave;
import app.unichat.model.Chat;
import app.unichat.service.ChatService;
import app.unichat.support.I18n;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.function.Consumer;
import java.util.Objects;

/**
 * A chat's own options, from the gear in its header, in the window's overlay: what of what others send there is saved
 * as it arrives ({@link AutoSave}), each kind apart, and the folder it goes to. Changes apply at once.
 */
public final class ChatOptions {
    private static final double WIDTH = 440;

    private final ChatService svc;
    private final Consumer<Node> show;
    private final Runnable hide;
    private final Consumer<String> toast;

    public ChatOptions(ChatService svc, Consumer<Node> show, Runnable hide, Consumer<String> toast) {
        this.svc = svc;
        this.show = show;
        this.hide = hide;
        this.toast = toast;
    }

    /** {@code after} runs however the sheet closes: it's where the focus goes back. */
    public void open(Chat chat, Runnable after) {
        Label title = new Label(I18n.t("chatOptions.title", chat.title()));
        title.getStyleClass().add("sheet-title");
        title.setWrapText(true);
        SaveChoice theirs = new SaveChoice(I18n.t("chatOptions.autoSave"), svc.autoSaves(chat.id(), false),
                k -> { var _ = svc.setAutoSave(chat.id(), false, k); }, () -> Savings.of(svc).startNow(chat.id()));
        SaveChoice mine = new SaveChoice(I18n.t("chatOptions.autoSaveMine"), svc.autoSaves(chat.id(), true),
                k -> { var _ = svc.setAutoSave(chat.id(), true, k); }, () -> Savings.of(svc).startNow(chat.id()));
        Label help = Labels.help(I18n.t("chatOptions.autoSaveHelp"));
        // What's sent saved and what I send not: one's own photos were left out without a word, and it looked broken.
        Label mineNote = Labels.help(I18n.t("chatOptions.autoSaveMineOff"));
        mineNote.getStyleClass().addAll("chat-options-mine-note", "risk-notice");
        mineNote.visibleProperty().bind(theirs.on.selectedProperty().and(mine.on.selectedProperty().not()));
        mineNote.managedProperty().bind(mineNote.visibleProperty());
        theirs.on.setAccessibleHelp(help.getText());
        Button openFolder = new Button(I18n.t("chatOptions.openFolder"));
        openFolder.getStyleClass().add("secondary-button");
        openFolder.setOnAction(e -> openFolder(Savings.of(svc).folder(chat)));
        Button done = new Button(I18n.t("chatOptions.done"));
        done.getStyleClass().add("primary-button");
        done.setDefaultButton(true);
        done.setCancelButton(true);
        done.setOnAction(e -> hide.run());
        Region grow = new Region();
        HBox.setHgrow(grow, Priority.ALWAYS);
        CheckBox showMedia = new CheckBox(I18n.t("chatOptions.showMedia"));
        showMedia.setSelected(!svc.mediaHidden(chat.id()));
        showMedia.setWrapText(true);
        showMedia.setOnAction(e -> { var _ = svc.setMediaHidden(chat.id(), !showMedia.isSelected()); });
        VBox general = new VBox(12, sectionTitle(I18n.t("chatOptions.profileTitle")), showMedia,
                sectionTitle(I18n.t("chatOptions.autoSaveTitle")), theirs.node, mine.node, mineNote, help,
                folderRow(chat), openFolder, sectionTitle(I18n.t("chatOptions.pastTitle")),
                past(chat, theirs.on.selectedProperty().or(mine.on.selectedProperty())));
        Label warning = Labels.help(I18n.t("chatOptions.dangerHelp"));
        VBox danger = new VBox(12, warning, sectionTitle(I18n.t(chat.group() ? "info.leaveGroup" : "info.deleteChat")), leave(chat));
        VBox card = new VBox(12, title, tabs(general, danger), general, danger, new HBox(10, grow, done));
        card.getStyleClass().addAll("card", "folder-dialog", "chat-options");
        card.sceneProperty().addListener((o, a, scene) -> {
            if (scene == null) Platform.runLater(after);
        });
        show.accept(app.unichat.ui.Sheets.scrolling(card, WIDTH));
        Platform.runLater(theirs.on::requestFocus);
    }

    /**
     * "General" and "Peligroso" (what can't be undone, apart so it's never next to an everyday switch), in the bar the
     * profile's media uses. Both stay built and only one shows: what's going on in one (exploring the past) keeps going.
     */
    private static Node tabs(Node general, Node danger) {
        javafx.scene.control.ToggleGroup group = new javafx.scene.control.ToggleGroup();
        HBox bar = new HBox();
        bar.getStyleClass().add("media-tabs");
        javafx.scene.control.ToggleButton first = tab(I18n.t("chatOptions.tabGeneral"), Icons.SETTINGS, group, true);
        javafx.scene.control.ToggleButton second = tab(I18n.t("chatOptions.tabDanger"), Icons.ERROR, group, false);
        second.getStyleClass().add("danger-tab");
        Runnable show = () -> {
            Nodes.show(general, first.isSelected());
            Nodes.show(danger, second.isSelected());
        };
        for (javafx.scene.control.ToggleButton b : List.of(first, second)) {
            b.setOnAction(e -> {
                if (!b.isSelected()) b.setSelected(true); // a tab stays chosen
                show.run();
            });
        }
        bar.getChildren().addAll(first, second);
        show.run();
        return bar;
    }

    private static javafx.scene.control.ToggleButton tab(String text, String icon, javafx.scene.control.ToggleGroup group, boolean on) {
        javafx.scene.control.ToggleButton b = new javafx.scene.control.ToggleButton(text, Icons.icon(icon, 16));
        b.getStyleClass().add("media-tab");
        b.setToggleGroup(group);
        b.setSelected(on);
        b.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(b, Priority.ALWAYS);
        return b;
    }

    /**
     * Leaving the group or deleting the chat: here, behind the options and a second "yes", so it never happens by a
     * stray click (it sat at the foot of the profile).
     */
    private Node leave(Chat chat) {
        String what = I18n.t(chat.group() ? "info.leaveGroup" : "info.deleteChat");
        Button ask = new Button(what);
        ask.getStyleClass().add("danger-button");
        Label sure = new Label(I18n.t("chatOptions.leaveSure"));
        sure.setWrapText(true);
        sure.setMinHeight(Region.USE_PREF_SIZE);
        Button yes = new Button(I18n.t("chatOptions.leaveYes", what.substring(0, 1).toLowerCase(I18n.locale()) + what.substring(1)));
        yes.getStyleClass().add("danger-button");
        Button no = new Button(I18n.t("folders.dialog.cancel"));
        no.getStyleClass().add("secondary-button");
        javafx.scene.layout.FlowPane answer = new javafx.scene.layout.FlowPane(8, 6, no, yes);
        VBox confirm = new VBox(6, sure, answer);
        Nodes.show(confirm, false);
        ask.setOnAction(e -> {
            Nodes.show(ask, false);
            Nodes.show(confirm, true);
            no.requestFocus(); // the safe answer first
        });
        no.setOnAction(e -> {
            Nodes.show(confirm, false);
            Nodes.show(ask, true);
            ask.requestFocus();
        });
        yes.setOnAction(e -> {
            hide.run();
            var _ = svc.leaveChat(chat.id()).thenRun(() -> Platform.runLater(() -> toast.accept(I18n.t("info.left", chat.title()))));
        });
        return new VBox(6, ask, confirm);
    }

    /**
     * "Lo anterior": going back through the chat's history to its beginning, saving the kinds chosen of what's still
     * there ({@link Saving#explore}); how far it got, and a way to stop it. Only while saving is on.
     * @param on whether the chat saves anything (the button needs something to look for)
     */
    private Node past(Chat chat, javafx.beans.binding.BooleanExpression on) {
        Saving save = Savings.of(svc);
        Label help = Labels.help(I18n.t("chatOptions.pastHelp"));
        Label state = new Label();
        state.setWrapText(true);
        state.setMinHeight(Region.USE_PREF_SIZE);
        Button go = new Button();
        go.getStyleClass().add("secondary-button");
        javafx.scene.control.ProgressBar working = new javafx.scene.control.ProgressBar(javafx.scene.control.ProgressBar.INDETERMINATE_PROGRESS);
        working.setMaxWidth(Double.MAX_VALUE);
        working.setAccessibleText(I18n.t("chatOptions.pastRunning"));
        Showing.spinWhileSeen(working);
        javafx.beans.property.BooleanProperty halting = new javafx.beans.property.SimpleBooleanProperty();
        Runnable redraw = () -> {
            Saving.Exploring e = save.exploring(chat.id());
            Saving.Now now = e.now();
            boolean stoppingNow = e.running() && now != null && now.doing() == Saving.Doing.STOPPING;
            go.setText(I18n.t(stoppingNow ? "chatOptions.pastStopping" : e.running() ? "chatOptions.pastStop"
                    : e.start() ? "chatOptions.pastAgain" : "chatOptions.pastStart"));
            halting.set(stoppingNow);
            state.setText(pastState(e));
            Nodes.show(state, !state.getText().isEmpty());
            Nodes.show(working, e.running());
        };
        go.setOnAction(e -> {
            if (save.exploring(chat.id()).running()) save.stopExploring(chat.id());
            else save.explore(chat.id());
            redraw.run();
        });
        go.disableProperty().bind(on.not().or(halting));
        Runnable listener = () -> Platform.runLater(redraw);
        save.addExploringListener(listener);
        state.sceneProperty().addListener((o, a, scene) -> {
            if (scene == null) save.removeExploringListener(listener);
        });
        redraw.run();
        return new VBox(6, help, go, working, state);
    }

    /**
     * Where exploring is, as a person follows it: what it's doing right now (going through the messages of a day,
     * downloading a file from it, asking the server for older ones), then how many it looked at, saved and found gone.
     */
    static String pastState(Saving.Exploring e) {
        String counts = e.looked() + e.saved() + e.unavailable() == 0 ? ""
                : I18n.t("chatOptions.pastCounts", e.looked(), e.saved(), e.unavailable());
        String doing;
        if (e.running()) {
            Saving.Now now = e.now();
            java.time.Instant at = now == null ? null : now.at();
            doing = now == null ? I18n.t("chatOptions.pastRunning") : switch (now.doing()) {
                case LOOKING -> I18n.t("chatOptions.pastLooking", day(Objects.requireNonNull(at, MESSAGE_TIME)));
                case DOWNLOADING -> I18n.t("chatOptions.pastDownloading", now.what(), day(Objects.requireNonNull(at, MESSAGE_TIME)))
                        + (now.done() < 0 ? "" : " · " + Math.round(now.done() * 100) + " %");
                case ASKING_OLDER -> at == null ? I18n.t("chatOptions.pastRunning") : I18n.t("chatOptions.pastAsking", day(at));
                case STOPPING -> I18n.t("chatOptions.pastStopping");
            };
        } else if (e.start()) {
            doing = I18n.t("chatOptions.pastAtStart");
        } else {
            java.time.Instant back = e.back();
            doing = back == null ? "" : I18n.t("chatOptions.pastUntil", day(back));
        }
        return counts.isEmpty() ? doing : doing.isEmpty() ? counts : doing + "\n" + counts;
    }

    /** Why looking and downloading have a time: PastExplorer always gives the message's. */
    private static final String MESSAGE_TIME = "looking and downloading always say the message's time";

    private static String day(java.time.Instant at) {
        return java.time.format.DateTimeFormatter.ofPattern("d MMM yyyy", I18n.locale())
                .format(at.atZone(java.time.ZoneId.systemDefault()));
    }

    /** "Carpeta: ~/Downloads/Unichat/Familia", to change for this chat alone or bring back under the general one. */
    private Node folderRow(Chat chat) {
        Label where = new Label();
        where.setWrapText(true);
        where.setMinHeight(Region.USE_PREF_SIZE);
        Button change = new Button(I18n.t("chatOptions.changeFolder"));
        change.getStyleClass().add("secondary-button");
        Button general = new Button(I18n.t("chatOptions.generalFolder"));
        general.getStyleClass().add("secondary-button");
        Runnable redraw = () -> {
            where.setText(I18n.t("chatOptions.folder", Folders.shown(Savings.of(svc).folder(chat))));
            Nodes.show(general, Savings.of(svc).hasOwnFolder(chat.id()));
        };
        change.setOnAction(e -> {
            javafx.stage.DirectoryChooser dc = new javafx.stage.DirectoryChooser();
            dc.setTitle(I18n.t("chatOptions.changeFolder"));
            java.io.File f = dc.showDialog(change.getScene().getWindow());
            if (f == null) return;
            FolderMoves.tell(Savings.of(svc).setOwn(chat, f.toPath()), redraw, toast);
        });
        general.setOnAction(e -> FolderMoves.tell(Savings.of(svc).setOwn(chat, null), redraw, toast));
        redraw.run();
        javafx.scene.layout.FlowPane buttons = new javafx.scene.layout.FlowPane(8, 6, change, general);
        return new VBox(6, where, buttons);
    }

    private void openFolder(Path folder) {
        try {
            Files.createDirectories(folder); // nothing has arrived yet: an empty folder to look at
            Browser.openFolder(folder, () -> Platform.runLater(() -> toast.accept(I18n.t("chatOptions.openFolderFailed"))));
        } catch (java.io.IOException ex) {
            toast.accept(I18n.t("chatOptions.openFolderFailed"));
        }
    }

    private static Label sectionTitle(String text) {
        Label l = new Label(text);
        l.getStyleClass().add("emoji-category");
        return l;
    }
}
