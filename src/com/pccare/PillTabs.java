package com.pccare;

import javax.swing.JComponent;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.GradientPaint;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/** Вкладки-«пилюли» с иконками, счётчиками и градиентной активной вкладкой. */
@SuppressWarnings({"serial", "this-escape"})
public class PillTabs extends JComponent {
    public static final class Tab {
        final String key;
        final String label;
        final String icon;
        final Color accent;
        String badge = "";
        int x;
        int w;

        Tab(String key, String label, String icon, Color accent) {
            this.key = key;
            this.label = label;
            this.icon = icon;
            this.accent = accent == null ? Theme.ACCENT : accent;
        }
    }

    private final List<Tab> tabs = new ArrayList<>();
    private final Consumer<String> onSelect;
    private String active;
    private int hover = -1;
    private int press = -1;
    private int gap = 6;
    private int padX = 15;

    public PillTabs(Consumer<String> onSelect) {
        this.onSelect = onSelect;
        setOpaque(false);
        setFont(Theme.font(Font.BOLD, 13f));
        setCursor(Cursor.getPredefinedCursor(Cursor.DEFAULT_CURSOR));
        MouseAdapter ma = new MouseAdapter() {
            @Override
            public void mouseMoved(MouseEvent e) {
                int idx = indexAt(e.getX(), e.getY());
                if (idx != hover) {
                    hover = idx;
                    setCursor(idx >= 0 ? Cursor.getPredefinedCursor(Cursor.HAND_CURSOR) : Cursor.getPredefinedCursor(Cursor.DEFAULT_CURSOR));
                    repaint();
                }
            }

            @Override
            public void mouseExited(MouseEvent e) {
                hover = -1;
                press = -1;
                repaint();
            }

            @Override
            public void mousePressed(MouseEvent e) {
                press = indexAt(e.getX(), e.getY());
                repaint();
            }

            @Override
            public void mouseReleased(MouseEvent e) {
                press = -1;
                repaint();
            }

            @Override
            public void mouseClicked(MouseEvent e) {
                int idx = indexAt(e.getX(), e.getY());
                if (idx >= 0 && e.getButton() == MouseEvent.BUTTON1) {
                    Tab t = tabs.get(idx);
                    setActive(t.key);
                    if (onSelect != null) onSelect.accept(t.key);
                }
            }
        };
        addMouseListener(ma);
        addMouseMotionListener(ma);
    }

    /** Более компактные отступы — для узких колонок. */
    public PillTabs compact() {
        this.padX = 11;
        this.gap = 4;
        revalidate();
        repaint();
        return this;
    }

    public void addTab(String key, String label, String icon, Color accent) {
        tabs.add(new Tab(key, label, icon, accent));
        if (active == null) active = key;
        revalidate();
        repaint();
    }

    public void setBadge(String key, String badge) {
        for (Tab t : tabs) {
            if (t.key.equals(key)) {
                String b = badge == null ? "" : badge;
                if (!b.equals(t.badge)) {
                    t.badge = b;
                    revalidate();
                    repaint();
                }
                return;
            }
        }
    }

    public String active() {
        return active;
    }

    public void setActive(String key) {
        if (key == null) return;
        boolean exists = false;
        for (Tab t : tabs) if (t.key.equals(key)) exists = true;
        if (!exists) return;
        if (!key.equals(active)) {
            active = key;
            repaint();
        }
    }

    private int indexAt(int x, int y) {
        if (y < 0 || y > getHeight()) return -1;
        for (int i = 0; i < tabs.size(); i++) {
            Tab t = tabs.get(i);
            if (x >= t.x && x <= t.x + t.w) return i;
        }
        return -1;
    }

    private Font tabFont() {
        return getFont();
    }

    private Font badgeFont() {
        return Theme.font(Font.BOLD, 11.5f);
    }

    private void layoutTabs(FontMetrics fm, FontMetrics bm) {
        int x = 0;
        for (Tab t : tabs) {
            int w = padX * 2 + 18 + 7 + fm.stringWidth(t.label);
            if (!t.badge.isEmpty()) w += 7 + bm.stringWidth(t.badge) + 14;
            t.x = x;
            t.w = w;
            x += w + gap;
        }
    }

    @Override
    public Dimension getPreferredSize() {
        FontMetrics fm = getFontMetrics(tabFont());
        FontMetrics bm = getFontMetrics(badgeFont());
        int total = 0;
        for (Tab t : tabs) {
            int w = padX * 2 + 18 + 7 + fm.stringWidth(t.label);
            if (!t.badge.isEmpty()) w += 7 + bm.stringWidth(t.badge) + 14;
            total += w + gap;
        }
        if (total > 0) total -= gap;
        return new Dimension(total + 2, 44);
    }

    @Override
    public Dimension getMinimumSize() {
        return getPreferredSize();
    }

    @Override
    public Dimension getMaximumSize() {
        return new Dimension(Integer.MAX_VALUE, 44);
    }

    @Override
    protected void paintComponent(Graphics g0) {
        Graphics2D g = Theme.prep(g0);
        Font f = tabFont();
        Font bf = badgeFont();
        FontMetrics fm = g.getFontMetrics(f);
        FontMetrics bm = g.getFontMetrics(bf);
        layoutTabs(fm, bm);
        int h = getHeight();
        int tabH = Math.min(40, h - 4);
        int y = (h - tabH) / 2;
        for (int i = 0; i < tabs.size(); i++) {
            Tab t = tabs.get(i);
            boolean act = t.key.equals(active);
            boolean hov = i == hover && !act;
            boolean prs = i == press;
            if (act) {
                Color a = Theme.lighten(t.accent, 0.02);
                Color b2 = Theme.mix(t.accent, new Color(0x4F8DFF), 0.55);
                if (prs) {
                    a = Theme.darken(a, 0.08);
                    b2 = Theme.darken(b2, 0.08);
                }
                g.setPaint(new GradientPaint(t.x, y, a, t.x + t.w, y, b2));
                g.fill(new java.awt.geom.RoundRectangle2D.Double(t.x, y, t.w, tabH, 24, 24));
            } else if (hov) {
                Theme.fillRound(g, t.x, y, t.w, tabH, 12, prs ? Theme.SURFACE_3 : Theme.SURFACE_2);
            }
            Color fg = act ? Color.WHITE : hov ? Theme.TEXT : Theme.TEXT_2;
            int cy = y + tabH / 2;
            int x = t.x + padX;
            Icons.paint(g, t.icon, x, cy - 9, 18, fg);
            x += 18 + 7;
            g.setFont(f);
            g.setColor(fg);
            g.drawString(t.label, x, cy + (fm.getAscent() - fm.getDescent()) / 2);
            x += fm.stringWidth(t.label);
            if (!t.badge.isEmpty()) {
                x += 7;
                int bw = bm.stringWidth(t.badge) + 14;
                int bh = 19;
                int by = cy - bh / 2;
                Theme.fillRound(g, x, by, bw, bh, bh / 2.0, act ? new Color(255, 255, 255, 56) : Theme.SURFACE_2);
                g.setFont(bf);
                g.setColor(act ? Color.WHITE : Theme.MUTED);
                g.drawString(t.badge, x + 7, by + (bh + bm.getAscent() - bm.getDescent()) / 2);
            }
        }
        g.dispose();
    }
}
