package app.unichat.cloud;

import app.unichat.api.CloudService;
import app.unichat.Present;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Dropbox through its API and its browser sign-in (PKCE): what Unichat's sync needs of it. */
class DropboxTest {
    private static final HttpClient HTTP = HttpClient.newHttpClient();
    private static final java.time.Duration NO_LIMIT = PCloudTest.NO_LIMIT;

    @TempDir
    Path dir;

    private static final com.fasterxml.jackson.databind.ObjectMapper JSON = new com.fasterxml.jackson.databind.ObjectMapper();

    private static DropboxApi api(FakeDropbox fake, long single, int chunk) {
        return api(fake, "APP", single, chunk);
    }

    private static DropboxApi api(FakeDropbox fake, String appKey, long single, int chunk) {
        return new DropboxApi(appKey, "REFRESH", fake.url(), fake.url(), fake.url() + "/oauth2/token", single, chunk);
    }

    @Test
    void aFolderIsListed() throws Exception {
        try (FakeDropbox fake = new FakeDropbox("APP", "REFRESH")) {
            StorageListing.check(api(fake, DropboxApi.SINGLE, 1024));
        }
    }

    @Test
    void aFileAndAFolderAreDeleted() throws Exception {
        try (FakeDropbox fake = new FakeDropbox("APP", "REFRESH")) {
            StorageDeleting.check(api(fake, DropboxApi.SINGLE, 1024));
        }
    }

    @Test
    void aFileAndAFolderAreMovedOnTheServer() throws Exception {
        try (FakeDropbox fake = new FakeDropbox("APP", "REFRESH")) {
            StorageMoving.check(api(fake, DropboxApi.SINGLE, 1024));
        }
    }

    @Test
    void filesWhetherTheyChangedAndNamesWithAccents() throws Exception {
        try (FakeDropbox fake = new FakeDropbox("APP", "REFRESH")) {
            DropboxApi api = api(fake, DropboxApi.SINGLE, 1024);
            api.check();
            assertEquals("yo@correo.com", api.who());
            String photo = "Unichat/Media/Mamá 🌸/foto [abc].jpg";
            assertFalse(api.exists(photo));
            api.mkdirs("Unichat/Media");
            api.mkdirs("Unichat/Media"); // already there: fine
            api.put(photo, "f".getBytes(StandardCharsets.UTF_8));
            assertTrue(api.exists(photo), "accents and emoji in the name (the header only takes ASCII)");
            assertArrayEquals("f".getBytes(StandardCharsets.UTF_8), api.get(photo));
            assertNull(api.get("nada.txt"));
            String before = api.stamp(photo);
            fake.put("/" + photo, "g".getBytes(StandardCharsets.UTF_8));
            assertNotEquals(before, api.stamp(photo), "a new version is told apart");
            assertNull(api.stamp("nada.txt"));
        }
    }

    @Test
    void aFileComesDownIntoAFileNeverWholeInMemoryWithATokenMadeAgainIfItExpired() throws Exception {
        try (FakeDropbox fake = new FakeDropbox("APP", "REFRESH")) {
            byte[] video = app.unichat.SeededBytes.noise(300_000, 3);
            fake.put("/Unichat/Media/Mamá/video [1].mp4", video);
            DropboxApi api = api(fake, DropboxApi.SINGLE, 1024);
            api.check();
            fake.expire();
            StorageDownloads.check(api, "Unichat/Media/Mamá/video [1].mp4", video, dir);
        }
    }

    @Test
    void anExpiredTokenIsMadeAgainFromTheLastingPermission() throws Exception {
        try (FakeDropbox fake = new FakeDropbox("APP", "REFRESH")) {
            DropboxApi api = api(fake, DropboxApi.SINGLE, 1024);
            api.check();
            assertEquals(1, fake.tokensMade.get());
            api.check();
            assertEquals(1, fake.tokensMade.get(), "kept while it works");
            fake.expire();
            api.check();
            assertEquals(2, fake.tokensMade.get(), "made again once it expired, and the call went through");
        }
    }

