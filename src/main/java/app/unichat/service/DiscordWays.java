package app.unichat.service;

import app.unichat.api.DiscordToken;
import app.unichat.api.SignIns;
import app.unichat.model.Network;
import app.unichat.support.I18n;
import app.unichat.support.UploadFolder;
import org.jspecify.annotations.Nullable;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Discord's token for its bot, from discord.com: the window's own site when it can open one, else Chrome on this
 * computer, else the bot's own way. The token goes as the bot's command only in a token's shape.
 */
final class DiscordWays implements BotWays {
    static final String TOKEN = SignIns.Embed.TOKEN;
    private final CookieSources sources;
    private final ViewText text = new ViewText(Network.DISCORD);

    DiscordWays(CookieSources sources) {
        this.sources = sources;
    }

    @Override public void look() { /* nothing to look for: discord.com is where the token is */ }

    @Override public String looking() { return ""; }

    @Override
    public List<SignIns.Choice> choices() {
        if (sources.embeds()) {
            return List.of(new SignIns.Choice("here", I18n.t("login.discord.signIn"), "", SignIns.Look.PRIMARY, true, false, "",
                    I18n.t("login.discord.signInA11y"), ""));
        }
        return sources.chromeInstalled() ? List.of(sources.chromeChoice()) : List.of();
    }

    @Override
    public SignIns.View view(List<SignIns.Choice> choices, String status, boolean busy, SignIns.@Nullable Embed embed) {
        return text.discord(choices, status, busy, embed);
    }

    @Override public SignIns.Embed embed() { return new SignIns.Embed(SignIns.Embed.Mode.TOKEN, Network.DISCORD, null); }

    @Override public @Nullable Map<String, String> found(String choiceId) { return null; }

    @Override public Map<String, String> fromSite(Map<String, String> values) { return Map.of(TOKEN, values.getOrDefault(TOKEN, "")); }

    /** Never offered: an upload that comes anyway is deleted. */
    @Override
    public Map<String, String> read(Path file) {
        UploadFolder.discard(file);
        throw new IllegalArgumentException(I18n.t("login.discord.badToken"));
    }

    @Override
    public String command(Map<String, String> values) {
        return BotCommands.discordToken(Network.DISCORD, Objects.requireNonNullElse(values.get(TOKEN), ""));
    }

    @Override public void chrome(CookieSources.ChromeDone then) { sources.chromeForBot(DiscordToken.chromeParams(), then); }

    @Override public void stopChrome() { sources.stopChrome(); }

    @Override public void cancel() { sources.cancel(); }
}
