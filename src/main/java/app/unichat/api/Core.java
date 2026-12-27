package app.unichat.api;

/**
 * The core's roles the window uses, set once at startup by the app (or a test) before any window is built; each is a
 * harmless {@code NONE} until then.
 */
public final class Core {
    private static volatile AppUpdates updates = AppUpdates.NONE;
    private static volatile BridgeReleases bridgeReleases = BridgeReleases.NONE;
    private static volatile ImageProtection protection = ImageProtection.NONE;
    private static volatile TelegramApiKeys telegramKeys = TelegramApiKeys.NONE;
    private static volatile LocalBridges localBridges = LocalBridges.NONE;
    private static volatile AppLogs logs = AppLogs.NONE;
    private static volatile GifSearching gifs = GifSearching.NONE;
    private static volatile Transcription transcription = Transcription.NONE;
    private static volatile SpeechSettings speech = SpeechSettings.NONE;
    private static volatile VoiceNotes voice = VoiceNotes.NONE;
    private static volatile GifConversion gifConversion = GifConversion.NONE;
    private static volatile LinkVideos linkVideos = LinkVideos.NONE;
    private static volatile AiPreferences ai = AiPreferences.NONE;
    private static volatile Assistant assistant = Assistant.NONE;
    private static volatile StyleStore style = StyleStore.NONE;
    private static volatile BrowserSignIn browserSignIn = BrowserSignIn.NONE;
    private static volatile CloudAccounts cloudAccounts = CloudAccounts.NONE;
    private static volatile PasskeyProbing passkeyProbe = PasskeyProbing.NONE;
    private static volatile Keys keys = Keys.NONE;
    private static volatile Preferences preferences = new MemoryPreferences(java.nio.file.Path.of(System.getProperty("java.io.tmpdir"), "unichat"));

    private Core() {}

    public static AppUpdates updates() { return updates; }

    public static void use(AppUpdates u) { updates = u; }

    public static BridgeReleases bridgeReleases() { return bridgeReleases; }

    public static void use(BridgeReleases b) { bridgeReleases = b; }

    public static ImageProtection protection() { return protection; }

    public static void use(ImageProtection p) { protection = p; }

    public static TelegramApiKeys telegramKeys() { return telegramKeys; }

    public static void use(TelegramApiKeys k) { telegramKeys = k; }

    public static LocalBridges localBridges() { return localBridges; }

    public static void use(LocalBridges b) { localBridges = b; }

    public static AppLogs logs() { return logs; }

    public static void use(AppLogs l) { logs = l; }

    public static GifSearching gifs() { return gifs; }

    public static void use(GifSearching g) { gifs = g; }

    public static Transcription transcription() { return transcription; }

    public static void use(Transcription t) { transcription = t; }

    public static SpeechSettings speech() { return speech; }

    public static void use(SpeechSettings s) { speech = s; }

    public static VoiceNotes voice() { return voice; }

    public static void use(VoiceNotes v) { voice = v; }

    public static GifConversion gifConversion() { return gifConversion; }

    public static void use(GifConversion g) { gifConversion = g; }

    public static LinkVideos linkVideos() { return linkVideos; }

    public static void use(LinkVideos l) { linkVideos = l; }

    public static AiPreferences ai() { return ai; }

    public static void use(AiPreferences a) { ai = a; }

    public static Assistant assistant() { return assistant; }

    public static void use(Assistant a) { assistant = a; }

    public static StyleStore style() { return style; }

    public static void use(StyleStore s) { style = s; }

    public static BrowserSignIn browserSignIn() { return browserSignIn; }

    public static void use(BrowserSignIn b) { browserSignIn = b; }

    public static CloudAccounts cloudAccounts() { return cloudAccounts; }

    public static void use(CloudAccounts c) { cloudAccounts = c; }

    public static PasskeyProbing passkeyProbe() { return passkeyProbe; }

    public static void use(PasskeyProbing p) { passkeyProbe = p; }

    /** Every window's keys: what each does where, how they're written, the table ({@link Keys}). */
    public static Keys keys() { return keys; }

    public static void use(Keys k) { keys = k; }

    /** The person's preferences (the core's settings). */
    public static Preferences preferences() { return preferences; }

    public static void use(Preferences p) { preferences = p; }
}
