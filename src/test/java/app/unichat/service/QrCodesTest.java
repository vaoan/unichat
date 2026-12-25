package app.unichat.service;

import app.unichat.api.SignIns;
import com.google.zxing.BinaryBitmap;
import com.google.zxing.RGBLuminanceSource;
import com.google.zxing.common.HybridBinarizer;
import com.google.zxing.qrcode.QRCodeReader;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A bridge's QR as modules, which any window draws as it likes. */
class QrCodesTest {
    @Test
    void theModulesDecodeBackToTheBridgesData() throws Exception {
        String data = "2@abc";
        SignIns.Qr qr = QrCodes.modules(data);
        assertEquals(qr.size(), qr.rows().size());
        for (String row : qr.rows()) {
            assertEquals(qr.size(), row.length());
            assertTrue(row.matches("[01]+"), row);
        }
        int scale = 8;
        int w = qr.size() * scale;
        int[] px = new int[w * w];
        for (int y = 0; y < w; y++) {
            for (int x = 0; x < w; x++) px[y * w + x] = qr.rows().get(y / scale).charAt(x / scale) == '1' ? 0xFF000000 : 0xFFFFFFFF;
        }
        RGBLuminanceSource src = new RGBLuminanceSource(w, w, px);
        assertEquals(data, new QRCodeReader().decode(new BinaryBitmap(new HybridBinarizer(src))).getText());
        assertEquals("0".repeat(qr.size()), qr.rows().get(0), "a one-module margin");
    }
}
