package app.unichat.autosave;

import app.unichat.model.KeptLine;

import app.unichat.model.SavedText;

import app.unichat.model.Chat;
import app.unichat.support.Hashes;
import app.unichat.support.PathParts;
import app.unichat.support.SafeFile;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;
import java.util.stream.Stream;

/**
 * What chats said, kept to read what was deleted later. Each computer appends only to its own files ({@link #HERE}:
 * one per chat and month, a JSON line per version of a message), never anyone else's, so the cloud never sees two
 * writers of one file; the files of the person's other computers sit beside them, one folder each (the cloud brings
 * them). Reading merges them all: each message's distinct texts, oldest seen first. Only the texts thread calls it.
 */
final class TextLog {
    /** This computer's own folder; the others are named after their machine. */
    static final String HERE = "here";
    /**
     * Beside the folders, never in one the cloud takes: by chat (its room id, this server's), the text id its files
     * were last moved to ({@link #moveTo}).
     */
    static final String MOVED = "moved.json";
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final DateTimeFormatter MONTH = DateTimeFormatter.ofPattern("yyyy-MM", Locale.ROOT).withZone(ZoneOffset.UTC);

    private final Path dir;
    private final Supplier<Instant> clock;
    /** By chat key, what this computer wrote already ({@link #version}): read from its files once. */
    private final Map<String, Set<String>> written = new HashMap<>();
    /** {@link #MOVED} as read once; null until then. */
    private @Nullable Map<String, String> movedTo;

    TextLog(Path dir, Supplier<Instant> clock) {
        this.dir = dir;
        this.clock = clock;
    }

    /**
     * A chat's name in the files, from its texts' id ({@link #textId}): the same on every computer and server, and
     * nothing of who it is in the names of the account's files (what they hold says it). Twelve hex digits leave a
     * clash between two of a person's chats out of reach.
     */
    static String key(String textId) {
        return Hashes.sha256(textId).substring(0, 12);
    }

    /** The id {@code chat}'s texts are kept under: its portable key ({@link Chat#textKey}), its room id until that's known. */
    static String textId(Chat chat) {
        String k = chat.textKey();
        return k == null ? chat.id() : k;
    }

    /**
     * Moves this computer's files of {@code chatId} to {@code textId}: those under its room id, and those under the text
     * id they last went to if that's another one now (a receiver the bridge said later). Remembered across restarts;
     * whether any moved.
     */
    boolean moveTo(String chatId, String textId) throws IOException {
        Map<String, String> moved = moved();
        String before = moved.get(chatId);
        boolean any = rekey(chatId, textId);
        if (before != null && !before.equals(textId)) any |= rekey(before, textId);
        if (!textId.equals(before)) {
            Map<String, String> next = new HashMap<>(moved);
            next.put(chatId, textId);
            app.unichat.support.Folders.ownerOnly(dir); // room ids: this computer's only
            SafeFile.replace(Files.createDirectories(dir).resolve(MOVED), JSON.writeValueAsBytes(next), true);
            moved.put(chatId, textId); // only once it's on disk: a note that failed is written at the next try
        }
        return any;
    }

    private Map<String, String> moved() throws IOException {
        if (movedTo != null) return movedTo;
        Map<String, String> m = new HashMap<>();
        Path file = dir.resolve(MOVED);
        if (Files.isRegularFile(file)) {
            try {
                JsonNode root = JSON.readTree(file.toFile());
                root.properties().forEach(e -> { if (e.getValue().isTextual()) m.put(e.getKey(), e.getValue().asText()); });
            } catch (com.fasterxml.jackson.core.JacksonException e) {
                m.clear(); // a note that doesn't read is none: moving again finds nothing left to move, and writes it whole
            }
        }
        movedTo = m;
        return m;
    }

    /**
     * Moves this computer's files of {@code oldId} to {@code newId}'s, month by month (appended to one already there),
     * never another computer's: only the one that wrote a file rewrites it. Whether any moved.
     */
    boolean rekey(String oldId, String newId) throws IOException {
        String from = key(oldId);
        String to = key(newId);
        Path own = dir.resolve(HERE);
        if (from.equals(to) || !Files.isDirectory(own)) return false;
        List<Path> files;
        try (Stream<Path> s = Files.list(own)) {
            files = s.filter(f -> isOf(f, from) && Files.isRegularFile(f)).toList();
        }
        for (Path f : files) {
            Path target = own.resolve(to + PathParts.name(f).substring(from.length()));
            if (Files.exists(target)) appendNew(f, target);
            else Files.move(f, target, StandardCopyOption.ATOMIC_MOVE); // lesson-ok: atomic-move (a rename, never replaces: the month isn't there)
            Files.deleteIfExists(f);
        }
        written.remove(from);
        written.remove(to);
        return !files.isEmpty();
    }

