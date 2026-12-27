package app.unichat.service.compose;

import app.unichat.api.Core;
import app.unichat.api.MessageBox;
import app.unichat.api.ProtectionLevel;
import app.unichat.service.ChatService;
import app.unichat.service.FileSendings;
import app.unichat.support.I18n;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * "Photo protected from AI": how hard (the level chosen last to start with), what the first time downloads, and then
 * the picture, protected in the core and sent as a file through the session's uploads.
 */
final class Protecting {
    /** The level chosen last, kept in the core's preferences. */
    static final String LEVEL_KEY = "cloak.level";
    static final List<String> PICTURES = List.of("jpg", "jpeg", "png", "webp", "bmp", "gif");

    private Protecting() {}

    static MessageBox.ProtectSheet sheet() {
        String refusal = !Core.protection().canInstall() ? I18n.t("cloak.unsupported")
                : Core.protection().status().busy() ? I18n.t("cloak.busy") : "";
        List<MessageBox.Level> levels = new ArrayList<>();
        for (ProtectionLevel l : ProtectionLevel.values()) {
            levels.add(new MessageBox.Level(l.name(), I18n.t("cloak.level." + l.name()), I18n.t("cloak.level." + l.name() + ".help")));
        }
        String download = Core.protection().installed() ? "" : I18n.t("cloak.download", Core.protection().downloadMb());
        return new MessageBox.ProtectSheet(refusal, I18n.t("cloak.title"), I18n.t("cloak.intro"), List.copyOf(levels), chosen().name(),
                download, I18n.t("cloak.choose"), I18n.t("folders.dialog.cancel"), I18n.t("composer.attach.photos"), PICTURES);
    }

    /** The level chosen last; medium to begin with. */
    static ProtectionLevel chosen() {
        try {
            return ProtectionLevel.valueOf(Core.preferences().getString(LEVEL_KEY, ProtectionLevel.MEDIUM.name()));
        } catch (IllegalArgumentException e) {
            return ProtectionLevel.MEDIUM;
        }
    }

    /** Protects {@code picture} at {@code levelId}, remembered, then sends it; refused for a level there isn't. */
    static CompletableFuture<Void> protect(ChatService svc, String chatId, String levelId, Path picture) {
        ProtectionLevel level;
        try {
            level = ProtectionLevel.valueOf(levelId);
        } catch (IllegalArgumentException e) {
            return CompletableFuture.failedFuture(e);
        }
        Core.preferences().set(LEVEL_KEY, level.name());
        return FileSendings.of(svc).protectAndSend(chatId, picture, level);
    }
}
