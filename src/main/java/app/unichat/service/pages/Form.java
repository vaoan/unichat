package app.unichat.service.pages;

import app.unichat.api.SettingsPages.Group;
import app.unichat.api.SettingsPages.Item;
import app.unichat.api.SettingsPages.Kind;
import app.unichat.api.SettingsPages.Option;
import app.unichat.api.SettingsPages.Page;
import app.unichat.api.SettingsPages.Range;
import app.unichat.api.SettingsPages.Tone;
import app.unichat.support.I18n;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import java.util.function.DoubleConsumer;
import java.util.function.Function;
import java.util.function.IntConsumer;
import java.util.function.IntFunction;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;

/**
 * How a page is written: groups of items, each added with what applies it, and each value a window sends checked by the
 * item's kind before anything is written (Global Constraints of the settings: a toggle takes true or false, a choice its
 * options, a slider a number in its range, text up to its length; nothing else takes a value).
 */
public final class Form {
    /** A folder item's option for the core's own picker. */
    public static final String BROWSE = "browse";

    /** The longest text a field or a secret takes. */
    static final int FIELD_MAX = 1024;
    /** The longest text an area takes. */
    static final int AREA_MAX = 32768;

    private final String pageId;
    private final String title;
    private String back = "";
    private final List<Group> groups = new ArrayList<>();
    private String groupTitle = "";
    private String groupHelp = "";
    private List<Item> items = new ArrayList<>();
    private boolean open;
    private int texts;
    private final Map<String, Consumer<String>> setters = new LinkedHashMap<>();
    private final Map<String, Function<String, CompletableFuture<String>>> pressers = new LinkedHashMap<>();

    public Form(String pageId, String title) {
        this.pageId = pageId;
        this.title = title;
    }

    /** The page is a step: a back button, with its text. */
    public Form back() {
        back = I18n.t("common.back");
        return this;
    }

    /** A group from here, under {@code heading} ("" for none). */
    public Form group(String heading) { return group(heading, ""); }

    /** A group from here, under {@code heading}, with {@code help} below it. */
    public Form group(String heading, String help) {
        flush();
        groupTitle = heading;
        groupHelp = help;
        open = true;
        return this;
    }

    /** A heading over the groups after it. */
    public Form section(String heading) {
        flush();
        groups.add(new Group(heading, "", true, List.of()));
        return this;
    }

    public Form toggle(String id, String label, String help, boolean on, Consumer<Boolean> apply) {
        add(id, Kind.TOGGLE, label, help, Boolean.toString(on), "", List.of(), Range.NONE);
        setters.put(id, v -> {
            if (!"true".equals(v) && !"false".equals(v)) throw Drawn.refused();
            apply.accept(Boolean.parseBoolean(v));
        });
        return this;
    }

    public Form choice(String id, String label, String help, List<Option> options, String chosen, Consumer<String> apply) {
        add(id, Kind.CHOICE, label, help, chosen, "", options, Range.NONE);
        setters.put(id, v -> {
            if (options.stream().noneMatch(o -> o.id().equals(v))) throw Drawn.refused();
            apply.accept(v);
        });
        return this;
    }

    /** A choice among numbers, each shown as {@code shown} and said as {@code said}. */
    public Form numbers(String id, String label, String help, List<Integer> values, IntFunction<String> shown,
                        IntFunction<String> said, int now, IntConsumer apply) {
        List<Option> options = values.stream().map(v -> new Option(String.valueOf(v), shown.apply(v), said.apply(v), "")).toList();
        // The number among the choices, never the text parsed: choice refuses any other before it gets here.
        return choice(id, label, help, options, String.valueOf(now),
                v -> apply.accept(values.stream().filter(n -> String.valueOf(n).equals(v)).findFirst().orElseThrow()));
    }

    /** The same, said as shown. */
    public Form numbers(String id, String label, String help, List<Integer> values, IntFunction<String> shown, int now,
                        IntConsumer apply) {
        return numbers(id, label, help, values, shown, shown, now, apply);
    }

    public Form slider(String id, String label, String help, Range r, double now, DoubleConsumer apply) {
        add(id, Kind.SLIDER, label, help, number(now), "", List.of(), r);
        setters.put(id, v -> {
            double d = parsed(v);
            if (!(d >= r.min() && d <= r.max())) throw Drawn.refused();
            double stepped = r.step() <= 0 ? d : r.min() + Math.round((d - r.min()) / r.step()) * r.step();
            apply.accept(Math.min(r.max(), Math.round(stepped * 1e6) / 1e6));
        });
        return this;
    }