    /**
     * Appends to {@code target} the lines of {@code from} it doesn't have: a move cut short after appending, before its
     * delete, appends nothing the next time.
     */
    private static void appendNew(Path from, Path target) throws IOException {
        Set<String> there = new HashSet<>(Files.readAllLines(target, StandardCharsets.UTF_8));
        StringBuilder lines = new StringBuilder();
        for (String line : Files.readAllLines(from, StandardCharsets.UTF_8)) {
            if (!line.isEmpty() && there.add(line)) lines.append(line).append('\n');
        }
        if (lines.isEmpty()) return;
        if (!endsALine(target)) lines.insert(0, '\n');
        Files.writeString(target, lines, StandardCharsets.UTF_8, StandardOpenOption.APPEND);
    }

    /** Whether {@code file} is one of {@code key}'s: "&lt;key&gt; &lt;month&gt;.jsonl". */
    private static boolean isOf(Path file, String key) {
        String name = PathParts.name(file);
        return name.startsWith(key + " ") && name.endsWith(".jsonl");
    }

    /** Appends what this computer hasn't written of {@code seen} (the chat's texts now); whether it wrote any. */
    boolean record(String textId, List<SavedText> seen) throws IOException {
        String key = key(textId);
        Set<String> known = known(key);
        StringBuilder lines = new StringBuilder();
        List<String> added = new ArrayList<>();
        for (SavedText t : seen) {
            String v = version(t);
            if (known.contains(v) || added.contains(v)) continue;
            lines.append(t.json()).append('\n');
            added.add(v);
        }
        if (added.isEmpty()) return false;
        app.unichat.support.Folders.ownerOnly(dir); // a copy of what chats said: no other account of the computer reads it
        Path own = Files.createDirectories(dir.resolve(HERE));
        Path file = own.resolve(key + " " + MONTH.format(clock.get()) + ".jsonl");
        // A write cut short (a full disk) left a line without its end: glued to it, the next entry was lost too.
        if (!endsALine(file)) lines.insert(0, '\n');
        Files.writeString(file, lines, StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        known.addAll(added); // only once on disk: a failed write is tried again with the next change
        return true;
    }

    /** Whether {@code file} is empty, missing, or ends with a line's end. */
    private static boolean endsALine(Path file) throws IOException {
        if (!Files.exists(file) || Files.size(file) == 0) return true;
        try (java.nio.channels.SeekableByteChannel c = Files.newByteChannel(file)) {
            java.nio.ByteBuffer last = java.nio.ByteBuffer.allocate(1);
            c.position(c.size() - 1).read(last);
            return last.get(0) == '\n';
        }
    }

    /** Every version of {@code messageId} kept by any computer, oldest seen first; empty: there's no copy. */
    List<SavedText> versions(String textId, String messageId) throws IOException {
        return merged(textId).stream().filter(t -> t.id().equals(messageId)).toList();
    }

    /** Everything kept of the chat by every computer: by when it was sent, each message's versions oldest seen first. */
    List<SavedText> merged(String textId) throws IOException {
        return lines(textId).stream().map(KeptLine::text).toList();
    }

    /**
     * {@link #merged}, each version with the computer that saw it first (its folder's name, null for this one's): one
     * seen at the same moment by two is this computer's.
     */
    List<KeptLine> lines(String textId) throws IOException {
        Map<String, KeptLine> first = new LinkedHashMap<>();
        for (KeptLine l : read(key(textId), false)) {
            first.merge(version(l.text()), l, (a, b) -> b.text().seen().isBefore(a.text().seen())
                    || (b.text().seen().equals(a.text().seen()) && b.machine() == null) ? b : a);
        }
        return first.values().stream().sorted(Comparator.comparing((KeptLine l) -> l.text().at()).thenComparing(l -> l.text().id())
                .thenComparing(l -> l.text().seen())).toList();
    }

    /** What this computer wrote of the chat with {@code key}. */
    private Set<String> known(String key) throws IOException {
        Set<String> k = written.get(key);
        if (k != null) return k;
        k = new HashSet<>();
        for (KeptLine l : read(key, true)) k.add(version(l.text()));
        written.put(key, k);
        return k;
    }

    /** One version: the message and what it said (a hash of it, so a long chat's texts aren't all kept in memory). */
    private static String version(SavedText t) {
        return t.id() + "\n" + Hashes.sha256(t.text());
    }

    /**
     * The entries of {@code key}'s files, this computer's only or every computer's, each with its folder's machine (null
     * for this one's); lines that aren't whole left out.
     */
    private List<KeptLine> read(String key, boolean ownOnly) throws IOException {
        List<KeptLine> out = new ArrayList<>();
        if (!Files.isDirectory(dir)) return out;
        List<Path> folders;
        try (Stream<Path> s = Files.list(dir)) {
            folders = s.filter(Files::isDirectory).filter(f -> !ownOnly || PathParts.name(f).equals(HERE)).toList();
        }
        for (Path folder : folders) {
            List<Path> files;
            try (Stream<Path> s = Files.list(folder)) {
                files = s.filter(f -> isOf(f, key) && Files.isRegularFile(f)).toList();
            }
            String machine = PathParts.name(folder).equals(HERE) ? null : PathParts.name(folder);
            for (Path f : files) {
                for (String line : Files.readAllLines(f, StandardCharsets.UTF_8)) {
                    SavedText t = SavedText.parse(line);
                    if (t != null) out.add(new KeptLine(t, machine));
                }
            }
        }
        return out;
    }
}
