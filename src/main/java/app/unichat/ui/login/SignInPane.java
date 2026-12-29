package app.unichat.ui.login;

import app.unichat.ui.LetGo;
import app.unichat.api.SettingsPages;
import app.unichat.api.SignIns;
import app.unichat.support.Errors;
import app.unichat.ui.Icons;
import app.unichat.ui.Labels;
import app.unichat.ui.Showing;
import app.unichat.ui.settings.PageView;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;
import org.jspecify.annotations.Nullable;

import java.io.File;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

/**
 * Signing in to a network, as this window draws the core's sign-in ({@link SignIns}): each screen the core says, drawn
 * again on each change, and what the person did told back. Every text, choice and check is the core's; the window only
 * opens what it alone can (a chat, a file chooser, a site signed in to inside it).
 */
public final class SignInPane extends StackPane {
    /** The property a choice's node holds its id in. */
    static final String CHOICE = "sign-in-choice";
    /** The key a part's focus is kept by across redraws. */
    static final String FIELD = "sign-in-field";
    private static final String BACK = "sign-in-back";
    private static final String SUBMIT = "sign-in-submit";

    // Where each part of a screen is, in order; a part kept from the screen before stays where it is (a field typed in
    // keeps its focus and what is typed).
    private static final int HEAD = 0;
    private static final int STEP = 1;
    private static final int HEADING = 2;
    private static final int LINES = 3;
    private static final int NOTE = 4;
    private static final int SHOWN = 5;
    private static final int KEYS = 6;
    private static final int FIELDS = 7;
    private static final int PROBLEM = 8;
    private static final int REFUSED = 9;
    private static final int STATUS = 10;
    private static final int CHOICES = 11;
    private static final int PARTS = 12;

    private final SignIns signIns;
    private final Consumer<String> openChat;
    private final Consumer<SignIns.Embed> openEmbed;
    private final Runnable ended;
    private final VBox body = new VBox(10);
    private final Map<String, Node> inputs = new LinkedHashMap<>();
    private final Label refused = Labels.help("");
    private SignIns.View shown = SignIns.View.NONE;
    private @Nullable PageView keys;
    private @Nullable Node form;
    private @Nullable Button submit;
    private final app.unichat.ui.FxCoalescer redraw = new app.unichat.ui.FxCoalescer(this::refresh);
    /** Whether the person opened "More options": a redraw keeps it so. */
    private boolean moreOpen;
    /** The ask the site was last opened for ({@code Embed.asked}): opened again only for a new one. */
    private int openedAsk;
    private @Nullable Node focusWhenShown;

    /**
     * @param openChat  opens the chat a choice goes on in (the bot's)
     * @param openEmbed opens the site the core asks this window to sign in to inside itself; what it shows goes to
     *                  {@link SignIns#seen}
     * @param ended     the core's sign-in ended (done, left, or gone on in a chat): the window shows what it shows now
     */
    public SignInPane(SignIns signIns, Consumer<String> openChat, Consumer<SignIns.Embed> openEmbed, Runnable ended) {
        this.signIns = signIns;
        this.openChat = openChat;
        this.openEmbed = openEmbed;
        this.ended = ended;
        getStyleClass().add("bridge-login");
        refused.getStyleClass().setAll("label", "login-error");
        refused.setWrapText(true);
        for (int i = 0; i < PARTS; i++) body.getChildren().add(none());
        body.getChildren().set(REFUSED, refused);
        ScrollPane scroll = new ScrollPane(body);
        scroll.setFitToWidth(true);
        scroll.setMaxSize(Double.MAX_VALUE, Double.MAX_VALUE);
        scroll.getStyleClass().add("login-scroll");
        setAlignment(Pos.TOP_LEFT);
        getChildren().setAll(scroll);
        var _ = Showing.whileShowing(this, () -> {
            signIns.onChanged(redraw::request); // one redraw for changes heard together, counted for the tests' waits
            refresh();
            Platform.runLater(this::focusAsked); // after the window's own first focus
        }, () -> LetGo.quietly("The sign-in", () -> signIns.onChanged(null))); // its window may end after its core
        refresh();
    }

    /** The screen shown now. */
    public SignIns.View shown() { return shown; }

    /** Asks the core what to draw and draws it. FX thread. */
    public void refresh() {
        draw(signIns.view());
    }

