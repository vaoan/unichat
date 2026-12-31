package app.unichat.ui.timeline;

import app.unichat.Present;
import app.unichat.model.LinkPreview;
import app.unichat.model.Message;
import app.unichat.service.ScriptedChatService;
import app.unichat.ui.Covers;
import app.unichat.ui.FxWait;
import app.unichat.ui.Person;
import app.unichat.ui.PersonWindow;
import javafx.scene.Node;
import javafx.scene.control.Hyperlink;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The links a message draws to press, pressed with the pointer: a formatted message's, and a preview's title. */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class LinkPressUiTest {
    private static final String ANDRES = "!andres:demo";
    private static final String URL = "https://example.org/doc";

    private final ScriptedChatService svc = new ScriptedChatService();
    private @Nullable PersonWindow opened;

    @AfterEach
    void close() throws Exception {
        if (opened != null) opened.close();
    }

    /** The window on Andrés' chat, which has just received what {@code fill} writes. Gives it and that message. */
    private Message received(java.util.function.Consumer<Message> fill) throws InterruptedException {
        opened = PersonWindow.open(svc, ANDRES);
        String id = svc.receive(ANDRES, fill);
        return Rows.newest(Present.of(opened), ANDRES, x -> x.id().equals(id));
    }

    /** {@code m}'s link whose text is {@code text}, drawn. */
    private Node link(Message m, String text) throws InterruptedException {
        javafx.scene.control.ListCell<?> row = Rows.show(Present.of(opened), m);
        return Present.of(FxWait.<@Nullable Node, RuntimeException>fx(() -> row.lookupAll(".hyperlink").stream()
                .filter(n -> n instanceof Hyperlink h && text.equals(h.getText())).findFirst().orElse(null)));
    }

    /** {@code link} pressed as a person does: the browser is asked for {@link #URL}, once. */
    private void pressOpens(Node link) throws InterruptedException {
        PersonWindow w = Present.of(opened);
        Person.reachable(link);
        w.person.press(link);
        FxWait.until("the browser is asked", () -> !w.links.isEmpty());
        assertEquals(List.of(URL), w.links);
    }

    @Test
    @Covers("timeline/HtmlView.java:part.site")
    void aFormattedMessagesLinkOpensItsAddress() throws Exception {
        Message m = received(x -> {
            x.setBody("mira el documento");
            x.setHtml("mira <a href=\"" + URL + "\">el documento</a>");
        });
        pressOpens(link(m, "el documento"));
    }

    @Test
    @Covers("timeline/LinkPreviewCard.java:of.title")
    void aPreviewsTitleOpensItsAddress() throws Exception {
        Message m = received(x -> {
            x.setBody("hola");
            x.setLinkPreviews(List.of(new LinkPreview(URL, "Ejemplo", "Una nota", "Su texto", null, 0, 0, null, false)));
        });
        pressOpens(link(m, "Una nota"));
    }
}
