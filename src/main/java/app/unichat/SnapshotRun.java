package app.unichat;

import app.unichat.model.Network;
import app.unichat.support.I18n;
import app.unichat.ui.MainView;
import app.unichat.ui.settings.SettingsWindow;
import app.unichat.ui.chats.SidePanel;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.embed.swing.SwingFXUtils;
import javafx.scene.Scene;
import javafx.util.Duration;
import org.jspecify.annotations.Nullable;

import java.io.File;

/**
 * Diagnostics for screenshots/CI: {@code -Dunichat.snapshot=out.png} writes the window to a PNG
 * and exits; {@code -Dunichat.openChat=<id>} opens a chat first, {@code -Dunichat.info=true} the info panel,
 * {@code -Dunichat.openSpace=<id>} a server's channels,
 * {@code -Dunichat.openFolders=true} the list of folders, {@code -Dunichat.openFolder=<name>} inside one,
 * {@code -Dunichat.overlay=command|newchat|add|picker|folder|folderDelete|cloak|chatOptions|forward|select|delete|savedText[:none]|fixing|sendNote[:failed]|queue|older[:loading]|capture[:sheet]|kept|olderChats[:run]|recover|login:<net>|settings[:Page]} the command bar, connect-network sheet or settings,
 * {@code -Dunichat.network=<protocol id>} filters the inbox to one network, {@code -Dunichat.search=<text>} searches it.
 */
final class SnapshotRun {
    private final @Nullable MainView mainView;
    /** Whether the session has a chat, by its id. */
    private final java.util.function.Predicate<String> has;
    private final Scene scene;
    private final Runnable quit;
    /** The windows' views of the core in this process (its boxes, whose AI the diagnostics hold); null when the core is elsewhere. */
    private final app.unichat.service.@Nullable WindowViews core;
    /** How the run ends once the picture is out: {@code quit}, halted only if it hangs. */
    private final SnapshotEnd end;

    /** {@code mainView} null: logged out, the window is shot as it is. {@code core}, {@code end}: see the fields. */
    SnapshotRun(@Nullable MainView mainView, java.util.function.Predicate<String> has, Scene scene, Runnable quit,
                app.unichat.service.@Nullable WindowViews core, SnapshotEnd end) {
        this.mainView = mainView;
        this.end = end;
        this.core = core;
        this.has = has;
        this.scene = scene;
        this.quit = quit;
    }

    void start(String out) {
        PauseTransition wait = new PauseTransition(Duration.seconds(1.5));
        wait.setOnFinished(e -> {
            MainView view = mainView;
            if (view != null) setUp(view);
            PauseTransition shoot = new PauseTransition(Duration.seconds(java.util.Objects.requireNonNullElse(
                    app.unichat.support.Numbers.doubleOf(System.getProperty("unichat.snapshotDelay", "1.5")), 1.5)));
            shoot.setOnFinished(ev -> shoot(out));
            shoot.play();
        });
        wait.play();
    }

    private void setUp(MainView view) {
        String chatId = System.getProperty("unichat.openChat");
        if (chatId != null && has.test(chatId)) {
            view.openChatId(chatId, () -> withTheChat(view)); // the core opens it: the rest once it's drawn
            return;
        }
        if (chatId != null) System.err.println("Snapshot: no chat " + chatId + " in this session; the rest is set up without it");
        withTheChat(view);
    }

    private void withTheChat(MainView view) {
        if (Boolean.getBoolean("unichat.info")) view.toggleInfo();
        String panelTab = System.getProperty("unichat.panel");
        if (panelTab != null) view.showPanel(SidePanel.Tab.valueOf(panelTab));
        String stickerSet = System.getProperty("unichat.stickerSet");
        if (stickerSet != null) view.showStickerSet(stickerSet);
        String net = System.getProperty("unichat.network");
        if (net != null) view.showNetwork(Network.fromProtocolId(net)); // an unknown id: every network
        String space = System.getProperty("unichat.openSpace");
        if (space != null) view.showSpace(space);
        String folder = System.getProperty("unichat.openFolder");
        if (folder != null || Boolean.getBoolean("unichat.openFolders")) view.showFolders(folder);
        String draft = System.getProperty("unichat.draft"); // text in the message box: the send button shows
        if (draft != null) view.type(draft);
        String search = System.getProperty("unichat.search"); // text in the chat list's search box: its ✕ shows
        if (search != null && scene.getRoot().lookup(".search-box .search-field") instanceof javafx.scene.control.TextField f) f.setText(search);
        String upload = System.getProperty("unichat.upload"); // files sent as a batch to the open chat: the upload bar
        if (upload != null) view.sendFiles(java.util.Arrays.stream(upload.split(",")).map(File::new).toList(),
                // -Dunichat.uploadAs=PHOTO|DOCUMENT (-Dunichat.uploadAsDocument=true, as before, is DOCUMENT)
                Boolean.getBoolean("unichat.uploadAsDocument") ? app.unichat.service.SendAs.DOCUMENT
                        : app.unichat.service.SendAs.valueOf(System.getProperty("unichat.uploadAs", "AS_IS")));
        String overlay = System.getProperty("unichat.overlay", "");
        if (overlay.equals("kept")) showKept(view, core);
        else showOverlay(view, overlay);
    }

