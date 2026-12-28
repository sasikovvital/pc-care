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
    // Стиль CookieVault: тёмно-синие поверхности, фиолетово-синие градиенты и мягкие акценты.
    public static final Color BG = new Color(0x0D0F16);
    public static final Color BG_ELEV = new Color(0x12151F);
    public static final Color SIDEBAR = new Color(0x0A0C12);
    public static final Color SIDEBAR_ACTIVE = new Color(0x1A2036);
    public static final Color SIDEBAR_HOVER = new Color(0x141A2A);
    public static final Color CARD = new Color(0x171B27);
    public static final Color SURFACE = new Color(0x171B27);
    public static final Color CARD_ROW = new Color(0x1E2332);
    public static final Color SURFACE_2 = new Color(0x1E2332);
    public static final Color SURFACE_3 = new Color(0x272E44);
    public static final Color ROW_ALT = new Color(0x1A1F2D);
    public static final Color HOVER = new Color(0x232A3F);
    public static final Color INPUT = new Color(0x12151F);
    public static final Color BORDER = new Color(0x2A3149);
    public static final Color BORDER_SOFT = new Color(0x212739);
    public static final Color ACCENT = new Color(0x7B61FF);
    public static final Color ACCENT_2 = new Color(0x4F8DFF);
    public static final Color ACCENT_DARK = new Color(0x7B61FF);
    public static final Color ACCENT_PRESSED = new Color(0x5E48D9);
    public static final Color TEXT = new Color(0xECEFF8);
    public static final Color TEXT_2 = new Color(0xB8C0D6);
    public static final Color MUTED = new Color(0x7C86A2);
    public static final Color FAINT = new Color(0x566079);
    public static final Color SUCCESS = new Color(0x34D399);
    public static final Color SUCCESS_DARK = new Color(0x19B37A);
    public static final Color DANGER = new Color(0xF87171);
    public static final Color DANGER_DARK = new Color(0xA8374A);
    public static final Color WARN = new Color(0xFBBF24);
    public static final Color WARNING = new Color(0xFBBF24);
    public static final Color CYAN = new Color(0x38BDF8);
    public static final Color SELECTION = new Color(0x2B3358);
    public static final Color TIP_BG = new Color(0x231F10);
    public static final Color TIP_BORDER = new Color(0x5C4A16);
    public static final Color SAFE_BG = new Color(0x10251F);
    public static final Color SAFE_BORDER = new Color(0x1F6F5C);
    public static final Color SAFE_TEXT = new Color(0x86EFC5);
    public static final Color NEON_CYAN = CYAN;
    public static final Color NEON_MAGENTA = new Color(0xE879F9);
    public static final Color NEON_PURPLE = new Color(0xA78BFA);
    public static final Color NEON_PINK = new Color(0xF472B6);
    public static final Color NEON_LIME = new Color(0x34D399);
    public static final Color COOKIE = new Color(0xF6C453);
    public static final Color HISTORY = new Color(0x60A5FA);
    public static final Color MEDIA = new Color(0xF472B6);
    public static final Color ARCHIVE = new Color(0x34D399);
    public static final Color BLUE = new Color(0x4F8DFF);

    private static final String FONT = "Segoe UI";
    public static final String FAMILY = FONT;
    public static final String MONO = "Consolas";

    private Theme() {}

    public static Font font(int style, float size) {
        return new Font(FAMILY, style, 12).deriveFont(style, size);
    }

    public static Font mono(float size) {
        return new Font(MONO, Font.PLAIN, 12).deriveFont(size);
    }

    public static Graphics2D prep(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g2.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        g2.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        return g2;
    }

    public static void fillRound(Graphics2D g, double x, double y, double w, double h, double r, Color c) {
        if (w <= 0 || h <= 0) return;
        double rr = Math.min(r, Math.min(w, h) / 2.0);
        g.setColor(c);
        g.fill(new RoundRectangle2D.Double(x, y, w, h, rr * 2, rr * 2));
    }

    public static void drawRound(Graphics2D g, double x, double y, double w, double h, double r, Color c, float stroke) {
        if (w <= 2 || h <= 2) return;
        double rr = Math.min(r, Math.min(w, h) / 2.0);
        g.setColor(c);
        g.setStroke(new BasicStroke(stroke));
        g.draw(new RoundRectangle2D.Double(x + stroke / 2f, y + stroke / 2f, w - stroke, h - stroke, rr * 2, rr * 2));
    }

    public static void gradientRound(Graphics2D g, double x, double y, double w, double h, double r, Color c1, Color c2, boolean horizontal) {
        if (w <= 0 || h <= 0) return;
        double rr = Math.min(r, Math.min(w, h) / 2.0);
        RoundRectangle2D shape = new RoundRectangle2D.Double(x, y, w, h, rr * 2, rr * 2);
        g.setPaint(horizontal ? new GradientPaint((float) x, (float) y, c1, (float) (x + w), (float) y, c2)
                : new GradientPaint((float) x, (float) y, c1, (float) x, (float) (y + h), c2));
        g.fill(shape);
    }

    public static Color alpha(Color c, int a) {
        if (c == null) return new Color(0, 0, 0, a);
        return new Color(c.getRed(), c.getGreen(), c.getBlue(), Math.max(0, Math.min(255, a)));
    }

    public static Color mix(Color a, Color b, double t) {
        if (a == null) a = SURFACE;
        if (b == null) b = TEXT;
        return new Color(
                (int) Math.round(a.getRed() + (b.getRed() - a.getRed()) * t),
                (int) Math.round(a.getGreen() + (b.getGreen() - a.getGreen()) * t),
                (int) Math.round(a.getBlue() + (b.getBlue() - a.getBlue()) * t),
                (int) Math.round(a.getAlpha() + (b.getAlpha() - a.getAlpha()) * t));
    }

    public static Color lighten(Color c, double t) { return mix(c, Color.WHITE, t); }
    public static Color darken(Color c, double t) { return mix(c, Color.BLACK, t); }

    public static Color fromHex(String hex, Color fallback) {
        if (hex == null) return fallback;
        try {
            String h = hex.startsWith("#") ? hex.substring(1) : hex;
            return new Color(Integer.parseInt(h, 16));
        } catch (Exception e) {
            return fallback;
        }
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
            this(radius, fill, BORDER_SOFT);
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
            Graphics2D g2 = prep(g);
            int w = getWidth(), h = getHeight();
            boolean card = fill != null && radius >= 12
                    && (fill.equals(CARD) || fill.equals(SURFACE) || fill.equals(BG_ELEV));
            if (fillBottom != null) {
                gradientRound(g2, 0, 0, w, h, radius, fill, fillBottom, false);
            } else if (card) {
                // мягкий объём: чуть светлее сверху, глубже снизу
                gradientRound(g2, 0, 0, w, h, radius, lighten(fill, 0.022), darken(fill, 0.07), false);
            } else if (fill != null) {
                fillRound(g2, 0, 0, w, h, radius, fill);
            }
            if (border != null) {
                drawRound(g2, 0.5, 0.5, w - 1, h - 1, Math.max(2, radius - 0.5), border, 1f);
            }
            if (card && w > radius * 2 + 4) {
                g2.setPaint(new GradientPaint(radius, 1, alpha(Color.WHITE, 22), w * 0.62f, 1, alpha(Color.WHITE, 0)));
                g2.fillRect(radius, 1, w - radius * 2, 1);
            }
            g2.dispose();
            super.paintComponent(g);
        }
    }

    /** Кнопка в стиле CookieVault: оригинальный UiButton с авто-подбором стиля. */
    @SuppressWarnings({"serial", "this-escape"})
    public static class PillButton extends UiButton {
        private static Style mapStyle(Color bg) {
            if (bg == null) return Style.SECONDARY;
            if (bg.equals(SUCCESS) || bg.equals(SUCCESS_DARK)) return Style.SUCCESS;
            if (bg.equals(ACCENT_DARK) || bg.equals(ACCENT) || bg.equals(ACCENT_PRESSED) || bg.equals(new Color(0x4C1D95))) return Style.PRIMARY;
            int r = bg.getRed(), g = bg.getGreen(), b = bg.getBlue();
            if (r > g * 1.35f && r > b * 1.05f) return Style.DANGER;
            return Style.SECONDARY;
        }

        public PillButton(String text, Color bg, Color fg) {
            super(text, null, mapStyle(bg));
            if (bg != null && bg.equals(new Color(0x4C1D95))) tint(MEDIA);
            else if (mapStyle(bg) == Style.PRIMARY) tint(ACCENT);
        }

        public PillButton(String text, Color bg, Color fg, Icon icon) {
            this(text, bg, fg);
            String name = iconName(icon);
            if (name != null) setIconName(name);
        }

        private static String iconName(Icon icon) {
            if (icon instanceof EmojiIcon ei) return EmojiIcon.iconName(ei.glyph());
            return null;
        }
    }
    /**
     * Кнопка-категория с выпадающим меню: по клику открывает тёмное меню с пунктами
     * своей группы, чтобы не занимать место рядами кнопок.
     */
    @SuppressWarnings({"serial", "this-escape"})
    public static class MenuButton extends PillButton {
        private final java.util.function.Consumer<JPopupMenu> builder;

        public MenuButton(String text, Color bg, Color fg, String icon, java.util.function.Consumer<JPopupMenu> builder) {
            super(text, bg, fg);
            this.builder = builder;
            setIconName(icon);
            withChevron();
            addActionListener(e -> openMenu());
        }

        /** Открывает меню прямо под кнопкой. */
        public void openMenu() {
            JPopupMenu pm = popup();
            if (builder != null) builder.accept(pm);
            if (pm.getComponentCount() == 0) return;
            pm.show(this, 0, getHeight() + 2);
        }
    }
    /** Векторная галочка-стрелка вниз (не зависит от шрифта и эмодзи). */
    public static void paintChevronDown(Graphics2D g, double cx, double cy, double halfWidth, Color color) {
        if (g == null) return;
        java.awt.Stroke old = g.getStroke();
        g.setColor(color);
        g.setStroke(new java.awt.BasicStroke(1.7f, java.awt.BasicStroke.CAP_ROUND, java.awt.BasicStroke.JOIN_ROUND));
        java.awt.geom.Path2D.Double p = new java.awt.geom.Path2D.Double();
        p.moveTo(cx - halfWidth, cy - halfWidth * 0.42);
        p.lineTo(cx, cy + halfWidth * 0.55);
        p.lineTo(cx + halfWidth, cy - halfWidth * 0.42);
        g.draw(p);
        g.setStroke(old);
    }

    /** Кнопка бокового меню с подсветкой активного пункта. */
    @SuppressWarnings({"serial", "this-escape"})
    public static class SideButton extends JButton {
        private final String glyph;
        private boolean active;
        private boolean hover;

        public SideButton(String icon, String text) {
            super(text);
            this.glyph = icon == null ? "" : icon;
            setUI(new BasicButtonUI());
            setContentAreaFilled(false);
            setBorderPainted(false);
            setFocusPainted(false);
            setOpaque(false);
            setRolloverEnabled(false);
            setFont(font(Font.PLAIN, 13.5f));
            setForeground(TEXT_2);
            setBorder(new EmptyBorder(0, 26, 0, 12));
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            setMaximumSize(new Dimension(Integer.MAX_VALUE, 36));
            setPreferredSize(new Dimension(214, 36));
            setMinimumSize(new Dimension(160, 36));
            addMouseListener(new java.awt.event.MouseAdapter() {
                @Override public void mouseEntered(java.awt.event.MouseEvent e) { hover = true; repaint(); }
                @Override public void mouseExited(java.awt.event.MouseEvent e) { hover = false; repaint(); }
            });
            getAccessibleContext().setAccessibleName(text);
        }

        public void setActive(boolean a) {
            if (active != a) {
                active = a;
                setForeground(a ? Color.WHITE : TEXT_2);
                repaint();
            }
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = prep(g0);
            int w = getWidth(), h = getHeight();
            double x = 10, y = 2, bw = Math.max(0, w - 20), bh = Math.max(0, h - 4);
            if (active) {
                gradientRound(g, x, y, bw, bh, 10, new Color(0x2F2759), new Color(0x1C2C50), true);
                drawRound(g, x + 0.5, y + 0.5, bw - 1, bh - 1, 9.5, alpha(ACCENT, 155), 1f);
                fillRound(g, x + 4, y + 9, 3, Math.max(0, bh - 18), 1.5, ACCENT);
            } else if (hover) {
                fillRound(g, x, y, bw, bh, 10, new Color(0x191E2E));
                drawRound(g, x + 0.5, y + 0.5, bw - 1, bh - 1, 9.5, alpha(ACCENT, 46), 1f);
            }
            int iconSize = 16;
            double iconX = x + 14;
            double iconY = (h - iconSize) / 2.0;
            String name = EmojiIcon.iconName(glyph);
            Color iconColor = active ? lighten(ACCENT, 0.42) : hover ? TEXT_2 : MUTED;
            if (name != null) {
                Icons.paint(g, name, iconX, iconY, iconSize, iconColor);
            } else if (!glyph.isEmpty()) {
                g.setFont(emojiFont(14f));
                FontMetrics efm = g.getFontMetrics();
                g.setColor(iconColor);
                g.drawString(glyph, (float) iconX, (float) (h / 2.0 + (efm.getAscent() - efm.getDescent()) / 2.0 - 1));
            }
            Font f = font(active ? Font.BOLD : Font.PLAIN, 13.5f);
            g.setFont(f);
            FontMetrics fm = g.getFontMetrics();
            g.setColor(active ? Color.WHITE : hover ? TEXT : TEXT_2);
            String t = getText() == null ? "" : getText();
            int tx = (int) Math.round(iconX + iconSize + 10);
            int ty = (int) Math.round((h + fm.getAscent() - fm.getDescent()) / 2.0);
            g.drawString(t, tx, ty);
            if (isFocusOwner()) drawRound(g, 1.5, 1.5, w - 3, h - 3, 9, alpha(ACCENT, 105), 1.1f);
            g.dispose();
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

        public String glyph() { return glyph; }

        public static String iconName(String g) {
            if (g == null) return null;
            return switch (g) {
                case "🏠" -> "home"; case "🧹" -> "sparkles"; case "🚀" -> "rocket"; case "📊" -> "activity";
                case "🧰" -> "box"; case "📦" -> "grid"; case "🛡" -> "shield"; case "🐍" -> "terminal";
                case "📄" -> "file"; case "🌐" -> "globe"; case "🖥", "🖥️" -> "monitor";
                case "🔧", "⚙" -> "sliders"; case "🛠" -> "wrench"; case "💾" -> "save";
                case "🍪" -> "cookie"; case "🕘" -> "history"; case "🖼", "🖼️" -> "image";
                case "🎵" -> "music"; case "🎬" -> "media"; case "📥" -> "download"; case "🔄" -> "refresh";
                case "📋" -> "copy"; case "📤" -> "external"; case "👁" -> "eye"; case "🔒", "🔓" -> "lock";
                case "⚠", "⚠️", "ℹ" -> "info"; case "❓" -> "help"; case "🧩" -> "media";
                case "✖", "×", "❌", "✕" -> "close"; case "✔", "✅" -> "check"; case "🔍" -> "search";
                case "📁", "📂" -> "folder"; case "🗑", "🗑️" -> "trash"; case "⚡" -> "bolt";
                case "🔗" -> "link"; case "⏸" -> "pause"; case "▶" -> "play"; case "🔊" -> "volume";
                default -> null;
            };
        }

        @Override
        public void paintIcon(Component c, Graphics g, int x, int y) {
            String nm = iconName(glyph);
            Graphics2D g2 = (Graphics2D) g.create();
            Color col = c != null ? c.getForeground() : TEXT;
            if (nm != null) {
                Icons.paint(g2, nm, x + 3, y + 3, size, col);
                g2.dispose();
                return;
            }
            g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setFont(emojiFont(size));
            FontMetrics fm = g2.getFontMetrics();
            g2.setColor(col);
            int baseline = y + (getIconHeight() - fm.getHeight()) / 2 + fm.getAscent();
            g2.drawString(glyph, x + 3, baseline);
            g2.dispose();
        }
    }

    /** Плитка с иконкой на градиентной подложке: заголовки экранов, уведомления, карточки. */
    @SuppressWarnings({"serial", "this-escape"})
    public static class IconTile extends JComponent {
        private final String glyph;
        private final int box;
        private final Color accent;

        public IconTile(String glyph, int box) { this(glyph, box, ACCENT); }

        public IconTile(String glyph, int box, Color accent) {
            this.glyph = glyph == null ? "" : glyph;
            this.box = Math.max(16, box);
            this.accent = accent == null ? ACCENT : accent;
            setOpaque(false);
            setPreferredSize(new Dimension(this.box, this.box));
            setMinimumSize(new Dimension(this.box, this.box));
            setMaximumSize(new Dimension(this.box, this.box));
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = prep(g0);
            int s = Math.min(box, Math.min(getWidth(), getHeight()));
            if (s <= 0) { g.dispose(); return; }
            double r = Math.max(8, s * 0.30);
            gradientRound(g, 0, 0, s, s, r, mix(SURFACE_2, accent, 0.28), mix(SURFACE, accent, 0.08), false);
            drawRound(g, 0.5, 0.5, s - 1, s - 1, r - 0.5, alpha(accent, 115), 1f);
            int iconSize = Math.round(s * 0.46f);
            Color col = lighten(accent, 0.45);
            String nm = EmojiIcon.iconName(glyph);
            if (nm != null) {
                double start = (s - (iconSize + 6)) / 2.0 + 3;
                Icons.paint(g, nm, start, start, iconSize, col);
            } else if (!glyph.isEmpty()) {
                g.setFont(emojiFont(iconSize));
                FontMetrics fm = g.getFontMetrics();
                g.setColor(col);
                float tx = (s - fm.stringWidth(glyph)) / 2f;
                float ty = s / 2f + (fm.getAscent() - fm.getDescent()) / 2f;
                g.drawString(glyph, tx, ty);
            }
            g.dispose();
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
                g2.setColor(selected ? alpha(ACCENT, 38) : alpha(SURFACE_2, 190));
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
        s.setBackground(BORDER_SOFT);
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

    /** Тёмные тултипы, меню и поля как в CookieVault. */
    public static void installDefaults() {
        Font f = font(Font.PLAIN, 13f);
        UIManager.put("ToolTip.font", font(Font.PLAIN, 12f));
        UIManager.put("ToolTip.background", new javax.swing.plaf.ColorUIResource(new Color(0x2B3249)));
        UIManager.put("ToolTip.foreground", new javax.swing.plaf.ColorUIResource(TEXT));
        UIManager.put("ToolTip.border", BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(new Color(0x3D4664), 1), new EmptyBorder(6, 10, 6, 10)));
        UIManager.put("PopupMenu.background", new javax.swing.plaf.ColorUIResource(SURFACE_2));
        UIManager.put("PopupMenu.foreground", new javax.swing.plaf.ColorUIResource(TEXT));
        UIManager.put("PopupMenu.border", BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(BORDER, 1), new EmptyBorder(5, 5, 5, 5)));
        UIManager.put("MenuItem.font", f);
        UIManager.put("MenuItem.background", new javax.swing.plaf.ColorUIResource(SURFACE_2));
        UIManager.put("MenuItem.foreground", new javax.swing.plaf.ColorUIResource(TEXT));
        UIManager.put("MenuItem.selectionBackground", new javax.swing.plaf.ColorUIResource(new Color(0x343D5E)));
        UIManager.put("MenuItem.selectionForeground", new javax.swing.plaf.ColorUIResource(Color.WHITE));
        UIManager.put("MenuItem.disabledForeground", new javax.swing.plaf.ColorUIResource(FAINT));
        UIManager.put("Menu.font", f);
        UIManager.put("Menu.background", new javax.swing.plaf.ColorUIResource(SURFACE_2));
        UIManager.put("Menu.foreground", new javax.swing.plaf.ColorUIResource(TEXT));
        UIManager.put("TextField.font", f);
        UIManager.put("TextField.caretForeground", new javax.swing.plaf.ColorUIResource(ACCENT_2));
        UIManager.put("TextField.foreground", new javax.swing.plaf.ColorUIResource(TEXT));
        UIManager.put("TextField.background", new javax.swing.plaf.ColorUIResource(SURFACE_2));
        UIManager.put("TextField.selectionBackground", new javax.swing.plaf.ColorUIResource(new Color(0x3A4677)));
        UIManager.put("TextField.selectionForeground", new javax.swing.plaf.ColorUIResource(Color.WHITE));
        UIManager.put("Label.font", f);
        UIManager.put("Button.font", f);
        UIManager.put("ScrollBar.width", 10);
        UIManager.put("ScrollBarUI", FlatScrollBarUI.class.getName());
    }

    /** Контекстное меню с копированием/выделением для любого текстового поля. */
    public static void installTextPopup(javax.swing.text.JTextComponent tc) {
        if (tc == null) return;
        JPopupMenu pm = popup();
        pm.add(item("Копировать", tc::copy));
        if (tc.isEditable()) {
            pm.add(item("Вырезать", tc::cut));
            pm.add(item("Вставить", tc::paste));
            pm.add(menuSeparator());
            pm.add(item("Очистить", () -> tc.setText("")));
        }
        pm.add(menuSeparator());
        pm.add(item("Выделить всё", tc::selectAll));
        tc.setComponentPopupMenu(pm);
    }

    /**
     * Делает все полосы прокрутки в дереве компонентов тонкими и без стрелок.
     * UIManager-подмена ScrollBarUI в Windows Look&Feel не срабатывает, поэтому ставим UI напрямую.
     */
    public static void installFlatScrollBars(Component root) {
        if (root == null) return;
        if (root instanceof JScrollBar sb) {
            if (!(sb.getUI() instanceof FlatScrollBarUI)) sb.setUI(new FlatScrollBarUI());
        } else if (root instanceof JScrollPane sp) {
            installFlatScrollBars(sp.getVerticalScrollBar());
            installFlatScrollBars(sp.getHorizontalScrollBar());
        }
        if (root instanceof Container ct) {
            for (Component ch : ct.getComponents()) installFlatScrollBars(ch);
        }
    }

    /** Рекурсивно вешает меню копирования на все текстовые поля контейнера. */
    public static void installCopyRecursively(Component root) {
        if (root == null) return;
        if (root instanceof javax.swing.text.JTextComponent tc) installTextPopup(tc);
        if (root instanceof Container ct) {
            for (Component ch : ct.getComponents()) installCopyRecursively(ch);
        }
    }

    /** Заголовок диалога с градиентной иконкой CookieVault. */
    private static JPanel dialogHeader(String iconGlyph, String title) {
        JPanel head = new JPanel(new BorderLayout(12, 0));
        head.setOpaque(false);
        JComponent badge = new JComponent() {
            {
                setPreferredSize(new Dimension(36, 36));
                setForeground(Color.WHITE);
                setOpaque(false);
            }
            @Override protected void paintComponent(Graphics g) {
                Graphics2D g2 = prep(g);
                gradientRound(g2, 0, 0, getWidth(), getHeight(), 11, ACCENT, ACCENT_2, true);
                new EmojiIcon(iconGlyph, 15).paintIcon(this, g2, (getWidth() - 21) / 2, (getHeight() - 21) / 2);
                g2.dispose();
            }
        };
        JLabel t = new JLabel(title);
        t.setFont(font(Font.BOLD, 16f));
        t.setForeground(TEXT);
        head.add(badge, BorderLayout.WEST);
        head.add(t, BorderLayout.CENTER);
        return head;
    }

    /** Текстовое поле вывода (лог операций). */
    public static JTextArea outputArea(int rows) {
        JTextArea ta = new JTextArea(rows, 60);
        ta.setEditable(false);
        ta.setFont(new Font("Consolas", Font.PLAIN, 13));
        ta.setBackground(INPUT);
        ta.setForeground(TEXT_2);
        ta.setCaretColor(TEXT);
        ta.setBorder(new EmptyBorder(12, 14, 12, 14));
        ta.setLineWrap(true);
        ta.setWrapStyleWord(true);
        installTextPopup(ta);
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

    /** Заголовок экрана: иконка в плитке + название (без подзаголовка и плашек). */
    public static JPanel screenHeader(String emoji, String title, String subtitle) {
        return screenHeader(emoji, title, subtitle, null);
    }

    /**
     * Заголовок экрана: только значок и название. Текст подзаголовка и подсказка
     * переносятся в окно справки, которое открывается кнопкой «?».
     */
    public static JPanel screenHeader(String emoji, String title, String subtitle, String helpHtml) {
        JPanel p = new JPanel(new BorderLayout(16, 0));
        p.setOpaque(false);
        JPanel west = new JPanel(new BorderLayout());
        west.setOpaque(false);
        west.add(new IconTile(emoji, 48), BorderLayout.NORTH);
        p.add(west, BorderLayout.WEST);
        JPanel texts = new JPanel(new BorderLayout());
        texts.setOpaque(false);
        JLabel t = h1(title);
        t.setFont(font(Font.BOLD, 24f));
        // Название прижато к левому краю сразу за значком — в одну строку по вертикальному центру.
        texts.add(t, BorderLayout.WEST);
        p.add(texts, BorderLayout.CENTER);
        String help = ((subtitle == null ? "" : subtitle.trim()));
        if (helpHtml != null && !helpHtml.isBlank()) help = help.isEmpty() ? helpHtml : help + "<br><br>" + helpHtml;
        if (!help.isBlank()) {
            JPanel east = new JPanel(new BorderLayout());
            east.setOpaque(false);
            JPanel btnWrap = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 4));
            btnWrap.setOpaque(false);
            btnWrap.add(helpButton(title, help));
            east.add(btnWrap, BorderLayout.NORTH);
            p.add(east, BorderLayout.EAST);
        }
        p.setAlignmentX(Component.LEFT_ALIGNMENT);
        return p;
    }

    /** Маленькая круглая кнопка «?»: открывает окно с подсказкой. */
    public static JComponent helpButton(String title, String helpHtml) {
        return new HelpButton(title, helpHtml);
    }

    @SuppressWarnings({"serial", "this-escape"})
    private static final class HelpButton extends JComponent {
        private final String title;
        private final String helpHtml;
        private boolean hover;

        HelpButton(String title, String helpHtml) {
            this.title = title == null ? "Подсказка" : title;
            this.helpHtml = helpHtml == null ? "" : helpHtml;
            setOpaque(false);
            setPreferredSize(new Dimension(28, 28));
            setMinimumSize(new Dimension(28, 28));
            setMaximumSize(new Dimension(28, 28));
            setToolTipText("Подсказка");
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            addMouseListener(new java.awt.event.MouseAdapter() {
                @Override public void mouseEntered(java.awt.event.MouseEvent e) { hover = true; repaint(); }
                @Override public void mouseExited(java.awt.event.MouseEvent e) { hover = false; repaint(); }
                @Override public void mouseClicked(java.awt.event.MouseEvent e) {
                    if (SwingUtilities.isLeftMouseButton(e)) Theme.info(HelpButton.this, getTitle(), helpHtml);
                }
            });
        }

        private String getTitle() { return title; }

        @Override protected void paintComponent(Graphics g0) {
            Graphics2D g = prep(g0);
            int w = getWidth(), h = getHeight();
            fillRound(g, 0, 0, w, h, w / 2.0, hover ? SURFACE_3 : new Color(0x141824));
            drawRound(g, 0.5, 0.5, w - 1, h - 1, w / 2.0, hover ? BORDER : BORDER_SOFT, 1f);
            g.setFont(font(Font.BOLD, 15f));
            FontMetrics fm = g.getFontMetrics();
            String q = "?";
            g.setColor(hover ? TEXT : TEXT_2);
            g.drawString(q, (w - fm.stringWidth(q)) / 2f, (h + fm.getAscent() - fm.getDescent()) / 2f);
            g.dispose();
        }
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

        JPanel top = new JPanel(new BorderLayout(0, 14));
        top.setOpaque(false);
        top.add(dialogHeader(danger ? "⚠" : "❓", title), BorderLayout.NORTH);
        top.add(htmlLabel(message, 500, 14f, TEXT), BorderLayout.CENTER);
        root.add(top, BorderLayout.CENTER);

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
        JPanel top = new JPanel(new BorderLayout(0, 14));
        top.setOpaque(false);
        top.add(dialogHeader("ℹ", title), BorderLayout.NORTH);
        top.add(htmlLabel(message, 500, 14f, TEXT), BorderLayout.CENTER);
        root.add(top, BorderLayout.CENTER);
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
        JPanel top = new JPanel(new BorderLayout(0, 12));
        top.setOpaque(false);
        top.add(dialogHeader("✎", title), BorderLayout.NORTH);
        top.add(htmlLabel(message, 520, 13f, TEXT), BorderLayout.CENTER);
        root.add(top, BorderLayout.NORTH);
        JTextField field = new JTextField(initial == null ? "" : initial);
        field.setBackground(INPUT);
        field.setForeground(TEXT);
        field.setCaretColor(TEXT);
        field.setFont(font(Font.PLAIN, 13.5f));
        field.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(BORDER, 1, true),
                new EmptyBorder(8, 12, 8, 12)));
        installTextPopup(field);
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

    /** Запускает работу в фоне; onDone выполняется в EDT. Показывает системный прогресс. */
    public static void async(Runnable work, Runnable onDone) {
        final boolean track = TraySupport.isInstalled();
        if (track) TraySupport.beginBusy("выполняется операция…");
        Thread t = new Thread(() -> {
            try {
                work.run();
            } catch (Throwable ex) {
                System.err.println("Ошибка фоновой задачи: " + ex);
            } finally {
                if (track) TraySupport.endBusy();
                if (onDone != null) SwingUtilities.invokeLater(onDone);
            }
        }, "pc-care-worker");
        t.setDaemon(true);
        t.start();
    }

    public static String yesNo(boolean v) { return v ? "да" : "нет"; }
}
