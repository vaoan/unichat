package app.unichat.desk;

import app.unichat.support.Formats;

import java.awt.image.BufferedImage;

/** The tray icon as drawn: the count in a corner, the ring of what's saving. Pure: an image in, a new one out. */
final class TrayIcons {
    private static final int BADGED_SIZE = 32;
    private static final int BADGE_HEIGHT = 20;

    private TrayIcons() {}

    /** The tray icon with a ring on its lower left corner, filled {@code f} (a quarter while unknown); NaN: as it is. */
    static BufferedImage withProgress(BufferedImage icon, double f) {
        if (Double.isNaN(f)) return icon;
        BufferedImage out = new BufferedImage(BADGED_SIZE, BADGED_SIZE, BufferedImage.TYPE_INT_ARGB);
        java.awt.Graphics2D g = out.createGraphics();
        g.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION, java.awt.RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g.drawImage(icon, 0, 0, BADGED_SIZE, BADGED_SIZE, null);
        int d = 14;
        int x = 1;
        int y = BADGED_SIZE - d - 1;
        g.setColor(new java.awt.Color(0, 0, 0, 150));
        g.fillOval(x - 1, y - 1, d + 2, d + 2);
        g.setStroke(new java.awt.BasicStroke(3f, java.awt.BasicStroke.CAP_ROUND, java.awt.BasicStroke.JOIN_ROUND));
        g.setColor(new java.awt.Color(255, 255, 255, 90));
        g.drawOval(x + 2, y + 2, d - 4, d - 4);
        g.setColor(new java.awt.Color(0x4F8CFF));
        g.drawArc(x + 2, y + 2, d - 4, d - 4, 90, f < 0 ? -90 : -(int) Math.round(360 * f));
        g.dispose();
        return out;
    }

    /** The tray icon with the count in a corner, as a Windows notification area shows it: no text fits beside it. */
    static BufferedImage withCount(BufferedImage icon, int count) {
        if (count <= 0) return icon;
        BufferedImage out = new BufferedImage(BADGED_SIZE, BADGED_SIZE, BufferedImage.TYPE_INT_ARGB);
        java.awt.Graphics2D g = out.createGraphics();
        g.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(java.awt.RenderingHints.KEY_TEXT_ANTIALIASING, java.awt.RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION, java.awt.RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g.drawImage(icon, 0, 0, BADGED_SIZE, BADGED_SIZE, null);
        String text = Formats.badge(count);
        g.setFont(new java.awt.Font(java.awt.Font.SANS_SERIF, java.awt.Font.BOLD, text.length() > 2 ? 15 : 19));
        java.awt.FontMetrics fm = g.getFontMetrics();
        int w = Math.max(BADGE_HEIGHT, fm.stringWidth(text) + 6);
        int x = BADGED_SIZE - w;
        int y = BADGED_SIZE - BADGE_HEIGHT;
        g.setColor(new java.awt.Color(0xD92D20));
        g.fillRoundRect(x, y, w, BADGE_HEIGHT, BADGE_HEIGHT, BADGE_HEIGHT);
        g.setColor(java.awt.Color.WHITE);
        g.drawString(text, x + (w - fm.stringWidth(text)) / 2, y + (BADGE_HEIGHT + fm.getAscent() - fm.getDescent()) / 2);
        g.dispose();
        return out;
    }
}