    /** -Dunichat.overlay: the one sheet, window or dialog to show over the main view. */
    private void showOverlay(MainView view, String overlay) {
        if (overlay.equals("command")) view.showCommandBar();
        else if (overlay.equals("newchat")) view.command(app.unichat.api.KeyAction.NEW_CHAT);
        else if (overlay.equals("add")) view.showAccounts();
        else if (overlay.startsWith("folder")) view.showFolderDialog(overlay.equals("folderDelete"));
        else if (overlay.equals("picker")) view.addAccount(null);
        else if (overlay.equals("recover")) {
            view.showSettings();
            SettingsWindow.select(app.unichat.service.CloudRecovery.PAGE);
        }
        else if (overlay.equals("cloak")) view.showProtectPhoto();
        else if (overlay.equals("chatOptions")) view.showChatOptions();
        else if (overlay.equals("forward") || overlay.equals("select")) view.showForwarding(overlay.equals("select"));
        else if (overlay.equals("delete")) view.showDeleting();
        else if (overlay.startsWith("savedText")) savedText(view, overlay.equals("savedText:none"));
        else if (overlay.equals("fixing") || overlay.equals("queue")) corrections(view, overlay.equals("queue"));
        else if (overlay.startsWith("sendNote")) sendNote(overlay.equals("sendNote:failed"));
        else if (overlay.startsWith("olderChats")) loadOlderChats(view, overlay.equals("olderChats:run"));
        else if (overlay.startsWith("older")) view.showOlder(overlay.equals("older:loading"));
        else if (overlay.startsWith("capture")) view.showCapture(overlay.equals("capture:sheet"));
        else if (overlay.startsWith("login:")) addAccount(view, overlay.substring(6));
        else if (overlay.startsWith("settings")) {
            view.showSettings();
            if (overlay.contains(":")) SettingsWindow.select(overlay.substring(overlay.indexOf(':') + 1));
        }
    }

    /** -Dunichat.overlay=savedText: what the open chat's newest message said, or ({@code none}) no copy: the core's demo. */
    private void savedText(MainView view, boolean none) {
        app.unichat.service.WindowViews here = core;
        if (here != null) view.showSavedText(chatId -> here.demos().savedVersions(chatId, none)); // a core elsewhere: its own
    }

    /** -Dunichat.overlay=sendNote: my newest message in the open chat waiting for the connection, or given up: the core's. */
    private void sendNote(boolean failed) {
        String chatId = System.getProperty("unichat.openChat");
        app.unichat.service.WindowViews here = core;
        if (here != null && chatId != null) here.demos().sendNote(chatId, failed); // a core elsewhere: its messages are its own
    }

    /** Texts waiting to be corrected ({@code queue}), else my newest being corrected: the core here's, never answering. */
    private void corrections(MainView view, boolean queue) {
        app.unichat.service.WindowViews here = core;
        if (here == null) return; // a core elsewhere: nothing of it is held from here
        if (queue) view.showQueue(here.composing());
        else view.showFixing(here.composing());
    }

