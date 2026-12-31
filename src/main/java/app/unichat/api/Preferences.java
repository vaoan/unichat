package app.unichat.api;

import org.jspecify.annotations.Nullable;

import java.nio.file.Path;
import java.util.function.Consumer;

/**
 * The person's preferences, as the window reads and changes them: a store of keys (written as text) told to whoever
 * listens, and each preference read from it with its default and limits. The core's is {@code settings.Settings}; a
 * window without the core has {@link MemoryPreferences}.
 */
@SuppressWarnings("PMD.ExcessivePublicCount") // the preferences' one door: a getter and a setter for each
public interface Preferences {
    /** Notices on or off (the tray's menu and Ajustes → Notificaciones). */
    String NOTIFY_ENABLED = "notify.enabled";
    /** macOS: the shortcut that brings Unichat forward from any app (the menu-bar helper's). On unless turned off. */
    String GLOBAL_SHORTCUT = "app.globalShortcut";
    /** Ajustes → Notificaciones: the tray's icon shows downloads going on. On unless turned off. */
    String TRAY_PROGRESS = "downloads.trayProgress";
    /** Ajustes → Notificaciones: a notice when downloads are done. On unless turned off. */
    String NOTIFY_DONE = "downloads.notifyDone";

    @Reads
    @Nullable String getString(String key);

    @Reads
    String getString(String key, String def);

    /** Sets it (null: removes it) and tells the listeners which. */
    void set(String key, @Nullable String value);

    /** Removes it if it's there, told as {@link #set} does. */
    void clear(String key);

    /** Hears the key of each change, or null when many changed at once. */
    void addListener(Consumer<@Nullable String> l);

    void removeListener(Consumer<@Nullable String> l);

    /** Written down now, rather than in a moment. */
    void flush();

    /** The folder of the app's data on this computer. */
    @Reads
    Path dir();

    /** Where what can be fetched again is kept. */
    @Reads
    default Path cacheDir() { return dir().resolve("cache"); }

    enum Theme { SYSTEM, LIGHT, DARK }
    /** Tri-state accessibility switch: follow the OS, or force on/off. */
    enum Mode { SYSTEM, ON, OFF }
    /**
     * When others see that you read their messages: on opening the chat, only once you send something in it (reading
     * stays private until then), or never.
     */
    enum ReadReceipts { ALWAYS, ON_REPLY, NEVER }
    double MIN_FONT_SCALE = 0.85;
    double MAX_FONT_SCALE = 1.6;

    @Reads
    default boolean getBool(String key, boolean def) {
        String v = getString(key);
        return v == null ? def : Boolean.parseBoolean(v);
    }

    default void setBool(String key, boolean value) { set(key, Boolean.toString(value)); }

    /** A number of at least {@code min}; {@code def} when missing or not a number. */
    @Reads
    default int getInt(String key, int def, int min) {
        try {
            String v = getString(key);
            return v == null ? def : Math.max(min, Integer.parseInt(v.strip()));
        } catch (NumberFormatException e) {
            return def;
        }
    }

    /** {@code def} when missing or not one of the enum's names. */
    @Reads
    default <E extends Enum<E>> E getEnum(String key, E def) {
        try {
            return Enum.valueOf(def.getDeclaringClass(), getString(key, def.name()));
        } catch (IllegalArgumentException e) {
            return def;
        }
    }

    @Reads
    default double getDouble(String key, double def) {
        try {
            String v = getString(key);
            return v == null ? def : Double.parseDouble(v);
        } catch (NumberFormatException e) {
            return def;
        }
    }

    // --- Session ---
    /** "matrix" or "demo"; null when not logged in. */
    @Reads
    default @Nullable String backend() { return getString("session.backend"); }
    @Reads
    default @Nullable String homeserver() { return getString("matrix.homeserver"); }

    // --- Appearance & behaviour ---
    /** The language chosen in Ajustes, or {@link app.unichat.support.I18n#AUTO} (the system's). */
    @Reads
    default String language() { return getString("ui.language", app.unichat.support.I18n.AUTO); }
    default void setLanguage(String code) { set("ui.language", code); }

    @Reads
    default Theme theme() { return getEnum("ui.theme", Theme.SYSTEM); }
    default void setTheme(Theme theme) { set("ui.theme", theme.name()); }
    /** Accent color as CSS hex. */
    @Reads
    default String accent() { return getString("ui.accent", "#5B5BD6"); }
    default void setAccent(String hex) { set("ui.accent", hex); }
    /** {@link #MIN_FONT_SCALE} .. {@link #MAX_FONT_SCALE} */
    @Reads
    default double fontScale() { return clampScale(getDouble("ui.fontScale", 1.0)); }
    default void setFontScale(double scale) { set("ui.fontScale", Double.toString(clampScale(scale))); }

