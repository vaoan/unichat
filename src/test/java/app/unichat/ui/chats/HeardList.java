package app.unichat.ui.chats;

import app.unichat.api.ChatList;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;

/** The window's list role with a test hearing each call first (its boundary with the core), every call then passed on as it is. */
final class HeardList {
    /** What the test does with a call before it reaches the real role. */
    @FunctionalInterface
    interface Before {
        void heard(Method m, Object[] args) throws InterruptedException, java.util.concurrent.ExecutionException; // a test waiting for a redraw it asked
    }

    private HeardList() {}

    static ChatList of(ChatList real, Before before) {
        return (ChatList) Proxy.newProxyInstance(ChatList.class.getClassLoader(), // NOPMD: UseProperClassLoader, the proxy is made where its interface was loaded
                new Class<?>[] {ChatList.class}, (proxy, m, args) -> {
                    before.heard(m, args == null ? new Object[0] : args);
                    try {
                        return m.invoke(real, args);
                    } catch (InvocationTargetException e) {
                        Throwable cause = e.getCause();
                        throw cause == null ? e : cause;
                    }
                });
    }
}