    public Form field(String id, String label, String help, String now, String placeholder, Consumer<String> apply) {
        return text(id, Kind.FIELD, label, help, now, placeholder, FIELD_MAX, apply);
    }

    /** A secret: its value never goes to a window. */
    public Form secret(String id, String label, String help, String placeholder, boolean held, Consumer<String> apply) {
        return text(id, Kind.SECRET, label, help, held ? app.unichat.api.SettingsPages.HELD : "", placeholder, FIELD_MAX, apply);
    }

    public Form area(String id, String label, String help, String now, String placeholder, Consumer<String> apply) {
        return text(id, Kind.AREA, label, help, now, placeholder, AREA_MAX, apply);
    }

    private Form text(String id, Kind kind, String label, String help, String now, String placeholder, int max, Consumer<String> apply) {
        add(id, kind, label, help, now, placeholder, List.of(), Range.NONE);
        setters.put(id, v -> {
            if (v.length() > max) throw Drawn.refused();
            apply.accept(v);
        });
        return this;
    }

    public Form button(String id, String label, Tone tone, Supplier<CompletableFuture<String>> run) {
        add(id, Kind.BUTTON, label, "", "", "", List.of(), Range.NONE);
        last(i -> with(i, tone));
        pressers.put(id, option -> {
            if (!option.isEmpty()) throw Drawn.refused();
            return run.get();
        });
        return this;
    }

    public Form menu(String id, String label, List<Option> options, Function<String, CompletableFuture<String>> run) {
        add(id, Kind.MENU, label, "", "", "", options, Range.NONE);
        pressers.put(id, option -> {
            if (options.stream().noneMatch(o -> o.id().equals(option))) throw Drawn.refused();
            return run.apply(option);
        });
        return this;
    }

    /**
     * A folder, shown as {@code shown}: a window on this disk ({@code onThisDisk}) sends the absolute path of an existing
     * folder it chose (anything else is refused, a network one before it is ever reached, and the folder is taken as its
     * real path); any window presses it with "browse" for the core's own picker, the only way for one elsewhere.
     */
    public Form folder(String id, String label, String help, String shown, boolean onThisDisk, Consumer<Path> apply,
                       Supplier<CompletableFuture<String>> browse) {
        add(id, Kind.FOLDER, label, help, shown, "", List.of(new Option(BROWSE, I18n.t("chatOptions.changeFolder"),
                I18n.t("chatOptions.changeFolder") + ": " + label, "")), Range.NONE);
        setters.put(id, v -> {
            if (!onThisDisk) throw Drawn.refused(); // its path names nothing here, and would say which folders exist
            apply.accept(existingFolder(v));
        });
        pressers.put(id, option -> {
            if (!BROWSE.equals(option)) throw Drawn.refused();
            return browse.get();
        });
        return this;
    }

    /**
     * Whether {@code v} names another computer's folder ({@code \\host\share}, {@code //host/share}): only looking at
     * one sends this computer's sign-in to that host (Windows' NTLM), so it is refused before.
     */
    static boolean network(String v) {
        return v.startsWith("\\\\") || v.startsWith("//") || v.startsWith("\\/") || v.startsWith("/\\");
    }

    /** The real path of {@code v}, when it names an existing folder of this computer by its whole path. */
    private static Path existingFolder(String v) {
        if (network(v)) throw Drawn.refused();
        try {
            Path p = Path.of(v);
            if (!p.isAbsolute() || !Files.isDirectory(p)) throw Drawn.refused();
            return p.toRealPath();
        } catch (java.nio.file.InvalidPathException | java.io.IOException e) {
            IllegalArgumentException refused = Drawn.refused();
            refused.initCause(e);
            throw refused;
        }
    }

    /** A line said with {@code tone}. */
    public Form text(String label, Tone tone) {
        return text(pageId + ".text" + texts++, label, "", tone);
    }

    /** A line of its own id, with {@code help} under it, said with {@code tone}. */
    public Form text(String id, String label, String help, Tone tone) {
        add(id, Kind.TEXT, label, help, "", "", List.of(), Range.NONE);
        last(i -> with(i, tone));
        return this;
    }