    static double clampScale(double s) {
        return Math.max(MIN_FONT_SCALE, Math.min(MAX_FONT_SCALE, Math.round(s * 100) / 100.0));
    }
    /** The favourite stickers were rebuilt from their sets once by themselves ({@code service/FavoriteRefresh}). */
    @Reads
    default boolean favoritesRebuilt() { return getBool("library.favoritesRebuilt", false); }
    default void setFavoritesRebuilt(boolean v) { setBool("library.favoritesRebuilt", v); }
    @Reads
    default boolean compactList() { return getBool("ui.compact", false); }
    default void setCompactList(boolean v) { setBool("ui.compact", v); }
    @Reads
    default boolean showNetworkBadges() { return getBool("ui.networkBadges", true); }
    default void setShowNetworkBadges(boolean v) { setBool("ui.networkBadges", v); }
    /** What a forward says about where it came from (who, the chat, when): none by default, changed per forward too. */
    @Reads
    default boolean forwardSaysWho() { return getBool("forward.who", false); }
    default void setForwardSaysWho(boolean v) { setBool("forward.who", v); }
    @Reads
    default boolean forwardSaysWhere() { return getBool("forward.where", false); }
    default void setForwardSaysWhere(boolean v) { setBool("forward.where", v); }
    @Reads
    default boolean forwardSaysWhen() { return getBool("forward.when", false); }
    default void setForwardSaysWhen(boolean v) { setBool("forward.when", v); }
    /** A message box holding one emoji alone shows the stickers of that emoji above it (on unless turned off). */
    @Reads
    default boolean suggestStickers() { return getBool("compose.suggestStickers", true); }
    default void setSuggestStickers(boolean v) { setBool("compose.suggestStickers", v); }
    @Reads
    default boolean sendOnEnter() { return getBool("compose.sendOnEnter", true); }
    default void setSendOnEnter(boolean v) { setBool("compose.sendOnEnter", v); }
    @Reads
    default boolean notificationsEnabled() { return getBool(NOTIFY_ENABLED, true); }
    default void setNotificationsEnabled(boolean v) { setBool(NOTIFY_ENABLED, v); }
    @Reads
    default boolean notificationPreview() { return getBool("notify.preview", true); }
    default void setNotificationPreview(boolean v) { setBool("notify.preview", v); }
    @Reads
    default boolean notificationSound() { return getBool("notify.sound", true); }
    default void setNotificationSound(boolean v) { setBool("notify.sound", v); }
    /** Logs older than this are deleted (Ajustes → Privacidad). */
    @Reads
    default int logRetentionDays() { return getInt("logs.retentionDays", 7, 1); }
    default void setLogRetentionDays(int days) { set("logs.retentionDays", Integer.toString(days)); }
    /** Photos and videos of Discord channels older than this are deleted; 0 = never (Ajustes → Redes). */
    @Reads
    default int discordMediaDays() { return getInt("discord.mediaDays", 30, 0); }
    default void setDiscordMediaDays(int days) { set("discord.mediaDays", Integer.toString(days)); }
    /** The days an archived Discord server can choose to keep its rooms (Ajustes → Redes). */
    java.util.List<Integer> DISCORD_ARCHIVE_DAYS = java.util.List.of(1, 3, 7, 14, 30, 60, 90);
    /**
     * After this many days archived, a Discord server's rooms are removed through the bridge (one of {@link
     * #DISCORD_ARCHIVE_DAYS}, 7 by default; a number between them kept from elsewhere counts, one beyond them is brought within).
     */
    @Reads
    default int discordArchiveDays() {
        int last = DISCORD_ARCHIVE_DAYS.getLast();
        return Math.min(last, getInt("discord.archiveDays", 7, DISCORD_ARCHIVE_DAYS.getFirst()));
    }
    /**
     * Chosen on this computer: they count from when each server was archived. Days that came from another computer
     * (the cloud) count from when they arrived here ({@code discord.guilds.archiveDaysHere} says which were chosen here,
     * a machine key), so a shorter choice made elsewhere never removes servers' rooms here at once.
     */
    default void setDiscordArchiveDays(int days) {
        if (!DISCORD_ARCHIVE_DAYS.contains(days)) throw new IllegalArgumentException("not one of the days offered: " + days);
        set("discord.archiveDays", Integer.toString(days));
        set("discord.guilds.archiveDaysHere", Integer.toString(days)); // the days last chosen here: a machine key, never sent
    }

    /** Size limit of the downloaded media (photos, videos, files) in MB; the least recently seen go first. */
    @Reads
    default int mediaCacheMb() { return getInt("cache.mediaMb", 1024, 100); }
    default void setMediaCacheMb(int mb) { set("cache.mediaMb", Integer.toString(mb)); }
    /** Stickers have their own room, apart from photos and videos: the newest seen this many at most… */
    @Reads
    default int stickerCacheCount() { return getInt("cache.stickerCount", 500, 50); }
    default void setStickerCacheCount(int n) { set("cache.stickerCount", Integer.toString(n)); }
    /** …and this many MB at most (Telegram's animated ones arrive as GIFs of several MB). */
    @Reads
    default int stickerCacheMb() { return getInt("cache.stickerMb", 1024, 50); }
    default void setStickerCacheMb(int mb) { set("cache.stickerMb", Integer.toString(mb)); }

