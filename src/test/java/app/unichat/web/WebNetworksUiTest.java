package app.unichat.web;

import app.unichat.CoreAlone;
import app.unichat.api.Core;
import app.unichat.api.LocalBridges;
import app.unichat.api.MemoryPreferences;
import app.unichat.api.Preferences;
import app.unichat.api.Recording;
import app.unichat.api.TelegramApiKeys;
import app.unichat.api.VoiceNotes;
import app.unichat.service.ChatService;
import app.unichat.service.FakeTelegramKeys;
import app.unichat.service.KeptSavings;
import app.unichat.service.MockChatService;
import app.unichat.service.Saving;
import app.unichat.service.Savings;
import app.unichat.service.WindowStates;
import app.unichat.service.WindowViews;
import app.unichat.service.pages.ConverterGroup;
import app.unichat.support.I18n;
import app.unichat.support.Later;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.ZoneId;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.DoubleConsumer;
import java.util.function.Function;

import static app.unichat.web.WebSettingsSteps.item;
import static app.unichat.web.WebSettingsSteps.itemQuery;
import static app.unichat.web.WebSteps.quoted;
import static app.unichat.web.WebSteps.settled;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Ajustes → Redes in the web window: the folder through the core's picker, the converter, Telegram's keys. */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class WebNetworksUiTest {
    @TempDir
    Path dir;
    @TempDir
    Path home;
    private final MockChatService svc = new MockChatService();
    /** Every change told at once, on a thread of its own. */
    private final Later now = (ms, r) -> {
        Thread.ofVirtual().start(r);
        return () -> { };
    };
    private final WindowViews views = WindowViews.start(svc, WindowStates.shared(), now, Clock.system(ZoneId.systemDefault()));
    private final Preferences prefsBefore = Core.preferences();
    private final VoiceNotes voiceBefore = Core.voice();
    private final TelegramApiKeys keysBefore = Core.telegramKeys();
    private final LocalBridges bridgesBefore = Core.localBridges();
    private final Function<ChatService, Saving> savingBefore = Savings.current();
    private final ConverterGroup.Converter converterBefore = ConverterGroup.converter();
    private final String homeBefore = System.getProperty("user.home");

    /** Voice notes whose enhancer is kept in memory. */
    private static final class Voice implements VoiceNotes {
        volatile boolean enhancer;

        @Override public Recording record() throws IOException { throw new IOException("no microphone in a test"); }
        @Override public boolean enhancerOn() { return enhancer; }
        @Override public void setEnhancerOn(boolean on) { enhancer = on; }
    }

    /** No converter yet, and an install the test feeds. */
    private static final class Installer implements ConverterGroup.Converter {
        final CompletableFuture<DoubleConsumer> installing = new CompletableFuture<>();
        final CompletableFuture<Void> done = new CompletableFuture<>();

        @Override public @Nullable Path find() { return null; }
        @Override public boolean ours(@Nullable Path found) { return false; }
        @Override public boolean canInstall() { return true; }
        @Override public boolean auto() { return false; }
        @Override public void setAuto(boolean on) { /* kept nowhere */ }
        @Override public long downloadSize() { return 80L << 20; }
        @Override public void install(DoubleConsumer progress) throws Exception {
            installing.complete(progress);
            done.get();
        }
    }

    @BeforeEach
    void fakes() throws IOException {
        Core.use(new MemoryPreferences(dir));
        Core.preferences().setBool("server.local", true);
        System.setProperty("user.home", home.toRealPath().toString());
    }

    @AfterEach
    void back() {
        WindowViews.forget(svc);
        WindowStates.shared().flush();
        Core.use(prefsBefore);
        Core.use(voiceBefore);
        Core.use(keysBefore);
        Core.use(bridgesBefore);
        Savings.use(savingBefore);
        ConverterGroup.use(converterBefore);
        System.setProperty("user.home", homeBefore);
    }

    private static String option(String id, String option) { return item(id) + " [data-option=" + quoted(option) + "]"; }

    @Test
    void everyNetworkSettingWorksFromTheWebWindow() throws Exception {
        Path saved = Files.createDirectories(home.toRealPath().resolve("Saved"));
        KeptSavings savings = new KeptSavings(home.toRealPath());
        Savings.use(s -> savings.saving());
        Voice voice = new Voice();
        Core.use(voice);
        FakeTelegramKeys keys = new FakeTelegramKeys();
        Core.use(keys);
        CompletableFuture<String> restarted = new CompletableFuture<>();
        Core.use(new LocalBridges() {
            @Override public boolean available() { return true; }
            @Override public void restartBridge(String bridge) { restarted.complete(bridge); }
        });
        Installer installer = new Installer();
        ConverterGroup.use(installer);
        try (CoreAlone core = CoreAlone.start(svc); HeadlessChrome chrome = HeadlessChrome.start(); WebPage p = chrome.page()) {
            WebSettingsSteps.open(p, core, views, "networks");

            p.click(option("networks.folder", "browse"));
            p.waitFor(itemQuery("folder.open.Saved") + " !== null");
            p.click(item("folder.open.Saved") + " button");
            p.waitFor(itemQuery("folder.where") + "?.textContent.includes('Saved')");
            p.click(item("folder.choose") + " button");
            p.waitFor(itemQuery("networks.folder") + " !== null");
            settled(p);
            assertEquals(List.of(saved), savings.asked());

            p.click(item("networks.enhance") + " input");
            p.click(option("networks.discordDays", "90"));
            p.click(option("networks.sticker.WHATSAPP", "VIDEO"));
            settled(p);
            assertTrue(voice.enhancer);
            assertEquals(90, Core.preferences().discordMediaDays());
            assertEquals("VIDEO", Core.preferences().getString("whatsapp.animatedStickers", ""));

            p.type(item("telegram.id") + " input", "1234567");
            p.type(item("telegram.hash") + " input", "0123456789abcdef0123456789abcdef");
            p.click(item("telegram.save") + " button");
            p.waitFor(itemQuery("telegram.result") + "?.textContent === " + quoted(I18n.t("settings.networks.telegramSaved")));
            assertEquals("1234567", keys.apiId());
            assertEquals("telegram", restarted.get(), "the bridge starts again with them");

            p.click(item("converter.install") + " button");
            installer.installing.get().accept(0.25);
            p.waitFor(itemQuery("converter.progress") + "?.querySelector('progress')?.value === 0.25");
            installer.installing.get().accept(0.75);
            p.waitFor(itemQuery("converter.progress") + "?.querySelector('progress')?.value === 0.75");
            installer.done.complete(null);
            p.waitFor(itemQuery("converter.progress") + " === null");
        }
    }
}