    /** -Dunichat.overlay=olderChats: the warning sheet, through ⌘K's command as the person would; olderChats:run, its Load pressed (the bar on top, with -Dunichat.demoOlderChats=hold mid-run). */
    private static void loadOlderChats(MainView view, boolean run) {
        view.showCommandBar();
        if (!(view.lookup(".command-field") instanceof javafx.scene.control.TextField field)) return;
        field.setText(I18n.t("olderChats.menu").replace("…", ""));
        field.fireEvent(new javafx.scene.input.KeyEvent(javafx.scene.input.KeyEvent.KEY_PRESSED, "", "", javafx.scene.input.KeyCode.ENTER,
                false, false, false, false));
        if (!run) return;
        PauseTransition laidOut = new PauseTransition(Duration.millis(500)); // the sheet's card is in the scene after a pulse
        laidOut.setOnFinished(e -> {
            if (view.lookup(".older-chats-sheet .primary-button") instanceof javafx.scene.control.Button load) load.fire();
        });
        laidOut.play();
    }

    /** -Dunichat.overlay=kept: older texts another computer kept above the open chat, the list at its top (Home on it). */
    private static void showKept(MainView view, app.unichat.service.@Nullable WindowViews core) {
        if (core == null) return; // a core elsewhere: its texts are its own
        core.demos().keptTexts();
        PauseTransition drawn = new PauseTransition(Duration.millis(500)); // the core tells the window when they come
        drawn.setOnFinished(e -> {
            if (!(view.lookup(".timeline") instanceof javafx.scene.control.ListView<?> list)) return;
            list.requestFocus();
            list.fireEvent(new javafx.scene.input.KeyEvent(javafx.scene.input.KeyEvent.KEY_PRESSED, "", "", javafx.scene.input.KeyCode.HOME,
                    false, false, false, false));
        });
        drawn.play();
    }

    /** -Dunichat.overlay=login:<net>: that network's login; an unknown id shows no login. */
    private static void addAccount(MainView view, String protocolId) {
        Network n = Network.fromProtocolId(protocolId);
        if (n != null) view.addAccount(n);
    }

    @SuppressFBWarnings(value = "INFORMATION_EXPOSURE_THROUGH_AN_ERROR_MESSAGE", justification = "the snapshot skill's own run: the trace goes to its stderr, read by whoever ran it")
    private void shoot(String out) {
        try {
            var settings = SettingsWindow.current();
            // -Dunichat.snapshotScale=2: as a Retina screen draws it, to check alignment pixel by pixel.
            double k = Double.parseDouble(System.getProperty("unichat.snapshotScale", "1"));
            var params = new javafx.scene.SnapshotParameters();
            params.setTransform(javafx.scene.transform.Transform.scale(k, k));
            var shot = settings != null ? settings.getScene() : scene;
            // -Dunichat.settingsScroll=1: the settings page scrolled to its end (its window has a fixed size).
            String scroll = System.getProperty("unichat.settingsScroll");
            if (settings != null && scroll != null) {
                for (var n : shot.getRoot().lookupAll(".scroll-pane")) {
                    if (n instanceof javafx.scene.control.ScrollPane sp) sp.setVvalue(Double.parseDouble(scroll));
                }
                shot.getRoot().applyCss();
                shot.getRoot().layout();
            }
            javafx.scene.Node subject = shot.getRoot();
            // -Dunichat.settingsFull=true: the whole settings page, top to bottom, not just what the window shows.
            if (settings != null && Boolean.getBoolean("unichat.settingsFull")) {
                for (var n : shot.getRoot().lookupAll(".scroll-pane")) {
                    if (n instanceof javafx.scene.control.ScrollPane sp && sp.getContent() instanceof javafx.scene.layout.Region page) {
                        double w = sp.getViewportBounds().getWidth();
                        page.resize(w, page.prefHeight(w));
                        page.layout();
                        subject = page;
                        break; // the page's own: the first, outermost (a text box inside has one too)
                    }
                }
            }
            if (subject != shot.getRoot() && shot.getRoot() instanceof javafx.scene.layout.Region r && r.getBackground() != null
                    && !r.getBackground().getFills().isEmpty()) params.setFill(r.getBackground().getFills().getFirst().getFill());
            var img = subject.snapshot(params, null);
            javax.imageio.ImageIO.write(SwingFXUtils.fromFXImage(img, null), "png", java.nio.file.Path.of(out).toFile());
        } catch (Exception ex) {
            ex.printStackTrace(System.err);
        }
        var _ = end.quit(quit); // halted only if quitting hangs: never before the quit's writes
        // FX turns run in order: the quit's own (UnichatApp's quit and endWindow each queue one) has started its stops by this one.
        Platform.runLater(end::began);
    }
}