    // Voice notes to text (engine and model: stt/SttSettings).
    /** Whisper language code ("es", "en"…) or "auto". */
    @Reads
    default String sttLanguage() { return getString("stt.language", "auto"); }
    default void setSttLanguage(String lang) { set("stt.language", lang); }
    @Reads
    default String sttCommand() { return getString("stt.command", ""); }
    default void setSttCommand(String cmd) { set("stt.command", cmd); }

    /** The session is on the server Unichat runs on this computer (app.unichat.server.LocalServer). */
    @Reads
    default boolean localServer() { return getBool("server.local", false); }
    default void setLocalServer(boolean v) { setBool("server.local", v); }
    /**
     * Archived chats notify too; while on, archived Discord rooms never rest out of the sync. Off by default: archiving
     * a chat means it shouldn't interrupt you.
     */
    String NOTIFY_ARCHIVED = "notify.archived";
    @Reads
    default boolean notifyArchived() { return getBool(NOTIFY_ARCHIVED, false); }
    default void setNotifyArchived(boolean v) { setBool(NOTIFY_ARCHIVED, v); }
    /** {@code privacy.readReceipts} was an on/off switch before; it still decides until a choice is made. */
    @Reads
    default ReadReceipts readReceipts() {
        return getEnum("privacy.readReceiptsWhen", getBool("privacy.readReceipts", true) ? ReadReceipts.ALWAYS : ReadReceipts.NEVER);
    }
    default void setReadReceipts(ReadReceipts v) { set("privacy.readReceiptsWhen", v.name()); }
    @Reads
    default boolean sendTypingNotifications() { return getBool("privacy.typing", true); }
    default void setSendTypingNotifications(boolean v) { setBool("privacy.typing", v); }
    // --- Accounts ---
    /** User-chosen name for an account ("Trabajo"), or null. */
    default @Nullable String accountAlias(String accountId) { return getString("account.alias." + accountId); }
    default void setAccountAlias(String accountId, @Nullable String alias) {
        set("account.alias." + accountId, alias == null || alias.isBlank() ? null : alias.strip());
    }

    // --- Accessibility ---
    @Reads
    default Mode highContrast() { return getEnum("a11y.highContrast", Mode.SYSTEM); }
    default void setHighContrast(Mode m) { set("a11y.highContrast", m.name()); }
    @Reads
    default Mode reduceMotion() { return getEnum("a11y.reduceMotion", Mode.SYSTEM); }
    default void setReduceMotion(Mode m) { set("a11y.reduceMotion", m.name()); }
    @Reads
    default boolean strongFocus() { return getBool("a11y.strongFocus", false); }
    default void setStrongFocus(boolean v) { setBool("a11y.strongFocus", v); }
    @Reads
    default boolean readableFont() { return getBool("a11y.readableFont", false); }
    default void setReadableFont(boolean v) { setBool("a11y.readableFont", v); }
    @Reads
    default boolean wideSpacing() { return getBool("a11y.wideSpacing", false); }
    default void setWideSpacing(boolean v) { setBool("a11y.wideSpacing", v); }
    @Reads
    default boolean alwaysShowMessageActions() { return getBool("a11y.messageActions", false); }
    default void setAlwaysShowMessageActions(boolean v) { setBool("a11y.messageActions", v); }
    @Reads
    default boolean speakMessages() { return getBool("a11y.speak", false); }
    default void setSpeakMessages(boolean v) { setBool("a11y.speak", v); }

    @Reads
    default boolean minimizeToTray() { return getBool("app.minimizeToTray", true); }
    /** macOS: ⌃⌥U brings Unichat to the front from any app, which ⌘Tab can't without a Dock icon. */
    @Reads
    default boolean globalShortcut() { return getBool(GLOBAL_SHORTCUT, true); }
    default void setGlobalShortcut(boolean v) { setBool(GLOBAL_SHORTCUT, v); }
    /** macOS: an icon in the Dock while the window is open; off, Unichat lives only in the menu bar. */
    @Reads
    default boolean showInDock() { return getBool("app.showInDock", false); }
    default void setShowInDock(boolean v) { setBool("app.showInDock", v); }
    default void setMinimizeToTray(boolean v) { setBool("app.minimizeToTray", v); }
    /** Opens the links in messages to show their video (links/LinkInspector): it visits sites nobody chose. */
    @Reads
    default boolean linkPreviews() { return getBool("privacy.linkPreviews", true); }
    default void setLinkPreviews(boolean v) { setBool("privacy.linkPreviews", v); }

    /** Ask GitHub once a day whether there's a newer Unichat (update/UpdateChecker). */
    @Reads
    default boolean checkUpdates() { return getBool("app.checkUpdates", true); }
    default void setCheckUpdates(boolean v) { setBool("app.checkUpdates", v); }
}
