package app.unichat.api;

import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * One window's settings, as the core draws them: the pages, and the page the window shows as groups of typed items. A
 * window draws each item by its {@link Kind}, sends what the person typed or chose ({@link #set}) and what they pressed
 * ({@link #press}), and draws again at {@link #onChanged}. It knows no page and no rule: what an item offers is all it
 * may send, and the core refuses anything else.
 */
public interface SettingsPages {
    /** A {@code SECRET}'s value while the core holds what was typed in it: never the text itself. */
    String HELD = "•";

    /**
     * What an item is, and so how a window draws it and what it may send for it.
     * <ul>
     * <li>{@code TEXT}: a line ({@code label}) with its {@link Tone}; sends nothing.</li>
     * <li>{@code KEYS}: keys ({@code value}) and what they do ({@code label}).</li>
     * <li>{@code AVATAR}: initials ({@code value}) on a colour ({@code detail}).</li>
     * <li>{@code TOGGLE}: {@code value} "true" or "false"; sends either.</li>
     * <li>{@code CHOICE}: one of {@code options} ({@code value} its id); sends an option's id.</li>
     * <li>{@code SLIDER}: a number ({@code value}) within {@code range}; sends a number.</li>
     * <li>{@code FIELD}, {@code SECRET}, {@code AREA}: text ({@code value}), {@code detail} its placeholder; sends text. A
     * secret's typed text never comes back: its {@code value} is {@link #HELD} while the core holds what was typed (the
     * window keeps what it shows) and "" once it holds nothing (the window empties it).</li>
     * <li>{@code BUTTON}: pressed with option ""; {@code MENU}: pressed with one of its {@code options}.</li>
     * <li>{@code LINK}: an https address ({@code detail}) the window opens in the browser.</li>
     * <li>{@code PROGRESS}: a fraction from 0 to 1 ({@code value}), "" while unknown.</li>
     * <li>{@code CODE}: a recovery code ({@code value}) the window can copy, save as a text file or print, the file's
     * text being {@code detail} ({@code options}: copy, save, print, with their labels; save's {@code a11y} is the file's
     * name); once it is gone, a window takes what it copied of it off its clipboard.</li>
     * <li>{@code FOLDER}: the folder chosen as shown ({@code value}, "" for none). A window that can choose a folder
     * sends its absolute path; one that can't presses it with option "browse" for the core's own picker.</li>
     * </ul>
     */
    enum Kind { TEXT, KEYS, AVATAR, TOGGLE, CHOICE, SLIDER, FIELD, SECRET, AREA, BUTTON, MENU, LINK, PROGRESS, CODE, FOLDER }

    /** How an item is said: as plain text, as help, as good news, a warning or an error, or a button that leads or harms. */
    enum Tone { PLAIN, HELP, OK, WARNING, ERROR, PRIMARY, DANGER }

    /** A page of the list, in the person's language, and whether it is the one shown. */
    record Nav(String id, String title, boolean current) {}

    /** A page or a step of one: {@code back} is the back button's text while a step shows, else "". */
    record Page(String id, String title, String back, List<Group> groups) {}

    /** Items under a title ("" for none) and its help; a {@code section} is a heading over the groups after it. */
    record Group(String title, String help, boolean section, List<Item> items) {}

    /** One thing on a page: see {@link Kind} for what each field means; {@code a11y} names it for a screen reader. */
    record Item(String id, Kind kind, String label, String help, String value, String detail, List<Option> options,
                Range range, boolean enabled, Tone tone, String a11y) {}

    /** One of a choice's or a menu's options: {@code color} a #RRGGBB swatch, or "". */
    record Option(String id, String label, String a11y, String color) {}

    /** A slider's bounds and step. */
    record Range(double min, double max, double step) {
        public static final Range NONE = new Range(0, 0, 0);
    }

    /** The pages, in order, with the one this window shows. */
    List<Nav> nav();

    /** The page (or its step) this window shows. */
    Page page();

    /** Shows page {@code pageId} ("" for the first), ending any step; an id that isn't a page is refused. */
    void show(String pageId);

    /** Leaves the step shown; nothing on a page. */
    void back();

    /** Sets item {@code itemId} to {@code value}; refused when the page shown doesn't offer it or the value isn't one it takes. */
    void set(String itemId, String value);

    /**
     * Presses item {@code itemId} ({@code option} "" for a button, an option's id for a menu): answers text for the
     * window's clipboard, "" for none. Refused for an item not on the page drawn now, or off.
     */
    CompletableFuture<String> press(String itemId, String option);

    /** Hears that this window's page would draw differently (ask it again); null stops. */
    void onChanged(@Nullable Runnable listener);
}
