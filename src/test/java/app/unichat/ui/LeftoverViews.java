package app.unichat.ui;

import javafx.collections.ListChangeListener;
import javafx.scene.Scene;
import javafx.stage.Window;
import org.junit.jupiter.api.extension.AfterEachCallback;
import org.junit.jupiter.api.extension.BeforeEachCallback;
import org.junit.jupiter.api.extension.ExtensionContext;

import java.lang.ref.WeakReference;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * After every test (registered for all, `META-INF/services`): the Java window's view of each window the test showed is
 * let go ({@link MainView#dispose}), as the app does when it closes one. Tests closed their stage and left the view:
 * what it had told the core and the app (listeners, timers) kept every window of the run, ~113 by class 140, until the
 * heap and the threads ran out.
 */
public final class LeftoverViews implements BeforeEachCallback, AfterEachCallback {
    /**
     * The windows shown since the test began, held weakly: a test that waits for its closed window to be collected
     * (`ThemeSceneUiTest`) timed out while this list held it. One collected has no view left to let go. FX thread.
     */
    private static final List<WeakReference<Window>> SHOWN = new CopyOnWriteArrayList<>();
    private static final ListChangeListener<Window> HEARD = c -> {
        while (c.next()) c.getAddedSubList().forEach(w -> SHOWN.add(new WeakReference<>(w)));
    };
    private static boolean listening;

    @Override
    public void beforeEach(ExtensionContext context) throws Exception {
        var _ = LeftoverWindows.onFx(() -> {
            if (!listening) Window.getWindows().addListener(HEARD);
            listening = true;
            SHOWN.clear();
            return true;
        });
    }

    @Override
    public void afterEach(ExtensionContext context) throws Exception {
        var _ = LeftoverWindows.onFx(() -> {
            SHOWN.forEach(ref -> {
                Window w = ref.get();
                if (w != null) disposeView(w);
            });
            SHOWN.clear();
            return true;
        });
    }

    /** Lets {@code w}'s view go if it's the Java window's; once is enough, and again does nothing. FX thread. */
    static void disposeView(Window w) {
        Scene s = w.getScene();
        if (s != null && s.getRoot() instanceof MainView v) v.dispose();
    }
}
