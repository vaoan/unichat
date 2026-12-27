package app.unichat.service;

import app.unichat.model.Chat;
import app.unichat.support.I18n;
import app.unichat.support.Lines;
import org.jspecify.annotations.Nullable;

/** What the core says about archived Discord servers' rooms going ({@link DiscordArchive}), for every window alike. Pure. */
public final class DiscordArchiveTexts {
    /** A server's name in a notice is cut past this: it's a stranger's, and a notice is a line. */
    static final int NAME_MAX = 40;

    private DiscordArchiveTexts() {}

    /**
     * What archiving {@code c}, a whole Discord server, means, said to the window that did it: it brings nothing now and
     * its rooms go in {@code days} unless it's unarchived. Its name is a stranger's: one line, cut.
     */
    public static String archived(Chat c, int days) {
        return I18n.t("discord.archive.notice", Lines.cut(Lines.one(c.title()), NAME_MAX), I18n.n("common.days", days));
    }

    /**
     * The same for {@code c} among {@code svc}'s chats, with the days the person chose; null for anything but a whole
     * Discord server whose rooms go (a channel, a category, the bridge's folder, the demo).
     */
    static @Nullable String archived(ChatService svc, Chat c) {
        DiscordArchive a = svc instanceof BridgeAccess b ? b.discordArchive() : null;
        if (a == null || !a.isServer(c.id())) return null;
        return archived(c, app.unichat.api.Core.preferences().discordArchiveDays());
    }

    /** The line over "Free space now": how many archived servers have rooms here, and how many rooms. */
    public static String held(DiscordArchive.Archived a) {
        return a.servers() == 0 ? I18n.t("settings.networks.discordFreeNone")
                : I18n.t("settings.networks.discordFreeHeld", a.servers(), rooms(a));
    }

    /** The question before "Free space now" does anything: what goes, and that the history stays on Discord. */
    public static String ask(DiscordArchive.Archived a) {
        return I18n.n("settings.networks.discordFreeAsk", a.servers(), rooms(a));
    }

    /** What a "free space now" did. */
    public static String freed(DiscordArchive.Freed f) {
        String done = I18n.n("settings.networks.discordFreed", f.servers());
        return f.failed() == 0 ? done : done + " " + I18n.n("settings.networks.discordFreeRetry", f.failed());
    }

    /** "1 room", "{0} rooms". */
    private static String rooms(DiscordArchive.Archived a) {
        return I18n.n("settings.networks.discordFreeRooms", a.rooms());
    }

    /**
     * Why a "free space now" did nothing: Discord isn't connected, Unichat hasn't caught up, or it couldn't start (the
     * session ending): said in the person's words, the detail only in the log.
     */
    public static String failed(Throwable e) {
        Throwable why = app.unichat.support.Errors.unwrap(e);
        if (why instanceof DiscordArchive.NotConnected) return I18n.t("settings.networks.discordNotConnected");
        if (why instanceof DiscordArchive.NotReady) return I18n.t("settings.networks.discordNotReady");
        System.err.println("Discord archive: free space now failed: " + why);
        return I18n.t("settings.networks.discordFreeFailed");
    }
}
