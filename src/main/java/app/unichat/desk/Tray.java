package app.unichat.desk;

import app.unichat.api.Preferences;
import app.unichat.api.Core;
import app.unichat.api.CloudSync;
import app.unichat.api.Notice;
import app.unichat.api.SystemNotices;
import app.unichat.service.CloudTexts;
import app.unichat.service.NoticeTexts;
import app.unichat.support.Counts;
import app.unichat.model.Chat;
import app.unichat.model.Message;
import app.unichat.support.I18n;
import app.unichat.support.Speech;
import app.unichat.support.Os;
import app.unichat.support.PathParts;
import org.jspecify.annotations.Nullable;

import javax.imageio.ImageIO;
import java.awt.EventQueue;
import java.awt.GraphicsEnvironment;
import java.awt.MenuItem;
import java.awt.PopupMenu;
import java.awt.SystemTray;
import java.awt.Toolkit;
import java.awt.TrayIcon;
import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.util.function.Consumer;
import java.util.Objects;

/**
 * Desktop notifications and the unread count through AWT, with no window in it: a tray icon (Windows notification area /
 * macOS menu bar, or the menu-bar helper there) with balloon messages, and the computer's voice. The Dock badge is the
 * window's ({@code ui/desktop/DockBadge}): the core has no Dock icon. The computer's side of what the core tells the
 * person ({@link SystemNotices}).
 */
public final class Tray implements SystemNotices {
    private static final boolean MAC = Os.mac();

    private volatile @Nullable TrayIcon awtIcon;
    private volatile @Nullable String lastChatId;
    /** A notice found nowhere to show it (no tray icon, the helper's notices not allowed): said once in the log. */
    private volatile boolean saidNothingShown;
    /** What the tray listens to in the preferences: the same one to add and to remove. */
    private final Consumer<@Nullable String> preferencesListener = this::preferenceChanged;

    /**
     * {@code onOpen} receives a chat id when the user clicks a notification, or the tray icon after one ({@code onShow}
     * before any). The menu: open the window (brought forward when it's there), notifications on or off, quit. A window
     * is put away by closing it: the core goes on.
     */
    public Tray(Runnable onShow, Consumer<String> onOpen, Runnable onQuit) {
        this.onOpen = onOpen;
        this.onShow = onShow;
        Core.preferences().addListener(preferencesListener);
        awt(() -> build(onQuit));
    }

    /**
     * The menu and the icon, on AWT's thread (on macOS it shares the main thread with JavaFX: AWT called from the FX
     * thread hung the app). Then {@link #ready} says whether there is a tray.
     */
    private void build(Runnable onQuit) {
        if (GraphicsEnvironment.isHeadless() || disposed) { // tests, snapshot runs: no tray, and AWT menus can't be built
            ready.complete(false);
            return;
        }
        PopupMenu popup = new PopupMenu();
        windowItem = new MenuItem();
        windowItem.addActionListener(e -> onShow.run());
        notificationsItem = new MenuItem();
        // The setting's listener relabels the menu.
        notificationsItem.addActionListener(e -> Core.preferences().setNotificationsEnabled(!Core.preferences().notificationsEnabled()));
        quitItem = new MenuItem();
        quitItem.addActionListener(e -> onQuit.run());
        popup.add(windowItem);
        popup.add(notificationsItem);
        popup.add(quitItem);
        menu = popup;
        labelNow();
        // macOS: the native item (narrow, real menu, like Apple's own); the AWT TrayIcon if it's missing or dies.
        if (!MAC || !startNativeBar(popup)) addAwtTray();
        ready.complete(hasTray());
    }

    /**
     * Completes, on AWT's thread, once the tray is built: true if there is one (the menu-bar item or the tray icon).
     * Until then the window can't count on being put away in it.
     */
    public java.util.concurrent.CompletableFuture<Boolean> ready() { return ready; }

    private static final int BADGED_SIZE = 32;
    /** What saving is doing, as the icon shows it: NaN nothing, -1 going with nothing done yet, else 0..1. AWT thread. */
    private double download = Double.NaN;
    private static final int BADGE_HEIGHT = 20;

    private final java.util.concurrent.CompletableFuture<Boolean> ready = new java.util.concurrent.CompletableFuture<>();
    /** Null until built, and without a display. AWT thread. */
    private @Nullable PopupMenu menu;
    // The menu's own items, by name: the cloud's lines go above them, so their places change. AWT thread.
    private @Nullable MenuItem windowItem;
    private @Nullable MenuItem notificationsItem;
    private @Nullable MenuItem quitItem;

