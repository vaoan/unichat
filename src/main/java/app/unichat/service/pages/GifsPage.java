package app.unichat.service.pages;

import app.unichat.api.Core;
import app.unichat.api.GifProviderInfo;
import app.unichat.api.Preferences;
import app.unichat.api.SettingsPages.Tone;
import app.unichat.support.I18n;

import java.util.concurrent.CompletableFuture;

/**
 * Ajustes → GIF: each search provider on or off, with the person's own free key. Only the search text goes to them. A key
 * saved never goes back to a window: the field stays empty and says one is saved. Adding a provider = an adapter + a
 * line in the core's GifProviders.
 */
final class GifsPage implements PageMaker {
    @Override public String id() { return "gifs"; }

    @Override public String titleKey() { return "settings.nav.gifs"; }

    @Override public boolean listed() { return true; }

    @Override
    public Drawn draw(Context c) {
        Preferences s = Core.preferences();
        Form f = new Form(id(), I18n.t(titleKey()));
        f.text(I18n.t("settings.gifs.intro"), Tone.HELP);
        for (GifProviderInfo k : Core.gifs().providers()) {
            String on = "gif." + k.id() + ".enabled";
            String key = "gif." + k.id() + ".key";
            boolean saved = !s.getString(key, "").isBlank();
            f.group(k.name());
            f.toggle("gifs." + k.id() + ".on", I18n.t("settings.gifs.use", k.name()), "",
                    Boolean.parseBoolean(s.getString(on, "false")), v -> s.set(on, v.toString()));
            f.secret("gifs." + k.id() + ".key", I18n.t("settings.gifs.key"), saved ? I18n.t("settings.gifs.keySaved") : "",
                    I18n.t("settings.gifs.keyPrompt"), saved, v -> s.set(key, v.strip())).a11y(I18n.t("settings.gifs.keyOf", k.name()));
            if (saved) {
                f.button("gifs." + k.id() + ".removeKey", I18n.t("settings.gifs.removeKey"), Tone.DANGER, () -> {
                    s.set(key, "");
                    return CompletableFuture.completedFuture("");
                }).a11y(I18n.t("settings.gifs.removeKeyOf", k.name()));
            }
            f.text(I18n.t("settings.gifs.noKey"), Tone.HELP);
            f.link("gifs." + k.id() + ".getKey", I18n.t("settings.gifs.getKey"), k.keyUrl()).a11y(I18n.t("settings.gifs.getKeyOf", k.name()));
        }
        return f.done();
    }
}
