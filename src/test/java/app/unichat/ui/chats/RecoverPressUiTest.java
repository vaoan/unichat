package app.unichat.ui.chats;

import app.unichat.cloud.VaultFixture;
import app.unichat.support.I18n;
import app.unichat.ui.Covers;
import app.unichat.ui.FxWait;
import app.unichat.ui.Person;
import app.unichat.ui.PersonWindow;
import app.unichat.ui.settings.SettingsWindow;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.stage.Stage;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

/** A fresh Unichat's empty inbox offers recovering from the cloud: a person presses it, and Ajustes opens on the recovery. */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class RecoverPressUiTest {
    @TempDir
    Path dir;
    private @Nullable VaultFixture account;
    private EmptyInboxRecoverUiTest.@Nullable Fresh fresh;
    private @Nullable PersonWindow w;

    @BeforeEach
    void cloud() throws Exception {
        account = new VaultFixture(dir);
    }

    @AfterEach
    void close() throws Exception {
        try { // NOPMD: UseTryWithResources, what @BeforeEach and the test opened in fields, closed after each
            if (w != null) w.close();
        } finally {
            FxWait.onFx(() -> {
                Stage s = SettingsWindow.current();
                if (s != null) s.close();
            });
            if (fresh != null) fresh.stop();
            if (account != null) account.close();
        }
    }

    @Test
    @Covers("chats/ChatListPane.java:recover")
    void theEmptyInboxsRecoverPressedOpensAjustesOnTheRecovery() throws Exception {
        EmptyInboxRecoverUiTest.Fresh svc = new EmptyInboxRecoverUiTest.Fresh();
        fresh = svc;
        app.unichat.service.WindowViews.of(svc).useSession(new app.unichat.service.FakeSession(app.unichat.Present.of(account).cloud())); // the core's, as SessionCore gives it
        PersonWindow pw = PersonWindow.open(svc, "");
        w = pw;
        Node recover = pw.find("the recover button", n -> n instanceof Button b && I18n.t("recover.button").equals(b.getText())
                && PersonWindow.shown(n));
        Person.reachable(recover);
        Person.accessible(recover);
        pw.person.press(recover);
        FxWait.until("Ajustes on the recovery", () -> "recover".equals(SettingsWindow.currentPage()));
    }
}
