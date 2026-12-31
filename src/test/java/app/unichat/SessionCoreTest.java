package app.unichat;

import app.unichat.model.Chat;
import app.unichat.service.MockChatService;
import app.unichat.service.Session;
import app.unichat.service.WindowViews;
import app.unichat.settings.Settings;
import org.junit.jupiter.api.Test;

import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The session as the core runs it, with or without a window: started, watched, ended. */
class SessionCoreTest {
    @Test
    void savingALinkAsksTheBridgesSessionsHere() {
        app.unichat.autosave.LinkCookies.use(b -> { throw new AssertionError("not wired to the local server's sessions"); });
        CoreWiring.useTheRealCore();
        assertEquals(SessionCore.webCookies("instagram"), app.unichat.autosave.LinkCookies.here().sessionOf().apply("instagram"));
    }

    @Test
    void aLinksSessionIsTheFirstWorkingLoginsOfThatNetwork() {
        String sid = "s" + "id-" + 31_415_926L;
        var gone = app.unichat.support.SharedSession.gone("instagram", "0", java.time.Instant.EPOCH);
        var noId = new app.unichat.support.SharedSession("instagram", "1", java.time.Instant.EPOCH, false, java.util.Map.of("csrftoken", "c"));
        var works = new app.unichat.support.SharedSession("instagram", "2", java.time.Instant.EPOCH, false, java.util.Map.of("sessionid", sid));
        var sessions = java.util.Map.of("instagram", java.util.List.of(gone, noId, works));
        assertEquals(java.util.Optional.of(java.util.Map.of("sessionid", sid)), SessionCore.webCookies("instagram", sessions));
        assertEquals(java.util.Optional.empty(), SessionCore.webCookies("facebook", sessions), "never another network's");
        assertEquals(java.util.Optional.empty(), SessionCore.webCookies("instagram", java.util.Map.of("instagram", java.util.List.of(gone))));
    }

    @Test
    void theDemoRunsWithNoCloudAndSigningOutForgetsTheSession() throws Exception {
        Settings.get().setBackend("demo");
        SessionCore core = SessionCore.start(new MockChatService());
        assertNull(core.cloud(), "the demo's made-up chats never reach the person's cloud");
        boolean[] after = new boolean[1];
        core.afterLogout(() -> after[0] = true);
        core.logout().get();
        assertTrue(after[0], "what comes after (a core alone ends) once it's signed out");
        assertNull(Settings.get().backend(), "nothing is restored on the next start");
    }

    @Test
    void aSessionEndingTakesItsWindowsBarsAndToastsWithIt() throws Exception {
        Settings.get().setBackend("demo");
        MockChatService stopped = new MockChatService();
        SessionCore core = SessionCore.start(stopped);
        WindowViews before = WindowViews.of(stopped);
        core.stop();
        assertNotSame(before, WindowViews.of(stopped), "stopped: its windows' views are let go");
        WindowViews.forget(stopped);

        MockChatService signedOut = new MockChatService();
        SessionCore other = SessionCore.start(signedOut);
        WindowViews kept = WindowViews.of(signedOut);
        other.logout().get();
        assertNotSame(kept, WindowViews.of(signedOut), "signed out: the same");
        WindowViews.forget(signedOut);
    }

    @Test
    void aSessionEndingStopsItsUploads() throws Exception {
        Settings.get().setBackend("demo");
        MockChatService stopped = new MockChatService();
        SessionCore core = SessionCore.start(stopped);
        app.unichat.service.UploadQueue before = app.unichat.service.UploadQueue.of(stopped, null);
        core.stop();
        assertTrue(before.stopped(), "stopped: its batch is tried no more through the service gone");
        assertTrue(app.unichat.service.UploadQueue.of(stopped).stopped(), "and a window's files after it start no queue anew");

        MockChatService signedOut = new MockChatService();
        SessionCore other = SessionCore.start(signedOut);
        app.unichat.service.UploadQueue kept = app.unichat.service.UploadQueue.of(signedOut, null);
        other.logout().get();
        assertTrue(kept.stopped(), "signed out: the same");
    }

