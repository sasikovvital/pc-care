package com.pccare;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.util.Map;

/** Общие элементы карточек в стиле галереи (4 карточки в ряд) для разделов PC Care. */
@SuppressWarnings("serial")
final class Cards {
    private Cards() {}

    static JPanel grid() {
        JPanel p = new JPanel(new GridLayout(0, 4, 14, 14));
        p.setOpaque(false);
        p.setAlignmentX(Component.LEFT_ALIGNMENT);
        return p;
    }

    static void finish(JPanel grid, boolean empty) {
        grid.setLayout(empty ? new GridLayout(1, 1, 0, 0) : new GridLayout(0, 4, 14, 14));
        grid.revalidate();
        grid.repaint();
        grid.setMaximumSize(new Dimension(Integer.MAX_VALUE, grid.getPreferredSize().height));
    }

    static JLabel emptyLabel(String text) {
        JLabel l = Theme.plain(text, 14f, Theme.MUTED);
        l.setHorizontalAlignment(SwingConstants.CENTER);
        l.setBorder(new EmptyBorder(24, 0, 24, 0));
        return l;
    }

    static String shorten(String s, int max) {
        if (s == null) return "";
        String t = s.replace("\r", " ").replace("\n", " ").trim();
        return t.length() > max ? t.substring(0, max - 1) + "…" : t;
    }

    static Theme.RoundedPanel card(boolean selected) {
        Theme.RoundedPanel c = new Theme.RoundedPanel(14, Theme.CARD, selected ? Theme.ACCENT : Theme.BORDER_SOFT);
        c.setLayout(new BorderLayout(0, 8));
        c.setBorder(new EmptyBorder(9, 9, 9, 9));
        c.setPreferredSize(new Dimension(258, 262));
        return c;
    }

    static JLabel title(String text) {
        JLabel t = new JLabel(shorten(text, 26));
        t.setFont(Theme.font(Font.BOLD, 15f));
        t.setForeground(Theme.TEXT);
        return t;
    }

    static JComponent badge(String text, Color color) {
        Theme.RoundedPanel p = new Theme.RoundedPanel(10, Theme.alpha(color, 40), Theme.alpha(color, 190));
        p.setLayout(new BorderLayout());
        p.setBorder(new EmptyBorder(2, 9, 2, 9));
        p.add(Theme.plain(text, 11.5f, color), BorderLayout.CENTER);
        return p;
    }

    /**
     * Нижняя часть карточки: название + бейдж справа (вес/статус), описание и кнопки-иконки.
     */
    static JPanel bottom(String titleText, String badgeText, Color badgeColor, String descHtml, Component... buttons) {
        JPanel bottom = new JPanel(new BorderLayout(0, 4));
        bottom.setOpaque(false);
        JPanel top = new JPanel(new BorderLayout(6, 0));
        top.setOpaque(false);
        top.add(title(titleText), BorderLayout.CENTER);
        if (badgeText != null && !badgeText.isEmpty() && badgeColor != null) {
            top.add(badge(badgeText, badgeColor), BorderLayout.EAST);
        }
        bottom.add(top, BorderLayout.NORTH);
        if (descHtml != null && !descHtml.isEmpty()) {
            JLabel d = Theme.htmlLabel(descHtml, 236, 12.5f, Theme.TEXT_2);
            bottom.add(d, BorderLayout.CENTER);
        }
        if (buttons != null && buttons.length > 0) {
            JPanel actions = new JPanel(new FlowLayout(FlowLayout.RIGHT, 5, 0));
            actions.setOpaque(false);
            for (Component b : buttons) if (b != null) actions.add(b);
            bottom.add(actions, BorderLayout.SOUTH);
        }
        return bottom;
    }

    /** Клик левой кнопкой по карточке и всем её дочерним элементам (кроме кнопок-иконок). */
    static void installClick(Component root, Runnable action) {
        if (root == null || action == null) return;
        if (root instanceof IconButton) return;
        if (root instanceof JComponent jc) {
            jc.addMouseListener(new java.awt.event.MouseAdapter() {
                @Override public void mouseClicked(java.awt.event.MouseEvent e) {
                    if (SwingUtilities.isLeftMouseButton(e)) action.run();
                }
            });
        }
        if (root instanceof Container ct) {
            for (Component ch : ct.getComponents()) installClick(ch, action);
        }
    }

    /** Перерисовывает рамки карточек и кружки выбора по множеству выбранных ключей. */
    static <K> void refreshSelection(Map<K, Theme.RoundedPanel> cards, Map<K, Tile> tiles, java.util.Set<K> selected) {
        for (Map.Entry<K, Theme.RoundedPanel> en : cards.entrySet()) {
            boolean s = selected.contains(en.getKey());
            en.getValue().setBorderColor(s ? Theme.ACCENT : Theme.BORDER_SOFT);
            en.getValue().repaint();
            Tile t = tiles.get(en.getKey());
            if (t != null) { t.selected = s; t.repaint(); }
        }
    }

    /** Визуал карточки: тёмный градиент, крупная иконка/глиф, бейдж и кружок выбора/замок. */
    static final class Tile extends JComponent {
        ImageIcon icon;
        String glyph = "";
        String badge = "";
        Color badgeColor = Theme.ACCENT;
        boolean selected;
        boolean locked;

