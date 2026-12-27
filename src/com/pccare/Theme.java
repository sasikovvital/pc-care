package com.pccare;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.plaf.basic.BasicButtonUI;
import javax.swing.plaf.basic.BasicMenuItemUI;
import java.awt.*;
import java.awt.event.KeyEvent;
import java.awt.geom.Path2D;
import java.awt.geom.RoundRectangle2D;

/**
 * Тёмная тема приложения: цвета, шрифты, скруглённые панели, кнопки, диалоги.
 */
public final class Theme {
    // Чёрный неон: глубокий чёрный фон, тёмные стеклянные карточки и яркие неоновые акценты.
    public static final Color BG = new Color(0x04050A);
    public static final Color SIDEBAR = new Color(0x070911);
    public static final Color SIDEBAR_ACTIVE = new Color(0x102035);
    public static final Color SIDEBAR_HOVER = new Color(0x0B1322);
    public static final Color CARD = new Color(0x0B101B);
    public static final Color CARD_ROW = new Color(0x11192A);
    public static final Color INPUT = new Color(0x070B14);
    public static final Color BORDER = new Color(0x223252);
    public static final Color ACCENT = new Color(0x2DFFD3);
    public static final Color ACCENT_DARK = new Color(0x0B8F7A);
    public static final Color ACCENT_PRESSED = new Color(0x076B5C);
    public static final Color TEXT = new Color(0xF4F8FF);
    public static final Color MUTED = new Color(0x8EA3C4);
    public static final Color DANGER = new Color(0xFF4D6D);
    public static final Color DANGER_DARK = new Color(0xA8173B);
    public static final Color WARN = new Color(0xFACC15);
    public static final Color TIP_BG = new Color(0x1B1607);
    public static final Color TIP_BORDER = new Color(0x6B5515);
    public static final Color SAFE_BG = new Color(0x06201D);
    public static final Color SAFE_BORDER = new Color(0x0D6B60);
    public static final Color SAFE_TEXT = new Color(0x8FF7E6);
    public static final Color NEON_CYAN = new Color(0x22D3EE);
    public static final Color NEON_MAGENTA = new Color(0xE879F9);
    public static final Color NEON_PURPLE = new Color(0xA78BFA);
    public static final Color NEON_PINK = new Color(0xF472B6);
    public static final Color NEON_LIME = new Color(0xA3E635);

    private static final String FONT = "Segoe UI";

    private Theme() {}

    public static Font font(int style, float size) {
        return new Font(FONT, style, 12).deriveFont(style, size);
    }

    // ---------------------------------------------------------------- panels

    /** Панель со скруглёнными углами. */
    @SuppressWarnings({"serial", "this-escape"})
    public static class RoundedPanel extends JPanel {
        private final int radius;
        private Color fill;
        private Color border;
        private Color fillBottom;

        public RoundedPanel(int radius, Color fill) {
            this(radius, fill, BORDER);
        }

        public RoundedPanel(int radius, Color fill, Color border) {
            this.radius = radius;
            this.fill = fill;
            this.border = border;
            setOpaque(false);
        }

