package app.unichat.cloud;

import app.unichat.api.CloudAccounts;
import app.unichat.api.CloudService;
import app.unichat.settings.Settings;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.concurrent.ExecutionException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The account as the window reaches it ({@link CloudAccountsRole}): tried before it's kept, and kept here without its secret shown. */
class CloudAccountsRoleTest {
    private static final CloudAccounts ACCOUNTS = CloudAccountsRole.ROLE;
    private FakeDav dav;

    @BeforeEach
    void start() throws Exception {
        dav = new FakeDav("u", "p");
        CloudAccount.forget();
    }

    @AfterEach
    void stop() {
        CloudAccount.forget();
        dav.close();
    }

    @Test
    void anAccountThatAnswersIsKeptAndSaidWithoutItsSecret() throws Exception {
        assertNull(ACCOUNTS.saved());
        CloudAccounts.Connected c = ACCOUNTS.connect(CloudService.OTHER, dav.url(), "u", "p").get();
        assertEquals(new CloudAccounts.Connected(CloudService.OTHER, "u"), c);
        assertEquals(c, ACCOUNTS.saved());
        assertEquals("p", Settings.get().getString("cloud.secret"), "the secret stays on this computer, for the cloud");
        ACCOUNTS.forget();
        assertNull(ACCOUNTS.saved());
    }

    @Test
    void oneThatRefusesIsntKept() {
        assertThrows(ExecutionException.class, () -> ACCOUNTS.connect(CloudService.OTHER, dav.url(), "u", "otra").get());
        assertNull(ACCOUNTS.saved());
    }

    @Test
    void whatGoesUpIsTheAccountsSettings() {
        boolean settings = ACCOUNTS.settings();
        boolean media = ACCOUNTS.media();
        try {
            ACCOUNTS.setSettings(!settings);
            ACCOUNTS.setMedia(!media);
            assertEquals(!settings, CloudAccount.settings());
            assertEquals(!media, CloudAccount.media());
        } finally {
            CloudAccount.setSettings(settings);
            CloudAccount.setMedia(media);
        }
    }

    @Test
    void theBrowserSignInsAreThoseOfPCloudAndDropbox() {
        assertEquals(PCloudLogin.REDIRECT, ACCOUNTS.redirect(CloudService.PCLOUD));
        assertEquals(DropboxLogin.REDIRECT, ACCOUNTS.redirect(CloudService.DROPBOX));
        assertEquals(PCloudLogin.clientId(), ACCOUNTS.appKey(CloudService.PCLOUD));
        assertEquals(DropboxLogin.appKey(), ACCOUNTS.appKey(CloudService.DROPBOX));
        assertNull(ACCOUNTS.keyPage(CloudService.PCLOUD));
        assertEquals(DropboxLogin.APPS, ACCOUNTS.keyPage(CloudService.DROPBOX));
        assertEquals(PCloudLogin.PORT, ACCOUNTS.port());
        assertThrows(IllegalArgumentException.class, () -> ACCOUNTS.signIn(CloudService.OTHER, "k", u -> { }, () -> { }));
        assertTrue(ACCOUNTS.redirect(CloudService.OTHER).isEmpty());
    }
}