    /** Keys and what they do. */
    public Form keys(String keys, String does) {
        add(pageId + ".text" + texts++, Kind.KEYS, does, "", keys, "", List.of(), Range.NONE);
        return this;
    }

    /** An https address a window opens in the browser. */
    public Form link(String id, String label, String address) {
        // A window opens it as given: anything but a web address is only its words, and the page is drawn as ever.
        String web = app.unichat.support.Opening.webAddress(address).map(java.net.URI::toString).orElse("");
        add(id, web.isEmpty() ? Kind.TEXT : Kind.LINK, label, "", "", web, List.of(), Range.NONE);
        return this;
    }

    /** How far something has gone, from 0 to 1, or null while unknown. */
    public Form progress(String id, String label, @org.jspecify.annotations.Nullable Double fraction) {
        add(id, Kind.PROGRESS, label, "", fraction == null ? "" : number(fraction), "", List.of(), Range.NONE);
        return this;
    }

    /**
     * A recovery code ({@code code}) the window copies, saves as a text file or prints its own way; {@code file} is what
     * it saves and prints. Its options are those three, by id ({@code copy}, {@code save}, {@code print}), with their words.
     */
    public Form code(String id, String label, String help, String code, String file) {
        List<Option> actions = List.of(
                new Option("copy", I18n.t("settings.vault.code.copy"), I18n.t("settings.vault.code.copy"), ""),
                new Option("save", I18n.t("settings.vault.code.save"), I18n.t("settings.vault.code.fileName"), ""),
                new Option("print", I18n.t("settings.vault.code.print"), I18n.t("settings.vault.code.print"), ""));
        add(id, Kind.CODE, label, help, code, file, actions, Range.NONE);
        return this;
    }

    /** Initials on a colour. */
    public Form avatar(String id, String label, String initials, String color) {
        add(id, Kind.AVATAR, label, "", initials, color, List.of(), Range.NONE);
        return this;
    }

    /** The last item applies to the desktop window: its help says so. */
    public Form desktopOnly() {
        last(i -> {
            String said = I18n.t("settings.desktopOnly");
            return withHelp(i, i.help().isEmpty() ? said : i.help() + " " + said);
        });
        return this;
    }

    /** The last item is off: a window shows it, and can't set or press it. */
    public Form disabled() {
        last(i -> new Item(i.id(), i.kind(), i.label(), i.help(), i.value(), i.detail(), i.options(), i.range(), false,
                i.tone(), i.a11y()));
        return this;
    }

    /** The last item's name for a screen reader. */
    public Form a11y(String name) {
        last(i -> new Item(i.id(), i.kind(), i.label(), i.help(), i.value(), i.detail(), i.options(), i.range(), i.enabled(),
                i.tone(), name));
        return this;
    }

    /** The page as written. */
    public Drawn done() {
        flush();
        return new Drawn(new Page(pageId, title, back, List.copyOf(groups)), Map.copyOf(setters), Map.copyOf(pressers));
    }

    private void add(String id, Kind kind, String label, String help, String value, String detail, List<Option> options, Range r) {
        if (!open) group("");
        items.add(new Item(id, kind, label, help, value, detail, List.copyOf(options), r, true, Tone.PLAIN, label));
    }

    private void last(UnaryOperator<Item> change) {
        if (items.isEmpty()) throw new IllegalStateException("no item to change yet");
        items.set(items.size() - 1, change.apply(items.getLast()));
    }

    private void flush() {
        if (open) groups.add(new Group(groupTitle, groupHelp, false, List.copyOf(items)));
        items = new ArrayList<>();
        open = false;
    }

    private static Item with(Item i, Tone tone) {
        return new Item(i.id(), i.kind(), i.label(), i.help(), i.value(), i.detail(), i.options(), i.range(), i.enabled(), tone, i.a11y());
    }

    private static Item withHelp(Item i, String help) {
        return new Item(i.id(), i.kind(), i.label(), help, i.value(), i.detail(), i.options(), i.range(), i.enabled(), i.tone(), i.a11y());
    }

    /** {@code v} as a number; NaN (which no range takes) when it isn't one. */
    private static double parsed(String v) {
        try {
            return Double.parseDouble(v.strip());
        } catch (NumberFormatException e) {
            return Double.NaN;
        }
    }

    /** A number as a window reads it: whole ones without ".0". */
    static String number(double d) {
        return Double.isFinite(d) ? java.math.BigDecimal.valueOf(d).stripTrailingZeros().toPlainString() : "";
    }
}
