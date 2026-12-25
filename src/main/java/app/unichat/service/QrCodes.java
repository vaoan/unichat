package app.unichat.service;

import app.unichat.api.SignIns;
import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.WriterException;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** A bridge's QR data as modules, for any window to draw: the Java window as pixels, the web one as a grid. */
public final class QrCodes {
    private QrCodes() {}

    /** {@code data}'s QR code, one module per character, with a one-module margin. */
    public static SignIns.Qr modules(String data) {
        try {
            BitMatrix m = new QRCodeWriter().encode(data, BarcodeFormat.QR_CODE, 0, 0, Map.of(EncodeHintType.MARGIN, 1));
            List<String> rows = new ArrayList<>(m.getHeight());
            for (int y = 0; y < m.getHeight(); y++) {
                StringBuilder row = new StringBuilder(m.getWidth());
                for (int x = 0; x < m.getWidth(); x++) row.append(m.get(x, y) ? '1' : '0');
                rows.add(row.toString());
            }
            return new SignIns.Qr(m.getWidth(), rows);
        } catch (WriterException e) {
            throw new IllegalArgumentException("Bad QR data", e);
        }
    }
}
