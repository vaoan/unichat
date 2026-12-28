package app.unichat.service.picks;

import app.unichat.api.Picks;
import app.unichat.model.MediaLibrary;
import app.unichat.support.I18n;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/**
 * One window's emoji lists ({@link Picks#emojiSections}): what each mode starts with, how many, and the panel's recents
 * as they were when the tab was last shown, so nothing moves under the pointer.
 */
final class EmojiSections {
    /** The panel's recents: as many as two or three rows. */
    static final int RECENTS = 24;
    /** The reaction picker's first section: those reacted with most. */
    static final int FREQUENT = 18;

    private final Picks picks;
    private final Function<String, Picks.Emoji> said;
    /** The panel's recents as last shown. Guarded by this. */
    private List<String> shownRecents = List.of();

    /** {@code said}: an emoji with what a screen reader says of it. */
    EmojiSections(Picks picks, Function<String, Picks.Emoji> said) {
        this.picks = picks;
        this.said = said;
    }

    List<Picks.EmojiSection> of(Picks.EmojiMode mode, String query, boolean catchUp) {
        List<Picks.EmojiSection> out = new ArrayList<>();
        if (!query.isBlank()) {
            out.add(section("results", I18n.t("emoji.results"), picks.findEmoji(query), I18n.t("emoji.noResults")));
            return List.copyOf(out);
        }
        switch (mode) {
            case PANEL -> {
                // With none yet, it stays as a hint: favourites existed only behind a right-click nobody found.
                out.add(section("favorites", I18n.t("library.favorites"), urls(picks.favorites(MediaLibrary.Kind.EMOJI)),
                        I18n.t("emoji.favoritesHint")));
                out.add(section("recents", I18n.t("library.recents"), recents(catchUp), null));
            }
            case REACTIONS -> out.add(section("frequent", I18n.t("emoji.frequent"), picks.reactedMost(FREQUENT), null));
            case PLAIN -> { }
        }
        for (Picks.Group g : picks.groups()) out.add(section(g.title(), g.title(), g.emoji(), null));
        return List.copyOf(out);
    }

    private synchronized List<String> recents(boolean catchUp) {
        if (catchUp) {
            List<String> now = urls(picks.recents(MediaLibrary.Kind.EMOJI));
            shownRecents = List.copyOf(now.subList(0, Math.min(RECENTS, now.size())));
        }
        return shownRecents;
    }

    private Picks.EmojiSection section(String id, String title, List<String> emoji, @org.jspecify.annotations.Nullable String hint) {
        return new Picks.EmojiSection(id, title, emoji.stream().map(said).toList(), hint);
    }

    private static List<String> urls(List<MediaLibrary.Item> items) {
        return items.stream().map(MediaLibrary.Item::url).toList();
    }
}