    /** The session's batch of files is the core's, kept on this computer, so it picks up after a restart, window or not. */
    @Test
    void aSessionsBatchIsKeptOnThisComputer(@org.junit.jupiter.api.io.TempDir java.nio.file.Path dir) throws Exception {
        Settings.get().setBackend("demo");
        CompletableFuture<Void> going = new CompletableFuture<>();
        MockChatService svc = new MockChatService() {
            @Override
            public CompletableFuture<Void> sendQueuedFile(String chatId, java.nio.file.Path file, @org.jspecify.annotations.Nullable String replyToId,
                    app.unichat.service.SendAs as, java.util.function.DoubleConsumer progress) {
                return going;
            }
        };
        java.nio.file.Path file = java.nio.file.Files.writeString(dir.resolve("kept-" + java.util.UUID.randomUUID() + ".txt"), "hola");
        java.nio.file.Path kept = app.unichat.service.UploadQueue.keptFile(true);
        SessionCore core = SessionCore.start(svc);
        app.unichat.service.UploadQueue queue = app.unichat.service.UploadQueue.of(svc);
        try {
            queue.addAll(java.util.List.of(new app.unichat.service.UploadQueue.Upload("!family:demo", file, null, app.unichat.service.SendAs.DOCUMENT)));
            assertTrue(java.nio.file.Files.readString(kept).contains(file.getFileName().toString()), "kept where the demo's batch is");
        } finally {
            queue.cancel(); // what's kept goes with it: no later test takes it up
            going.complete(null);
            core.stop();
        }
    }

    /** Messages still waiting go before the session signs out, whoever asked for it: nothing waiting is lost. */
    @Test
    void signingOutWaitsForWhatIsStillGoing() throws Exception {
        Settings.get().setBackend("demo");
        java.util.List<String> order = new java.util.concurrent.CopyOnWriteArrayList<>();
        MockChatService svc = new MockChatService() {
            @Override public CompletableFuture<Void> logout() {
                order.add("signed out");
                return super.logout();
            }
        };
        SessionCore core = SessionCore.start(svc);
        CompletableFuture<Void> sending = new CompletableFuture<>();
        CompletableFuture<Void> asked = new CompletableFuture<>();
        app.unichat.service.SignOutWaits.Work work = () -> {
            order.add("asked to finish");
            asked.complete(null);
            return sending;
        };
        app.unichat.service.SignOutWaits.add(work);
        CompletableFuture<Void> out = core.logout();
        asked.get(); // the asking runs on a thread of its own: what's still going finishes once it's asked
        order.add("sent");
        sending.complete(null);
        out.get();
        assertEquals(java.util.List.of("asked to finish", "sent", "signed out"), order);
    }

    /** The core's settings sign out of the session they run in, and draw its cloud. */
    @Test
    void theSettingsKnowTheirSession() throws Exception {
        Settings.get().setBackend("demo");
        MockChatService svc = new MockChatService();
        SessionCore.start(svc);
        try {
            app.unichat.api.SettingsPages pages = WindowViews.of(svc).settings("w");
            pages.show("profile");
            pages.press("profile.logout", "").get();
            assertNull(Settings.get().backend(), "the profile's \"log out\" ended the session");
        } finally {
            WindowViews.forget(svc);
        }
    }

    /** Signing out tells "signed out" to whoever listens, and one of them may ask to sign out again: it is the same one. */
    @Test
    void aLogoutAskedAgainOnItsWayIsTheSameOne() throws Exception {
        Settings.get().setBackend("demo");
        MockChatService svc = new MockChatService();
        SessionCore core = SessionCore.start(svc);
        java.util.concurrent.atomic.AtomicInteger after = new java.util.concurrent.atomic.AtomicInteger();
        core.afterLogout(after::incrementAndGet);
        java.util.List<CompletableFuture<Void>> again = new java.util.concurrent.CopyOnWriteArrayList<>();
        svc.addListener(new app.unichat.service.ChatService.Listener() {
            @Override public void connectionChanged(app.unichat.model.ConnectionState s) {
                if (s == app.unichat.model.ConnectionState.LOGGED_OUT) again.add(core.logout());
            }
        });
        core.logout().get();
        for (var f : again) f.get();
        assertEquals(1, after.get(), "signed out once");
    }

