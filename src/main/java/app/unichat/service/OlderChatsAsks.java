package app.unichat.service;

import app.unichat.api.LoadOlderChats;
import app.unichat.api.MenuItem;
import app.unichat.api.WindowState;
import app.unichat.api.WindowState.Sheet;
import app.unichat.model.Account;
import app.unichat.model.Network;
import app.unichat.service.OlderChats.Plan;
import app.unichat.support.I18n;
import org.jspecify.annotations.Nullable;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * One window's {@link LoadOlderChats}: the warning sheet's plans for the networks its place's sheet names, worded as
 * the person reads them, and Load running those that run (no network in its pause, no risky one left unticked).
 */
final class OlderChatsAsks implements LoadOlderChats {
    private final WindowViews views;
    private final String window;

    OlderChatsAsks(WindowViews views, String window) {
        this.views = views;
        this.window = window;
    }

    private @Nullable OlderChats older() { return views.service().olderChats(); }

    private WindowState place() { return views.states().of(window); }

    @Override
    public OlderChatsView view(List<Network> ticked) {
        List<Plan> plans = shownPlans();
        List<OlderChatsPlan> drawn = plans.stream().map(OlderChatsAsks::drawn).toList();
        return new OlderChatsView(I18n.t("olderChats.sheet.title"), drawn, I18n.t("olderChats.sheet.traffic"),
                I18n.t("olderChats.sheet.load"), I18n.t("folders.dialog.cancel"), !running(plans, ticked).isEmpty());
    }

    @Override
    public CompletableFuture<Void> load(List<Network> ticked) {
        OlderChats older = older();
        List<Network> run = running(shownPlans(), ticked);
        if (older == null || run.isEmpty()) return CompletableFuture.completedFuture(null);
        // Answered once asked: a run lasts longer than a window waits for an answer, and the task bar says what it brings.
        var _ = older.load(run).whenComplete((answers, failed) -> {
            if (failed != null) views.toasts().tell(window, app.unichat.support.Errors.message(failed));
        });
        place().closeSheet(); // after: a window that sees the sheet go knows the run was asked
        return CompletableFuture.completedFuture(null);
    }

    @Override
    public @Nullable MenuItem offer(@Nullable Network network) {
        OlderChats older = older();
        if (older == null || older.plans(networks(network)).isEmpty()) return null;
        OlderChats.Loading l = older.loading();
        boolean idle = l == null || l.stage() == OlderChats.Stage.DONE;
        return new MenuItem(OFFER, I18n.t(idle ? "olderChats.menu" : "olderChats.menu.loading"), idle, MenuItem.Check.NONE,
                false, false, null, List.of());
    }

    /** The plans of the sheet the window shows, in the order they'd run; none when it shows no such sheet. */
    private List<Plan> shownPlans() {
        OlderChats older = older();
        Sheet sheet = place().place().sheet();
        if (older == null || sheet.kind() != Sheet.Kind.OLDER_CHATS) return List.of();
        return older.plans(networks(sheet.network()));
    }

    /** The networks asked: {@code n}, or for none every bridged one with an account (as ⌘K asks them). */
    private List<Network> networks(@Nullable Network n) {
        if (n != null) return List.of(n);
        return views.service().accounts().stream().map(Account::network).filter(Network::isBridged).distinct().toList();
    }

    /** The networks Load would run: in order, without one in its pause or a risky one left unticked. */
    private static List<Network> running(Collection<Plan> plans, Collection<Network> ticked) {
        List<Network> out = new ArrayList<>();
        for (Plan p : plans) {
            if (p.waitFirst() != null) continue;
            if (p.risky() && !ticked.contains(p.network())) continue;
            out.add(p.network());
        }
        return out;
    }

    private static OlderChatsPlan drawn(Plan p) {
        String name = p.network().displayName();
        List<String> lines = lines(p);
        return new OlderChatsPlan(p.network(), name, lines, p.risky() ? I18n.t("olderChats.sheet.include", name) : null,
                p.risky() ? I18n.t("olderChats.sheet.instagramRisk") : null, name + ". " + String.join(" ", lines));
    }

    /** What a network's step does, line by line, as the sheet shows and says it. */
    private static List<String> lines(Plan p) {
        Network n = p.network();
        List<String> out = new ArrayList<>();
        out.add(p.chats() < 0 ? I18n.t(n == Network.WHATSAPP ? "olderChats.sheet.everyGroup" : "olderChats.sheet.all")
                : n == Network.DISCORD ? I18n.t("olderChats.sheet.privateChats", p.chats())
                : I18n.t("olderChats.sheet.upTo", p.chats()));
        if (p.restarts()) out.add(I18n.t("olderChats.sheet.restarts", n.displayName()));
        if (p.reconnectsServers()) out.add(I18n.t("olderChats.sheet.reconnectsServers"));
        Duration wait = p.waitFirst();
        if (wait != null) out.add(I18n.n("olderChats.wait", OlderChats.minutesLeft(wait)));
        if (n == Network.WHATSAPP) out.add(I18n.t("olderChats.sheet.whatsappPairing"));
        return out;
    }
}