    private void draw(SignIns.View v) {
        SignIns.View was = shown;
        shown = v;
        if (v.screen() == SignIns.Screen.NONE) {
            ended.run();
            return;
        }
        String focused = focusedKey();
        refused.setText("");
        put(HEAD, head(v));
        put(STEP, v.step().isEmpty() ? null : Labels.help(v.step()));
        put(HEADING, v.heading().isEmpty() ? null : SignInParts.heading(v.heading()));
        put(LINES, v.lines().isEmpty() ? null : SignInParts.lines(v.lines()));
        put(NOTE, v.note().isEmpty() ? null : Labels.help(v.note()));
        SignIns.Shown s = v.shown();
        // The same thing shown stays: a picture isn't read again, a focused Copy keeps its focus.
        put(SHOWN, s == null ? null : s.equals(was.shown()) ? body.getChildren().get(SHOWN) : SignInParts.shown(s));
        put(KEYS, keys(v, was));
        boolean sameForm = sameForm(was, v);
        put(FIELDS, fields(v, sameForm));
        put(PROBLEM, v.problem().isEmpty() ? null : problem(v.problem()));
        put(STATUS, v.status().isEmpty() ? null : SignInParts.status(v.status(), v.busy()));
        if (v.screen() != was.screen()) moreOpen = false; // another screen's options start closed
        put(CHOICES, v.choices().isEmpty() ? null : SignInParts.choices(v.choices(), v.busy(), this::choose, moreOpen, open -> moreOpen = open));
        focus(was, v, sameForm, focused);
        openEmbed(v);
    }

    /** Puts {@code part} in its place, none for null; one already there stays. */
    private void put(int at, @Nullable Node part) {
        Node now = part == null ? none() : part;
        if (body.getChildren().get(at) != now) body.getChildren().set(at, now);
    }

    private static Node none() {
        Region r = new Region();
        r.setManaged(false);
        r.setVisible(false);
        return r;
    }

    private static Node problem(String text) {
        Label problem = Labels.help(text);
        problem.getStyleClass().setAll("label", "login-error");
        problem.setAccessibleRole(javafx.scene.AccessibleRole.TEXT);
        return problem;
    }

    private Node head(SignIns.View v) {
        Label title = new Label(v.title());
        title.getStyleClass().add("sheet-title");
        title.setWrapText(true);
        HBox head = new HBox(6);
        String back = v.back();
        if (back != null) {
            Button b = Icons.iconButton(Icons.BACK, back, () -> act(signIns::back));
            b.getProperties().put(FIELD, BACK);
            head.getChildren().add(b);
        }
        Region grow = new Region();
        HBox.setHgrow(grow, Priority.ALWAYS);
        head.getChildren().addAll(title, grow);
        head.setAlignment(Pos.CENTER_LEFT);
        return head;
    }

    /** Telegram's own keys, drawn as the Networks page draws them; the same view kept while they stay. */
    private @Nullable Node keys(SignIns.View v, SignIns.View was) {
        if (v.keys() == null) {
            keys = null;
            return null;
        }
        PageView now = keys;
        if (now != null && was.screen() == v.screen()) {
            now.refresh();
            return now;
        }
        PageView fresh = new PageView(new KeysSource(), null);
        keys = fresh;
        return fresh;
    }

    /** The fields and their submit button; the same ones kept while the form stays (what is typed stays). */
    private @Nullable Node fields(SignIns.View v, boolean sameForm) {
        Node kept = form;
        Button send = submit;
        if (sameForm && kept != null && send != null) {
            send.setText(v.submit());
            send.setDisable(v.busy());
            return kept;
        }
        inputs.clear();
        form = null;
        submit = null;
        if (v.fields().isEmpty()) return null;
        VBox box = new VBox(8);
        for (SignIns.Field f : v.fields()) {
            Label label = new Label(f.label());
            label.getStyleClass().add("settings-label");
            label.setWrapText(true);
            label.setMaxWidth(Double.MAX_VALUE); // the form's width, never its own: Linux cut a short one at 160 % (SignInParts.card)
            Node input = SignInParts.input(f);
            input.getProperties().put(FIELD, "field:" + f.id());
            label.setLabelFor(input);
            inputs.put(f.id(), input);
            box.getChildren().addAll(label, input);
            if (!f.help().isEmpty()) box.getChildren().add(Labels.help(f.help()));
        }
        Button b = new Button(v.submit());
        b.getStyleClass().add("primary-button");
        b.setDefaultButton(true);
        b.setDisable(v.busy());
        b.getProperties().put(FIELD, SUBMIT);
        b.setOnAction(e -> {
            Map<String, String> values = new LinkedHashMap<>();
            inputs.forEach((id, input) -> values.put(id, SignInParts.value(input)));
            act(() -> signIns.submit(values));
        });
        box.getChildren().add(b);
        form = box;
        submit = b;
        return box;
    }

