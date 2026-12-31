package app.unichat.ui.emoji;

import app.unichat.Present;
import app.unichat.api.Picks;
import app.unichat.model.MediaLibrary;
import app.unichat.service.MockChatService;
import app.unichat.ui.Covers;
import app.unichat.ui.FxWait;
import app.unichat.ui.Person;
import app.unichat.ui.PersonStage;
import javafx.scene.Node;
import javafx.scene.input.KeyCode;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;

import java.lang.reflect.InvocationTargetException;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The GIF tab's search, typed in and Enter pressed as a person does: the core is asked for what was typed. */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class GifGridPressUiTest {
    @TempDir Path dir;
    private @Nullable PersonStage shown;

    @AfterEach
    void close() throws Exception {
        if (shown != null) shown.close();
    }

    @Test
    @Covers("emoji/GifGrid.java:GifGrid.search.setOnAction")
    void enterInTheSearchAsksTheCoreForWhatWasTyped() throws Exception {
        MockChatService svc = new MockChatService();
        Picks real = TestPicks.of(svc, new MediaLibrary(dir.resolve("lib.json")));
        List<String> searched = new CopyOnWriteArrayList<>();
        Picks picks = (Picks) java.lang.reflect.Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[]{Picks.class}, // NOPMD: UseProperClassLoader, the proxy is made where its interface was loaded
                (p, m, args) -> {
                    if (m.getName().equals("searchGifs")) searched.add((String) args[0]);
                    try {
                        return m.invoke(real, args);
                    } catch (InvocationTargetException e) {
                        throw e.getCause();
                    }
                });
        GifGrid grid = FxWait.fx(() -> new GifGrid(svc, picks, () -> null, t -> { }));
        shown = PersonStage.show(grid, 400, 600);
        Person p = Present.of(shown).person;
        Node search = Present.of(FxWait.fx(() -> grid.lookup(".gif-search")));
        Person.reachable(search);
        p.press(search);
        p.type("gato");
        searched.clear(); // what typing asked as it went
        p.keys(KeyCode.ENTER);
        assertEquals(List.of("gato"), searched, "Enter asks again for what's typed");
    }
}
