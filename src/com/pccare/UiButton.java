package com.pccare;

import javax.swing.JButton;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.GradientPaint;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;

/** Кнопка в стиле CookieVault (скруглённая, с иконкой, разными вариантами оформления). */
@SuppressWarnings({"serial", "this-escape"})
public class UiButton extends JButton {
    public enum Style {PRIMARY, SUCCESS, SECONDARY, GHOST, DANGER, OUTLINE, SOFT}

    private Style style;
    private String iconName;
    private int iconSize = 16;
    private int padX = 14;
    private int boxHeight = 34;
    private int radius = 10;
    private Color tint = Theme.ACCENT;
    private boolean hover;
    private boolean press;
    private boolean chevron;

    public UiButton(String text, String icon, Style style) {
        super(text == null ? "" : text);
        this.iconName = icon;
        this.style = style == null ? Style.SECONDARY : style;
        setFont(Theme.font(Font.BOLD, 12.5f));
        setForeground(Theme.TEXT);
        setContentAreaFilled(false);
        setBorderPainted(false);
        setFocusPainted(false);
        setOpaque(false);
        setRolloverEnabled(true);
        setCursor(java.awt.Cursor.getPredefinedCursor(java.awt.Cursor.HAND_CURSOR));
        setBorder(javax.swing.BorderFactory.createEmptyBorder(0, 0, 0, 0));
        setHorizontalAlignment(javax.swing.SwingConstants.CENTER);
        addMouseListener(new MouseAdapter() {
            @Override
            public void mouseEntered(MouseEvent e) {
                hover = true;
                repaint();
            }

            @Override
            public void mouseExited(MouseEvent e) {
                hover = false;
                press = false;
                repaint();
            }

            @Override
            public void mousePressed(MouseEvent e) {
                press = true;
                repaint();
            }

            @Override
            public void mouseReleased(MouseEvent e) {
                press = false;
                repaint();
            }
        });
        addFocusListener(new java.awt.event.FocusAdapter() {
            @Override
            public void focusGained(java.awt.event.FocusEvent e) {
                repaint();
            }

            @Override
            public void focusLost(java.awt.event.FocusEvent e) {
                repaint();
            }
        });
    }

    /** Уменьшенный вариант для панелей инструментов. */
    public UiButton small() {
        this.boxHeight = 30;
        this.padX = 11;
        this.radius = 9;
        this.iconSize = 15;
        setFont(Theme.font(Font.BOLD, 12f));
        revalidate();
        return this;
    }

    public UiButton tiny() {
        this.boxHeight = 26;
        this.padX = 8;
        this.radius = 8;
        this.iconSize = 14;
        setFont(Theme.font(Font.BOLD, 11.5f));
        revalidate();
        return this;
    }

    public UiButton iconOnly() {
        this.padX = 8;
        return this;
    }

    public UiButton tint(Color c) {
        if (c != null) this.tint = c;
        return this;
    }

    public UiButton soft(Color c) {
        this.style = Style.SOFT;
        this.tint = c;
        return this;
    }

    public UiButton outline(Color c) {
        this.style = Style.OUTLINE;
        this.tint = c;
        return this;
    }

    public UiButton ghost() {
        this.style = Style.GHOST;
        return this;
    }

    public void setIconName(String iconName) {
        this.iconName = iconName;
        revalidate();
        repaint();
    }

    /** Добавляет справа векторную галочку-стрелку вниз (для кнопок с выпадающим меню). */
    public UiButton withChevron() {
        this.chevron = true;
        revalidate();
        repaint();
        return this;
    }

    public void setButtonStyle(Style style) {
        this.style = style;
        repaint();
    }

    public void setButtonText(String text) {
        super.setText(text == null ? "" : text);
        revalidate();
        repaint();
    }

    @Override
    public Dimension getPreferredSize() {
        if (isPreferredSizeSet()) return super.getPreferredSize();
        Font f = getFont();
        FontMetrics fm = getFontMetrics(f);
        String t = getText() == null ? "" : getText();
        int tw = t.isEmpty() ? 0 : fm.stringWidth(t);
        int iw = (iconName != null && iconSize > 0) ? iconSize + (tw > 0 ? 8 : 0) : 0;
        int cw = chevron ? (tw + iw > 0 ? 15 : 10) : 0;
        int w = padX * 2 + tw + iw + cw;
        return new Dimension(Math.max(w, boxHeight), boxHeight);
    }

    @Override
    public Dimension getMinimumSize() {
        return getPreferredSize();
    }

    @Override
    public Dimension getMaximumSize() {
        return new Dimension(Integer.MAX_VALUE, getPreferredSize().height);
    }