    /**
     * A busy Dropbox (429, 503) never says to connect again, nor does a token request that fails on the way: on the
     * person's PC one did, in a stretch of 429s and a 503 that passed by itself (2026-12-31). The next round works.
     */
    @Test
    void aBusySpellNeverSaysToConnectAgainAndPassesByItself() throws Exception {
        String again = app.unichat.support.I18n.t("cloud.error.dropboxLogin");
        try (FakeDropbox fake = new FakeDropbox("APP", "REFRESH")) {
            DropboxApi api = api(fake, DropboxApi.SINGLE, 1024);
            api.check();
            fake.apiTrouble.addAll(List.of(429, 503));
            for (int i = 0; i < 2; i++) assertNotEquals(again, assertThrows(IOException.class, api::check).getMessage());
            fake.expire();
            for (int status : new int[] {503, 429, 500}) {
                fake.tokenTrouble.add(status);
                IOException e = assertThrows(IOException.class, api::check);
                assertNotEquals(again, e.getMessage(), "token request answered " + status);
            }
            fake.apiTrouble.addAll(List.of(401, 401)); // 401s that aren't Dropbox's (a proxy's page), even with a fresh token
            assertNotEquals(again, assertThrows(IOException.class, api::check).getMessage());
            api.check(); // passed by itself: the permission was there all along
        }
    }

    /**
     * Only connecting again helps when the app isn't one the token server takes (its key changed, the app disabled), or a
     * scope the app uses now wasn't granted: those say so. What the 401 said reaches the message as a short tag path only.
     */
    @Test
    void aKeyNoLongerTakenOrAScopeMissingSaysToConnectAgainAndA401SaysNoPage() throws Exception {
        String again = app.unichat.support.I18n.t("cloud.error.dropboxLogin");
        try (FakeDropbox fake = new FakeDropbox("APP", "REFRESH")) {
            assertEquals(again, assertThrows(IOException.class, () -> api(fake, "OTHER-APP", DropboxApi.SINGLE, 1024).check()).getMessage(),
                    "invalid_client");
            DropboxApi api = api(fake, DropboxApi.SINGLE, 1024);
            api.check();
            fake.apiTrouble.addAll(List.of(401, 401));
            fake.unauthorized.addAll(List.of("{\"error_summary\": \"missing_scope/..\"}", "{\"error_summary\": \"missing_scope/..\"}"));
            assertEquals(again, assertThrows(IOException.class, api::check).getMessage(), "missing_scope");
            String page = "user_suspended/" + "x".repeat(500) + "\n<script>alert(1)</script>";
            fake.apiTrouble.addAll(List.of(401, 401));
            fake.unauthorized.addAll(List.of(JSON.writeValueAsString(JSON.createObjectNode().put("error_summary", page)),
                    JSON.writeValueAsString(JSON.createObjectNode().put("error_summary", page))));
            String said = String.valueOf(assertThrows(IOException.class, api::check).getMessage());
            assertNotEquals(again, said, "suspended: connecting again wouldn't help");
            assertFalse(said.contains("\n") || said.contains("<"), said);
            assertTrue(DropboxApi.summary(JSON.writeValueAsBytes(JSON.createObjectNode().put("error_summary", page))).length() <= DropboxApi.SUMMARY_MOST);
        }
    }

    @Test
    void aRevokedPermissionSaysToConnectAgain() throws Exception {
        try (FakeDropbox fake = new FakeDropbox("APP", "OTHER")) {
            IOException e = assertThrows(IOException.class, () -> api(fake, DropboxApi.SINGLE, 1024).check());
            assertEquals(app.unichat.support.I18n.t("cloud.error.dropboxLogin"), e.getMessage());
        }
    }

    @Test
    void aBigFileGoesUpInPieces() throws Exception {
        try (FakeDropbox fake = new FakeDropbox("APP", "REFRESH")) {
            byte[] video = app.unichat.SeededBytes.noise(2500, 7);
            Path file = Files.write(dir.resolve("video.mp4"), video);
            api(fake, 1000, 1000).put("Unichat/Media/video.mp4", file); // over the single-call limit
            assertArrayEquals(video, fake.files.get("/Unichat/Media/video.mp4"), "whole, in order");
            assertEquals(3, fake.sessionCalls.get(), "start, one append, finish");
        }
    }