    /** The cloud's lines shown at the menu's top (and their separator), and what they say. AWT thread. */
    private final java.util.List<MenuItem> cloudItems = new java.util.ArrayList<>();
    private java.util.List<String> cloudLines = java.util.List.of();
    /** What uploading is doing, as the ring shows it when nothing is being saved: NaN nothing, else 0..1. AWT thread. */
    private double upload = Double.NaN;
    private final Consumer<String> onOpen;
    private final Runnable onShow;
    private volatile @Nullable NativeBar bar;
    private volatile String tooltip = "Unichat";
    private volatile int unread;
    private @Nullable BufferedImage trayIcon;
    private volatile boolean disposed;
    private volatile boolean windowShown;
    private volatile boolean windowFocused;

    /**
     * Notifications turned on or off elsewhere (Ajustes, another computer; null: many keys): the menu says the other one.
     * The global shortcut likewise: the helper is told.
     */
    private void preferenceChanged(@Nullable String key) {
        if (key == null || Preferences.NOTIFY_ENABLED.equals(key)) relabel();
        // The shortcut that brings Unichat forward: chosen in a window's Ajustes or on another computer, applied here.
        if (key == null || Preferences.GLOBAL_SHORTCUT.equals(key)) {
            NativeBar b = bar;
            if (b != null) b.setGlobalShortcut(Core.preferences().globalShortcut());
        }
    }

    /**
     * The tray of one program, the window's own ({@code -Dunichat.oneProgram}, snapshots): a click on the icon, a notice
     * or the shortcut brings the window here ({@code bring}, a notice's target or "" for where it was; any thread) and has
     * this very program brought to the front.
     */
    public static Tray withTheWindowHere(Consumer<String> bring, Runnable onQuit) {
        java.util.concurrent.atomic.AtomicReference<@Nullable Tray> made = new java.util.concurrent.atomic.AtomicReference<>();
        Consumer<String> here = target -> {
            Tray t = made.get();
            if (t != null) t.bringHere(target);
        };
        Tray t = new Tray(() -> here.accept(""), here, onQuit);
        t.windowHere = bring;
        made.set(t);
        return t;
    }

    /** One program's window ({@link #withTheWindowHere}); null when the windows are programs of their own. */
    private volatile @Nullable Consumer<String> windowHere;

    /**
     * One program: the window here comes ({@code target}: a notice's, or "" for where it was), and this program is brought
     * to the front (Unichat opened again, as the tray's clicks do). Nothing for a core's tray. Any thread.
     */
    public void bringHere(String target) {
        Consumer<String> here = windowHere;
        if (here == null) return;
        bringForward(true);
        here.accept(target);
    }

    /**
     * The core brings its window, a program of its own, to the front: on macOS the menu-bar helper hands it the turn; with
     * no helper there's nothing to do (elsewhere the window comes by itself). Any thread.
     */
    public void bringWindowForward() {
        bringForward(false);
    }

    /**
     * Asked before the helper is there (the core opening its window as it starts, while the tray is still being built):
     * kept, and asked of the helper once it is; null when nothing waits. True: the window is in this program.
     */
    private final java.util.concurrent.atomic.AtomicReference<@Nullable Boolean> frontWaiting = new java.util.concurrent.atomic.AtomicReference<>();

    private void bringForward(boolean here) {
        NativeBar b = bar;
        if (b != null) {
            b.bringForward(here);
            return;
        }
        frontWaiting.set(here);
        if (bar != null) askWaiting(); // the helper came in between: it may have looked before this was kept
    }

    private void askWaiting() {
        NativeBar b = bar;
        Boolean here = frontWaiting.getAndSet(null);
        if (b != null && here != null) b.bringForward(here);
    }

    /** {@code b} as this tray's menu-bar helper (tests: a script standing in for it, the tray headless). */
    void useBar(NativeBar b) {
        bar = b;
        askWaiting();
    }

    /** The tray and menu-bar menu in the current language and state. Any thread. */
    public void relabel() {
        awt(() -> {
            if (menu == null) return;
            labelNow();
            NativeBar b = bar;
            if (b != null) b.syncMenu();
        });
    }

