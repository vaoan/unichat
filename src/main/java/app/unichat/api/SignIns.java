package app.unichat.api;

import java.util.List;

/** Signing in to a network, as each window sees it: the core runs every step and the window draws what it is told. */
public interface SignIns {
    /** What a field asks a window for: what to draw it as, and which keyboard. */
    enum Input { TEXT, PASSWORD, PHONE, CODE, EMAIL, CHOICE, LONG_TEXT }

    /** A QR code as modules, one string per row, {@code '1'} dark and {@code '0'} light, a one-module margin around. */
    record Qr(int size, List<String> rows) {
        public Qr {
            rows = List.copyOf(rows);
        }
    }
}
