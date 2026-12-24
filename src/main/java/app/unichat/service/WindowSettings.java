package app.unichat.service;

import app.unichat.api.SettingsPages;
import app.unichat.api.WindowState.Sheet;
import app.unichat.service.pages.Context;
import app.unichat.service.pages.Drawn;
import app.unichat.service.pages.PageMaker;
import app.unichat.service.pages.Step;
import app.unichat.service.pages.Steps;
import app.unichat.support.I18n;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * One window's {@link SettingsPages}: the page it shows is its place's ({@code Sheet(SETTINGS, …, page)}), the step it is
 * on is kept here for it, and everything it sends is checked against the page drawn again.
 */
final class WindowSettings implements SettingsPages {
    private final WindowViews views;
    private final String window;

    WindowSettings(WindowViews views, String window) {
        this.views = views;
        this.window = window;
    }

    @Override
    public List<Nav> nav() {
        String shown = shown().id();
        return views.book().listed().stream().map(m -> new Nav(m.id(), I18n.t(m.titleKey()), m.id().equals(shown))).toList();
    }

    @Override
    public Page page() { return drawn().page(); }

    @Override
    public void show(String pageId) {
        String id = pageId.isEmpty() ? views.book().listed().getFirst().id() : pageId; // "": the first, a gear needn't know which
        if (!views.book().knows(id)) throw new IllegalArgumentException(I18n.t("settings.refused"));
        steps().clear();
        views.states().of(window).showSheet(new Sheet(Sheet.Kind.SETTINGS, null, id)); // the page left is told (WindowViews.placed)
        views.settingsChanges().tell();
    }

    @Override
    public void back() {
        String id = shown().id();
        Step step = steps().step(id);
        if (step == null) {
            String to = shown().backTo();
            if (!to.isEmpty()) show(to); // a page reached from another goes back to it
            return;
        }
        step.back(steps(), id);
        views.settingsChanges().tell();
    }

    @Override
    public void set(String itemId, String value) {
        drawn().set(itemId, value);
        views.settingsChanges().tell();
    }

    @Override
    public CompletableFuture<String> press(String itemId, String option) {
        CompletableFuture<String> done = drawn().press(itemId, option); // one that shows another page moves as show does
        views.settingsChanges().tell();
        return done.whenComplete((v, e) -> views.settingsChanges().tell());
    }

    @Override
    public void onChanged(@Nullable Runnable listener) {
        views.settingsChanges().listen(window, listener);
        // Not listening (a Java window minimised, or closing) only stops the cloud: the page is left when the sheet
        // moves off it or the window goes, never here, so a sign-in waiting in the browser goes on while minimised.
        views.shows(window); // a tab on its chats hears no cloud
    }

    private PageMaker shown() {
        return views.book().page(views.states().of(window).place().sheet().page());
    }

    private Steps steps() { return views.steps(window); }

    private Drawn drawn() {
        views.shows(window);
        PageMaker page = shown();
        Context c = context();
        Step step = steps().step(page.id());
        return step != null ? step.draw(c) : page.draw(c);
    }

    private Context context() {
        return new Context(views.service(), window, views.states().of(window), text -> views.toasts().tell(window, text),
                views.session(), views.later(), views.clock(), steps(), views.settingsChanges()::tell,
                views.states().onThisDisk(window));
    }
}
