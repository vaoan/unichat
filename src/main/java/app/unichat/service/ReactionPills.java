package app.unichat.service;

import app.unichat.api.Timeline.Pill;
import app.unichat.model.Chat;
import app.unichat.model.Member;
import app.unichat.model.Message;
import app.unichat.support.I18n;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** The reactions under a message as every window shows them ({@link Pill}): who gave each, and whether you did. Pure, tested. */
final class ReactionPills {
    private ReactionPills() {}

    /** {@code m}'s reactions in {@code c}, {@code me} being the person's own id (null when unknown). */
    static List<Pill> of(Message m, Chat c, @Nullable String me) {
        List<Pill> out = new ArrayList<>();
        for (Map.Entry<String, Set<String>> r : m.reactions().entrySet()) {
            boolean mine = me != null && r.getValue().contains(me);
            String names = String.join(", ", r.getValue().stream().map(id -> nameOf(id, c, me)).toList());
            String who = Message.isCustomReaction(r.getKey()) ? m.reactionLabel(r.getKey()) + ": " + names : names;
            String a11y = I18n.t(mine ? "message.reactionMine" : "message.reactionOther", m.reactionLabel(r.getKey()), r.getValue().size());
            int count = r.getValue().size();
            out.add(new Pill(r.getKey(), count, count > 1 ? Integer.toString(count) : "", mine, who, a11y)); // one needs no number
        }
        return List.copyOf(out);
    }

    private static String nameOf(String userId, Chat c, @Nullable String me) {
        if (userId.equals(me)) return I18n.t("common.you");
        for (Member mem : c.members()) if (mem.id().equals(userId)) return mem.displayName();
        return userId;
    }
}
