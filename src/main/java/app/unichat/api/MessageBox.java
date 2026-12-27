package app.unichat.api;

import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * One window's message box as the core runs it ({@link #view}): what it is doing (replying, editing) and what its banner
 * says, its placeholder, whether the microphone takes Send's place, and what each key does. A window draws it, again at
 * each {@link #onChanged}, keeps the text being written and tells the core what the person typed and pressed; the core
 * sends, edits, says typing and stops saying it, and says what went wrong as this window's toast. Every call names the
 * chat the box is about, so a call told late for a chat left never acts on the next one.
 */
public interface MessageBox {
    /** What the box is doing: writing a new message, answering one, or editing one of mine. */
    enum Mode { NONE, REPLY, EDIT }

    /**
     * A key's meaning in the box: {@code combo} is {@code Enter}, {@code Shift+Enter}, {@code Alt+Enter},
     * {@code Shortcut+Enter}, {@code Shortcut+B}, {@code Shortcut+U}, {@code Shortcut+Shift+X} or {@code Up}
     * ({@code Shortcut} is ⌘ on the Mac, Ctrl elsewhere); {@code action} is {@code send}, {@code newline},
     * {@code format:<TextFormat>} or {@code editLastWhenEmpty} (↑ in an empty box edits my last text). A combo not
     * listed is the box's own (a plain Enter with sending off breaks the line).
     */
    record Key(String combo, String action) {}

    /**
     * A way to attach ({@link #attach}): its id ({@code file}, {@code photo}, {@code document}, {@code moving},
     * {@code batch}, {@code photoBatch}, or {@code protected}, which opens {@link #protectSheet} instead of a file
     * chooser), its label and icon name ({@code attach}, {@code image}, {@code file}, {@code replay}, {@code upload},
     * {@code camera}, {@code shield}), the file chooser's title, its filter's label and extensions ({@code jpg}…; none:
     * any file), and whether several files can be chosen.
     */
    record Way(String id, String label, String icon, String title, String filterLabel, List<String> extensions, boolean many) {}

    /** A format the chat's network shows ({@link #format}): its id (a {@code TextFormat}), its label and its key ("" for none). */
    record Format(String id, String label, String combo) {}

    /** The box's text after a format, and what's selected in it. */
    record FormatEdit(String text, int from, int to) {}

    /** A protection level to choose: its id, label and what it costs and does. */
    record Level(String id, String label, String help) {}

    /**
     * Protecting a photo against AI before it goes: {@code refusal} when it can't now (this computer can't, or one is
     * already being protected; the window says it as a toast and shows nothing), else the sheet's title, intro, the
     * levels with the one chosen last, what the first time downloads ("" once it's there), its buttons, and the picture
     * chooser's filter.
     */
    record ProtectSheet(String refusal, String title, String intro, List<Level> levels, String chosen, String download,
                        String choose, String cancel, String filterLabel, List<String> extensions) {}

    /** The voice note being recorded, as its bar draws it: whether one is, how long and how loud (0 to 1) it is now. */
    record Voice(boolean recording, long ms, double level, boolean anySound) {}

    /** A line above the box while something takes a while (a voice note being prepared): its id and what it says. */
    record Status(String id, String text) {}

    /**
     * The box for {@code chatId} (null: no chat open): its {@code mode} and the banner's {@code bannerTitle} and
     * {@code bannerText} ("" with none), the {@code placeholder}, its name and help for a screen reader, whether the
     * microphone replaces Send while the box is empty ({@code micWhenEmpty}: this chat takes voice notes and nothing is
     * edited), its {@code keys}, the ways to {@code attach}, the {@code formats} the chat's network shows, whether a voice
     * note is being recorded (the window draws its bar where the box is, reading {@link #voice}), and the
     * {@code statuses} above the box.
     */
    record BoxView(@Nullable String chatId, Mode mode, String bannerTitle, String bannerText, String placeholder, String a11y,
                   String help, boolean micWhenEmpty, List<Key> keys, List<Way> attach, List<Format> formats, boolean recording,
                   List<Status> statuses) {}

    /** The box as it is now for {@code chatId} (null: none open). */
    BoxView view(@Nullable String chatId);

    /**
     * The person changed what's written in {@code chatId}'s box to {@code text}: typing is told to the chat (once, with
     * the setting on), and stops 4 s after the last change, when the box empties, when the message goes, or when the
     * window opens another chat. A draft put back in the box isn't typing: a window doesn't tell it.
     */
    void typed(String chatId, String text);

    /** The person stopped writing in {@code chatId}'s box without sending (the window goes): typing stops there. */
    void stopTyping(String chatId);

    /**
     * Sends {@code text} written in {@code chatId}'s box: the edit when editing (always, even unchanged: the network
     * then writes it as written), else a message answering the one replied to. The box leaves its mode; done once the
     * service has it. Nothing for blank text.
     */
    CompletableFuture<Void> send(String chatId, String text);

    /** The box answers {@code messageId} of {@code chatId} from now; one the chat doesn't have changes nothing. */
    void reply(String chatId, String messageId);

    /** Edits my message {@code messageId}: its text, for the box; "" when it can't be edited (nothing changes). */
    String edit(String chatId, String messageId);

    /**
     * ↑ in an empty box: edits my last text in {@code chatId}, if it is on the server; its text for the box, or null
     * when there's none to edit (the key then does what it always does).
     */
    @Nullable String editLast(String chatId);

    /** Leaves replying or editing; an edit's text leaves the box: whether the window empties it. */
    boolean cancelMode(String chatId);

    /** What a sticker or GIF sent now answers (the box leaves reply mode as a sent text would); null if none. */
    @Nullable String takeReply(String chatId);

    /**
     * Sends {@code files} to {@code chatId} the way {@code wayId} says (dropped ones go as they are, the first way):
     * one alone at once, several, or a batch way's, one by one through the session's uploads (the task bars show them),
     * the first answering the message replied to; in the chat's turn, behind texts waiting to be corrected. The box
     * leaves its mode. What fails is said as this window's toast.
     */
    CompletableFuture<Void> attach(String chatId, String wayId, List<java.nio.file.Path> files);

    /**
     * What pasting does with what was copied: {@code files} (they're sent as dropped), {@code image} (a picture alone:
     * {@link #pasteImage}) or {@code text} (the box pastes it). Files win (a file manager copies their names too); text
     * wins over a picture (an office program copies a picture of the text with it).
     */
    String paste(boolean files, boolean text, boolean image);

    /** A picture pasted in {@code chatId}'s box, as a PNG: kept with what's made for sending, and sent as a photo. */
    CompletableFuture<Void> pasteImage(String chatId, byte[] png);

    /**
     * {@code formatId} applied to {@code text} between {@code from} and {@code to}: its marks put around the selection,
     * or taken off when they're there; the same text when the chat doesn't show that format.
     */
    FormatEdit format(String chatId, String formatId, String text, int from, int to);

    /** The protected photo's sheet, as it is now. */
    ProtectSheet protectSheet();

    /**
     * Protects {@code picture} at {@code levelId} (remembered as the next one's start) in the core, then sends it to
     * {@code chatId} as a file; what fails is said as this window's toast.
     */
    CompletableFuture<Void> protect(String chatId, String levelId, java.nio.file.Path picture);

    /**
     * The window's box shows {@code chatId} now (null: none): typing told in another chat stops, a mode of another chat
     * is left, and a voice note recorded for another chat is discarded, said.
     */
    void opened(@Nullable String chatId);

    /**
     * Opens the microphone and records a voice note for {@code chatId} (opening it can wait for the system's question);
     * done once it records ({@link BoxView#recording}) or what failed was said.
     */
    CompletableFuture<Void> record(String chatId);

    /** The voice note as it is now, for its bar (a mic that gives pure silence for 2.5 s is given up, said). */
    Voice voice();

    /**
     * Sends the voice note recorded for {@code chatId}, answering the message replied to: one under 700 ms is dropped
     * (said); it's cleaned up first (a status line says so) and goes in the chat's turn. The box leaves its mode.
     */
    void sendVoice(String chatId);

    /** Throws the voice note away, leaving nothing behind. */
    void discardVoice();

    /** Hears that the view changed (ask {@link #view} again); null stops. */
    void onChanged(@Nullable Runnable listener);
}
