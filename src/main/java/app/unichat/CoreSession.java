package app.unichat;

import app.unichat.api.SystemNotices;
import app.unichat.service.ChatService;
import app.unichat.service.Notices;
import app.unichat.service.Session;
import app.unichat.service.WindowStates;

import java.util.function.Function;

/**
 * A session signed in to, as the core runs it whatever runs the core (a core alone, or the app in one program): the
 * session itself ({@link SessionCore}) and what it tells the person with or without a window ({@link Notices}: each
 * message's notice and voice, the count; a session revoked elsewhere signs out here too).
 *
 * @param session the session running
 * @param notices its notices, to the windows that can show them or to the computer
 */
record CoreSession(SessionCore session, Notices notices) {
    /**
     * {@code svc}'s session running, its notices told to {@code system} (or a window), what it tells otherwise to
     * {@code computer}'s side made for it, and {@code afterLogout} once it signed out (from a window, or revoked).
     */
    static CoreSession start(ChatService svc, SystemNotices system, Function<Session, Session.Shown> computer, Runnable afterLogout) {
        SessionCore s = SessionCore.start(svc, computer);
        Notices n = new Notices(svc, WindowStates.shared(), WindowStates.shared().signals(), system, app.unichat.api.Core.preferences());
        s.afterLogout(afterLogout);
        n.start(() -> { var _ = s.logout(); }); // revoked elsewhere: signed out here too
        return new CoreSession(s, n);
    }

    /** Signed out: nothing more is told, and the count goes. */
    void signedOut() {
        notices.stop();
    }

    /** Unichat is ending, signed in still: nothing more is told, and the session stops. */
    void stop() {
        notices.stop();
        session.stop();
    }
}