    @Test
    void theSettingsTravelThroughDropboxToo() throws Exception {
        try (FakeDropbox fake = new FakeDropbox("APP", "REFRESH")) {
            DropboxApi api = api(fake, DropboxApi.SINGLE, 1024);
            Map<String, String> a = new HashMap<>(Map.of("ui.theme", "DARK"));
            Map<String, String> b = new HashMap<>();
            SyncedPart pa = new SyncedPart(CloudAccount.SETTINGS_FILE, "test-da", now -> Bundle.of("a", now, a, null), t -> { });
            SyncedPart pb = new SyncedPart(CloudAccount.SETTINGS_FILE, "test-db", now -> Bundle.of("b", now, b, null), t -> {
                b.clear();
                b.putAll(t.settings());
            });
            try {
                assertEquals(SyncedPart.Action.UPLOAD, pa.sync(api, java.time.Instant.now()));
                assertEquals(SyncedPart.Action.ADOPT, pb.sync(api, java.time.Instant.now()));
                assertEquals("DARK", b.get("ui.theme"));
            } finally {
                app.unichat.settings.Settings.get().set("cloud.base.test-da", null);
                app.unichat.settings.Settings.get().set("cloud.base.test-db", null);
            }
        }
    }

    private static Map<String, String> query(URI u) {
        return Loopback.query(u.getRawQuery());
    }

    @Test
    void signingInGivesTheLastingPermissionOnlyWithThisSignInsOwnSecret() throws Exception {
        try (FakeDropbox fake = new FakeDropbox("APP", "REFRESH-1")) {
            URI[] opened = {null};
            CompletableFuture<CloudAccount> login = DropboxLogin.start("APP", u -> opened[0] = u, 0, fake.url() + "/oauth2/token", NO_LIMIT);
            Map<String, String> asked = query(opened[0]);
            assertEquals("APP", asked.get("client_id"));
            assertEquals("offline", asked.get("token_access_type"), "a lasting permission");
            assertEquals("S256", asked.get("code_challenge_method"));
            fake.challenge = asked.get("code_challenge"); // what Dropbox keeps from the request
            HttpResponse<String> back = HTTP.send(HttpRequest.newBuilder(URI.create(asked.get("redirect_uri")
                    + "?code=the-code&state=" + asked.get("state"))).build(), HttpResponse.BodyHandlers.ofString());
            assertEquals(200, back.statusCode());
            CloudAccount a = login.get();
            assertEquals(CloudService.DROPBOX, a.service());
            assertEquals("REFRESH-1", a.secret(), "the lasting permission, exchanged with the verifier only Unichat had");
        }
    }

    @Test
    void aSignInLeftInTheBrowserEndsAtItsDeadlineAndCancellingFreesThePortToo() throws Exception {
        URI[] opened = {null};
        CompletableFuture<CloudAccount> login = DropboxLogin.start("APP", u -> opened[0] = u, 0, "http://127.0.0.1:9/token", java.time.Duration.ZERO);
        var e = assertThrows(java.util.concurrent.ExecutionException.class, login::get); // get: a JUnit timeout can interrupt it
        assertEquals(app.unichat.support.I18n.t("cloud.signIn.expired"), Present.of(e.getCause()).getMessage());
        PCloudTest.portIsFree(Present.of(query(opened[0]).get("redirect_uri")));

        login = DropboxLogin.start("APP", u -> opened[0] = u, 0, "http://127.0.0.1:9/token", NO_LIMIT);
        login.cancel(false);
        PCloudTest.portIsFree(Present.of(query(opened[0]).get("redirect_uri")));
    }

