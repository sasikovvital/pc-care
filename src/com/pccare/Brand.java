package com.pccare;

import java.awt.*;
import java.awt.geom.Path2D;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;

/** Логотип PC Care: иконка окна, значок в боковом меню и основа для pc-care.ico. */
public final class Brand {
    private Brand() {}

    public static BufferedImage icon(int size) {
        BufferedImage img = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        float s = size;

        // тёмно-синяя скруглённая подложка
        float pad = s * 0.03f;
        RoundRectangle2D bg = new RoundRectangle2D.Float(pad, pad, s - 2 * pad, s - 2 * pad, s * 0.26f, s * 0.26f);
        g.setPaint(new GradientPaint(0, 0, new Color(0x1C355C), 0, s, new Color(0x0A1424)));
        g.fill(bg);

        // зелёный градиентный квадрат внутри
        float m = s * 0.14f, w = s - 2 * m;
        RoundRectangle2D in = new RoundRectangle2D.Float(m, m, w, w, s * 0.20f, s * 0.20f);
        g.setPaint(new GradientPaint(0, m, new Color(0x56E8B8), 0, s - m, new Color(0x0B8F63)));
        g.fill(in);

        // мягкий блик сверху
        g.setPaint(new GradientPaint(0, m, new Color(255, 255, 255, 85), 0, m + w * 0.5f, new Color(255, 255, 255, 0)));
        g.fill(new RoundRectangle2D.Float(m, m, w, w * 0.52f, s * 0.20f, s * 0.20f));

        // буквы PC (чуть ниже центра — сверху остаётся место для искры)
        String text = "PC";
        int fs = Math.max(4, Math.round(s * 0.38f));
        Font f = new Font("Segoe UI", Font.BOLD, fs);
        g.setFont(f);
        FontMetrics fm = g.getFontMetrics();
        while (fm.stringWidth(text) > w * 0.84f && fs > 4) {
            fs--;
            f = new Font("Segoe UI", Font.BOLD, fs);
            g.setFont(f);
            fm = g.getFontMetrics();
        }
        int tx = Math.round((s - fm.stringWidth(text)) / 2f);
        int ty = Math.round((s - fm.getHeight()) / 2f + fm.getAscent() + s * 0.035f);
        g.setColor(new Color(0, 0, 0, 70));
        g.drawString(text, tx, ty + Math.max(1, Math.round(s * 0.014f)));
        g.setColor(new Color(0x052A1E));
        g.drawString(text, tx, ty);

        // искра в правом верхнем углу зелёного квадрата
        if (size >= 24) {
            float cx = m + w * 0.88f, cy = m + w * 0.12f, r = w * 0.08f;
            Path2D star = new Path2D.Float();
            star.moveTo(cx, cy - r * 1.6f);
            star.quadTo(cx + r * 0.22f, cy - r * 0.22f, cx + r * 1.6f, cy);
            star.quadTo(cx + r * 0.22f, cy + r * 0.22f, cx, cy + r * 1.6f);
            star.quadTo(cx - r * 0.22f, cy + r * 0.22f, cx - r * 1.6f, cy);
            star.quadTo(cx - r * 0.22f, cy - r * 0.22f, cx, cy - r * 1.6f);
            star.closePath();
            g.setColor(new Color(255, 255, 255, 240));
            g.fill(star);
        }
        g.dispose();
        return img;
    }
}
