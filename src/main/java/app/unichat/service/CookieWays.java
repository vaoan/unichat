package app.unichat.service;

import app.unichat.api.BridgeCookies;
import app.unichat.api.CookieSpec;
import app.unichat.api.CookieTxtResult;
import app.unichat.api.SessionCookies;
import app.unichat.api.SignIns;
import app.unichat.model.Network;
import app.unichat.support.I18n;
import org.jspecify.annotations.Nullable;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** A cookie network's session for its bot: one the person's browsers have, a file, Chrome, the window's site or pasted. */
final class CookieWays implements BotWays {
    private final Network n;
    private final CookieSources sources;
    private final ViewText text;

    CookieWays(CookieSources sources) {
        this.n = sources.network();
        this.sources = sources;
        this.text = new ViewText(n);
    }

    @Override public void look() { sources.look(CookieSpec.forNetwork(n)); }

    @Override public String looking() { return I18n.t("login.cookies.searching", n.displayName()); }

    /** Each session found, the window's own site or else Chrome, a file, or pasting it. */
    @Override
    public List<SignIns.Choice> choices() {
        List<SignIns.Choice> out = new ArrayList<>(sources.sessionChoices());
        if (sources.embeds()) {
            out.add(CookieSources.choice("here", I18n.t("login.cookies.otherAccount"), SignIns.Look.SECONDARY,
                    I18n.t("login.pane.openWindowA11y", n.displayName())));
        } else if (sources.chromeInstalled()) {
            out.add(sources.chromeChoice());
        }
        out.add(CookieSources.choice("file", I18n.t("login.cookieFile.choose"), SignIns.Look.FILE, I18n.t("login.cookieFile.choose")));
        out.add(CookieSources.choice("paste", I18n.t("login.cookies.paste"), SignIns.Look.LINK, I18n.t("login.cookies.paste")));
        return out;
    }

    @Override
    public SignIns.View view(List<SignIns.Choice> choices, String status, boolean busy, SignIns.@Nullable Embed embed) {
        return text.botCookies(note(), choices, status, busy, embed);
    }

    /** What to read above the choices: that the Mac may ask, and that no session was found once looked. */
    private String note() {
        List<String> notes = new ArrayList<>();
        if (app.unichat.support.Os.mac()) notes.add(I18n.t("login.cookies.macNotice"));
        if (sources.noneFound()) notes.add(I18n.t("login.cookies.noneFound"));
        return String.join(" ", notes);
    }

    @Override public SignIns.Embed embed() { return sources.embed(null); }

    @Override
    public @Nullable Map<String, String> found(String choiceId) {
        SessionCookies found = sources.found(choiceId);
        return found == null ? null : found.values();
    }

    @Override public Map<String, String> fromSite(Map<String, String> values) { return CookieSpec.forNetwork(n).select(values).values(); }

    @Override
    public Map<String, String> read(Path file) {
        CookieTxtResult r = sources.read(CookieSpec.forNetwork(n), file);
        SessionCookies cookies = r.cookies();
        if (r.kind() == CookieTxtResult.Kind.OK && cookies != null) return cookies.values();
        throw new IllegalArgumentException(r.kind() == CookieTxtResult.Kind.MISSING ? SignInTexts.missingMessage(n, r.missing())
                : Objects.requireNonNullElse(r.message(), ""));
    }

    @Override public String command(Map<String, String> values) { return BotCommands.cookies(new SessionCookies(n, values)); }

    @Override
    public void chrome(CookieSources.ChromeDone then) {
        sources.chromeForBot(BridgeCookies.paramsFor(n, CookieSpec.forNetwork(n)), then);
    }

    @Override public void stopChrome() { sources.stopChrome(); }

    @Override public void cancel() { sources.cancel(); }
}