        @Override protected void paintComponent(Graphics g0) {
            Graphics2D g = Theme.prep(g0);
            int w = getWidth(), h = getHeight();
            if (w <= 0 || h <= 0) { g.dispose(); return; }
            Theme.gradientRound(g, 0, 0, w, h, 10, new Color(0x21193A), new Color(0x141322), false);
            if (icon != null && icon.getIconWidth() > 0 && icon.getIconHeight() > 0) {
                int iw = icon.getIconWidth(), ih = icon.getIconHeight();
                int cw = Math.max(iw, ih) + 32;
                Theme.fillRound(g, (w - cw) / 2, (h - cw) / 2, cw, cw, cw / 2.0, Theme.alpha(Color.WHITE, 14));
                g.drawImage(icon.getImage(), (w - iw) / 2, (h - ih) / 2, null);
            } else if (glyph != null && !glyph.isEmpty()) {
                int cw = 100;
                Theme.fillRound(g, (w - cw) / 2, (h - cw) / 2, cw, cw, cw / 2.0, Theme.alpha(Color.WHITE, 14));
                Icons.paint(g, glyph, (w - 64) / 2.0, (h - 64) / 2.0, 64, Theme.NEON_PURPLE);
            } else {
                g.setFont(Theme.font(Font.PLAIN, 12.5f));
                g.setColor(Theme.TEXT_2);
                String msg = "нет значка";
                FontMetrics fm = g.getFontMetrics();
                g.drawString(msg, (w - fm.stringWidth(msg)) / 2, h / 2 + fm.getAscent() / 2);
            }
            if (badge != null && !badge.isEmpty()) {
                g.setFont(Theme.font(Font.BOLD, 10.5f));
                FontMetrics fm = g.getFontMetrics();
                int bw = Math.min(w - 60, fm.stringWidth(badge) + 18), bh = 20;
                String txt = badge;
                if (fm.stringWidth(txt) + 18 > bw) {
                    while (txt.length() > 4 && fm.stringWidth(txt + "…") + 18 > bw) txt = txt.substring(0, txt.length() - 1);
                    txt = txt + "…";
                }
                Theme.fillRound(g, 8, 8, bw, bh, 10, Theme.alpha(Theme.BG, 215));
                Theme.drawRound(g, 8.5, 8.5, bw - 1, bh - 1, 9.5, Theme.alpha(badgeColor, 200), 1f);
                g.setColor(badgeColor);
                g.drawString(txt, 8 + 9, 8 + (bh + fm.getAscent() - fm.getDescent()) / 2);
            }
            int cx = w - 8 - 20, cy = 8;
            if (locked) {
                Theme.fillRound(g, cx, cy, 20, 20, 10, Theme.alpha(Theme.BG, 190));
                Theme.drawRound(g, cx + 0.5, cy + 0.5, 19, 19, 9.5, Theme.alpha(Theme.WARN, 190), 1.2f);
                Icons.paint(g, "lock", cx + 3, cy + 3, 14, Theme.WARN);
            } else if (selected) {
                Theme.fillRound(g, cx, cy, 20, 20, 10, Theme.ACCENT);
                g.setColor(Color.WHITE);
                g.setStroke(new BasicStroke(2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                g.drawLine(cx + 4, cy + 10, cx + 8, cy + 14);
                g.drawLine(cx + 8, cy + 14, cx + 15, cy + 6);
            } else {
                Theme.fillRound(g, cx, cy, 20, 20, 10, Theme.alpha(Theme.BG, 170));
                Theme.drawRound(g, cx + 0.5, cy + 0.5, 19, 19, 9.5, Theme.alpha(Color.WHITE, 140), 1.3f);
            }
            g.dispose();
        }
    }

    /** Кнопка-иконка карточки (34×34, иконка 18–19 px). accent == null — обычная, иначе круглая цветная. */
    static final class IconButton extends JComponent {
        private final String icon;
        private final Color accent;
        private final Runnable action;
        private boolean hover;
        private boolean enabled = true;

        IconButton(String icon, String tip, Color accent, Runnable action) {
            this.icon = icon;
            this.accent = accent;
            this.action = action;
            setOpaque(false);
            setPreferredSize(new Dimension(34, 34));
            setToolTipText(tip);
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            addMouseListener(new java.awt.event.MouseAdapter() {
                @Override public void mouseEntered(java.awt.event.MouseEvent e) { if (enabled) { hover = true; repaint(); } }
                @Override public void mouseExited(java.awt.event.MouseEvent e) { hover = false; repaint(); }
                @Override public void mouseClicked(java.awt.event.MouseEvent e) {
                    if (!SwingUtilities.isLeftMouseButton(e) || !enabled) return;
                    e.consume();
                    IconButton.this.action.run();
                }
            });
        }

        void setEnabledAction(boolean b) { enabled = b; repaint(); }

        @Override protected void paintComponent(Graphics g) {
            Graphics2D g2 = Theme.prep(g);
            int w = getWidth(), h = getHeight();
            if (accent != null) {
                Color c = enabled ? (hover ? Theme.lighten(accent, 0.12) : accent) : Theme.SURFACE_2;
                Theme.fillRound(g2, 2, 2, w - 4, h - 4, (w - 4) / 2.0, c);
                Icons.paint(g2, icon, (w - 18) / 2.0, (h - 18) / 2.0, 18, enabled ? Color.WHITE : Theme.FAINT);
            } else {
                if (enabled && hover) Theme.fillRound(g2, 2, 2, w - 4, h - 4, 9, Theme.SURFACE_3);
                Icons.paint(g2, icon, (w - 19) / 2.0, (h - 19) / 2.0, 19, !enabled ? Theme.FAINT : (hover ? Theme.TEXT : Theme.TEXT_2));
            }
            g2.dispose();
        }
    }
}
