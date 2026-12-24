package app.unichat.service.pages;

import app.unichat.api.WindowState;
import app.unichat.service.ChatService;
import app.unichat.service.Session;
import app.unichat.support.Later;
import org.jspecify.annotations.Nullable;

import java.time.Clock;
import java.util.function.Consumer;

/**
 * What a page is drawn with, for one window: the session's service and (null in the demo) the session, the window's id
 * and place, its toasts, the core's timers and clock, the window's steps, what tells every window to draw again,
 * and whether the window is on this disk (a path it names is this computer's).
 */
public record Context(ChatService svc, String window, WindowState place, Consumer<String> toast, @Nullable Session session,
                      Later later, Clock clock, Steps steps, Runnable changed, boolean onThisDisk) {}
