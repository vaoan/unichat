package app.unichat.service.pages;

import app.unichat.api.Core;
import app.unichat.api.MemoryPreferences;
import app.unichat.api.Preferences;
import app.unichat.api.SettingsPages.Group;
import app.unichat.api.SettingsPages.Option;
import app.unichat.service.ChatService;
import app.unichat.service.KeptSavings;
import app.unichat.service.Saving;
import app.unichat.support.I18n;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Semaphore;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Ajustes → Redes, as the core draws it for any window. */
class NetworksPageTest {
    @TempDir
    Path dir;
    @TempDir
    Path home;
    private final Preferences before = Core.preferences();
    private final Function<ChatService, Saving> savingBefore = app.unichat.service.Savings.current();
    private final String homeBefore = System.getProperty("user.home");
    private KeptSavings savings = new KeptSavings(Path.of("unset"));

    @BeforeEach
    void fakes() throws IOException {
        Core.use(new MemoryPreferences(dir));
        System.setProperty("user.home", home.toRealPath().toString());
        savings = new KeptSavings(home.toRealPath());
        app.unichat.service.Savings.use(s -> savings.saving());
    }

    @AfterEach
    void back() {
        Core.use(before);
        app.unichat.service.Savings.use(savingBefore);
        System.setProperty("user.home", homeBefore);
    }

    private static List<String> titles(Drawn d) { return d.page().groups().stream().map(Group::title).toList(); }

    @Test
    void everyNetworkFirstThenEachByName() {
        Drawn d = new NetworksPage().draw(Contexts.plain());
        assertEquals(List.of("", I18n.t("settings.networks.forAll"), I18n.t("settings.networks.groupSaving"),
                I18n.t("settings.networks.groupVoice"), I18n.t("settings.converter.group"), I18n.t("settings.networks.perNetwork"),
                "Discord", "WhatsApp"), titles(d));
        assertTrue(d.page().groups().get(1).section() && d.page().groups().get(5).section(), "a heading before each part");
    }

    @Test
    void theAutoSaveFolderIsChosenThroughTheStepAndReset() throws Exception {
        Path inner = Files.createDirectories(home.toRealPath().resolve("Saved"));
        Context c = Contexts.plain();
        NetworksPage page = new NetworksPage();
        assertFalse(page.draw(c).has("networks.folder.reset"), "nothing to reset to");
        page.draw(c).press("networks.folder", "browse").get();
        Step step = java.util.Objects.requireNonNull(c.steps().step("networks"), "the picker is the page's step");
        step.draw(c).press(FolderStep.OPEN + "Saved", "").get();
        step.draw(c).press("folder.choose", "").get();
        assertEquals(Arrays.asList(inner), savings.asked());
        assertNull(c.steps().step("networks"), "chosen, the page shows again");
        page.draw(c).press("networks.folder.reset", "").get();
        assertEquals(Arrays.asList(inner, null), savings.asked());
        savings.moving(CompletableFuture.failedFuture(new IOException("the disk is full")));
        page.draw(c).set("networks.folder", inner.toString());
        assertEquals(List.of(I18n.t("autosave.moveFailed", "the disk is full")), Contexts.TOASTS);
    }

    @Test
    void aFolderSentByAWindowMustBeAnExistingDirectory() throws Exception {
        Drawn d = new NetworksPage().draw(Contexts.plain());
        Path file = Files.writeString(home.resolve("a.txt"), "x");
        for (String bad : List.of("relative/folder", home.resolve("missing").toString(), file.toString())) {
            assertThrows(IllegalArgumentException.class, () -> d.set("networks.folder", bad), bad);
        }
        assertTrue(savings.asked().isEmpty());
        Path link = Files.createSymbolicLink(dir.resolve("link"), home);
        d.set("networks.folder", link.toString());
        assertEquals(List.of(home.toRealPath()), savings.asked(), "taken as its real path");
    }

    /** Another computer's folder is refused before it is looked at: looking would hand that host this computer's sign-in. */
    @Test
    void aNetworkFolderIsRefusedBeforeItIsReached() {
        for (String share : List.of("\\\\host\\share", "//host/share", "\\\\?\\UNC\\host\\share", "\\/host/share")) {
            assertTrue(Form.network(share), share);
        }
        assertFalse(Form.network(home.toString()));
        Drawn d = new NetworksPage().draw(Contexts.plain());
        assertThrows(IllegalArgumentException.class, () -> d.set("networks.folder", "//host/share"), "refused, never looked at");
        if (!home.toString().startsWith("/")) return; // what follows is a POSIX root
        assertThrows(IllegalArgumentException.class, () -> d.set("networks.folder", "/" + home), "// is a network root, even to this disk");
        assertTrue(savings.asked().isEmpty());
    }

