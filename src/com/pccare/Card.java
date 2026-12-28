package com.pccare;

import javax.swing.BorderFactory;
import javax.swing.JPanel;
import java.awt.Color;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.LayoutManager;

/** Панель-карточка со скруглёнными углами, фоном и тонкой рамкой. */
@SuppressWarnings({"serial", "this-escape"})
public class Card extends JPanel {
    private Color bg;
    private Color border;
    private int radius;

    public Card(LayoutManager lm, int pad, Color bg, Color border, int radius) {
        super(lm);
        this.bg = bg;
        this.border = border;
        this.radius = radius;
        setOpaque(false);
        if (pad > 0) setBorder(BorderFactory.createEmptyBorder(pad, pad, pad, pad));
    }

    public Card(LayoutManager lm) {
        this(lm, 14, Theme.SURFACE, Theme.BORDER_SOFT, 16);
    }

    public static Card padded(LayoutManager lm, int pad) {
        return new Card(lm, pad, Theme.SURFACE, Theme.BORDER_SOFT, 16);
    }

    public static Card flat(LayoutManager lm, int pad) {
        return new Card(lm, pad, Theme.BG_ELEV, Theme.BORDER_SOFT, 12);
    }

    public void setCardColors(Color bg, Color border) {
        this.bg = bg;
        this.border = border;
        repaint();
    }

    public void setCardRadius(int radius) {
        this.radius = radius;
        repaint();
    }

    @Override
    protected void paintComponent(Graphics g0) {
        Graphics2D g = Theme.prep(g0);
        int w = getWidth();
        int h = getHeight();
        if (bg != null) Theme.fillRound(g, 0, 0, w, h, radius, bg);
        if (border != null) Theme.drawRound(g, 0.5, 0.5, w - 1, h - 1, Math.max(2, radius - 0.5), border, 1f);
        g.dispose();
    }
}