    private void labelNow() {
        MenuItem window = windowItem;
        MenuItem notifications = notificationsItem;
        MenuItem quit = quitItem;
        if (window == null || notifications == null || quit == null) return; // built with the menu, before any call
        window.setLabel(I18n.t("notifier.open"));
        notifications.setLabel(I18n.t(Core.preferences().notificationsEnabled() ? "notifier.mute" : "notifier.unmute"));
        quit.setLabel(I18n.t("notifier.quit"));
    }

    /**
     * Whether the window is open on screen (not hidden in the tray nor minimised). While it is and has the focus, a
     * click on the menu-bar icon opens the menu, as Telegram's does; otherwise it brings the window. Any thread.
     */
    public void setWindowShown(boolean shown) {
        if (shown == windowShown) return;
        windowShown = shown;
        syncLeftClick();
    }

    /**
     * From now on the left click follows the windows as the core knows them ({@code windows}: some shown, one focused),
     * whichever program draws them.
     */
    public void follow(app.unichat.service.WindowStates windows) {
        windows.addPresenceListener(p -> {
            setWindowShown(p.shown());
            setWindowFocused(p.focused());
        });
    }

    /** Whether a left click on the menu-bar icon opens the menu (a window shown and focused) rather than bringing it. */
    boolean leftClickOpensMenu() { return windowShown && windowFocused; }

    /** Whether one of Unichat's windows has the focus: behind other apps, a click brings it to the front. Any thread. */
    public void setWindowFocused(boolean focused) {
        if (focused == windowFocused) return;
        windowFocused = focused;
        syncLeftClick();
    }

    private void syncLeftClick() {
        NativeBar b = bar;
        if (b != null) b.setLeftClickMenu(leftClickOpensMenu());
    }

    private boolean startNativeBar(PopupMenu popup) {
        NativeBar b = NativeBar.start(barHelper(), popup, () -> EventQueue.invokeLater(() -> {
            bar = null;
            if (awtIcon == null && !disposed) addAwtTray(); // the helper died: keep a tray icon
        }), onOpen, onShow);
        if (b == null) return false;
        useBar(b); // and what was asked before it was there
        b.setGlobalShortcut(Core.preferences().globalShortcut());
        b.setLeftClickMenu(leftClickOpensMenu());
        EventQueue.invokeLater(() -> {
            b.setTooltip(tooltip);
            b.setCount(unread);
            b.syncMenu();
        });
        return true;
    }

    /**
     * The helper's executable: -Dunichat.barHelper (development) or Contents/app/native/UnichatBar.app in the packaged
     * app (run from inside its bundle, which notifications need).
     */
    private static java.nio.file.@Nullable Path barHelper() {
        String o = System.getProperty("unichat.barHelper");
        if (o != null) return java.nio.file.Path.of(o);
        String launcher = System.getProperty("jpackage.app-path");
        if (launcher == null) return null;
        return PathParts.parent(java.nio.file.Path.of(launcher)).resolveSibling("app").resolve("native")
                .resolve("UnichatBar.app").resolve("Contents").resolve("MacOS").resolve("UnichatBar");
    }

