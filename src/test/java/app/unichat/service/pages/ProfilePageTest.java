package app.unichat.service.pages;

import app.unichat.api.Core;
import app.unichat.api.MemoryPreferences;
import app.unichat.api.Preferences;
import app.unichat.api.SettingsPages.Kind;
import app.unichat.api.SettingsPages.Tone;
import app.unichat.service.FakeSession;
import app.unichat.service.MockChatService;
import app.unichat.support.Formats;
import app.unichat.support.I18n;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Ajustes → Perfil, as the core draws it for any window. */
class ProfilePageTest {
    @TempDir
    Path dir;
    private final Preferences before = Core.preferences();
    private final MockChatService svc = new MockChatService();

    @BeforeEach
    void prefs() { Core.use(new MemoryPreferences(dir)); }

    @AfterEach
    void back() { Core.use(before); }

    @Test
    void itSaysWhoAndWhere() {
        Core.preferences().set("session.backend", "demo");
        Drawn d = new ProfilePage().draw(Contexts.of(svc, new FakeSession(), () -> { }));
        assertEquals(Kind.AVATAR, d.item("profile.avatar").kind());
        assertEquals(Formats.color(svc.myUserId()), d.item("profile.avatar").detail());
        assertEquals(svc.myDisplayName(), d.item("profile.name").label());
        assertEquals(svc.myUserId(), d.item("profile.id").label());
        assertEquals(I18n.t("settings.profile.demo"), d.item("profile.server").label());
        Core.preferences().set("session.backend", "matrix");
        Core.preferences().set("matrix.homeserver", "https://matrix.example.org");
        assertEquals(I18n.t("settings.profile.server", "https://matrix.example.org"),
                new ProfilePage().draw(Contexts.of(svc, new FakeSession(), () -> { })).item("profile.server").label());
    }

    @Test
    void loggingOutEndsTheSession() throws Exception {
        FakeSession session = new FakeSession();
        Drawn d = new ProfilePage().draw(Contexts.of(svc, session, () -> { }));
        assertEquals(Tone.DANGER, d.item("profile.logout").tone());
        d.press("profile.logout", "").get();
        assertEquals(1, session.logouts());
    }
}