    @Test
    void aTokenServerThatCantBeReachedFailsTheSignInAndTheBrowserSaysSo() throws Exception {
        URI[] opened = {null};
        // Nothing listens on port 9: the exchange fails with a ConnectException, which has no message.
        CompletableFuture<CloudAccount> login = DropboxLogin.start("APP", u -> opened[0] = u, 0, "http://127.0.0.1:9/token", NO_LIMIT);
        Map<String, String> asked = query(opened[0]);
        try {
            HttpResponse<String> back = HTTP.send(HttpRequest.newBuilder(URI.create(asked.get("redirect_uri")
                    + "?code=the-code&state=" + asked.get("state"))).build(), HttpResponse.BodyHandlers.ofString());
            assertEquals(200, back.statusCode(), "the browser is told, not left with a dropped connection");
            String unreachable = app.unichat.support.I18n.t("cloud.dropbox.unreachable", "ConnectException");
            assertTrue(back.body().contains(unreachable.replace("&", "&amp;").replace("<", "&lt;")), back.body());
            var e = assertThrows(java.util.concurrent.ExecutionException.class, login::get);
            assertEquals(unreachable, Present.message(e), "couldn't reach Dropbox, not a refusal");
            assertInstanceOf(java.net.ConnectException.class, Present.of(e.getCause()).getCause());
        } finally {
            login.cancel(false);
        }
        PCloudTest.portIsFree(Present.of(asked.get("redirect_uri")));
    }

    @Test
    void aFailureWithABlankMessageStillSaysWhatFailed() {
        assertTrue(DropboxLogin.page(new IOException("")).contains("IOException"), "never an empty page");
        assertTrue(DropboxLogin.page(new IOException(" \n")).contains("IOException"));
        assertTrue(DropboxLogin.page(new IOException("Sin red")).contains("Sin red"), "a message there is the one shown");
    }

    @Test
    void anAnswerForAnotherRequestIsIgnoredAndADeclineFails() throws Exception {
        try (FakeDropbox fake = new FakeDropbox("APP", "REFRESH")) {
            URI[] opened = {null};
            CompletableFuture<CloudAccount> login = DropboxLogin.start("APP", u -> opened[0] = u, 0, fake.url() + "/oauth2/token", NO_LIMIT);
            Map<String, String> asked = query(opened[0]);
            HttpResponse<String> foreign = HTTP.send(HttpRequest.newBuilder(URI.create(asked.get("redirect_uri")
                    + "?code=x&state=otro")).build(), HttpResponse.BodyHandlers.ofString());
            assertEquals(400, foreign.statusCode());
            assertFalse(login.isDone(), "still waiting for ours");
            HTTP.send(HttpRequest.newBuilder(URI.create(asked.get("redirect_uri") + "?error=access_denied&state=" + asked.get("state"))).build(),
                    HttpResponse.BodyHandlers.ofString());
            assertThrows(CompletionException.class, login::join);
        }
    }

    @Test
    void itSaysAFilesSizeAndContentHashWhichMatchesTheOneComputedHere() throws Exception {
        try (FakeDropbox fake = new FakeDropbox("APP", "REFRESH")) {
            DropboxApi api = api(fake, DropboxApi.SINGLE, 1024);
            Path file = Files.writeString(dir.resolve("a.jpg"), "12345");
            api.put("Unichat/a.jpg", file);
            Storage.RemoteFile f = Present.of(api.info("Unichat/a.jpg"));
            assertEquals(5, f.size());
            assertEquals(Checksums.DROPBOX, f.kind());
            assertEquals(Checksums.of(file, Checksums.DROPBOX), f.hash(), "the same hash computed here and there");
            assertNull(api.info("Unichat/nada.jpg"));
        }
    }

    /** Trying an account asks Dropbox who it is once: the answer says both that the login works and whose it is. */
    @Test
    void tryingAnAccountAsksOnce() throws Exception {
        try (FakeDropbox fake = new FakeDropbox("APP", "REFRESH")) {
            CloudAccount a = new CloudAccount(CloudService.DROPBOX, fake.url(), "", "REFRESH");
            assertEquals("yo@correo.com", Cloud.verified(a, api(fake, DropboxApi.SINGLE, 1024)).user());
            assertEquals(1, fake.whoAsked.get(), "one request, not one to check and one for the email");
        }
    }
}
