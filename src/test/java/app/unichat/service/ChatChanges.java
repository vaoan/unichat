package app.unichat.service;

import app.unichat.Present;
import app.unichat.model.Chat;

import java.util.function.Consumer;

/** For tests: what the network changed in a demo chat (what it accepts, its name), announced as a sync announces it. */
public final class ChatChanges {
    private ChatChanges() {}

    public static void change(MockChatService svc, String chatId, Consumer<Chat> change) {
        change.accept(Present.of(svc.chat(chatId)));
        svc.fireChats();
    }

    /** The demo Discord server gone, as on a fresh Discord login (the bridge brings no server by itself). */
    public static void dropDemoServer(MockChatService svc) {
        for (String id : java.util.List.of("!server:demo", "!srv-general:demo", "!srv-memes:demo")) {
            var _ = svc.leaveChat(id);
        }
    }
}
