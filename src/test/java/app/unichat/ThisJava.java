package app.unichat;

import app.unichat.support.Os;

import java.nio.file.Path;

/** The Java running the tests, for a test that starts another process of its own (a core, a child that ends). */
public final class ThisJava {
    private ThisJava() {}

    /** Its {@code java} program: {@code java.exe} on Windows. */
    public static String binary() {
        return Path.of(System.getProperty("java.home"), "bin", Os.windows() ? "java.exe" : "java").toString();
    }
}
