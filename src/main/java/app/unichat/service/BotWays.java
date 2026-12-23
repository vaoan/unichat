package app.unichat.service;

import app.unichat.api.SignIns;
import org.jspecify.annotations.Nullable;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/**
 * Where a bot sign-in's secret comes from before the bot's chat (a cookie network's session, Discord's token): what is
 * offered, how the screen says it, and the bot's command made of it. A value from a page or a file is a stranger's: the
 * command refuses it rather than let it be a second command.
 */
interface BotWays {
    /** Looks for what can be offered; blocking, on the core's work. */
    void look();

    /** What the screen says while it looks; "" when there's nothing to look for. */
    String looking();

    /** The ways offered now; none leaves the bot's own way. */
    List<SignIns.Choice> choices();

    /** The screen offering {@code choices}. */
    SignIns.View view(List<SignIns.Choice> choices, String status, boolean busy, SignIns.@Nullable Embed embed);

    /** The window's own site, for what it gives. */
    SignIns.Embed embed();

    /** The values of something found already that {@code choiceId} names; null for none. */
    @Nullable Map<String, String> found(String choiceId);

    /** What the window's site gave, kept to what's asked. */
    Map<String, String> fromSite(Map<String, String> values);

    /** The values {@code file} holds, deleted if it was uploaded; IllegalArgumentException saying why when none. Blocking. */
    Map<String, String> read(Path file);

    /** The bot's command with {@code values}; IllegalArgumentException, never repeating them, when they can't go. */
    String command(Map<String, String> values);

    /** Signs in with the Chrome on this computer; {@code then} hears the values. */
    void chrome(CookieSources.ChromeDone then);

    /** Chrome, if open, closes now. */
    void stopChrome();

    /** The person left: nothing gives values after this. */
    void cancel();
}
