package app.unichat.service;

import app.unichat.model.Chat;
import app.unichat.model.Network;
import app.unichat.support.I18n;
import app.unichat.support.Lines;
import org.jspecify.annotations.Nullable;

import java.util.Collection;

/** What the core says about archived Discord servers' rooms going ({@link DiscordArchive}), for every window alike. Pure. */
public final class DiscordArchiveTexts {
    /** A server's name in a notice is cut past this: it's a stranger's, and a notice is a line. */
    static final int NAME_MAX = 40;

    private DiscordArchiveTexts() {}

    /**
     * Whether {@code c} is a whole Discord server (its space), not a category in one, a channel or the bridge's own
     * folder: archiving it pauses the server at the bridge and starts its days.
     */
    static boolean wholeServer(Chat c, Collection<Chat> all) {
        if (!c.space() || c.personalSpace() || c.network() != Network.DISCORD) return false;
        for (Chat p : all) {
            if (p.space() && !p.personalSpace() && p.network() == Network.DISCORD
                    && (c.spaceParents().contains(p.id()) || p.spaceChildren().contains(c.id()))) {
                return false;
            }
        }
        return true;
    }

    /**
     * What archiving {@code c} means, said to the window that did it: for a whole Discord server, that it brings nothing
     * now and its rooms go in {@code days} unless it's unarchived; null for anything else (a chat says what it said).
     */
    public static @Nullable String archived(Chat c, Collection<Chat> all, int days) {
        if (!wholeServer(c, all)) return null;
        return I18n.t("discord.archive.notice", Lines.cut(c.title(), NAME_MAX), I18n.n("common.days", days));
    }

    /** The same for {@code c} among {@code svc}'s chats, with the days the person chose; nothing where no room ever goes (the demo). */
    static @Nullable String archived(ChatService svc, Chat c) {
        if (!(svc instanceof BridgeAccess b) || b.discordArchive() == null) return null;
        return archived(c, svc.chats(), app.unichat.api.Core.preferences().discordArchiveDays());
    }

    /** The line over "Free space now": how many archived servers have rooms here, and how many rooms. */
    public static String held(DiscordArchive.Archived a) {
        return a.servers() == 0 ? I18n.t("settings.networks.discordFreeNone")
                : I18n.t("settings.networks.discordFreeHeld", a.servers(), a.rooms());
    }

    /** The question before "Free space now" does anything: what goes, and that the history stays on Discord. */
    public static String ask(DiscordArchive.Archived a) {
        return I18n.n("settings.networks.discordFreeAsk", a.servers(), a.rooms());
    }

    /** What a "free space now" did. */
    public static String freed(DiscordArchive.Freed f) {
        String done = I18n.n("settings.networks.discordFreed", f.servers());
        return f.failed() == 0 ? done : done + " " + I18n.n("settings.networks.discordFreeRetry", f.failed());
    }

    /** Why a "free space now" did nothing: Discord isn't connected, or what else failed. */
    public static String failed(Throwable e) {
        Throwable why = app.unichat.support.Errors.unwrap(e);
        return why instanceof DiscordArchive.NotConnected ? I18n.t("settings.networks.discordNotConnected")
                : I18n.t("settings.networks.discordFreeFailed", app.unichat.support.Errors.shown(why));
    }
}
