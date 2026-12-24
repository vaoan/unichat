package app.unichat.service.pages;

import app.unichat.api.Core;
import app.unichat.api.LocalBridges;
import app.unichat.api.SettingsPages.Tone;
import app.unichat.api.TelegramApiKeys;
import app.unichat.service.FakeTelegramKeys;
import app.unichat.support.BridgeRefused;
import app.unichat.support.I18n;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.concurrent.Semaphore;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Telegram's own keys, typed in a window and saved by the core, which starts the bridge again with them. */
class TelegramKeysGroupTest {
    private final TelegramApiKeys keysBefore = Core.telegramKeys();
    private final LocalBridges bridgesBefore = Core.localBridges();

    /** A local server whose Telegram fails to start again with {@code failure}. */
    private static LocalBridges failing(IOException failure) {
        return new LocalBridges() {
            @Override public boolean available() { return true; }
            @Override public void restartBridge(String bridge) throws IOException { throw failure; }
        };
    }

    @AfterEach
    void back() {
        Core.use(keysBefore);
        Core.use(bridgesBefore);
    }

    private static Drawn drawn(TelegramKeysGroup g, Context c) {
        Form f = new Form("networks", "Networks");
        g.add(f, c, "settings.networks.telegramSave");
        return f.done();
    }

    @Test
    void aWrongIdOrHashSaysWhy() throws Exception {
        FakeTelegramKeys keys = new FakeTelegramKeys();
        Core.use(keys);
        TelegramKeysGroup g = new TelegramKeysGroup();
        Context c = Contexts.plain();
        drawn(g, c).set("telegram.id", "12ab");
        drawn(g, c).press("telegram.save", "").get();
        assertEquals("api_id: digits only", drawn(g, c).item("telegram.result").label());
        assertEquals(Tone.ERROR, drawn(g, c).item("telegram.result").tone());
        assertEquals("12ab", drawn(g, c).item("telegram.id").value(), "what was typed stays");
        drawn(g, c).set("telegram.id", "123");
        drawn(g, c).set("telegram.hash", "nope");
        drawn(g, c).press("telegram.save", "").get();
        assertEquals("api_hash: 32 letters and digits", drawn(g, c).item("telegram.result").label());
        assertEquals("", keys.apiId(), "nothing saved");
    }

    @Test
    void savedKeysRestartTheBridgeAndAFailureSaysWhy() throws Exception {
        FakeTelegramKeys keys = new FakeTelegramKeys();
        Core.use(keys);
        String hash = "0123456789abcdef0123456789abcdef";
        for (IOException failure : new IOException[] {new BridgeRefused("Queda poco espacio en el disco"), new IOException("HTTP 502")}) {
            Core.use(failing(failure));
            TelegramKeysGroup g = new TelegramKeysGroup();
            Semaphore told = new Semaphore(0);
            Context c = Contexts.telling(told::release);
            drawn(g, c).set("telegram.id", "123");
            drawn(g, c).set("telegram.hash", hash);
            drawn(g, c).press("telegram.save", "").get();
            assertEquals("123", keys.apiId());
            assertEquals(hash, keys.apiHash());
            assertEquals("", drawn(g, c).item("telegram.hash").value(), "the hash never goes back");
            told.acquire(); // the restart ended
            String said = failure instanceof BridgeRefused ? failure.getMessage() : I18n.t("settings.networks.telegramRestartFailed");
            assertEquals(said, drawn(g, c).item("telegram.result").label());
        }
    }
}