    @Override
    protected void paintComponent(Graphics g0) {
        Graphics2D g = Theme.prep(g0);
        int w = getWidth();
        int h = getHeight();
        boolean en = isEnabled();
        Color fg;
        Color bg = null;
        Color border = null;
        boolean gradient = false;
        Color grad1 = null;
        Color grad2 = null;
        Color base = tint;

        switch (style) {
            case PRIMARY -> {
                gradient = true;
                Color a = base.equals(Theme.ACCENT) ? new Color(0x7C5CFF) : base;
                Color b = base.equals(Theme.ACCENT) ? new Color(0x4F8DFF) : Theme.lighten(base, 0.22);
                if (press) {
                    a = Theme.darken(a, 0.10);
                    b = Theme.darken(b, 0.10);
                } else if (hover) {
                    a = Theme.lighten(a, 0.10);
                    b = Theme.lighten(b, 0.10);
                }
                grad1 = a;
                grad2 = b;
                fg = Color.WHITE;
            }
            case SUCCESS -> {
                gradient = true;
                Color a = new Color(0x2FD08A);
                Color b = new Color(0x19B37A);
                if (press) {
                    a = Theme.darken(a, 0.08);
                    b = Theme.darken(b, 0.08);
                } else if (hover) {
                    a = Theme.lighten(a, 0.10);
                    b = Theme.lighten(b, 0.10);
                }
                grad1 = a;
                grad2 = b;
                fg = new Color(0x052117);
            }
            case SECONDARY -> {
                bg = press ? Theme.HOVER : hover ? Theme.SURFACE_3 : Theme.SURFACE_2;
                border = hover ? new Color(0x3B4567) : Theme.BORDER;
                fg = Theme.TEXT;
            }
            case GHOST -> {
                bg = press ? Theme.SURFACE_3 : hover ? Theme.SURFACE_2 : null;
                fg = hover ? Theme.TEXT : Theme.TEXT_2;
            }
            case DANGER -> {
                bg = Theme.alpha(Theme.DANGER, press ? 56 : hover ? 44 : 24);
                border = Theme.alpha(Theme.DANGER, hover ? 150 : 90);
                fg = new Color(0xFCA5A5);
            }
            case OUTLINE -> {
                bg = Theme.alpha(base, press ? 54 : hover ? 40 : 0);
                border = Theme.alpha(base, hover ? 180 : 100);
                fg = Theme.lighten(base, 0.28);
            }
            case SOFT -> {
                bg = Theme.alpha(base, press ? 64 : hover ? 52 : 30);
                border = Theme.alpha(base, hover ? 140 : 70);
                fg = Theme.lighten(base, 0.20);
            }
            default -> {
                bg = Theme.SURFACE_2;
                fg = Theme.TEXT;
            }
        }
        if (!en) {
            if (style == Style.PRIMARY || style == Style.SUCCESS) {
                grad1 = Theme.SURFACE_3;
                grad2 = Theme.SURFACE_3;
                fg = Theme.FAINT;
            } else {
                if (bg != null) bg = Theme.alpha(bg, Math.min(60, bg.getAlpha()));
                border = Theme.BORDER_SOFT;
                fg = Theme.FAINT;
            }
        }
        if (gradient) {
            g.setPaint(new GradientPaint(0, 0, grad1, w, 0, grad2));
            g.fill(new java.awt.geom.RoundRectangle2D.Double(0, 0, w, h, radius * 2, radius * 2));
        } else if (bg != null) {
            Theme.fillRound(g, 0, 0, w, h, radius, bg);
        }
        if (border != null) {
            Theme.drawRound(g, 0.5, 0.5, w - 1, h - 1, radius - 0.5, border, 1f);
        }
        if (isFocusOwner() && en) {
            Theme.drawRound(g, 1.5, 1.5, w - 3, h - 3, Math.max(2, radius - 2), Theme.alpha(Theme.CYAN, 150), 1.4f);
        }
        Font f = getFont();
        g.setFont(f);
        FontMetrics fm = g.getFontMetrics(f);
        String t = getText() == null ? "" : getText();
        int tw = t.isEmpty() ? 0 : fm.stringWidth(t);
        int iw = (iconName != null && iconSize > 0) ? iconSize + (tw > 0 ? 8 : 0) : 0;
        int cw = chevron ? (tw + iw > 0 ? 15 : 10) : 0;
        int total = tw + iw + cw;
        int startX = (w - total) / 2;
        Color iconFg = fg;
        if (iconName != null && iconSize > 0) {
            Icons.paint(g, iconName, startX, (h - iconSize) / 2.0, iconSize, iconFg);
        }
        if (!t.isEmpty()) {
            g.setColor(fg);
            int ty = (h + fm.getAscent() - fm.getDescent()) / 2;
            g.drawString(t, startX + iw, ty);
        }
        if (chevron) {
            double cx = startX + iw + tw + (tw + iw > 0 ? 7.5 : 5);
            Theme.paintChevronDown(g, cx, h / 2.0, 4.2, fg);
        }
        g.dispose();
    }
}
