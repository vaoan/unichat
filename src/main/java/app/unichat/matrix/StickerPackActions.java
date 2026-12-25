package app.unichat.matrix;

import app.unichat.login.BridgeStickerPacks;
import app.unichat.model.Account;
import app.unichat.model.AccountStatus;
import app.unichat.model.Network;
import app.unichat.model.StickerPack;
import app.unichat.settings.Settings;
import app.unichat.support.Threads;
import com.fasterxml.jackson.databind.JsonNode;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;

import static app.unichat.matrix.BridgeProtocol.loginIdOf;

/** Telegram's sticker sets through its bridge's own API, each set kept and checked again by {@link StickerPackKeeper},
 * a set that changed told to every listener ({@link app.unichat.service.ChatService.Listener#stickerPackChanged}). */
final class StickerPackActions {
    private final MatrixCore core;
    private final Supplier<List<Account>> accounts;
    private final StickerPackKeeper keeper;

    StickerPackActions(MatrixCore core, Supplier<List<Account>> accounts) {
        this.core = core;
        this.accounts = accounts;
        this.keeper = new StickerPackKeeper(new StickerPackCache(Settings.get().cacheDir().resolve("sticker-packs")),
                this::fromBridges, core.io, Threads.one("sticker-checks"), System::currentTimeMillis);
        keeper.addListener(url -> core.fire(l -> l.stickerPackChanged(url)));
    }

    CompletableFuture<List<StickerPack.Ref>> packs() {
        return core.call(() -> {
            List<StickerPack.Ref> out = new ArrayList<>();
            for (BridgeStickerPacks b : bridges()) {
                for (StickerPack.Ref r : b.list().orElse(List.of())) if (!out.contains(r)) out.add(r);
            }
            return out;
        });
    }

    /** {@code url}'s set, as {@link StickerPackKeeper#pack} answers it. */
    CompletableFuture<StickerPack> pack(String url) {
        return StickerPack.isLink(url) ? keeper.pack(url) : notASet();
    }

    /** {@code url}'s set from the bridge even when a copy is kept (it changes what the stickers are). */
    CompletableFuture<StickerPack> freshPack(String url) {
        return StickerPack.isLink(url) ? keeper.fresh(url) : notASet();
    }

    private static CompletableFuture<StickerPack> notASet() {
        return CompletableFuture.failedFuture(new IllegalArgumentException("not a sticker set"));
    }

    /** {@code url}'s content from the first connected account's bridge that gives it. */
    private JsonNode fromBridges(String url) throws IOException, InterruptedException {
        IOException failed = null;
        for (BridgeStickerPacks b : bridges()) {
            try {
                JsonNode content = b.raw(url);
                if (content != null) return content;
            } catch (IOException e) {
                failed = e;
            }
        }
        if (failed != null) throw failed;
        throw new IllegalStateException("no connected Telegram account");
    }

    /** One per connected Telegram account; none on a server whose bridges Unichat doesn't run. */
    private List<BridgeStickerPacks> bridges() {
        BridgeProvisioner p = BridgeAccounts.provisioner;
        String base = p == null ? null : p.provisioningUrl(Network.TELEGRAM);
        if (base == null) return List.of();
        return accounts.get().stream()
                .filter(a -> a.network() == Network.TELEGRAM && a.status() == AccountStatus.CONNECTED)
                .map(a -> new BridgeStickerPacks(base, core.accessToken, core.userId, loginIdOf(a))).toList();
    }
}
