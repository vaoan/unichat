package app.unichat.autosave;

import app.unichat.support.I18n;
import app.unichat.service.Saving;


import app.unichat.model.MessageLinks;

import app.unichat.model.SavedText;

import app.unichat.model.FileNames;

import app.unichat.Present;
import app.unichat.model.Chat;
import app.unichat.model.Message;
import app.unichat.model.MessageType;
import app.unichat.model.SaveKind;
import app.unichat.service.ChatReader;
import app.unichat.service.MockChatService;
import app.unichat.support.PathParts;
import java.io.IOException;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AutoSaveTest {
    @TempDir
    Path dir;
    private MockChatService svc;
    private Chat chat;
    private final List<Message> timeline = new CopyOnWriteArrayList<>();
    /** The history the server would hand out page by page when scrolling back, newest page first. */
    private final java.util.Deque<List<Message>> older = new java.util.concurrent.ConcurrentLinkedDeque<>();
    private final List<String> links = new CopyOnWriteArrayList<>();
    private final List<String> told = new CopyOnWriteArrayList<>();
    /** Where each link went and the name tag it got: "folder tag". */
    private final List<String> linkedInto = new CopyOnWriteArrayList<>();
    /** The message each failure told came in. */
    private final List<@Nullable String> failedIn = new CopyOnWriteArrayList<>();
    // A link that has no video, and a file that can't be downloaded.
    private static final String NO_VIDEO = "https://example.org/sin-video";
    private static final String BROKEN = "mxc://s/roto.jpg";
    private static final String ENDLESS = "mxc://s/enorme.mov";

    // A file and a link that fail for flaky's reason while it's set, and are saved once it isn't.
    private static final String FLAKY = "mxc://s/a-veces.jpg";
    private static final String FLAKY_LINK = "https://example.org/a-veces";

    private volatile @Nullable String flaky;
    /** Every file asked for, in order. */
    private final List<String> asked = new CopyOnWriteArrayList<>();
    /** Counted down when a download of {@link #ENDLESS} starts: it never ends by itself (a huge video). */
    private final CountDownLatch endlessStarted = new CountDownLatch(1);
    private AutoSave save;
    /** Every AutoSave the test made, the one it ends with and any it started again: {@link #stop} waits for each. */
    private final List<AutoSave> made = new ArrayList<>();
    /** Counted down when a round ends having saved something. */
    private final CountDownLatch roundFinished = new CountDownLatch(1);

    /** The chat's messages as the service holds them; nobody opens the chat. */
    private ChatReader reader() {
        return new ChatReader() {
            @Override public List<Chat> chats() { return List.of(chat); }
            @Override public @Nullable Chat chat(String id) { return id.equals(chat.id()) ? chat : null; }
            @Override public List<Message> messages(String id) { return new ArrayList<>(timeline); }
            @Override public CompletableFuture<Boolean> loadOlder(String id) {
                List<Message> page = older.poll();
                if (page == null) return CompletableFuture.completedFuture(false);
                timeline.addAll(0, page);
                return CompletableFuture.completedFuture(true);
            }
            @Override public CompletableFuture<@Nullable Message> message(String c, String m) { return CompletableFuture.completedFuture(null); }
        };
    }

    @BeforeEach
    void start() throws Exception {
        svc = new MockChatService();
        chat = Present.of(svc.chat("!family:demo"));
        SaveFolders.setOwn(chat.id(), dir.resolve("out"));
        save = create(NO_RETRY);
    }

    /** Tried again only when the chat changes, as the tests below that count tries need: the timer never comes. */
    private static final java.time.Duration NO_RETRY = java.time.temporal.ChronoUnit.FOREVER.getDuration();

    private AutoSave create(java.time.Duration retryAfter) throws IOException {
        Path cached = Files.writeString(dir.resolve("cached.bin"), "contenido");
        AutoSave a = new AutoSave(svc, reader(), new SavedUpTo(dir.resolve("autosave.json")), retryAfter, new AutoSave.Saver() {
            @Override public Path media(String mediaUrl, java.util.function.DoubleConsumer progress) throws IOException, InterruptedException {
                if (mediaUrl.endsWith("/grande.mov")) {
                    progress.accept(0.25);
                    progress.accept(0.5);
                }
                asked.add(mediaUrl);
                if (mediaUrl.equals(BROKEN)) throw new AutoSave.Gone("el puente no respondió", null);
                String why = flaky;
                if (mediaUrl.equals(FLAKY) && why != null) throw new IOException(why);
                if (mediaUrl.equals(ENDLESS)) {
                    endlessStarted.countDown();
                    new CountDownLatch(1).await(); // until interrupted
                }
                return cached;
            }

            @Override public @Nullable Failure link(String url, Path folder, String tag, java.util.function.DoubleConsumer progress) {
                if (url.equals(NO_VIDEO)) return Failure.forGood("Unsupported URL");
                String why = flaky;
                if (url.equals(FLAKY_LINK) && why != null) return Failure.forNow(why);
                links.add(url);
                linkedInto.add(folder + " " + tag);
                return null;
            }
        }, new TextLog(dir.resolve("texts"), Instant::now), java.time.Duration.ZERO);
        made.add(a);
        a.setProgress(new AutoSave.Progress() {
            @Override public void changed(int done, int total) { told.add("progress " + done + "/" + total); }
            @Override public void finished(int saved, Chat c) {
                told.add("finished " + saved + " " + c.id());
                roundFinished.countDown();
            }
            @Override public void failed(String what, Chat c, @Nullable String messageId, String why) {
                told.add("failed " + what + ": " + why);
                failedIn.add(messageId);
            }
        });
        return a;
    }

    @AfterEach
    void stop() throws InterruptedException {
        // The texts thread writes into the temp folder (texts/, the chat's readable copy) after a round has ended: done
        // before JUnit deletes the folder, or that failed now and then ("Failed to delete temp directory").
        for (AutoSave a : made) { // a test may have started it again (closed and opened): each has its own threads
            a.stopExploring(chat.id()); // a test that failed mid-explore ends now, not at JUnit's limit
            CountDownLatch saving = new CountDownLatch(1);
            a.afterPending(saving::countDown); // the round may hand the texts thread more
            saving.await();
            CountDownLatch writing = new CountDownLatch(1);
            a.afterTexts(writing::countDown);
            writing.await();
        }
        SaveFolders.setOwn(chat.id(), null);
        svc.stop();
    }

    @Test
    void aChatsOwnFolderChangedTakesWhatItSaved() throws Exception {
        Path was = dir.resolve("out");
        Files.createDirectories(was);
        Files.writeString(was.resolve("foto.jpg"), "f");
        assertEquals(1, save.setOwn(chat, dir.resolve("elsewhere")).get());
        assertTrue(Files.exists(dir.resolve("elsewhere/foto.jpg")), "it's in the new folder");
        assertFalse(Files.exists(was), "not left behind");
    }

    @Test
    void aNewBaseFolderTakesEachChatsFolderButNothingElse() throws Exception {
        String forced = System.getProperty("unichat.autosaveDir");
        System.clearProperty("unichat.autosaveDir");
        try {
            SaveFolders.setOwn(chat.id(), null);
            Path oldBase = dir.resolve("Downloads/Unichat");
            SaveFolders.setBase(oldBase);
            Path chatFolder = Files.createDirectories(oldBase.resolve(FileNames.folder(chat.title())));
            Files.writeString(chatFolder.resolve("nota.ogg"), "n");
            Files.writeString(oldBase.resolve("mio.txt"), "the person's own");
            Path newBase = dir.resolve("Documents/Unichat");
            assertEquals(1, save.setBase(newBase).get());
            assertTrue(Files.exists(newBase.resolve(FileNames.folder(chat.title())).resolve("nota.ogg")));
            assertTrue(Files.exists(oldBase.resolve("mio.txt")), "what isn't a chat's stays where it was");
        } finally {
            SaveFolders.setBase(null);
            if (forced != null) System.setProperty("unichat.autosaveDir", forced);
        }
    }

    private static Message media(MessageType type, String name, boolean mine, Instant at) {
        Message m = new Message(name + type + at, "!family:demo", mine ? "@me" : "@ana", "Ana", mine, at);
        m.setType(type);
        m.setMediaUrl("mxc://s/" + name);
        m.setFileName(name);
        return m;
    }

    /** Messages arrive (a sync), and saving has done what that set off. */
    private void arrive(Message... ms) throws InterruptedException {
        timeline.addAll(List.of(ms));
        save.messagesChanged(chat.id());
        CountDownLatch done = new CountDownLatch(1);
        save.afterPending(done::countDown);
        done.await();
    }

    private List<String> saved() throws IOException {
        Path folder = save.folder(chat);
        if (!Files.isDirectory(folder)) return List.of();
        try (Stream<Path> s = Files.list(folder)) {
            // The names carry the message's id ("hoy [id].jpg"): what's compared here is the name it had.
            // The texts' readable copy (every kind includes the texts) is made on a thread of its own: not a file saved.
            return s.filter(p -> !AutoSave.isTextCopy(p)).map(PathParts::name).filter(n -> !n.startsWith("."))
                    .map(n -> n.replaceFirst(" \\[[^\\]]+\\](\\.[^.]+)?$", "$1")).sorted().toList();
        }
    }

    private static Instant later(int s) {
        return Instant.now().plusSeconds(s);
    }

    @Test
    void nothingUnlessTheChatHasItOn() throws Exception {
        arrive(media(MessageType.IMAGE, "foto.jpg", false, later(1)));
        assertEquals(List.of(), saved());
    }

    @Test
    void whatArrivesIsSavedWithoutOpeningTheChatButStickersNorWhatIsMine() throws Exception {
        svc.setAutoSave(chat.id(), EnumSet.allOf(SaveKind.class)).get();
        save.startNow(chat.id());
        arrive(media(MessageType.IMAGE, "foto.jpg", false, later(1)), media(MessageType.VIDEO, "video.mp4", false, later(2)),
                media(MessageType.AUDIO, "nota.ogg", false, later(3)), media(MessageType.FILE, "factura.pdf", false, later(4)),
                media(MessageType.STICKER, "gato.webp", false, later(5)), media(MessageType.IMAGE, "mia.jpg", true, later(6)));
        assertEquals(List.of("factura.pdf", "foto.jpg", "nota.ogg", "video.mp4"), saved());
    }

    @Test
    void onlyTheKindsChosen() throws Exception {
        svc.setAutoSave(chat.id(), EnumSet.of(SaveKind.DOCUMENTS)).get();
        save.startNow(chat.id());
        Message text = new Message("t", chat.id(), "@ana", "Ana", false, later(3));
        text.setType(MessageType.TEXT);
        text.setBody("mira https://youtu.be/abc");
        arrive(media(MessageType.IMAGE, "foto.jpg", false, later(1)), media(MessageType.FILE, "factura.pdf", false, later(2)), text);
        assertEquals(List.of("factura.pdf"), saved());
        assertEquals(List.of(), links, "link videos weren't chosen");
    }

    @Test
    void whatWasThereBeforeTurningItOnStaysOutAndNothingTwice() throws Exception {
        timeline.add(media(MessageType.IMAGE, "vieja.jpg", false, Instant.now().minusSeconds(3600)));
        svc.setAutoSave(chat.id(), EnumSet.allOf(SaveKind.class)).get();
        save.startNow(chat.id());
        arrive(media(MessageType.IMAGE, "nueva.jpg", false, later(1)));
        arrive(); // another sync with nothing new
        assertEquals(List.of("nueva.jpg"), saved());
    }

    @Test
    void whatArrivedWhileClosedIsSavedAtTheNextStart() throws Exception {
        svc.setAutoSave(chat.id(), EnumSet.allOf(SaveKind.class)).get();
        save.startNow(chat.id());
        arrive(media(MessageType.IMAGE, "antes.jpg", false, later(1)));
        save = create(NO_RETRY); // Unichat closed and opened again: where it got to is on disk
        arrive(media(MessageType.IMAGE, "mientras.jpg", false, later(2)));
        assertEquals(List.of("antes.jpg", "mientras.jpg"), saved());
    }

    @Test
    void theVideoBehindEachLinkWhenChosen() throws Exception {
        svc.setAutoSave(chat.id(), EnumSet.of(SaveKind.LINKS)).get();
        save.startNow(chat.id());
        Message text = new Message("t1", chat.id(), "@ana", "Ana", false, later(1));
        text.setType(MessageType.TEXT);
        text.setBody("mira https://youtu.be/abc123 y https://www.instagram.com/reel/XYZ/.");
        arrive(text);
        assertEquals(List.of("https://youtu.be/abc123", "https://www.instagram.com/reel/XYZ/"), links);
    }

    private Message textWith(String id, String body) {
        Message text = new Message(id, chat.id(), "@ana", "Ana", false, later(1));
        text.setType(MessageType.TEXT);
        text.setBody(body);
        timeline.add(text);
        return text;
    }

    @Test
    void aLinkAskedForIsSavedIntoTheChatsFolderWithTheMessagesIdEvenWithSavingOff() throws Exception {
        Message text = textWith("$t1", "mira https://youtu.be/abc123");
        assertTrue(save.saveLink(text, "https://youtu.be/abc123").get(), "saved");
        assertEquals(List.of("https://youtu.be/abc123"), links);
        assertEquals(List.of(save.folder(chat) + " " + FileNames.tag(text)), linkedInto, "as auto-save names it, so it's known later");
        assertEquals(List.of("progress 0/1", "progress 1/1", "finished 1 " + chat.id(), "progress 0/0"), told,
                "the menu-bar ring and the notice, as any round");
    }

    @Test
    void aLinkAskedForThatFailsIsToldEachTimeWithItsMessage() throws Exception {
        Message text = textWith("$t2", FLAKY_LINK);
        flaky = "sin red";
        assertFalse(save.saveLink(text, FLAKY_LINK).get());
        assertFalse(save.saveLink(text, FLAKY_LINK).get());
        assertEquals(List.of("failed " + FLAKY_LINK + ": sin red", "failed " + FLAKY_LINK + ": sin red"),
                told.stream().filter(t -> t.startsWith("failed")).toList(), "asked again, told again: the person is waiting for it");
        assertEquals(List.of("$t2", "$t2"), failedIn, "the notice goes to its message");
        assertEquals("progress 0/0", told.getLast(), "the ring ends: " + told);
    }

    @Test
    void aRoundSaysHowItGoesAndHowManyAtTheEnd() throws Exception {
        svc.setAutoSave(chat.id(), EnumSet.allOf(SaveKind.class)).get();
        save.startNow(chat.id());
        arrive(media(MessageType.IMAGE, "a.jpg", false, later(1)), media(MessageType.IMAGE, "b.jpg", false, later(2)));
        assertEquals(List.of("progress 0/2", "progress 1/2", "progress 2/2", "finished 2 " + chat.id(), "progress 0/0"), told);
    }

    @Test
    void whatFailsIsToldWithWhatAndWhyAndIsntCountedAsSaved() throws Exception {
        svc.setAutoSave(chat.id(), EnumSet.allOf(SaveKind.class)).get();
        save.startNow(chat.id());
        Message broken = media(MessageType.IMAGE, "roto.jpg", false, later(1));
        broken.setMediaUrl(BROKEN);
        Message text = new Message("t", chat.id(), "@ana", "Ana", false, later(2));
        text.setType(MessageType.TEXT);
        text.setBody(NO_VIDEO);
        arrive(broken, text, media(MessageType.IMAGE, "bien.jpg", false, later(3)));
        assertTrue(told.contains("failed roto.jpg: el puente no respondió"), told.toString());
        assertTrue(told.contains("failed " + NO_VIDEO + ": Unsupported URL"), told.toString());
        assertTrue(told.contains("finished 1 " + chat.id()), "only the one saved counts: " + told);
        assertEquals(List.of("bien.jpg"), saved());
    }

    @Test
    void noPermissionIsSaidPlainly() {
        String why = AutoSave.why(new java.nio.file.AccessDeniedException(dir.toString()), dir, null);
        assertTrue(why.contains("permiso") && why.contains(dir.toString()), why);
    }

    @Test
    void whatWasSavedStaysWhenTheMessageIsDeletedOrExpires() throws Exception {
        svc.setAutoSave(chat.id(), EnumSet.allOf(SaveKind.class)).get();
        save.startNow(chat.id());
        Message once = media(MessageType.IMAGE, "una-vez.jpg", false, later(1));
        arrive(once);
        once.setDeleted(true); // deleted by whoever sent it, or seen once and gone
        arrive();
        assertEquals(List.of("una-vez.jpg"), saved(), "the saved copy is an archive: never deleted with the message");
    }

    /** Exploring until it ends, however many pages that takes. */
    private void exploreAndWait() throws InterruptedException {
        CountDownLatch over = new CountDownLatch(1);
        Runnable l = () -> { if (!save.exploring(chat.id()).running()) over.countDown(); };
        save.addExploringListener(l);
        save.explore(chat.id());
        over.await();
        save.removeExploringListener(l);
        CountDownLatch done = new CountDownLatch(1);
        save.afterPending(done::countDown);
        done.await();
    }

    @Test
    void exploringGoesBackToTheBeginningSavingOnlyTheKindsChosenOnce() throws Exception {
        svc.setAutoSave(chat.id(), EnumSet.of(SaveKind.PHOTOS, SaveKind.DOCUMENTS)).get();
        Instant t = Instant.now();
        timeline.add(media(MessageType.IMAGE, "ayer.jpg", false, t.minusSeconds(86_400)));
        older.add(List.of(media(MessageType.FILE, "contrato.pdf", false, t.minusSeconds(5 * 86_400)),
                media(MessageType.VIDEO, "video.mp4", false, t.minusSeconds(4 * 86_400))));
        older.add(List.of(media(MessageType.IMAGE, "primera.jpg", false, t.minusSeconds(30 * 86_400))));
        save.startNow(chat.id());
        arrive(media(MessageType.IMAGE, "hoy.jpg", false, later(1))); // saved as it arrived
        exploreAndWait();
        assertEquals(List.of("ayer.jpg", "contrato.pdf", "hoy.jpg", "primera.jpg"), saved(), "no videos: not chosen; hoy.jpg once");
        Saving.Exploring e = save.exploring(chat.id());
        assertTrue(e.start(), "got to the beginning");
        assertEquals(3, e.saved());
        assertTrue(told.contains("finished 3 " + chat.id()), told.toString());
        exploreAndWait(); // again: it got to the beginning, so it goes through it all once more
        assertEquals(List.of("ayer.jpg", "contrato.pdf", "hoy.jpg", "primera.jpg"), saved(), "nothing twice");
        assertEquals(4, save.exploring(chat.id()).looked(), "it did look again (pressing it used to do nothing)");
        assertEquals(0, save.exploring(chat.id()).saved(), "and found it all saved already");
    }

    private static Message text(String body, Instant at) {
        Message m = new Message("$" + body.hashCode() + at, "!family:demo", "@ana", "Ana", false, at);
        m.setType(MessageType.TEXT);
        m.setBody(body);
        return m;
    }

    @Test
    void theTextsAreKeptAsTheyArriveAndBackThroughThePast() throws Exception {
        svc.setAutoSave(chat.id(), EnumSet.of(SaveKind.TEXTS)).get();
        Instant t = Instant.now();
        Message old = text("lo de hace un mes", t.minusSeconds(30 * 86_400));
        older.add(List.of(old));
        Message now = text("lo de hoy", later(1));
        arrive(now);
        exploreAndWait();
        assertEquals(List.of("lo de hoy"), save.said(now).get().stream().map(SavedText::text).toList(), "as it arrived");
        assertEquals(List.of("lo de hace un mes"), save.said(old).get().stream().map(SavedText::text).toList(), "from the past");
        assertEquals(List.of(), saved(), "texts aren't files to save");
    }

    @Test
    void aChatNeverChosenKeepsItsTextsAndNothingElseNorAnyMarkOrFolder() throws Exception {
        Message said = text("hola", later(1));
        arrive(said, media(MessageType.IMAGE, "foto.jpg", false, later(2)));
        assertEquals(List.of("hola"), save.said(said).get().stream().map(SavedText::text).toList(), "the texts by default");
        assertEquals(List.of(), saved(), "no photo: other kinds wait to be chosen");
        assertEquals(List.of(), asked, "nothing downloaded");
        assertFalse(Files.exists(dir.resolve("autosave.json")), "no mark of what was saved: texts aren't files");
        assertEquals(List.of(), save.folders(), "nothing for the cloud to walk: the readable copy never goes up as media");
    }

    @Test
    void filesChosenAgainAfterOnlyTextsStartThenNotWhereSavingOnceGot() throws Exception {
        Instant t = Instant.now();
        Files.writeString(dir.resolve("autosave.json"), "{\"" + chat.id() + "\":{\"at\":\"" + t.minusSeconds(120) + "\",\"ids\":[]}}");
        save = create(NO_RETRY); // photos were saved up to two minutes ago, then only the texts kept
        arrive(text("hola", t.minusSeconds(90)));
        svc.setAutoSave(chat.id(), EnumSet.of(SaveKind.PHOTOS)).get(); // photos again, as another computer's choice comes
        arrive(media(MessageType.IMAGE, "de-hace-un-minuto.jpg", false, t.minusSeconds(60)));
        assertEquals(List.of(), saved(), "what came while no files were saved is history: never saved");
        arrive(media(MessageType.IMAGE, "nueva.jpg", false, later(1)));
        assertEquals(List.of("nueva.jpg"), saved(), "from then on");
    }

    @Test
    void thePastOfAChatNeverChosenKeepsItsTextsAndDownloadsNothing() throws Exception {
        Message old = text("lo de hace un mes", Instant.now().minusSeconds(30 * 86_400));
        older.add(List.of(old, media(MessageType.IMAGE, "vieja.jpg", false, Instant.now().minusSeconds(29 * 86_400))));
        exploreAndWait();
        assertEquals(List.of("lo de hace un mes"), save.said(old).get().stream().map(SavedText::text).toList());
        assertEquals(List.of(), asked, "no photo: not chosen");
    }

    @Test
    void exploringSaysWhatItsDoingAtEachStep() throws Exception {
        svc.setAutoSave(chat.id(), EnumSet.of(SaveKind.PHOTOS, SaveKind.DOCUMENTS)).get();
        Instant t = Instant.now();
        timeline.add(media(MessageType.IMAGE, "ayer.jpg", false, t.minusSeconds(86_400)));
        older.add(List.of(media(MessageType.FILE, "contrato.pdf", false, t.minusSeconds(5 * 86_400)),
                media(MessageType.VIDEO, "video.mp4", false, t.minusSeconds(4 * 86_400))));
        save.startNow(chat.id());
        List<String> steps = java.util.Collections.synchronizedList(new ArrayList<>());
        Runnable l = () -> {
            Saving.Now now = save.exploring(chat.id()).now();
            if (now != null) steps.add(now.doing() + (now.what() == null ? "" : " " + now.what()));
        };
        save.addExploringListener(l);
        exploreAndWait();
        save.removeExploringListener(l);
        assertTrue(steps.contains("LOOKING"), steps.toString());
        assertTrue(steps.stream().anyMatch(x -> x.startsWith("DOWNLOADING") && x.contains("contrato")), steps.toString());
        assertTrue(steps.contains("ASKING_OLDER"), "asking the server for older messages: " + steps);
        Saving.Exploring e = save.exploring(chat.id());
        assertEquals(3, e.looked(), "ayer, contrato and the video looked at (the video not saved: not chosen)");
        assertNull(e.now(), "nothing going on once over");
    }

    @Test
    void stoppingExploringStopsTheDownloadGoingOnAndSaysSoAtOnce() throws Exception {
        svc.setAutoSave(chat.id(), EnumSet.allOf(SaveKind.class)).get();
        Message huge = media(MessageType.VIDEO, "enorme.mov", false, Instant.now().minusSeconds(100));
        huge.setMediaUrl(ENDLESS);
        timeline.add(huge);
        save.startNow(chat.id());
        CountDownLatch over = new CountDownLatch(1);
        Runnable l = () -> { if (!save.exploring(chat.id()).running()) over.countDown(); };
        save.addExploringListener(l);
        save.explore(chat.id());
        endlessStarted.await();
        save.stopExploring(chat.id());
        Saving.Now now = save.exploring(chat.id()).now();
        assertEquals(Saving.Doing.STOPPING, now == null ? null : now.doing(), "the button's press shows at once");
        over.await(); // without stopping the download, this never comes
        save.removeExploringListener(l);
        assertEquals(0, save.exploring(chat.id()).saved(), "the cut download isn't counted as saved");
        assertEquals(0, save.exploring(chat.id()).unavailable(), "nor as gone");
        arrive(media(MessageType.IMAGE, "despues.jpg", false, later(1)));
        assertTrue(saved().stream().anyMatch(n -> n.startsWith("despues")), "and saving goes on as before: " + saved());
    }

    @Test
    @SuppressFBWarnings(value = "FE_FLOATING_POINT_EQUALITY", justification = "waits for the value to change at all: the exact comparison is what's meant")
    void exploringSaysHowMuchOfTheFileHasArrived() throws Exception {
        svc.setAutoSave(chat.id(), EnumSet.allOf(SaveKind.class)).get();
        timeline.add(media(MessageType.VIDEO, "grande.mov", false, Instant.now().minusSeconds(100)));
        save.startNow(chat.id());
        List<Double> seen = java.util.Collections.synchronizedList(new ArrayList<>());
        Runnable l = () -> {
            Saving.Now now = save.exploring(chat.id()).now();
            if (now != null && now.done() >= 0 && (seen.isEmpty() || seen.getLast() != now.done())) seen.add(now.done());
        };
        save.addExploringListener(l);
        exploreAndWait();
        save.removeExploringListener(l);
        assertEquals(List.of(0.25, 0.5), seen, "what the download told, as it told it");
    }

    @Test
    void aReelThatCameAsVideoIsntDownloadedAgainFromItsPage() {
        Message video = media(MessageType.VIDEO, "AQN8.mp4", false, Instant.now());
        video.setExternalUrl("https://www.instagram.com/reel/DfA9wPsOEt2/");
        assertTrue(MessageLinks.of(video).isEmpty(), "the video is the reel: once is enough");
        Message picture = media(MessageType.IMAGE, "portada.jpg", false, Instant.now());
        picture.setExternalUrl("https://www.instagram.com/reel/DfA9wPsOEt2/");
        assertEquals(java.util.Set.of("https://www.instagram.com/reel/DfA9wPsOEt2/"), MessageLinks.of(picture),
                "a reel shown as a picture still gets its video");
    }

    /**
     * A reel one sends comes back as its video with its link in the text too ("[https://…/reel/X/](…?igsh=…)"): the
     * text's link was saved again from the page, every reel twice (Pablo BM's folder).
     */
    @Test
    void aReelsLinkInItsOwnTextIsntDownloadedAgain() {
        Message video = media(MessageType.VIDEO, "AQN8.mp4", true, Instant.now());
        video.setExternalUrl("https://www.instagram.com/reel/DflrCtXgNxQ/?igsh=abc");
        video.setBody("[https://www.instagram.com/reel/DflrCtXgNxQ/](https://www.instagram.com/reel/DflrCtXgNxQ/?igsh=abc) mira esto");
        assertTrue(MessageLinks.of(video).isEmpty(), "the video is that reel: " + MessageLinks.of(video));
        video.setBody("https://www.instagram.com/reel/DflrCtXgNxQ/ y https://www.instagram.com/reel/Otro123/");
        assertEquals(java.util.Set.of("https://www.instagram.com/reel/Otro123/"), MessageLinks.of(video), "another page still goes");
    }

    @Test
    void whatISendIsSavedOnceTheServerHasItNotWhileItsBeingSent() throws Exception {
        svc.setAutoSave(chat.id(), true, EnumSet.allOf(SaveKind.class)).get();
        save.startNow(chat.id());
        Message sending = media(MessageType.FILE, "nutricion.pdf", true, later(1));
        Message echo = sending.withId("local:uc1794326012677.2");
        echo.setStatus(app.unichat.model.MessageStatus.SENDING);
        arrive(echo);
        assertEquals(List.of(), saved(), "still being sent: not yet");
        timeline.remove(echo);
        Message real = echo.withId("$B3WbWcGB4mXOsHJyxwCtzO38Ao2fy");
        real.setStatus(app.unichat.model.MessageStatus.SENT);
        arrive(real);
        assertEquals(List.of("nutricion.pdf"), saved(), "once, with its real id");
        try (var s = Files.list(save.folder(chat))) {
            assertTrue(s.anyMatch(p -> PathParts.name(p).contains("[B3WbWcGB4mXOsHJyxwCtzO38Ao2fy]")), "the real id in the name");
        }
    }

    @Test
    void whatsGoneIsCountedAndToldOnceNotFileByFile() throws Exception {
        svc.setAutoSave(chat.id(), EnumSet.allOf(SaveKind.class)).get();
        Instant t = Instant.now();
        Message gone1 = media(MessageType.IMAGE, "vieja1.jpg", false, t.minusSeconds(100));
        gone1.setMediaUrl(BROKEN);
        Message gone2 = media(MessageType.IMAGE, "vieja2.jpg", false, t.minusSeconds(200));
        gone2.setMediaUrl(BROKEN);
        timeline.addAll(List.of(gone2, gone1));
        save.startNow(chat.id());
        exploreAndWait();
        assertEquals(2, save.exploring(chat.id()).unavailable());
        assertEquals(1, told.stream().filter(x -> x.startsWith("failed")).count(), "one notice: " + told);
        assertTrue(told.stream().anyMatch(x -> x.startsWith("failed 2 archivos anteriores ya no estaban")), told.toString());
    }

    @Test
    void aFileTheServerSaysIsGoneIsGoneForGood() {
        RuntimeException notThere = new RuntimeException("HTTP 404");
        RuntimeException later = new RuntimeException("HTTP 502");
        app.unichat.service.MediaSource source = new app.unichat.service.MediaSource() {
            @Override public CompletableFuture<Path> media(@Nullable String url, int w, int h) {
                return CompletableFuture.failedFuture(url != null && url.endsWith("gone") ? notThere : later);
            }

            @Override public boolean gone(Throwable error) {
                return error == notThere;
            }
        };
        AutoSave.Saver saver = AutoSave.downloading(source);
        org.junit.jupiter.api.Assertions.assertThrows(AutoSave.Gone.class, () -> saver.media("mxc://s/gone", p -> { }));
        IOException e = org.junit.jupiter.api.Assertions.assertThrows(IOException.class, () -> saver.media("mxc://s/x", p -> { }));
        assertFalse(e instanceof AutoSave.Gone, "a 502 may work next time");
    }

    private List<String> failures() {
        return told.stream().filter(x -> x.startsWith("failed")).toList();
    }

    @Test
    void aSaveThatFailsForNowIsTriedAgainAtTheNextChangeAndWhatCameAfterWaitsForIt() throws Exception {
        svc.setAutoSave(chat.id(), EnumSet.allOf(SaveKind.class)).get();
        save.startNow(chat.id());
        flaky = "sin red";
        Message first = media(MessageType.IMAGE, "a-veces.jpg", false, later(1));
        first.setMediaUrl(FLAKY);
        arrive(first, media(MessageType.IMAGE, "despues.jpg", false, later(2)));
        assertEquals(List.of(), saved(), "what came after waits: saving it would move the mark past the one that failed");
        assertEquals("progress 0/0", told.getLast(), "the ring doesn't stay half full: " + told);
        arrive(); // another change of the chat: still failing
        flaky = null;
        arrive();
        assertEquals(List.of("a-veces.jpg", "despues.jpg"), saved(), "a failed save was marked done and lost for good");
        assertEquals(List.of("failed a-veces.jpg: sin red"), failures(), "told once, not at every try");
    }

    @Test
    void aLinkThatFailsForNowIsTriedAgainToo() throws Exception {
        svc.setAutoSave(chat.id(), EnumSet.of(SaveKind.LINKS)).get();
        save.startNow(chat.id());
        flaky = "Unable to download webpage";
        Message text = new Message("t", chat.id(), "@ana", "Ana", false, later(1));
        text.setType(MessageType.TEXT);
        text.setBody(FLAKY_LINK);
        arrive(text);
        assertEquals(List.of(), links);
        flaky = null;
        arrive();
        assertEquals(List.of(FLAKY_LINK), links);
    }

    /** A link that finds no room stops exploring as a file does: every older one would find none either. */
    @Test
    void exploringStopsWhenALinkFindsNoRoom() throws Exception {
        svc.setAutoSave(chat.id(), EnumSet.of(SaveKind.LINKS)).get();
        Instant t = Instant.now();
        flaky = I18n.t("autosave.error.noSpace");
        timeline.add(text(FLAKY_LINK, t.minusSeconds(86_400)));
        older.add(List.of(text("https://youtu.be/older12345", t.minusSeconds(5 * 86_400))));
        exploreAndWait();
        assertEquals(List.of(), links, "the older link never tried");
        assertFalse(save.exploring(chat.id()).start(), "stopped before the beginning");
    }

    @Test
    void aFailureIsToldAgainOnlyWhenItChangesOrAfterSomethingWasSaved() throws Exception {
        svc.setAutoSave(chat.id(), EnumSet.allOf(SaveKind.class)).get();
        save.startNow(chat.id());
        flaky = "sin red";
        Message first = media(MessageType.IMAGE, "a-veces.jpg", false, later(1));
        first.setMediaUrl(FLAKY);
        arrive(first);
        arrive();
        flaky = "el servidor no responde";
        arrive();
        arrive();
        flaky = null;
        arrive();
        flaky = "sin red";
        Message second = media(MessageType.IMAGE, "otra.jpg", false, later(2));
        second.setMediaUrl(FLAKY);
        arrive(second);
        assertEquals(List.of("failed a-veces.jpg: sin red", "failed a-veces.jpg: el servidor no responde", "failed otra.jpg: sin red"),
                failures());
    }

    @Test
    void whatsGoneForGoodIsntTriedAgainNorHoldsWhatCameAfter() throws Exception {
        svc.setAutoSave(chat.id(), EnumSet.allOf(SaveKind.class)).get();
        save.startNow(chat.id());
        Message broken = media(MessageType.IMAGE, "roto.jpg", false, later(1));
        broken.setMediaUrl(BROKEN);
        arrive(broken, media(MessageType.IMAGE, "bien.jpg", false, later(2)));
        arrive();
        assertEquals(List.of("bien.jpg"), saved());
        assertEquals(1, asked.stream().filter(BROKEN::equals).count(), "asked once: " + asked);
    }

    /**
     * A failure for now that never clears (a disk that stays full, an error yt-dlp's words don't place) held the chat
     * for good, and a quiet chat tried again only at its next message: it's tried again by itself, and given up after
     * {@link AutoSave#MAX_TIMED_TRIES} of those tries, told once, letting what came after be saved.
     */
    @Test
    void aFailureThatNeverClearsIsTriedAgainByItselfThenLetGo() throws Exception {
        save = create(java.time.Duration.ZERO);
        svc.setAutoSave(chat.id(), EnumSet.allOf(SaveKind.class)).get();
        save.startNow(chat.id());
        flaky = "sin espacio";
        Message first = media(MessageType.IMAGE, "a-veces.jpg", false, later(1));
        first.setMediaUrl(FLAKY);
        arrive(first, media(MessageType.IMAGE, "despues.jpg", false, later(2)));
        roundFinished.await(); // nothing else changes in the chat: only trying again by itself gets here
        assertEquals(List.of("despues.jpg"), saved());
        assertEquals(1 + AutoSave.MAX_TIMED_TRIES, asked.stream().filter(FLAKY::equals).count(), "the first try, then the timer's: " + asked);
        assertEquals(List.of("failed a-veces.jpg: sin espacio"), failures(), "told once");
        arrive();
        assertEquals(1 + AutoSave.MAX_TIMED_TRIES, asked.stream().filter(FLAKY::equals).count(), "let go for good");
    }

    @Test
    void theChatListChangingMovesTheTextsOfAChatWhoseKeyIsKnown() throws Exception {
        svc.setAutoSave(chat.id(), EnumSet.of(SaveKind.TEXTS)).get();
        Path here = Files.createDirectories(dir.resolve("texts").resolve(TextLog.HERE));
        Path old = Files.writeString(here.resolve(TextLog.key(chat.id()) + " 2026-11.jsonl"), "{}\n");
        chat.setTextKey("discord:123");
        save.chatsChanged();
        CountDownLatch done = new CountDownLatch(1);
        save.afterTexts(done::countDown);
        done.await();
        assertFalse(Files.exists(old));
        assertTrue(Files.exists(here.resolve(TextLog.key("discord:123") + " 2026-11.jsonl")));
    }
}