        public void setFill(Color c) { fill = c; repaint(); }
        public void setFillGradient(Color bottom) { fillBottom = bottom; repaint(); }
        public void setBorderColor(Color c) { border = c; repaint(); }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            int w = getWidth(), h = getHeight();
            Shape rr = new RoundRectangle2D.Float(0, 0, w, h, radius, radius);
            Color top = fill;
            Color bottom = fillBottom != null ? fillBottom : new Color(
                    Math.max(4, fill.getRed() - 6), Math.max(6, fill.getGreen() - 6), Math.max(10, fill.getBlue() - 4));
            g2.setPaint(new GradientPaint(0, 0, top, 0, Math.max(1, h), bottom));
            g2.fill(rr);
            // лёгкий неоновый блик сверху карточки
            g2.setPaint(new GradientPaint(0, 0, new Color(255, 255, 255, 12), 0, Math.min(h, 42), new Color(255, 255, 255, 0)));
            g2.fill(new RoundRectangle2D.Float(1, 1, Math.max(0, w - 2), Math.max(0, Math.min(h - 2, 42)), Math.max(1, radius - 2), Math.max(1, radius - 2)));
            if (border != null) {
                if (!border.equals(BORDER)) {
                    g2.setColor(new Color(border.getRed(), border.getGreen(), border.getBlue(), 38));
                    g2.setStroke(new BasicStroke(4f));
                    g2.draw(new RoundRectangle2D.Float(2f, 2f, w - 4f, h - 4f, radius, radius));
                }
                g2.setColor(border);
                g2.setStroke(new BasicStroke(1.15f));
                g2.draw(new RoundRectangle2D.Float(0.7f, 0.7f, w - 1.4f, h - 1.4f, radius, radius));
            }
            g2.dispose();
            super.paintComponent(g);
        }
    }

    /** Скруглённая кнопка без системной «рамки». */
    @SuppressWarnings({"serial", "this-escape"})
    public static class PillButton extends JButton {
        private final Color bg;
        private final Color bgHover;
        private final Color fg;
        private boolean hover;

        public PillButton(String text, Color bg, Color fg, Icon icon) {
            this(text, bg, fg);
            setIcon(icon);
            setIconTextGap(8);
        }

        public PillButton(String text, Color bg, Color fg) {
            super(text);
            this.bg = bg;
            this.bgHover = bg.brighter();
            this.fg = fg;
            setUI(new BasicButtonUI());
            setContentAreaFilled(false);
            setBorderPainted(false);
            setFocusPainted(false);
            setOpaque(false);
            setForeground(fg);
            setFont(font(Font.BOLD, 14f));
            setBorder(new EmptyBorder(10, 16, 10, 16));
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            addMouseListener(new java.awt.event.MouseAdapter() {
                @Override public void mouseEntered(java.awt.event.MouseEvent e) { hover = true; repaint(); }
                @Override public void mouseExited(java.awt.event.MouseEvent e) { hover = false; repaint(); }
            });
        }

        @Override
        public void setEnabled(boolean b) {
            super.setEnabled(b);
            repaint();
        }

        private static Color neonFor(Color c) {
            if (c == null) return NEON_CYAN;
            int r = c.getRed(), g = c.getGreen(), b = c.getBlue();
            if (r > g * 1.25 && r > b * 1.05) return DANGER;
            if (g > r * 1.15 && g >= b * 0.9) return ACCENT;
            if (b > r * 1.25) return NEON_CYAN;
            return NEON_PURPLE;
        }

        private static Color mix(Color a, Color b, float t) {
            return new Color(
                    Math.max(0, Math.min(255, Math.round(a.getRed() * (1 - t) + b.getRed() * t))),
                    Math.max(0, Math.min(255, Math.round(a.getGreen() * (1 - t) + b.getGreen() * t))),
                    Math.max(0, Math.min(255, Math.round(a.getBlue() * (1 - t) + b.getBlue() * t))));
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            int w = getWidth(), h = getHeight();
            Color neon = neonFor(bg);
            boolean pressed = getModel().isPressed();
            boolean on = isEnabled();
            if (!on) neon = new Color(70, 86, 108);
            // тёмное стекло с цветным оттенком кнопки
            Color top = pressed ? new Color(6, 10, 18) : (hover ? mix(bg, Color.BLACK, 0.52f) : mix(bg, Color.BLACK, 0.68f));
            Color bottom = pressed ? new Color(4, 7, 13) : mix(bg, Color.BLACK, 0.82f);
            float arc = h;
            // неоновая аура вокруг овальной кнопки
            if (on) {
                int layers = hover ? 4 : 3;
                for (int i = layers; i >= 1; i--) {
                    int alpha = (hover ? 24 : 16) * (layers - i + 1) / layers;
                    g2.setColor(new Color(neon.getRed(), neon.getGreen(), neon.getBlue(), Math.min(90, alpha)));
                    g2.setStroke(new BasicStroke(2.0f + i * 2.2f));
                    float inset = 2f + i * 1.1f;
                    g2.draw(new RoundRectangle2D.Float(inset, inset, Math.max(1, w - inset * 2), Math.max(1, h - inset * 2), Math.max(2, arc - inset * 2), Math.max(2, arc - inset * 2)));
                }
            }
            Shape pill = new RoundRectangle2D.Float(2, 2, Math.max(1, w - 4), Math.max(1, h - 4), Math.max(4, arc - 4), Math.max(4, arc - 4));
            g2.setPaint(new GradientPaint(0, 2, top, 0, Math.max(3, h - 2), bottom));
            g2.fill(pill);
            // верхний блик
            g2.setPaint(new GradientPaint(0, 2, new Color(255, 255, 255, on ? 28 : 8), 0, Math.max(3, h * 0.48f), new Color(255, 255, 255, 0)));
            g2.fill(new RoundRectangle2D.Float(3, 3, Math.max(1, w - 6), Math.max(1, h * 0.44f), Math.max(4, arc - 6), Math.max(4, arc - 6)));
            // тонкая неоновая обводка
            g2.setColor(on ? neon : new Color(68, 82, 104));
            g2.setStroke(new BasicStroke(on ? 1.7f : 1.1f));
            g2.draw(new RoundRectangle2D.Float(2f, 2f, Math.max(1, w - 4f), Math.max(1, h - 4f), Math.max(4, arc - 4f), Math.max(4, arc - 4f)));

            // Текст и значок рисуем сами: целочисленный шрифт и явное сглаживание без «мыла».
            g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g2.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_OFF);
            g2.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
            Font f = getFont();
            g2.setFont(f);
            FontMetrics fm = g2.getFontMetrics(f);
            Icon icon = getIcon();
            String text = getText();
            boolean hasText = text != null && !text.isEmpty();
            int gap = icon != null && hasText ? getIconTextGap() : 0;
            int iw = icon == null ? 0 : icon.getIconWidth();
            int tw = hasText ? fm.stringWidth(text) : 0;
            int total = iw + gap + tw;
            int x = Math.max(6, (w - total) / 2);
            if (icon != null) {
                icon.paintIcon(this, g2, x, (h - icon.getIconHeight()) / 2);
                x += iw + gap;
            }
            if (hasText) {
                int ty = (h - fm.getHeight()) / 2 + fm.getAscent();
                g2.setColor(on ? fg : mix(fg, new Color(0x1E2A40), 0.52f));
                g2.drawString(text, x, ty);
            }
            g2.dispose();
        }
    }

    /** Кнопка бокового меню с подсветкой активного пункта. */
    @SuppressWarnings({"serial", "this-escape"})
    public static class SideButton extends JButton {
        private boolean active;
        private boolean hover;

        public SideButton(String icon, String text) {
            super(text);
            setIcon(new EmojiIcon(icon, 17));
            setIconTextGap(12);
            setUI(new BasicButtonUI());
            setContentAreaFilled(false);
            setBorderPainted(false);
            setFocusPainted(false);
            setOpaque(false);
            setHorizontalAlignment(SwingConstants.LEFT);
            setFont(font(Font.PLAIN, 14f));
            setForeground(MUTED);
            setBorder(new EmptyBorder(9, 26, 9, 12));
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            setMaximumSize(new Dimension(Integer.MAX_VALUE, 42));
            setPreferredSize(new Dimension(200, 42));
            addMouseListener(new java.awt.event.MouseAdapter() {
                @Override public void mouseEntered(java.awt.event.MouseEvent e) { hover = true; repaint(); }
                @Override public void mouseExited(java.awt.event.MouseEvent e) { hover = false; repaint(); }
            });
        }

        public void setActive(boolean a) {
            active = a;
            setForeground(a ? Color.WHITE : MUTED);
            setFont(font(a ? Font.BOLD : Font.PLAIN, 14f));
            repaint();
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            int w = getWidth(), h = getHeight();
            if (active || hover) {
                Color c1 = active ? new Color(0x0F2238) : new Color(0x0B1424);
                Color c2 = active ? new Color(0x0A1322) : new Color(0x080D18);
                g2.setPaint(new GradientPaint(10, 4, c1, w - 10, h - 4, c2));
                g2.fill(new RoundRectangle2D.Float(10, 4, w - 20, h - 8, h - 4, h - 4));
                Color edge = active ? new Color(34, 211, 238, 175) : new Color(34, 211, 238, 55);
                g2.setColor(edge);
                g2.setStroke(new BasicStroke(active ? 1.4f : 1f));
                g2.draw(new RoundRectangle2D.Float(10.5f, 4.5f, w - 21f, h - 9f, h - 5f, h - 5f));
            }
            if (active) {
                g2.setColor(ACCENT);
                g2.fill(new RoundRectangle2D.Float(12, 12, 4, h - 24, 4, 4));
                g2.setColor(new Color(34, 211, 238, 48));
                g2.fill(new RoundRectangle2D.Float(8, 10, 12, h - 20, 12, 12));
                g2.setColor(ACCENT);
                g2.fill(new RoundRectangle2D.Float(12, 12, 4, h - 24, 4, 4));
            }
            g2.dispose();
            Graphics2D tg = (Graphics2D) g.create();
            tg.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            tg.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_OFF);
            super.paintComponent(tg);
            tg.dispose();
        }
    }

    /** Иконка флажка (отрисовывается вручную). */
    public static class CheckIcon implements Icon {
        private final boolean checked;
        public CheckIcon(boolean checked) { this.checked = checked; }
        @Override public int getIconWidth() { return 20; }
        @Override public int getIconHeight() { return 20; }

        @Override
        public void paintIcon(Component c, Graphics g, int x, int y) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            if (checked) {
                g2.setColor(ACCENT);
                g2.fillRoundRect(x, y, 20, 20, 7, 7);
                g2.setColor(new Color(0x0B1F16));
                g2.setStroke(new BasicStroke(2.4f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                Path2D p = new Path2D.Float();
                p.moveTo(x + 5, y + 10.5);
                p.lineTo(x + 8.7, y + 14.2);
                p.lineTo(x + 15.2, y + 6.5);
                g2.draw(p);
            } else {
                g2.setColor(new Color(0x0F1828));
                g2.fillRoundRect(x, y, 20, 20, 7, 7);
                g2.setColor(new Color(0x4A5F85));
                g2.setStroke(new BasicStroke(1.6f));
                g2.drawRoundRect(x + 1, y + 1, 18, 18, 7, 7);
            }
            g2.dispose();
        }
    }

    public static final String EMOJI_FONT = "Segoe UI Emoji";

    public static Font emojiFont(float size) {
        return new Font(EMOJI_FONT, Font.PLAIN, 12).deriveFont(size);
    }

    /** Иконка-эмодзи, нарисованная шрифтом Segoe UI Emoji (в обычном Segoe UI эмодзи нет). */
    public static class EmojiIcon implements Icon {
        private final String glyph;
        private final int size;

        public EmojiIcon(String glyph, int size) {
            this.glyph = glyph;
            this.size = size;
        }

        @Override public int getIconWidth() { return size + 6; }
        @Override public int getIconHeight() { return size + 6; }

        @Override
        public void paintIcon(Component c, Graphics g, int x, int y) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setFont(emojiFont(size));
            FontMetrics fm = g2.getFontMetrics();
            g2.setColor(c != null ? c.getForeground() : TEXT);
            int baseline = y + (getIconHeight() - fm.getHeight()) / 2 + fm.getAscent();
            g2.drawString(glyph, x + 3, baseline);
            g2.dispose();
        }
    }

    /** Горизонтальная полоса заполнения (для ОЗУ и дисков). */
    @SuppressWarnings({"serial", "this-escape"})
    public static class Bar extends JComponent {
        private final double pct;
        private final Color color;

        public Bar(double pct, Color color) {
            this.pct = Math.max(0, Math.min(1, pct));
            this.color = color;
            setPreferredSize(new Dimension(100, 10));
            setMaximumSize(new Dimension(Integer.MAX_VALUE, 10));
            setOpaque(false);
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            int w = getWidth(), h = getHeight();
            g2.setColor(new Color(0x26344E));
            g2.fillRoundRect(0, 0, w, h, h, h);
            int fw = (int) Math.round(w * pct);
            if (fw > 0) {
                g2.setColor(color);
                g2.fillRoundRect(0, 0, Math.max(fw, h), h, h, h);
            }
            g2.dispose();
        }
    }

    // ---------------------------------------------------------------- text

    public static JLabel h1(String text) {
        JLabel l = new JLabel(text);
        l.setFont(font(Font.BOLD, 23f));
        l.setForeground(TEXT);
        return l;
    }

    public static JLabel h2(String text) {
        JLabel l = new JLabel(text);
        l.setFont(font(Font.BOLD, 15.5f));
        l.setForeground(TEXT);
        return l;
    }

    public static JLabel plain(String text, float size, Color color) {
        JLabel l = new JLabel(text);
        l.setFont(font(Font.PLAIN, size));
        l.setForeground(color);
        return l;
    }

    /** Заголовок смысловой группы кнопок. */
    public static JLabel groupTitle(String text) {
        JLabel l = new JLabel(text);
        l.setFont(font(Font.BOLD, 12f));
        l.setForeground(MUTED);
        l.setAlignmentX(Component.LEFT_ALIGNMENT);
        l.setBorder(new EmptyBorder(2, 2, 0, 0));
        return l;
    }

    /**
     * Ровная сетка кнопок: одинаковые колонки и высота рядов, без переноса и наложений.
     * Пустые ячейки остаются прозрачными, чтобы колонки не сдвигались.
     */
    public static JPanel buttonGrid(int columns, Component... items) {
        int cols = Math.max(1, columns);
        int n = items == null ? 0 : items.length;
        int rows = Math.max(1, (n + cols - 1) / cols);
        JPanel grid = new JPanel(new GridLayout(rows, cols, 10, 10));
        grid.setOpaque(false);
        grid.setAlignmentX(Component.LEFT_ALIGNMENT);
        for (int i = 0; i < rows * cols; i++) {
            if (i < n && items[i] != null) {
                Component c = items[i];
                if (c instanceof JComponent jc) {
                    jc.setAlignmentX(Component.LEFT_ALIGNMENT);
                    if (jc instanceof JButton jb) {
                        jb.setHorizontalAlignment(SwingConstants.CENTER);
                    }
                }
                grid.add(c);
            } else {
                JPanel empty = new JPanel();
                empty.setOpaque(false);
                grid.add(empty);
            }
        }
        grid.setMaximumSize(new Dimension(Integer.MAX_VALUE, grid.getPreferredSize().height));
        return grid;
    }

    /**
     * HTML с переносом строк по заданной ширине.
     * Swing игнорирует width у body, поэтому используется таблица фиксированной ширины.
     */
    public static String html(String s, int widthPx) {
        String body = s.replace("\n", "<br>");
        return "<html><table width='" + widthPx + "' cellspacing='0' cellpadding='0'><tr><td>"
                + body + "</td></tr></table></html>";
    }

    public static JLabel htmlLabel(String s, int widthPx, float size, Color color) {
        JLabel l = new JLabel(html(s, widthPx));
        l.setFont(font(Font.PLAIN, size));
        l.setForeground(color);
        l.setVerticalAlignment(SwingConstants.TOP);
        return l;
    }

    /** Подсказка-«совет» (жёлтая). */
    public static JPanel tip(String text) {
        return notice("💡", text, TIP_BG, TIP_BORDER, new Color(0xF2D58B));
    }

    /** Подсказка-«безопасно» (зелёная). */
    public static JPanel safe(String text) {
        return notice("🛡", text, SAFE_BG, SAFE_BORDER, SAFE_TEXT);
    }

    private static JPanel notice(String icon, String text, Color bg, Color border, Color fg) {
        RoundedPanel p = new RoundedPanel(12, bg, border);
        p.setLayout(new BorderLayout(10, 0));
        p.setBorder(new EmptyBorder(12, 14, 12, 14));
        JLabel ic = new JLabel(new EmojiIcon(icon, 15));
        ic.setVerticalAlignment(SwingConstants.TOP);
        ic.setForeground(fg);
        p.add(ic, BorderLayout.WEST);
        JLabel l = htmlLabel(text, 680, 13f, fg);
        p.add(l, BorderLayout.CENTER);
        p.setAlignmentX(Component.LEFT_ALIGNMENT);
        return p;
    }

    // ---------------------------------------------------------------- rows / cards

    public static JCheckBox check(String text, boolean selected) {
        JCheckBox cb = new JCheckBox(text, selected);
        cb.setOpaque(false);
        cb.setForeground(TEXT);
        cb.setFont(font(Font.PLAIN, 14f));
        cb.setFocusPainted(false);
        cb.setIconTextGap(10);
        cb.setIcon(new CheckIcon(false));
        cb.setSelectedIcon(new CheckIcon(true));
        cb.setRolloverEnabled(false);
        cb.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        cb.setBorder(new EmptyBorder(2, 0, 2, 0));
        return cb;
    }

    /** Строка списка с подсветкой: выбранная (отмеченная) или под курсором мыши. */
    @SuppressWarnings({"serial", "this-escape"})
    public static class RowPanel extends JPanel {
        private boolean selected, hover;

        public RowPanel(LayoutManager lm) {
            super(lm);
            setOpaque(false);
            addMouseListener(new java.awt.event.MouseAdapter() {
                @Override public void mouseEntered(java.awt.event.MouseEvent e) { hover = true; repaint(); }
                @Override public void mouseExited(java.awt.event.MouseEvent e) { hover = false; repaint(); }
            });
        }

        public void setSelected(boolean b) { if (selected != b) { selected = b; repaint(); } }
        public boolean isRowSelected() { return selected; }

        @Override protected void paintComponent(Graphics g) {
            if (selected || hover) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setColor(selected ? new Color(0x1F3558) : new Color(0x182840));
                g2.fillRoundRect(-4, 0, getWidth() + 8, getHeight(), 12, 12);
                if (selected) {
                    g2.setColor(ACCENT);
                    g2.fillRoundRect(-4, 6, 4, Math.max(0, getHeight() - 12), 4, 4);
                }
                g2.dispose();
            }
            super.paintComponent(g);
        }
    }

    /** Строка списка «флажок слева + текст» с подсветкой выбора. */
    public static RowPanel rowPanel() { return new RowPanel(new BorderLayout(12, 0)); }

    public static RowPanel rowPanel(int hgap) { return new RowPanel(new BorderLayout(hgap, 0)); }

    /** Связывает строку с флажком: отметка подсвечивает строку, клик по строке переключает флажок. */
    public static void bindRow(JComponent row, JCheckBox cb) {
        RowPanel rp = row instanceof RowPanel ? (RowPanel) row : null;
        if (rp != null) rp.setSelected(cb.isSelected());
        cb.addItemListener(e -> { if (rp != null) rp.setSelected(cb.isSelected()); });
        java.awt.event.MouseAdapter click = new java.awt.event.MouseAdapter() {
            @Override public void mouseClicked(java.awt.event.MouseEvent e) {
                if (e.getButton() == java.awt.event.MouseEvent.BUTTON1 && e.getClickCount() == 1) {
                    cb.setSelected(!cb.isSelected());
                }
            }
        };
        installLeftClick(row, cb, click);
    }

    private static void installLeftClick(Component c, JCheckBox cb, java.awt.event.MouseAdapter click) {
        if (c != cb) c.addMouseListener(click);
        if (c instanceof Container ct) for (Component ch : ct.getComponents()) installLeftClick(ch, cb, click);
    }

    /** Карточка-список: вертикальный контейнер со скруглённым фоном. */
    public static RoundedPanel listCard() {
        RoundedPanel p = new RoundedPanel(14, CARD);
        p.setLayout(new BoxLayout(p, BoxLayout.Y_AXIS));
        p.setBorder(new EmptyBorder(6, 16, 6, 16));
        p.setAlignmentX(Component.LEFT_ALIGNMENT);
        return p;
    }

    /** Добавляет строку в карточку-список с тонким разделителем. */
    public static void addRow(RoundedPanel card, JComponent row) {
        if (card.getComponentCount() > 0) card.add(separator());
        row.setAlignmentX(Component.LEFT_ALIGNMENT);
        lockHeight(row);
        card.add(row);
    }

    public static JPanel separator() {
        JPanel s = new JPanel();
        s.setBackground(BORDER);
        Dimension d = new Dimension(1, 1);
        s.setPreferredSize(d);
        s.setMaximumSize(new Dimension(Integer.MAX_VALUE, 1));
        s.setMinimumSize(d);
        s.setAlignmentX(Component.LEFT_ALIGNMENT);
        return s;
    }

    /** Фиксирует высоту компонента по его предпочтительной высоте (BoxLayout). */
    public static void lockHeight(JComponent c) {
        Dimension d = c.getPreferredSize();
        c.setMaximumSize(new Dimension(Integer.MAX_VALUE, d.height));
        c.setMinimumSize(new Dimension(0, d.height));
    }

    /** Строка списка: флажок слева, название + пояснение по центру, бейдж справа. */
    public static JPanel itemRow(JCheckBox cb, String title, String subtitle, String badge) {
        JPanel row = new JPanel(new BorderLayout(12, 0));
        row.setOpaque(false);
        row.setBorder(new EmptyBorder(10, 0, 10, 0));
        if (cb != null) {
            cb.setText(title);
            row.add(cb, BorderLayout.WEST);
        }
        if (subtitle != null && !subtitle.isEmpty()) {
            JLabel sub = htmlLabel(subtitle, 480, 12.5f, MUTED);
            row.add(sub, BorderLayout.CENTER);
        }
        if (badge != null && !badge.isEmpty()) {
            JLabel b = new JLabel(badge);
            b.setFont(font(Font.BOLD, 12.5f));
            b.setForeground(MUTED);
            b.setHorizontalAlignment(SwingConstants.RIGHT);
            row.add(b, BorderLayout.EAST);
        }
        return row;
    }

    /** Текстовое поле вывода (лог операций). */
    public static JTextArea outputArea(int rows) {
        JTextArea ta = new JTextArea(rows, 60);
        ta.setEditable(false);
        ta.setFont(new Font("Consolas", Font.PLAIN, 13));
        ta.setBackground(INPUT);
        ta.setForeground(new Color(0xCBD5E1));
        ta.setCaretColor(TEXT);
        ta.setBorder(new EmptyBorder(12, 14, 12, 14));
        ta.setLineWrap(true);
        ta.setWrapStyleWord(true);
        return ta;
    }

    /** Оборачивает текстовое поле в скруглённую рамку. */
    public static JPanel outputCard(JTextArea ta, int height) {
        RoundedPanel p = new RoundedPanel(14, INPUT);
        p.setLayout(new BorderLayout());
        JScrollPane sp = new JScrollPane(ta);
        sp.setBorder(null);
        sp.setOpaque(false);
        sp.getViewport().setOpaque(false);
        sp.setPreferredSize(new Dimension(100, height));
        sp.getVerticalScrollBar().setUnitIncrement(16);
        p.add(sp, BorderLayout.CENTER);
        p.setAlignmentX(Component.LEFT_ALIGNMENT);
        return p;
    }

    /** Заголовок экрана: эмодзи-иконка + название + подзаголовок. */
    public static JPanel screenHeader(String emoji, String title, String subtitle) {
        JPanel p = new JPanel(new BorderLayout(14, 0));
        p.setOpaque(false);
        JLabel ic = new JLabel(new EmojiIcon(emoji, 28));
        ic.setVerticalAlignment(SwingConstants.TOP);
        ic.setForeground(TEXT);
        p.add(ic, BorderLayout.WEST);
        JPanel texts = new JPanel();
        texts.setOpaque(false);
        texts.setLayout(new BoxLayout(texts, BoxLayout.Y_AXIS));
        JLabel t = h1(title);
        t.setAlignmentX(Component.LEFT_ALIGNMENT);
        JLabel s = htmlLabel(subtitle, 680, 13f, MUTED);
        s.setAlignmentX(Component.LEFT_ALIGNMENT);
        texts.add(t);
        texts.add(Box.createVerticalStrut(2));
        texts.add(s);
        p.add(texts, BorderLayout.CENTER);
        p.setAlignmentX(Component.LEFT_ALIGNMENT);
        return p;
    }

    public static JPanel hgap(Component... comps) {
        JPanel p = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 0));
        p.setOpaque(false);
        for (Component c : comps) p.add(c);
        p.setAlignmentX(Component.LEFT_ALIGNMENT);
        return p;
    }

    // ---------------------------------------------------------------- dialogs

    /** Диалог подтверждения. Возвращает true, если пользователь нажал «подтвердить». */
    public static boolean confirm(Component parent, String title, String message, String okText, boolean danger) {
        Window owner = parent == null ? null : SwingUtilities.getWindowAncestor(parent);
        JDialog dlg;
        if (owner instanceof Frame f) dlg = new JDialog(f, title, true);
        else if (owner instanceof Dialog d) dlg = new JDialog(d, title, true);
        else dlg = new JDialog((Frame) null, title, true);

        boolean[] res = {false};
        JPanel root = new JPanel(new BorderLayout(0, 20));
        root.setBackground(BG);
        root.setBorder(new EmptyBorder(22, 24, 18, 24));

        JLabel msg = htmlLabel(message, 500, 14f, TEXT);
        root.add(msg, BorderLayout.CENTER);

        JPanel btns = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 0));
        btns.setOpaque(false);
        PillButton cancel = new PillButton("Отмена", new Color(0x2A3A57), TEXT);
        cancel.addActionListener(e -> dlg.dispose());
        PillButton ok = new PillButton(okText, danger ? DANGER_DARK : ACCENT_DARK, Color.WHITE);
        ok.addActionListener(e -> { res[0] = true; dlg.dispose(); });
        btns.add(cancel);
        btns.add(ok);
        root.add(btns, BorderLayout.SOUTH);

        dlg.setContentPane(root);
        dlg.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        dlg.getRootPane().setDefaultButton(ok);
        dlg.getRootPane().registerKeyboardAction(e -> dlg.dispose(),
                KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), JComponent.WHEN_IN_FOCUSED_WINDOW);
        dlg.pack();
        dlg.setResizable(false);
        dlg.setLocationRelativeTo(owner == null ? parent : owner);
        dlg.setVisible(true);
        return res[0];
    }

    /** Информационное окно с одной кнопкой. */
    public static void info(Component parent, String title, String message) {
        Window owner = parent == null ? null : SwingUtilities.getWindowAncestor(parent);
        JDialog dlg;
        if (owner instanceof Frame f) dlg = new JDialog(f, title, true);
        else if (owner instanceof Dialog d) dlg = new JDialog(d, title, true);
        else dlg = new JDialog((Frame) null, title, true);
        JPanel root = new JPanel(new BorderLayout(0, 20));
        root.setBackground(BG);
        root.setBorder(new EmptyBorder(22, 24, 18, 24));
        root.add(htmlLabel(message, 500, 14f, TEXT), BorderLayout.CENTER);
        JPanel btns = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 0));
        btns.setOpaque(false);
        PillButton ok = new PillButton("Понятно", ACCENT_DARK, Color.WHITE);
        ok.addActionListener(e -> dlg.dispose());
        btns.add(ok);
        root.add(btns, BorderLayout.SOUTH);
        dlg.setContentPane(root);
        dlg.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        dlg.getRootPane().setDefaultButton(ok);
        dlg.getRootPane().registerKeyboardAction(e -> dlg.dispose(),
                KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), JComponent.WHEN_IN_FOCUSED_WINDOW);
        dlg.pack();
        dlg.setResizable(false);
        dlg.setLocationRelativeTo(owner == null ? parent : owner);
        dlg.setVisible(true);
    }

    /** Тёмный диалог ввода одной строки. Возвращает введённый текст или null при отмене. */
    public static String prompt(Component parent, String title, String message, String initial) {
        Window owner = parent == null ? null : (parent instanceof Window w ? w : SwingUtilities.getWindowAncestor(parent));
        final JDialog dlg = owner instanceof Frame f ? new JDialog(f, title, true) : new JDialog((Frame) null, title, true);
        JPanel root = new JPanel(new BorderLayout(0, 12));
        root.setBackground(BG);
        root.setBorder(new EmptyBorder(18, 22, 16, 22));
        root.add(htmlLabel(message, 520, 13f, TEXT), BorderLayout.NORTH);
        JTextField field = new JTextField(initial == null ? "" : initial);
        field.setBackground(INPUT);
        field.setForeground(TEXT);
        field.setCaretColor(TEXT);
        field.setFont(font(Font.PLAIN, 13.5f));
        field.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(BORDER, 1, true),
                new EmptyBorder(8, 12, 8, 12)));
        root.add(field, BorderLayout.CENTER);
        final String[] result = {null};
        JPanel btns = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 0));
        btns.setOpaque(false);
        PillButton cancel = new PillButton("Отмена", new Color(0x2A3A57), TEXT);
        PillButton ok = new PillButton("Сохранить", ACCENT_DARK, Color.WHITE);
        cancel.addActionListener(e -> dlg.dispose());
        ok.addActionListener(e -> { result[0] = field.getText(); dlg.dispose(); });
        btns.add(cancel);
        btns.add(ok);
        root.add(btns, BorderLayout.SOUTH);
        dlg.setContentPane(root);
        dlg.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        dlg.getRootPane().setDefaultButton(ok);
        dlg.getRootPane().registerKeyboardAction(e -> dlg.dispose(),
                KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), JComponent.WHEN_IN_FOCUSED_WINDOW);
        dlg.pack();
        dlg.setSize(Math.max(560, dlg.getWidth()), dlg.getHeight());
        dlg.setLocationRelativeTo(parent);
        dlg.setVisible(true);
        return result[0];
    }

    // ---------------------------------------------------------------- context menu

    /** Пустая тёмная основа всплывающего меню (правая кнопка мыши). */
    public static JPopupMenu popup() {
        // Фон рисуем сами: стандартный UI меню (Windows Look&Feel) игнорирует setBackground
        // и заливает меню светлой подложкой, на которой светлый текст не читается.
        JPopupMenu pm = new JPopupMenu() {
            @Override protected void paintComponent(Graphics g) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setColor(CARD);
                g2.fillRect(0, 0, getWidth(), getHeight());
                g2.dispose();
            }
        };
        pm.setUI(new javax.swing.plaf.basic.BasicPopupMenuUI());
        pm.setOpaque(true);
        pm.setBackground(CARD);
        pm.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(BORDER, 1, true),
                new EmptyBorder(6, 6, 6, 6)));
        return pm;
    }

    /** Пункт всплывающего меню; action == null — неактивный пункт-подпись. */
    public static JMenuItem item(String text, Runnable action) {
        return item(text, action, action != null);
    }

    public static JMenuItem item(String text, Runnable action, boolean enabled) {
        JMenuItem mi = new JMenuItem(text);
        mi.setUI(new BasicMenuItemUI() {
            @Override
            protected void paintBackground(Graphics g, JMenuItem it, Color bgColor) {
                // Всегда закрашиваем фон пункта: иначе при наведении/перерисовке старый текст
                // и подсветка остаются и надписи накладываются друг на друга.
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setColor(CARD);
                g2.fillRect(0, 0, it.getWidth(), it.getHeight());
                if (it.isArmed() && it.isEnabled()) {
                    g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                    g2.setColor(new Color(0x24395A));
                    g2.fillRoundRect(0, 0, it.getWidth(), it.getHeight(), 10, 10);
                }
                g2.dispose();
            }
        });
        mi.setOpaque(true);
        mi.setFont(font(Font.PLAIN, 13.5f));
        mi.setForeground(TEXT);
        mi.setBackground(CARD);
        mi.setBorder(new EmptyBorder(7, 12, 7, 16));
        mi.setEnabled(enabled);
        if (action != null && enabled) mi.addActionListener(e -> action.run());
        return mi;
    }

    /** Тонкий разделитель для всплывающего меню. */
    public static JComponent menuSeparator() {
        JPanel p = new JPanel() {
            @Override protected void paintComponent(Graphics g) {
                g.setColor(BORDER);
                g.fillRect(6, getHeight() / 2, Math.max(0, getWidth() - 12), 1);
            }
        };
        p.setOpaque(false);
        p.setPreferredSize(new Dimension(10, 9));
        p.setMaximumSize(new Dimension(Integer.MAX_VALUE, 9));
        return p;
    }

    /** Копирует текст в системный буфер обмена. */
    public static void copyText(String s) {
        try {
            Toolkit.getDefaultToolkit().getSystemClipboard()
                    .setContents(new java.awt.datatransfer.StringSelection(s == null ? "" : s), null);
        } catch (Exception ignored) {}
    }

    /** Привязывает обработчик правого клика к компоненту и всем его дочерним элементам. */
    public static void onRightClick(JComponent root, java.util.function.Consumer<java.awt.event.MouseEvent> handler) {
        installRightClick(root, handler);
    }

    private static void installRightClick(Component c, java.util.function.Consumer<java.awt.event.MouseEvent> handler) {
        c.addMouseListener(new java.awt.event.MouseAdapter() {
            private long lastTrigger = 0L;

            private void open(java.awt.event.MouseEvent e) {
                closePopups();
                handler.accept(e);
            }

            @Override public void mousePressed(java.awt.event.MouseEvent e) {
                boolean right = e.getButton() == java.awt.event.MouseEvent.BUTTON3 || e.isPopupTrigger();
                if (!right) return;
                lastTrigger = System.currentTimeMillis();
                open(e);
            }

            @Override public void mouseReleased(java.awt.event.MouseEvent e) {
                if (!e.isPopupTrigger()) return;
                // Отпускание той же правой кнопки, на которой меню уже открылось, второе меню не открывает.
                if (System.currentTimeMillis() - lastTrigger < 600L) return;
                open(e);
            }
        });
        if (c instanceof Container ct) {
            for (Component ch : ct.getComponents()) installRightClick(ch, handler);
        }
    }

    /** Закрывает уже открытые всплывающие меню (чтобы новое не накладывалось на старое). */
    public static void closePopups() {
        try { javax.swing.MenuSelectionManager.defaultManager().clearSelectedPath(); } catch (Exception ignored) {}
        for (Window w : Window.getWindows()) {
            if (w instanceof JWindow jw && jw.isVisible()) {
                JPopupMenu pm = findPopupIn(w);
                if (pm != null) pm.setVisible(false);
            }
        }
    }

    private static JPopupMenu findPopupIn(Component c) {
        if (c instanceof JPopupMenu pm) return pm;
        if (c instanceof Container ct) {
            for (Component ch : ct.getComponents()) {
                JPopupMenu pm = findPopupIn(ch);
                if (pm != null) return pm;
            }
        }
        return null;
    }

    /** Компонент, на котором показать меню (источник события мыши). */
    public static Component invokerOf(java.awt.event.MouseEvent e, Component fallback) {
        Object src = e.getSource();
        return src instanceof Component ? (Component) src : fallback;
    }

    // ---------------------------------------------------------------- async

    /** Запускает работу в фоне; onDone выполняется в EDT. */
    public static void async(Runnable work, Runnable onDone) {
        Thread t = new Thread(() -> {
            try {
                work.run();
            } catch (Throwable ex) {
                System.err.println("Ошибка фоновой задачи: " + ex);
            } finally {
                if (onDone != null) SwingUtilities.invokeLater(onDone);
            }
        }, "pc-care-worker");
        t.setDaemon(true);
        t.start();
    }

    public static String yesNo(boolean v) { return v ? "да" : "нет"; }
}