    private void addAwtTray() {
        if (!SystemTray.isSupported()) return;
        try (InputStream in = Tray.class.getResourceAsStream("/app/unichat/icons/tray.png")) {
            BufferedImage img = in == null ? new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB) : ImageIO.read(in);
            trayIcon = img;
            TrayIcon t = new TrayIcon(withCount(img, unread), tooltip, menu);
            awtIcon = t;
            t.setImageAutoSize(true);
            t.addActionListener(e -> openLast());
            t.addMouseListener(new java.awt.event.MouseAdapter() {
                @Override public void mouseClicked(java.awt.event.MouseEvent e) {
                    // Windows opens the menu with the right button, and on a plain click would do nothing.
                    if (e.getButton() == java.awt.event.MouseEvent.BUTTON1 && e.getClickCount() == 1) onShow.run();
                }
            });
            SystemTray.getSystemTray().add(t);
        } catch (Exception e) {
            awtIcon = null;
            System.err.println("Tray not available: " + e);
        }
    }

    public boolean hasTray() { return awtIcon != null || bar != null; }

    /** A click on the tray icon: the chat of the last notice, or the window alone while there was none. */
    void openLast() {
        String id = lastChatId;
        if (id == null) onShow.run();
        else onOpen.accept(id);
    }

    /** The chat of the last message or reminder posted: where a click on the tray goes. */
    @Nullable String lastChatId() { return lastChatId; }

    public void notify(Chat chat, Message m) {
        show(NoticeTexts.message(chat, m, Core.preferences().notificationPreview()));
    }

    public void reminder(Chat chat) {
        show(NoticeTexts.reminder(chat));
    }

    /**
     * A message (only with notices on), a reminder (always), or a chat read (its notices go). Where a click on the tray
     * goes is the chat of the last message or reminder. Any thread.
     */
    @Override
    public boolean show(Notice n) {
        return switch (n.kind()) {
            case MESSAGE -> !Core.preferences().notificationsEnabled() || post(n, TrayIcon.MessageType.NONE, true);
            case REMINDER -> post(n, TrayIcon.MessageType.INFO, false);
            case CLEAR -> {
                clear(n.chatId());
                yield true;
            }
        };
    }

    /**
     * {@code beep}: the tray's balloon has no sound of its own, so a message beeps with it (when sound is on). False when
     * there's nowhere to show it.
     */
    private boolean post(Notice n, TrayIcon.MessageType type, boolean beep) {
        lastChatId = n.chatId();
        boolean sound = Core.preferences().notificationSound();
        NativeBar b = bar;
        if (b != null && Boolean.TRUE.equals(b.notificationsAllowed())) {
            // macOS's own notification: never takes the keyboard, follows Do Not Disturb and Focus.
            b.notify(n.chatId(), n.title(), n.body(), sound);
            return true;
        }
        if (!balloon(n.title(), n.body(), type)) return false;
        if (beep && sound) awt(() -> Toolkit.getDefaultToolkit().beep());
        return true;
    }

    @Override
    public void count(int inbox) {
        setUnread(inbox);
    }

    @Override
    public void say(String text) {
        Speech.say(text);
    }

    /** {@code chatId} was read: its notifications leave Notification Center (macOS). */
    public void clear(@Nullable String chatId) {
        NativeBar b = bar;
        if (b != null && chatId != null) b.clear(chatId);
    }

    /**
     * The tray icon's balloon (clicking it fires the tray action). macOS drops it from a plain {@code java} process,
     * so there only the helper shows notices: without it, or with its notices not allowed, the computer shows none (a
     * window draws it, if one is there) and the log says so once. Any thread; false when it wasn't shown.
     */
    private boolean balloon(String title, String body, TrayIcon.MessageType type) {
        if (awtIcon == null) {
            if (!saidNothingShown) {
                saidNothingShown = true;
                System.err.println("No notice shown by the computer: no tray icon, and the menu bar helper's notices aren't allowed");
            }
            return false;
        }
        awt(() -> {
            TrayIcon t = awtIcon;
            if (t != null) t.displayMessage(title, body, type);
        });
        return true;
    }

    /** Whether a notice found nowhere to be shown (said once in the log). AWT thread. */
    boolean saidNothingShown() { return saidNothingShown; }

    /** The unread count the menu bar shows (set on AWT's thread). */
    public int unread() {
        return unread;
    }

    public void setUnread(int count) {
        awt(() -> setUnreadNow(count));
    }

    private void setUnreadNow(int count) {
        boolean changed = count != unread;
        unread = count;
        tooltip = count > 0 ? I18n.t("notifier.tooltipUnread", count) : "Unichat";
        TrayIcon t = awtIcon;
        if (t != null) {
            t.setToolTip(tooltip);
            if (changed) t.setImage(icon());
        }
        NativeBar b = bar;
        if (b != null) {
            b.setTooltip(tooltip);
            if (changed) b.setCount(count);
        }
    }

    /**
     * What the cloud is doing: its lines at the top of the menu (what, how fast, how far, how many left; informative,
     * not clickable), and the icon's ring while files go up and nothing is being saved. AWT thread ({@link #shown}
     * reads the status there: one read before posting could land after a newer one).
     */
    public void setCloud(CloudSync.Status s) {
        PopupMenu m = menu;
        if (m == null) return;
        java.util.List<String> lines = CloudTexts.menuLines(s, java.time.Clock.system(java.time.ZoneId.systemDefault()));
        double ring = Core.preferences().getBool(Preferences.TRAY_PROGRESS, true) ? CloudTexts.ring(s) : Double.NaN;
        if (!lines.equals(cloudLines)) {
            cloudItems.forEach(m::remove);
            cloudItems.clear();
            for (String line : lines) {
                MenuItem info = new MenuItem(line);
                info.setEnabled(false);
                cloudItems.add(info);
            }
            if (!lines.isEmpty()) cloudItems.add(new MenuItem("-"));
            for (int i = 0; i < cloudItems.size(); i++) m.insert(cloudItems.get(i), i);
            cloudLines = lines;
            NativeBar b = bar;
            if (b != null) b.syncMenu();
        }
        if (Double.compare(ring, upload) != 0) {
            upload = ring;
            showProgress();
        }
    }

    /** The ring shows saving first, else uploading. AWT thread. */
    private double progress() {
        return Double.isNaN(download) ? upload : download;
    }

    private void showProgress() {
        TrayIcon t = awtIcon;
        if (t != null) t.setImage(icon());
        NativeBar b = bar;
        if (b != null) b.setProgress(progress());
    }

    /**
     * Saving what chats receive: {@code done} of {@code total}, a ring that fills on the icon's corner (spinning until
     * the first is done); total 0 puts the icon back. Off in Ajustes, the icon stays as it is. Any thread.
     */
    public void setDownloadProgress(int done, int total) {
        double f = total <= 0 || !Core.preferences().getBool(Preferences.TRAY_PROGRESS, true) ? Double.NaN : done == 0 ? -1 : (double) done / total;
        awt(() -> {
            if (Double.compare(f, download) == 0) return;
            download = f;
            showProgress();
        });
    }

    /** A round of saving ended: how many, and the chat of the last (clicking the notice opens it). Any thread. */
    public void downloadsDone(int saved, Chat chat) {
        Preferences s = Core.preferences();
        if (!s.notificationsEnabled() || !s.getBool(Preferences.NOTIFY_DONE, true)) return;
        system(chat.id(), I18n.t("notifier.downloadsDone"), I18n.n("notifier.downloadsSaved", saved, chat.title()), TrayIcon.MessageType.INFO);
    }

    /**
     * Something couldn't be saved: always told, with what, why and from where, whatever the other notices. Any thread.
     * {@code messageId}: where the click goes (null: the chat).
     */
    public void downloadFailed(String what, Chat chat, @Nullable String messageId, String why) {
        system(app.unichat.api.NotificationTarget.of(chat.id(), messageId), I18n.t("notifier.downloadFailed", what), why + " · " + chat.title(),
                TrayIcon.MessageType.ERROR);
    }

    /**
     * An account signed in by itself from the vault, one that couldn't be, or one waiting for the person's PIN
     * ({@link #tellsSharedSignIn}). Clicking it shows Unichat. Any thread.
     */
    public void sharedSignIn(String title, String body, app.unichat.service.SignInOutcome.State state) {
        if (!tellsSharedSignIn(state, Core.preferences().notificationsEnabled())) return;
        system("", title, body, state == app.unichat.service.SignInOutcome.State.SIGNED_IN ? TrayIcon.MessageType.INFO
                : TrayIcon.MessageType.WARNING);
    }

    /**
     * What {@code session} tells the computer, with a window or without one: the ring of what the chats save and its
     * notices, the vault's sign-ins, and the cloud's lines in the menu (its status read on AWT's thread, so one read
     * before posting never lands after a newer one).
     */
    public app.unichat.service.Session.Shown shown(app.unichat.service.Session session) {
        return new app.unichat.service.Session.Shown() {
            @Override public void downloads(int done, int total) { setDownloadProgress(done, total); }
            @Override public void downloadsDone(int saved, Chat chat) { Tray.this.downloadsDone(saved, chat); }
            @Override public void downloadFailed(String what, Chat chat, @Nullable String messageId, String why) {
                Tray.this.downloadFailed(what, chat, messageId, why);
            }
            @Override public void signInNotice(String title, String body, app.unichat.service.SignInOutcome.State state) {
                sharedSignIn(title, body, state);
            }
            @Override public void cloudChanged() {
                awt(() -> {
                    CloudSync c = session.cloud();
                    if (c != null) setCloud(c.status());
                });
            }
        };
    }

    /** What needs the person (a failure, a PIN to type) is always told; a sign-in only with notices on; one under way never. */
    static boolean tellsSharedSignIn(app.unichat.service.SignInOutcome.State state, boolean notificationsOn) {
        return switch (state) {
            case FAILED, NEEDS_PIN -> true;
            case SIGNED_IN -> notificationsOn;
            case SIGNING_IN -> false;
        };
    }

    /** A notice of Unichat's own (not a message): macOS's own when allowed, else the tray's balloon. */
    private void system(String chatId, String title, String body, TrayIcon.MessageType type) {
        NativeBar b = bar;
        if (b != null && Boolean.TRUE.equals(b.notificationsAllowed())) {
            b.notify(chatId, title, body, false);
            return;
        }
        balloon(title, body, type);
    }

    private BufferedImage icon() {
        return withProgress(withCount(Objects.requireNonNull(trayIcon, "set before the tray icon that asks for it"), unread), progress());
    }

    /** The tray icon with a ring on its lower left corner, filled {@code f} (a quarter while unknown); NaN: as it is. */
    static BufferedImage withProgress(BufferedImage icon, double f) {
        if (Double.isNaN(f)) return icon;
        BufferedImage out = new BufferedImage(BADGED_SIZE, BADGED_SIZE, BufferedImage.TYPE_INT_ARGB);
        java.awt.Graphics2D g = out.createGraphics();
        g.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION, java.awt.RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g.drawImage(icon, 0, 0, BADGED_SIZE, BADGED_SIZE, null);
        int d = 14;
        int x = 1;
        int y = BADGED_SIZE - d - 1;
        g.setColor(new java.awt.Color(0, 0, 0, 150));
        g.fillOval(x - 1, y - 1, d + 2, d + 2);
        g.setStroke(new java.awt.BasicStroke(3f, java.awt.BasicStroke.CAP_ROUND, java.awt.BasicStroke.JOIN_ROUND));
        g.setColor(new java.awt.Color(255, 255, 255, 90));
        g.drawOval(x + 2, y + 2, d - 4, d - 4);
        g.setColor(new java.awt.Color(0x4F8CFF));
        g.drawArc(x + 2, y + 2, d - 4, d - 4, 90, f < 0 ? -90 : -(int) Math.round(360 * f));
        g.dispose();
        return out;
    }

    /** The tray icon with the count in a corner, as a Windows notification area shows it: no text fits beside it. */
    static BufferedImage withCount(BufferedImage icon, int count) {
        if (count <= 0) return icon;
        BufferedImage out = new BufferedImage(BADGED_SIZE, BADGED_SIZE, BufferedImage.TYPE_INT_ARGB);
        java.awt.Graphics2D g = out.createGraphics();
        g.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(java.awt.RenderingHints.KEY_TEXT_ANTIALIASING, java.awt.RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION, java.awt.RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g.drawImage(icon, 0, 0, BADGED_SIZE, BADGED_SIZE, null);
        String text = Counts.badge(count);
        g.setFont(new java.awt.Font(java.awt.Font.SANS_SERIF, java.awt.Font.BOLD, text.length() > 2 ? 15 : 19));
        java.awt.FontMetrics fm = g.getFontMetrics();
        int w = Math.max(BADGE_HEIGHT, fm.stringWidth(text) + 6);
        int x = BADGED_SIZE - w;
        int y = BADGED_SIZE - BADGE_HEIGHT;
        g.setColor(new java.awt.Color(0xD92D20));
        g.fillRoundRect(x, y, w, BADGE_HEIGHT, BADGE_HEIGHT, BADGE_HEIGHT);
        g.setColor(java.awt.Color.WHITE);
        g.drawString(text, x + (w - fm.stringWidth(text)) / 2, y + (BADGE_HEIGHT + fm.getAscent() - fm.getDescent()) / 2);
        g.dispose();
        return out;
    }

    /** After the tray was built, if it's still being built: both on AWT's thread. */
    public void dispose() {
        disposed = true;
        Core.preferences().removeListener(preferencesListener);
        awt(() -> {
            NativeBar b = bar;
            bar = null;
            if (b != null) b.close();
            TrayIcon t = awtIcon;
            awtIcon = null;
            if (t != null) SystemTray.getSystemTray().remove(t);
        });
    }

    /** AWT calls must not run on the JavaFX thread (they share the AppKit main thread on macOS). */
    private static void awt(Runnable r) {
        EventQueue.invokeLater(r);
    }
}
