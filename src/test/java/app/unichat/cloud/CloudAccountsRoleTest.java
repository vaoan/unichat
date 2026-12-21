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
    private final CloudAccounts accounts = CloudAccountsRole.ROLE;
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
        assertNull(accounts.saved());
        CloudAccounts.Connected c = accounts.connect(CloudService.OTHER, dav.url(), "u", "p").get();
        assertEquals(new CloudAccounts.Connected(CloudService.OTHER, "u"), c);
        assertEquals(c, accounts.saved());
        assertEquals("p", Settings.get().getString("cloud.secret"), "the secret stays on this computer, for the cloud");
        accounts.forget();
        assertNull(accounts.saved());
    }

    @Test
    void oneThatRefusesIsntKept() {
        assertThrows(ExecutionException.class, () -> accounts.connect(CloudService.OTHER, dav.url(), "u", "otra").get());
        assertNull(accounts.saved());
    }

    @Test
    void whatGoesUpIsTheAccountsSettings() {
        boolean settings = accounts.settings();
        boolean media = accounts.media();
        try {
            accounts.setSettings(!settings);
            accounts.setMedia(!media);
            assertEquals(!settings, CloudAccount.settings());
            assertEquals(!media, CloudAccount.media());
        } finally {
            CloudAccount.setSettings(settings);
            CloudAccount.setMedia(media);
        }
    }

    @Test
    void theBrowserSignInsAreThoseOfPCloudAndDropbox() {
        assertEquals(PCloudLogin.REDIRECT, accounts.redirect(CloudService.PCLOUD));
        assertEquals(DropboxLogin.REDIRECT, accounts.redirect(CloudService.DROPBOX));
        assertEquals(PCloudLogin.clientId(), accounts.appKey(CloudService.PCLOUD));
        assertEquals(DropboxLogin.appKey(), accounts.appKey(CloudService.DROPBOX));
        assertNull(accounts.keyPage(CloudService.PCLOUD));
        assertEquals(DropboxLogin.APPS, accounts.keyPage(CloudService.DROPBOX));
        assertEquals(PCloudLogin.PORT, accounts.port());
        assertThrows(IllegalArgumentException.class, () -> accounts.signIn(CloudService.OTHER, "k", u -> { }, () -> { }));
        assertTrue(accounts.redirect(CloudService.OTHER).isEmpty());
    }
}
