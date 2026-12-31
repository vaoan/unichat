package app.unichat.ui;

import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.stage.PopupWindow;
import javafx.stage.Stage;
import javafx.stage.Window;

import java.util.List;

/**
 * {@code root} in a window of its own and a {@link Person} at it: what a test of one part of the window (a bar, a
 * viewer's owner, a sheet) presses on. Hidden (opacity 0) on the headless screen, 100 px down as {@link PersonWindow}
 * is; closed after the test, the person first.
 */
public final class PersonStage {
    public final Stage stage;
    public final Person person;

    private PersonStage(Stage stage, Person person) {
        this.stage = stage;
        this.person = person;
    }

    /** {@code root} shown {@code width} by {@code height}, laid out, and a person there. */
    public static PersonStage show(Parent root, double width, double height) throws InterruptedException {
        TimelineWindow.toolkit();
        Stage stage = FxWait.fx(() -> {
            Stage st = new Stage();
            st.setOpacity(0);
            st.setScene(new Scene(root, width, height));
            st.setX(0);
            st.setY(100);
            st.show();
            return st;
        });
        FxWait.settled();
        return new PersonStage(stage, new Person());
    }

    /** The person's checks first (what was thrown), then every popup and the window closed. */
    public void close() throws InterruptedException {
        closeAfter(person, stage, () -> { });
    }

    /**
     * {@code person}'s checks first, then, whatever they found, on the UI thread: every popup hidden, {@code also} (what
     * the window holds let go) and {@code stage} closed. The one way a test's window and hand end.
     */
    static void closeAfter(Person person, Stage stage, Runnable also) throws InterruptedException {
        try {
            person.close();
        } finally {
            FxWait.onFx(() -> {
                for (Window w : List.copyOf(Window.getWindows())) if (w instanceof PopupWindow p) p.hide();
                also.run();
                stage.close();
            });
        }
    }
}