    /** A window that isn't on this disk names no folder by its path (a page could probe which exist): it browses the core's. */
    @Test
    void aWindowElsewhereChoosesOnlyWithTheCoresPicker() throws Exception {
        Context here = Contexts.plain();
        Context elsewhere = new Context(here.svc(), here.window(), here.place(), here.toast(), here.session(), here.later(),
                here.clock(), here.steps(), here.changed(), false);
        Drawn d = new NetworksPage().draw(elsewhere);
        assertThrows(IllegalArgumentException.class, () -> d.set("networks.folder", home.toString()));
        assertTrue(savings.asked().isEmpty());
        d.press("networks.folder", "browse").get();
        assertInstanceOf(FolderStep.class, elsewhere.steps().step("networks"), "its picker is the core's");
    }

    /** A converter as a test says: found or not, and an install the test feeds. */
    private static final class Fake implements ConverterGroup.Converter {
        volatile @org.jspecify.annotations.Nullable Path found;
        volatile boolean ours;
        volatile boolean canInstall = true;
        volatile boolean auto;
        final CompletableFuture<java.util.function.DoubleConsumer> installing = new CompletableFuture<>();
        final CompletableFuture<Void> done = new CompletableFuture<>();

        @Override public @org.jspecify.annotations.Nullable Path find() { return found; }
        @Override public boolean ours(@org.jspecify.annotations.Nullable Path f) { return ours; }
        @Override public boolean canInstall() { return canInstall; }
        @Override public boolean auto() { return auto; }
        @Override public void setAuto(boolean on) { auto = on; }
        @Override public long downloadSize() { return 80L << 20; }
        @Override public void install(java.util.function.DoubleConsumer progress) throws Exception {
            installing.complete(progress);
            done.get();
        }
    }

    @Test
    void theConverterSaysItsStateAndInstallsWithProgress() throws Exception {
        ConverterGroup.Converter converterBefore = ConverterGroup.converter();
        Fake fake = new Fake();
        ConverterGroup.use(fake);
        try {
            Semaphore told = new Semaphore(0);
            Context c = Contexts.telling(told::release);
            NetworksPage page = new NetworksPage();
            fake.found = dir.resolve("ffmpeg");
            assertEquals(I18n.t("settings.converter.readyOwn", fake.found), page.draw(c).item("converter.state").label());
            assertFalse(page.draw(c).has("converter.install"), "nothing to install");
            fake.ours = true;
            assertEquals(I18n.t("settings.converter.readyOurs"), page.draw(c).item("converter.state").label());
            fake.found = null;
            fake.auto = true;
            assertTrue(page.draw(c).item("converter.state").label().startsWith(I18n.t("settings.converter.willInstall", "").substring(0, 5)));
            fake.auto = false;
            assertEquals(I18n.t("settings.converter.missing"), page.draw(c).item("converter.state").label());
            fake.canInstall = false;
            assertEquals(I18n.t("settings.converter.noDownload"), page.draw(c).item("converter.state").label());
            fake.canInstall = true;

            page.draw(c).press("converter.install", "").get();
            fake.installing.get().accept(0.5);
            told.acquire(2); // installing, then halfway
            assertEquals("0.5", page.draw(c).item("converter.progress").value());
            assertFalse(page.draw(c).has("converter.install"), "pressed once while it runs");
            fake.done.completeExceptionally(new IOException("no network"));
            told.acquire();
            assertFalse(page.draw(c).has("converter.progress"));
            assertEquals(I18n.t("settings.networks.installFailed", "no network"), page.draw(c).item("converter.state").label());
        } finally {
            ConverterGroup.use(converterBefore);
        }
    }

    @Test
    void telegramShowsOnlyWithTheLocalServer() {
        assertFalse(new NetworksPage().draw(Contexts.plain()).has("telegram.id"));
        Core.preferences().setBool("server.local", true);
        Drawn d = new NetworksPage().draw(Contexts.plain());
        assertTrue(d.has("telegram.id") && d.has("telegram.hash") && d.has("telegram.save"));
    }

    /** Telegram's hash typed and the page left: it stays no longer than the page. */
    @Test
    void leavingThePageForgetsTheTelegramKeysTyped() {
        Core.preferences().setBool("server.local", true);
        NetworksPage page = new NetworksPage();
        page.draw(Contexts.plain()).set("telegram.id", "12345");
        assertEquals("12345", page.draw(Contexts.plain()).item("telegram.id").value());
        page.left("w");
        assertEquals(Core.telegramKeys().apiId(), page.draw(Contexts.plain()).item("telegram.id").value(), "what was typed went");
    }

    @Test
    void theStickerModeIsSetPerNetwork() {
        Drawn d = new NetworksPage().draw(Contexts.plain());
        assertEquals("STICKER", d.item("networks.sticker.WHATSAPP").value());
        assertEquals(I18n.t("settings.networks.stickerAs", "WhatsApp", I18n.t("settings.networks.modeGif")),
                d.item("networks.sticker.WHATSAPP").options().stream().filter(o -> o.id().equals("GIF")).findFirst()
                        .map(Option::a11y).orElseThrow());
        d.set("networks.sticker.WHATSAPP", "VIDEO");
        assertEquals("VIDEO", Core.preferences().getString("whatsapp.animatedStickers", ""));
        d.set("networks.discordDays", "0");
        assertEquals(0, Core.preferences().discordMediaDays());
        d.set("networks.enhance", "true");
    }
}
