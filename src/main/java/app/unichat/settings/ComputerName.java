package app.unichat.settings;

import app.unichat.api.VaultView;

import java.io.IOException;
import java.net.InetAddress;

/**
 * What this computer is called: the name the person gave it (the vault's list of computers, and the device Telegram
 * lists), else its hostname, else "Unichat". One plain line ({@link VaultView#label}).
 */
public final class ComputerName {
    /** Machine-only: the name the person gave this computer. */
    public static final String KEY = "cloud.computerName";

    private ComputerName() {}

    public static String get() {
        String chosen = Settings.get().getString(KEY);
        if (chosen != null && !chosen.isBlank()) return VaultView.label(chosen);
        String name = System.getenv("COMPUTERNAME");
        if (name == null || name.isBlank()) {
            try {
                name = InetAddress.getLocalHost().getHostName();
            } catch (IOException e) {
                name = null;
            }
        }
        if (name == null || name.isBlank()) return "Unichat";
        return VaultView.label(name.replaceFirst("(?i)\\.local$", ""));
    }
}
