package app.unichat.ui.chats;

import app.unichat.api.MenuItem.Ask;
import app.unichat.ui.FxWait;
import javafx.application.Platform;
import javafx.scene.Group;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.TextField;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The question a menu item asks: an answer the core takes after it was closed closes nothing, and a refusal is read out. */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class AskSheetUiTest {
    private static final Ask NAME = new Ask("¿Cómo se llama?", "Nombre", "Trabajo", "Guardar", "Cancelar", false);

    /** The window's overlay, as {@code MainView} has it: one sheet at a time, and what it did. */
    private final Group overlay = new Group();
    private final List<String> did = new CopyOnWriteArrayList<>();
    private final AskSheet sheet = new AskSheet(n -> {
        overlay.getChildren().setAll(n);
        did.add("show");
    }, () -> {
        overlay.getChildren().clear();
        did.add("hide");
    }, said -> did.add("say " + said));

    @BeforeAll
    static void toolkit() throws Exception {
        try {
            CountDownLatch started = new CountDownLatch(1);
            Platform.startup(started::countDown);
            started.await();
        } catch (IllegalStateException alreadyRunning) {
            // another UI test started the toolkit
        }
        Platform.setImplicitExit(false);
    }

    private Node card() {
        return overlay.getChildren().getFirst().lookup(".ask-sheet");
    }

    private Button button(String text) {
        return card().lookupAll(".button").stream().map(Button.class::cast).filter(b -> text.equals(b.getText())).findFirst().orElseThrow();
    }

    @Test
    void anAnswerTakenAfterTheQuestionClosedClosesNothingElse() throws Exception {
        CompletableFuture<Void> late = new CompletableFuture<>();
        FxWait.onFx(() -> {
            var _ = new Scene(overlay);
            sheet.ask(NAME, text -> late, () -> { });
        });
        FxWait.onFx(() -> button("Guardar").fire());
        FxWait.onFx(() -> button("Cancelar").fire()); // closed while the core is slow
        Group other = new Group();
        FxWait.onFx(() -> overlay.getChildren().setAll(other)); // another sheet over the window now
        late.complete(null);
        FxWait.settled();
        FxWait.onFx(() -> { }); // the answer's own step has run
        assertEquals(List.of("show", "hide"), did, "only Cancel closed");
        assertEquals(List.of(other), FxWait.fx(() -> List.copyOf(overlay.getChildren())), "the other sheet stays");

        CompletableFuture<Void> refused = new CompletableFuture<>();
        FxWait.onFx(() -> sheet.ask(NAME, text -> refused, () -> { }));
        FxWait.onFx(() -> button("Guardar").fire());
        FxWait.onFx(() -> button("Cancelar").fire());
        refused.completeExceptionally(new IllegalStateException("Sin conexión"));
        FxWait.until("the refusal is said", () -> did.contains("say Sin conexión"));
    }

    @Test
    void aRefusalIsReadWhereTheFocusIs() throws Exception {
        CompletableFuture<Void> refused = new CompletableFuture<>();
        FxWait.onFx(() -> {
            var _ = new Scene(overlay);
            sheet.ask(NAME, text -> refused, () -> { });
        });
        FxWait.onFx(() -> button("Guardar").fire());
        refused.completeExceptionally(new IllegalArgumentException("Escribe el nombre de la carpeta."));
        FxWait.until("the field says why", () -> "Escribe el nombre de la carpeta.".equals(((TextField) card().lookup(".text-field")).getAccessibleHelp()));

        Ask yesNo = new Ask("¿Borrar «Trabajo»?", null, "", "Borrar", "Cancelar", true);
        CompletableFuture<Void> no = new CompletableFuture<>();
        FxWait.onFx(() -> sheet.ask(yesNo, text -> no, () -> { }));
        FxWait.onFx(() -> button("Borrar").fire());
        no.completeExceptionally(new IllegalStateException("Ya no está."));
        FxWait.until("Cancel says the question and why", () -> "¿Borrar «Trabajo»? Ya no está.".equals(button("Cancelar").getAccessibleHelp()));
    }
}