    /** What the chats save is told to whoever watches, and to the last one only. */
    @Test
    void whatTheChatsSaveIsToldToTheWindowWatching() throws Exception {
        MockChatService svc = new MockChatService();
        SessionCore core = SessionCore.start(svc);
        try {
            CompletableFuture<String> first = new CompletableFuture<>();
            CompletableFuture<String> told = new CompletableFuture<>();
            core.onShown(new Session.Shown() {
                @Override public void downloadsDone(int saved, Chat chat) { first.complete(chat.id()); }
            });
            core.onShown(new Session.Shown() {
                @Override public void downloadsDone(int saved, Chat chat) { told.complete(saved + " " + chat.id()); }
            });
            Chat chat = svc.chats().getFirst();
            core.saving().finished(2, chat);
            assertEquals("2 " + chat.id(), told.get());
            assertFalse(first.isDone(), "the window before it no longer watches");
        } finally {
            core.stop();
        }
    }

    /**
     * The computer's side (the tray: the downloads' ring, their notices, the cloud's lines) is told with no window
     * watching, and still with one: a window watching never takes it away.
     */
    @Test
    void whatTheChatsSaveReachesTheComputerWithOrWithoutAWindow() throws Exception {
        MockChatService svc = new MockChatService();
        java.util.concurrent.BlockingQueue<String> computer = new java.util.concurrent.LinkedBlockingQueue<>();
        java.util.concurrent.BlockingQueue<String> window = new java.util.concurrent.LinkedBlockingQueue<>();
        SessionCore core = SessionCore.start(svc, s -> new Session.Shown() {
            @Override public void downloads(int done, int total) { computer.add(done + "/" + total); }
        });
        try {
            core.saving().changed(1, 3);
            assertEquals("1/3", computer.take(), "with no window");
            core.onShown(new Session.Shown() {
                @Override public void downloads(int done, int total) { window.add(done + "/" + total); }
            });
            core.saving().changed(2, 3);
            assertEquals("2/3", computer.take(), "a window watching too");
            assertEquals("2/3", window.take());
        } finally {
            core.stop();
        }
    }

    /** A voice note is transcribed by the core, which downloads it itself: the window, alone, only names it. */
    @Test
    void theCoreDownloadsTheNotesItTranscribes() throws Exception {
        Settings.get().setBackend("demo");
        java.nio.file.Path audio = java.nio.file.Path.of("nota.ogg");
        SessionCore core = SessionCore.start(new MockChatService() {
            @Override
            public CompletableFuture<java.nio.file.Path> media(@org.jspecify.annotations.Nullable String url, int w, int h) {
                return "mxc://s/nota".equals(url) ? CompletableFuture.completedFuture(audio) : super.media(url, w, h);
            }
        });
        assertEquals(audio, app.unichat.stt.Transcripts.get().download("mxc://s/nota").get());
        core.logout().get();
    }

    /** The core asks GitHub for a newer Unichat, with its own settings; never for the demo, a snapshot or a window alone. */
    @Test
    void theCoreOfARealSessionLooksForUpdates() {
        assertFalse(SessionCore.looksForUpdates(new MockChatService()), "the demo");
        assertTrue(SessionCore.looksForUpdates(new MockChatService() {
            @Override public boolean demo() { return false; }
        }));
    }

    /** A core alone ends after signing out: only once the local server and its bridges have stopped, never before. */
    @Test
    void whatComesAfterSigningOutWaitsForTheLocalServerToStop() throws Exception {
        java.util.concurrent.CountDownLatch stopping = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.CountDownLatch letStop = new java.util.concurrent.CountDownLatch(1);
        CompletableFuture<Void> after = new CompletableFuture<>();
        SessionCore.thenAfter(() -> {
            stopping.countDown();
            try {
                letStop.await();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }, () -> after.complete(null));
        stopping.await();
        assertFalse(after.isDone(), "the core ended with its bridges still running");
        letStop.countDown();
        after.get();
        CompletableFuture<Void> alone = new CompletableFuture<>();
        SessionCore.thenAfter(null, () -> alone.complete(null));
        assertTrue(alone.isDone(), "with no local server, at once");
    }
}