    private void choose(SignIns.Choice c) {
        if (c.look() == SignIns.Look.FILE) {
            FileChooser fc = new FileChooser();
            fc.setTitle(c.title());
            File f = fc.showOpenDialog(getScene() == null ? null : getScene().getWindow());
            if (f != null) act(() -> signIns.useCookieFile(f.toPath()));
            return;
        }
        act(() -> signIns.choose(c.id()));
        if (!c.chat().isEmpty()) openChat.accept(c.chat());
    }

    /** The site the core asks for, opened once for each time the person asked for it ({@code Embed.asked}). */
    private void openEmbed(SignIns.View v) {
        SignIns.Embed embed = v.embed();
        if (embed == null || embed.asked() == openedAsk) return;
        openedAsk = embed.asked();
        openEmbed.accept(embed);
    }

    /** What the person did, told to the core; what it refused is said under the screen. */
    private void act(Runnable r) {
        try {
            r.run();
        } catch (RuntimeException e) {
            refused.setText(Errors.shown(e));
        }
    }

    /** Whether {@code v} asks for the same fields as {@code was} on the same screen and step: what is typed stays. */
    private static boolean sameForm(SignIns.View was, SignIns.View v) {
        return was.screen() == v.screen() && was.step().equals(v.step()) && ids(was).equals(ids(v));
    }

    private static List<String> ids(SignIns.View v) {
        return v.fields().stream().map(SignIns.Field::id).toList();
    }

    /**
     * Where the focus goes: the field a problem is newly about, else the first field of a new form; else where it was
     * (the same field, choice or button, drawn again or kept).
     */
    private void focus(SignIns.View was, SignIns.View v, boolean sameForm, @Nullable String focused) {
        boolean newProblem = !Objects.equals(was.problemField(), v.problemField()) || !was.problem().equals(v.problem());
        String problemField = v.problemField();
        Node at = null;
        if (problemField != null && (newProblem || !sameForm)) at = inputs.get(problemField);
        if (at == null && !sameForm && !v.fields().isEmpty()) at = inputs.get(v.fields().getFirst().id());
        if (at == null && focused != null) at = byKey(focused); // drawn again, or kept where it was
        if (at == null) return;
        javafx.stage.Window w = getScene() == null ? null : getScene().getWindow();
        if (w == null || !w.isShowing()) focusWhenShown = at; // a window not shown yet gives its first focus itself
        else if (!at.isFocused()) at.requestFocus();
    }

    private void focusAsked() {
        Node at = focusWhenShown;
        focusWhenShown = null;
        if (at != null && at.getScene() == getScene()) at.requestFocus();
    }

    private @Nullable String focusedKey() {
        Node n = getScene() == null ? null : getScene().getFocusOwner();
        while (n != null && n != this) {
            Object field = n.getProperties().get(FIELD);
            if (field instanceof String f) return f;
            Object choice = n.getProperties().get(CHOICE);
            if (choice instanceof String c) return "choice:" + c;
            n = n.getParent();
        }
        return null;
    }

    private @Nullable Node byKey(String key) {
        for (Node n : lookupAll("*")) {
            if (key.equals(n.getProperties().get(FIELD)) || key.equals("choice:" + n.getProperties().get(CHOICE))) return n;
        }
        return null;
    }

    /** The view's keys as a page of one group, set and pressed through the sign-in. */
    private final class KeysSource implements PageView.Source {
        @Override
        public SettingsPages.Page page() {
            SettingsPages.Group group = shown.keys();
            return new SettingsPages.Page(SignIns.PAGE, "", "", group == null ? List.of() : List.of(group));
        }

        @Override public void back() { /* a group in a sign-in has no back of its own: the sign-in has */ }

        @Override public void set(String itemId, String value) { signIns.set(itemId, value); }

        @Override public CompletableFuture<String> press(String itemId, String option) { return signIns.press(itemId, option); }
    }
}
