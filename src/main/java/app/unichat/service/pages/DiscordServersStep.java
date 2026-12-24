package app.unichat.service.pages;

import app.unichat.api.SettingsPages.Tone;
import app.unichat.service.BridgeAccess;
import app.unichat.service.BridgeAccess.DiscordGuild;
import app.unichat.service.ChatFilter;
import app.unichat.support.Errors;
import app.unichat.support.I18n;
import org.jspecify.annotations.Nullable;

import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Which Discord servers come into Unichat: one switch per server, bridged ones first, with a search. A server's
 * channels appear as people write in them.
 */
final class DiscordServersStep implements Step {
    private final String pageId;
    private final BridgeAccess bridge;
    private final Set<String> on = ConcurrentHashMap.newKeySet();
    private final Set<String> changing = ConcurrentHashMap.newKeySet();
    private volatile @Nullable List<DiscordGuild> guilds;
    private volatile @Nullable String failed;
    private volatile String query = "";

    DiscordServersStep(String pageId, BridgeAccess bridge, Context c) {
        this.pageId = pageId;
        this.bridge = bridge;
        var _ = bridge.discordGuilds().whenComplete((all, err) -> {
            if (err != null) failed = I18n.t("discord.servers.readFailed", Errors.shown(err));
            else {
                for (DiscordGuild g : all) if (g.bridged()) on.add(g.id());
                guilds = all.stream().sorted(Comparator.comparing((DiscordGuild g) -> !g.bridged())
                        .thenComparing(g -> g.name().toLowerCase(Locale.ROOT))).toList();
            }
            c.changed().run();
        });
    }

    @Override
    public Drawn draw(Context c) {
        Form f = new Form(pageId, I18n.t("accounts.discordServers")).back();
        f.text(I18n.t("discord.servers.help"), Tone.HELP);
        List<DiscordGuild> all = guilds;
        String why = failed;
        if (why != null) return f.text("guilds.failed", why, "", Tone.ERROR).done();
        if (all == null) return f.text("guilds.loading", I18n.t("discord.servers.loading"), "", Tone.HELP).done();
        f.field("guilds.search", I18n.t("discord.servers.search"), "", query, I18n.t("discord.servers.search"), v -> query = v)
                .a11y(I18n.t("discord.servers.searchA11y"));
        f.text("guilds.count", I18n.t("discord.servers.count", on.size(), all.size()), "", Tone.HELP);
        String q = ChatFilter.normalize(query);
        List<DiscordGuild> shown = all.stream().filter(g -> q.isEmpty() || ChatFilter.normalize(g.name()).contains(q)).toList();
        for (DiscordGuild g : shown) {
            f.toggle("guild." + g.id(), g.name(), "", on.contains(g.id()), want -> change(c, g, want))
                    .a11y(I18n.t("discord.servers.viewA11y", g.name()));
            if (changing.contains(g.id())) f.disabled();
        }
        if (shown.isEmpty()) f.text("guilds.none", I18n.t(all.isEmpty() ? "discord.servers.none" : "discord.servers.noMatch"), "", Tone.HELP);
        return f.done();
    }

    private void change(Context c, DiscordGuild g, boolean want) {
        changing.add(g.id());
        var _ = bridge.setDiscordGuildBridged(g.id(), want).whenComplete((v, err) -> {
            changing.remove(g.id());
            if (err != null) c.toast().accept(I18n.t("discord.servers.changeFailed", g.name(), Errors.shown(err)));
            else {
                if (want) on.add(g.id());
                else on.remove(g.id());
                c.toast().accept(I18n.t(want ? "discord.servers.on" : "discord.servers.off", g.name()));
            }
            c.changed().run();
        });
    }
}
