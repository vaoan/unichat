package app.unichat.api;

import app.unichat.model.Network;
import org.jspecify.annotations.Nullable;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/**
 * Signing in to a network, as one window sees it: the core runs every step (which way the network signs in, the
 * bridge's flow, the bot chat, cookies, Chrome) and the window draws the {@link View} it is told, and says what the
 * person did. A sign-in lives in the window's place, while its sheet is the settings' {@code addAccount} page: whoever
 * sets that sheet starts it, and leaving the sheet ends it. Nothing secret is ever in a view: a session found is a
 * label, a refusal never repeats a value.
 */
public interface SignIns extends ItemActions {
    /** The settings page a sign-in lives on: a window's sheet {@code (SETTINGS, network, PAGE)} is its sign-in. */
    String PAGE = "addAccount";

    /** Which screen a window draws. */
    enum Screen { NONE, PICKER, TELEGRAM_KEYS, WORKING, FLOWS, STEP, COOKIES, DISCORD, BOT_CHAT, DONE, FAILED }

    /** What a field asks a window for: what to draw it as, and which keyboard. */
    enum Input { TEXT, PASSWORD, PHONE, CODE, EMAIL, CHOICE, LONG_TEXT }

    /** How a choice looks; a {@code FILE} one lets the person pick a file, which the window hands to {@link #useCookieFile}. */
    enum Look { PRIMARY, SECONDARY, LINK, CARD, FILE }

    /** A QR code as modules, one string per row, {@code '1'} dark and {@code '0'} light, a one-module margin around. */
    record Qr(int size, List<String> rows) {
        public Qr {
            rows = List.copyOf(rows);
        }
    }

    /**
     * What the person is shown to act on elsewhere (their phone): a QR, a picture of one ({@code picture}), a code or
     * emoji ({@code text}); its accessible text, the copy button's text ("" for none) and a line under it.
     */
    record Shown(Kind kind, @Nullable Qr qr, @Nullable Path picture, String text, String a11y, String copy, String note) {
        /** What is shown. */
        public enum Kind { QR, CODE, EMOJI }
    }

    /** A field to fill: its id (what {@link #submit} names), label, kind, example, value at first, a list's options and help. */
    record Field(String id, String label, Input input, String placeholder, String initial, List<String> options, String help) {
        public Field {
            options = List.copyOf(options);
        }
    }

    /**
     * Something to press: its id (what {@link #choose} names), title, a line under it, its look, whether it may be
     * pressed, whether it is under "More options", a pill ("2 connected", "" for none), its accessible text and the chat
     * it opens ("" for none).
     */
    record Choice(String id, String title, String detail, Look look, boolean enabled, boolean more, String badge, String a11y,
                  String chat) {}

    /**
     * A site the window signs in to inside itself, when it can ({@link #canEmbedSites}), and what it hands back
     * ({@link #captured}): {@code COOKIES}, the site's cookies by name once {@link #spec} has them all; {@code CAPTURE},
     * what its pages send, by the bridge's field ids ({@code params}'); {@code TOKEN}, Discord's token as {@link #TOKEN}.
     * {@code asked} is new each time the person asks for it (0 before): a window opens the site when it isn't the one it
     * opened last, never on a redraw nor on another choice.
     */
    record Embed(Mode mode, Network network, BridgeSignIn.@Nullable CookieParams params, int asked) {
        /** The name a {@code TOKEN} site's token is handed back under. */
        public static final String TOKEN = "token";

        /** The site, not asked for yet. */
        public Embed(Mode mode, Network network, BridgeSignIn.@Nullable CookieParams params) {
            this(mode, network, params, 0);
        }

        /** The same site, asked for as {@code n}. */
        public Embed asked(int n) { return new Embed(mode, network, params, n); }

        /** A number for the person's ask for a window's own site, new in the whole core ({@link #asked}). */
        public static int nextAsk() { return Asks.COUNT.incrementAndGet(); }

        /** What the site gives. */
        public enum Mode { COOKIES, CAPTURE, TOKEN }

        /** The asks counted so far, in the whole core. */
        private static final class Asks {
            static final java.util.concurrent.atomic.AtomicInteger COUNT = new java.util.concurrent.atomic.AtomicInteger();
        }

        /** The cookies the site must have for the sign-in to be done. */
        public CookieSpec spec() {
            BridgeSignIn.CookieParams p = params;
            return p == null ? CookieSpec.forNetwork(network) : BridgeCookies.spec(network, p);
        }
    }

    /**
     * One screen: its title, the back button's accessible name (null for none), a heading, which step it is, lines to
     * read, a note, what is shown, the fields and the submit button's text, the choices, a status line and whether
     * something is on its way, a problem and the field it is about, a site to sign in to inside the window, and items
     * drawn as settings draw them ({@code keys}: Telegram's own keys, sent with {@link #set} and {@link #press}). Every
     * text is "" when there is none.
     */
    record View(Screen screen, String title, @Nullable String back, String heading, String step, List<String> lines,
                String note, @Nullable Shown shown, List<Field> fields, String submit, List<Choice> choices, String status,
                boolean busy, String problem, @Nullable String problemField, @Nullable Embed embed,
                SettingsPages.@Nullable Group keys) {
        /** No sign-in. */
        public static final View NONE = new View(Screen.NONE, "", null, "", "", List.of(), "", null, List.of(), "", List.of(),
                "", false, "", null, null, null);

        public View {
            lines = List.copyOf(lines);
            fields = List.copyOf(fields);
            choices = List.copyOf(choices);
        }

    }

    /** What the window draws now. */
    View view();

    /** Starts signing in to {@code n}, or shows the picker for null: the window's sheet becomes that sign-in. */
    void start(@Nullable Network n);

    /** The person pressed the choice {@code choiceId}. */
    void choose(String choiceId);

    /** The person sent the view's fields, their values by id. */
    void submit(Map<String, String> values);

    /** The person picked a cookies.txt (an uploaded file's handle, for a window on another computer). */
    void useCookieFile(Path file);

    /** What the window's own embedded site gave ({@link Embed}): its values by id. */
    void captured(Map<String, String> values);

    /** The back button: a network's screens go back to the picker, the picker to the accounts page. */
    void back();

    /** Whether this window can sign in to a site inside itself ({@link Embed}); none can until it says so. */
    void canEmbedSites(boolean yes);

    /** {@code l} hears each change of {@link #view()}; null stops it. */
    void onChanged(@Nullable Runnable l);
}
