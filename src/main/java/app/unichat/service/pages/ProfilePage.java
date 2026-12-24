package app.unichat.service.pages;

import app.unichat.api.Core;
import app.unichat.api.SettingsPages.Tone;
import app.unichat.service.Session;
import app.unichat.support.Formats;
import app.unichat.support.I18n;

import java.util.concurrent.CompletableFuture;

/**
 * Ajustes → Perfil: who is signed in and where, and signing out. Signing out ends the session for every window: each
 * follows the core's {@code welcome.onSignedOut} back to its sign-in.
 */
final class ProfilePage implements PageMaker {
    @Override public String id() { return "profile"; }

    @Override public String titleKey() { return "settings.nav.profile"; }

    @Override public boolean listed() { return true; }

    @Override
    public Drawn draw(Context c) {
        String name = c.svc().myDisplayName();
        String userId = c.svc().myUserId();
        Form f = new Form(id(), I18n.t(titleKey()));
        f.avatar("profile.avatar", name, Formats.initials(name), Formats.color(userId)).a11y(name);
        f.text("profile.name", name, "", Tone.PLAIN);
        f.text("profile.id", userId, "", Tone.HELP);
        f.text("profile.server", "demo".equals(Core.preferences().backend())
                ? I18n.t("settings.profile.demo")
                : I18n.t("settings.profile.server", String.valueOf(Core.preferences().homeserver())), "", Tone.HELP);
        f.group(I18n.t("settings.profile.session"));
        f.text(I18n.t("settings.profile.logoutRow"), Tone.PLAIN);
        f.text(I18n.t("settings.profile.logoutHelp"), Tone.HELP);
        f.button("profile.logout", I18n.t("settings.profile.logout"), Tone.DANGER, () -> logout(c));
        return f.done();
    }

    private static CompletableFuture<String> logout(Context c) {
        Session s = c.session();
        if (s == null) throw Drawn.gone(); // no session to end: a window drawn from none
        return s.logout().thenApply(v -> "");
    }
}
