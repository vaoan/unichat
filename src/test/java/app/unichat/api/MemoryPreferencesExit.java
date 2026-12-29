package app.unichat.api;

/** A process that asks a {@link MemoryPreferences} without a folder for its own, then ends ({@code MemoryPreferencesTest}). */
final class MemoryPreferencesExit {
    private MemoryPreferencesExit() {}

    public static void main(String[] args) {
        System.out.println(new MemoryPreferences().dir());
    }
}
