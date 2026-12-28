package com.pccare;

import javax.swing.JComponent;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;

/** Переключатель-«чипс» (фильтр). */
@SuppressWarnings({"serial", "this-escape"})
public class Chip extends JComponent {
    private final String text;
    private final String icon;
    private final Color accent;
    private boolean selected;
    private boolean hover;
    private final Runnable onClick;

    public Chip(String text, String icon, Color accent, Runnable onClick) {
        this.text = text;
        this.icon = icon;
        this.accent = accent == null ? Theme.ACCENT : accent;
        this.onClick = onClick;
        setFont(Theme.font(Font.BOLD, 12f));
        setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        setOpaque(false);
        MouseAdapter ma = new MouseAdapter() {
            @Override
            public void mouseEntered(MouseEvent e) {
                hover = true;
                repaint();
            }

            @Override
            public void mouseExited(MouseEvent e) {
                hover = false;
                repaint();
            }

            @Override
            public void mouseClicked(MouseEvent e) {
                if (Chip.this.onClick != null) Chip.this.onClick.run();
            }
        };
        addMouseListener(ma);
    }

    public void setSelected(boolean selected) {
        if (this.selected != selected) {
            this.selected = selected;
            repaint();
        }
    }

    public boolean isSelected() {
        return selected;
    }

    public String chipText() {
        return text;
    }

    @Override
    public Dimension getPreferredSize() {
        FontMetrics fm = getFontMetrics(getFont());
        int w = fm.stringWidth(text) + 24 + (icon != null ? 19 : 0);
        return new Dimension(w, 30);
    }

    @Override
    public Dimension getMinimumSize() {
        return getPreferredSize();
    }

    @Override
    public Dimension getMaximumSize() {
        return getPreferredSize();
    }

    @Override
    protected void paintComponent(Graphics g0) {
        Graphics2D g = Theme.prep(g0);
        int w = getWidth();
        int h = getHeight();
        Color bg = selected ? Theme.alpha(accent, 46) : hover ? Theme.SURFACE_2 : null;
        Color border = selected ? Theme.alpha(accent, 150) : hover ? Theme.BORDER : Theme.BORDER_SOFT;
        Color fg = selected ? Theme.lighten(accent, 0.28) : hover ? Theme.TEXT : Theme.TEXT_2;
        if (bg != null) Theme.fillRound(g, 0, 0, w, h, 15, bg);
        Theme.drawRound(g, 0.5, 0.5, w - 1, h - 1, 14.5, border, 1f);
        FontMetrics fm = g.getFontMetrics(getFont());
        int tw = fm.stringWidth(text);
        int iw = icon != null ? 15 + 5 : 0;
        int startX = (w - tw - iw) / 2;
        if (icon != null) Icons.paint(g, icon, startX, (h - 15) / 2.0, 15, fg);
        g.setFont(getFont());
        g.setColor(fg);
        g.drawString(text, startX + iw, (h + fm.getAscent() - fm.getDescent()) / 2);
        g.dispose();
    }
}
