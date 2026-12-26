package app.unichat.service;

import app.unichat.model.Chat;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

/**
 * A server/group carries its channels along: archiving or muting it does the same to every chat inside it, while one
 * channel archived or muted leaves its server as it is. Muting and archiving are each their own (the person's rule,
 * 2026-12-17: they used to be one, and muting hid the chat).
 */
public final class SpaceRule {
    private SpaceRule() {}

    /** The chat and, for a server/group, every chat inside it (its joined channels, sub-groups included). */
    public static List<String> targets(ChatReader svc, String chatId) {
        Set<String> out = new LinkedHashSet<>();
        collect(svc, chatId, out);
        return new ArrayList<>(out);
    }

    private static void collect(ChatReader svc, String id, Set<String> out) {
        if (!out.add(id)) return;
        Chat c = svc.chat(id);
        if (c == null || !c.space()) return;
        for (String child : c.spaceChildren()) if (svc.chat(child) != null) collect(svc, child, out);
        for (Chat x : svc.chats()) if (x.spaceParents().contains(id)) collect(svc, x.id(), out);
    }

    /**
     * Chats that arrived inside a server/group that is {@code on} (archived, or muted): a channel the bridge created
     * after the server was archived or muted follows it, or it would count as unread while hidden inside its server, or
     * notify while its siblings don't. Only chats not in {@code knownBefore} (empty on the first sync: all), so a server
     * the user is bringing back isn't fought over.
     */
    public static List<String> toInherit(Set<String> knownBefore, List<Chat> now, Predicate<Chat> on) {
        // After every sync, and nearly always nothing arrived: nothing new is nothing to follow, with no map built.
        if (now.stream().allMatch(c -> knownBefore.contains(c.id()))) return List.of();
        Map<String, Chat> byId = new HashMap<>();
        Map<String, Set<String>> parents = new HashMap<>();
        for (Chat c : now) {
            byId.put(c.id(), c);
            parents.computeIfAbsent(c.id(), k -> new HashSet<>()).addAll(c.spaceParents());
            if (c.space()) for (String child : c.spaceChildren()) parents.computeIfAbsent(child, k -> new HashSet<>()).add(c.id());
        }
        List<String> out = new ArrayList<>();
        for (Chat c : now) {
            if (on.test(c) || knownBefore.contains(c.id())) continue;
            if (ancestorOn(c.id(), byId, parents, on, new HashSet<>())) out.add(c.id());
        }
        return out;
    }

    private static boolean ancestorOn(String id, Map<String, Chat> byId, Map<String, Set<String>> parents,
                                      Predicate<Chat> on, Set<String> seen) {
        for (String p : parents.getOrDefault(id, Set.of())) {
            if (!seen.add(p)) continue;
            Chat pc = byId.get(p);
            if (pc != null && on.test(pc)) return true;
            if (ancestorOn(p, byId, parents, on, seen)) return true;
        }
        return false;
    }
}
