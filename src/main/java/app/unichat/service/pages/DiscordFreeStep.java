package app.unichat.service.pages;

import app.unichat.api.SettingsPages.Tone;
import app.unichat.service.BridgeAccess;
import app.unichat.service.DiscordArchive;
import app.unichat.service.DiscordArchiveTexts;
import app.unichat.support.I18n;
import org.jspecify.annotations.Nullable;

import java.util.concurrent.CompletableFuture;

/**
 * "Free space now" (Ajustes → Redes, Discord): the rooms of every archived Discord server go at once, without waiting
 * out their days. The page says how many servers and rooms are archived here and offers the button (not while there are
 * none, nor while a run goes, which it says instead); the button asks first, with what goes and that the history stays
 * on Discord. Once done, the window hears how many went, or that Discord isn't connected and nothing was removed.
 */
final class DiscordFreeStep implements Step {
    static final String FREE = "networks.discordFree";
    static final String YES = "discordFree.yes";
    static final String CANCEL = "discordFree.cancel";

    private final String pageId;
    private final DiscordArchive archive;

    private DiscordFreeStep(String pageId, DiscordArchive archive) {
        this.pageId = pageId;
        this.archive = archive;
    }

    /** The service's archived Discord servers, or null without a Discord bridge (the demo). */
    static @Nullable DiscordArchive of(Context c) {
        return c.svc() instanceof BridgeAccess b ? b.discordArchive() : null;
    }

    /** The page's part: how many are archived here and the button, or the run going. Nothing without a Discord bridge. */
    static void add(Form f, Context c, String pageId) {
        DiscordArchive archive = of(c);
        if (archive == null) return;
        if (archive.freeing()) {
            f.text("networks.discordFreeRunning", I18n.t("settings.networks.discordFreeRunning"), "", Tone.HELP);
            return;
        }
        DiscordArchive.Archived a = archive.archived();
        f.text("networks.discordFreeHeld", DiscordArchiveTexts.held(a), "", Tone.HELP);
        f.button(FREE, I18n.t("settings.networks.discordFree"), Tone.PLAIN, () -> {
            c.steps().begin(pageId, new DiscordFreeStep(pageId, archive));
            return CompletableFuture.completedFuture("");
        }).a11y(I18n.t("settings.networks.discordFreeA11y"));
        if (a.servers() == 0) f.disabled();
    }

    @Override
    public Drawn draw(Context c) {
        Form f = new Form(pageId, I18n.t("settings.networks.discordFreeTitle")).back();
        DiscordArchive.Archived a = archive.archived();
        if (archive.freeing() || a.servers() == 0) {
            // Pressed in another window meanwhile, or nothing left: only what's going on, and the way back.
            f.text("discordFree.ask", I18n.t(archive.freeing() ? "settings.networks.discordFreeRunning"
                    : "settings.networks.discordFreeNone"), "", Tone.HELP);
        } else {
            f.text("discordFree.ask", DiscordArchiveTexts.ask(a), "", Tone.PLAIN);
            f.button(YES, I18n.t("settings.networks.discordFreeYes"), Tone.DANGER, () -> free(c));
        }
        f.button(CANCEL, I18n.t("folders.dialog.cancel"), Tone.PLAIN, () -> {
            c.steps().end(pageId);
            return CompletableFuture.completedFuture("");
        });
        return f.done();
    }

    /** The run, told to this window once it ends; a yes pressed again while it goes (a double click) starts nothing more. */
    private CompletableFuture<String> free(Context c) {
        c.steps().end(pageId);
        if (archive.freeing()) return CompletableFuture.completedFuture("");
        var _ = archive.freeNow().whenComplete((freed, err) -> {
            c.toast().accept(err == null ? DiscordArchiveTexts.freed(freed) : DiscordArchiveTexts.failed(err));
            c.changed().run();
        });
        return CompletableFuture.completedFuture("");
    }
}
