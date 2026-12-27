package app.unichat.service.pages;

import app.unichat.api.BridgeReleases;
import app.unichat.api.Core;
import app.unichat.api.Preferences;
import app.unichat.api.SettingsPages.Option;
import app.unichat.api.SettingsPages.Tone;
import app.unichat.model.Network;
import app.unichat.service.BridgeUpdateTexts;
import app.unichat.service.FolderMoveWords;
import app.unichat.service.Saving;
import app.unichat.service.Savings;
import app.unichat.service.StickerMode;
import app.unichat.support.Folders;
import app.unichat.support.I18n;
import org.jspecify.annotations.Nullable;

import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * Ajustes → Redes: the bridges with a newer release out, when there's one; what holds for every network (where saved
 * things go, voice notes, the converter), then each network's own, in order of name, under headings that say which is which.
 */
final class NetworksPage implements PageMaker {
    private final ConverterGroup converter = new ConverterGroup();
    private final TelegramKeysGroup telegram = new TelegramKeysGroup();

    @Override public String id() { return "networks"; }

    @Override public String titleKey() { return "settings.nav.networks"; }

    @Override public boolean listed() { return true; }

    @Override public void left(String window) { telegram.forget(window); }

    @Override
    public Drawn draw(Context c) {
        Preferences s = Core.preferences();
        Form f = new Form(id(), I18n.t(titleKey()));
        f.text(I18n.t("settings.networks.intro"), Tone.HELP);
        bridgeUpdates(f);
        f.section(I18n.t("settings.networks.forAll"));
        f.group(I18n.t("settings.networks.groupSaving"));
        folder(f, c);
        f.group(I18n.t("settings.networks.groupVoice"));
        f.toggle("networks.enhance", I18n.t("settings.networks.enhance"), I18n.t("settings.networks.enhanceHelp"),
                Core.voice().enhancerOn(), Core.voice()::setEnhancerOn);
        converter.add(f, c);
        f.section(I18n.t("settings.networks.perNetwork"));
        f.group("Discord");
        f.numbers("networks.discordDays", I18n.t("settings.networks.discordDelete"), I18n.t("settings.networks.discordDeleteHelp"),
                List.of(7, 30, 90, 0), d -> d == 0 ? I18n.t("common.never") : I18n.n("common.days", d),
                d -> d == 0 ? I18n.t("settings.networks.discordNever") : I18n.t("settings.networks.discordAfter", I18n.n("common.days", d)),
                s.discordMediaDays(), s::setDiscordMediaDays);
        f.numbers("networks.discordArchiveDays", I18n.t("settings.networks.discordArchive"), I18n.t("settings.networks.discordArchiveHelp"),
                Preferences.DISCORD_ARCHIVE_DAYS, d -> I18n.n("common.days", d),
                d -> I18n.t("settings.networks.discordArchiveAfter", I18n.n("common.days", d)),
                s.discordArchiveDays(), s::setDiscordArchiveDays);
        DiscordFreeStep.add(f, c, id());
        // the person's own Telegram keys: only the local server uses them (other servers keep theirs in their setup)
        if (s.localServer()) telegram.add(f, c, "settings.networks.telegramSave");
        f.group("WhatsApp");
        stickerMode(f, Network.WHATSAPP);
        return f.done();
    }

    /** The bridges here with a newer release out, each a link to its release's page; nothing while there's none. */
    private static void bridgeUpdates(Form f) {
        List<BridgeReleases.Outdated> outdated = Core.bridgeReleases().outdated();
        if (outdated.isEmpty()) return;
        f.group(I18n.t("settings.networks.bridgeUpdates"), I18n.t("settings.networks.bridgeUpdatesHelp"));
        for (BridgeReleases.Outdated o : outdated) {
            f.link("networks.bridge." + o.bridge(), BridgeUpdateTexts.row(o), o.url()).a11y(BridgeUpdateTexts.rowA11y(o));
        }
    }

    /** The base folder of what chats save as it arrives; a chat can have its own (its options). */
    private void folder(Form f, Context c) {
        Saving saving = Savings.of(c.svc());
        f.folder("networks.folder", I18n.t("settings.networks.autoSaveFolder"), I18n.t("settings.networks.autoSaveFolderHelp"),
                Folders.shown(saving.baseFolder()), c.onThisDisk(), chosen -> moveTo(chosen, c), () -> {
                    c.steps().begin(id(), new FolderStep(id(), Path.of(System.getProperty("user.home")), saving.baseFolder(),
                            chosen -> moveTo(chosen, c)));
                    return CompletableFuture.completedFuture("");
                });
        if (saving.baseChosen()) {
            f.button("networks.folder.reset", I18n.t("settings.networks.autoSaveFolderReset"), Tone.PLAIN, () -> {
                moveTo(null, c);
                return CompletableFuture.completedFuture("");
            });
        }
    }

    /** The base folder moves to {@code folder} (null: the default), and the window hears what moved with it, or why nothing could. */
    private static void moveTo(@Nullable Path folder, Context c) {
        var _ = Savings.of(c.svc()).setBase(folder).whenComplete((moved, err) -> {
            String said = FolderMoveWords.of(moved, err);
            if (said != null) c.toast().accept(said);
            c.changed().run();
        });
    }

    private static void stickerMode(Form f, Network n) {
        Preferences s = Core.preferences();
        List<Option> options = List.of(StickerMode.values()).stream().map(m -> {
            String label = switch (m) {
                case STICKER -> I18n.t("settings.networks.modeSticker");
                case GIF -> I18n.t("settings.networks.modeGif");
                case VIDEO -> I18n.t("settings.networks.modeVideo");
            };
            return new Option(m.name(), label, I18n.t("settings.networks.stickerAs", n.displayName(), label), "");
        }).toList();
        f.choice("networks.sticker." + n.name(), I18n.t("settings.networks.animated"), I18n.t("settings.networks.animatedHelp"),
                options, StickerMode.of(n).name(), v -> s.set(StickerMode.key(n), v));
    }
}
