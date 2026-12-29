package app.unichat.api;

/**
 * A process that asks the core's preferences before any are set ({@link Core}'s own, in memory) for their folder, writes
 * in it as the core does (a photo's copy for sending, {@code QueueSending.protectedCopy}), then ends
 * ({@code MemoryPreferencesTest}).
 */
final class MemoryPreferencesExit {
    private MemoryPreferencesExit() {}

    public static void main(String[] args) throws java.io.IOException {
        java.nio.file.Path dir = Core.preferences().dir();
        java.nio.file.Path sending = java.nio.file.Files.createDirectories(dir.resolve("cache").resolve("sending").resolve("protected-1"));
        java.nio.file.Files.writeString(sending.resolve("foto.png"), "png");
        System.out.println(dir);
    }
}
