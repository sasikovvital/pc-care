package com.pccare;

import javax.swing.AbstractAction;
import javax.swing.JTextField;
import javax.swing.KeyStroke;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Insets;
import java.awt.Rectangle;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.List;

/** Поле поиска со скруглением, иконкой, подсказкой, клавишей-подсказкой и кнопкой очистки. */
@SuppressWarnings({"serial", "this-escape"})
public class SearchField extends JTextField {
    private static final int RADIUS = 12;
    private final String placeholder;
    private final List<Runnable> changeListeners = new ArrayList<>();
    private boolean hover;
    private boolean inField;
    private String shortcut;

    public SearchField(String placeholder, int height) {
        this.placeholder = placeholder == null ? "" : placeholder;
        setOpaque(false);
        setBorder(null);
        updateMargin();
        setFont(Theme.font(Font.PLAIN, 13f));
        setForeground(Theme.TEXT);
        setCaretColor(Theme.TEXT);
        setSelectionColor(new Color(0x3A4677));
        setSelectedTextColor(Color.WHITE);
        setPreferredSize(new Dimension(280, height));
        setMinimumSize(new Dimension(120, height));
        getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                changed();
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                changed();
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
                changed();
            }
        });
        addFocusListener(new FocusAdapter() {
            @Override
            public void focusGained(FocusEvent e) {
                repaint();
            }

            @Override
            public void focusLost(FocusEvent e) {
                repaint();
            }
        });
        MouseAdapter ma = new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (!getText().isEmpty() && clearRect().contains(e.getPoint())) {
                    setText("");
                    repaint();
                }
            }

            @Override
            public void mouseEntered(MouseEvent e) {
                inField = true;
                repaint();
            }

            @Override
            public void mouseExited(MouseEvent e) {
                inField = false;
                hover = false;
                repaint();
            }

            @Override
            public void mouseMoved(MouseEvent e) {
                boolean over = !getText().isEmpty() && clearRect().contains(e.getPoint());
                setCursor(over ? Cursor.getPredefinedCursor(Cursor.HAND_CURSOR) : Cursor.getPredefinedCursor(Cursor.TEXT_CURSOR));
                if (over != hover) {
                    hover = over;
                    repaint();
                }
            }
        };
        addMouseListener(ma);
        addMouseMotionListener(ma);
        Theme.installTextPopup(this);

        // Esc очищает поле из любого места ввода
        getInputMap(WHEN_FOCUSED).put(KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), "pc-care-clear-search");
        getActionMap().put("pc-care-clear-search", new AbstractAction() {
            @Override
            public void actionPerformed(java.awt.event.ActionEvent e) {
                if (!getText().isEmpty()) setText("");
            }
        });
    }

    /** Показывает справа подсказку-клавишу (например, «Ctrl F»), пока поле пустое. */
    public SearchField shortcut(String label) {
        this.shortcut = label == null || label.isBlank() ? null : label;
        updateMargin();
        repaint();
        return this;
    }

    private int shortcutWidth() {
        if (shortcut == null) return 0;
        Font f = Theme.font(Font.BOLD, 10f);
        FontMetrics fm = getFontMetrics(f);
        return fm.stringWidth(shortcut) + 16;
    }

    private int rightPad() {
        return shortcut == null ? 34 : 34 + shortcutWidth() + 8;
    }

    private void updateMargin() {
        setMargin(new Insets(0, 38, 0, rightPad()));
    }

    private void changed() {
        repaint();
        for (Runnable r : new ArrayList<>(changeListeners)) r.run();
    }

    public void addChangeListener(Runnable r) {
        changeListeners.add(r);
    }

    public void clear() {
        if (!getText().isEmpty()) setText("");
    }

    private Rectangle clearRect() {
        int s = 20;
        return new Rectangle(getWidth() - s - 9, (getHeight() - s) / 2, s, s);
    }

    @Override
    protected void paintComponent(Graphics g0) {
        Graphics2D g = Theme.prep(g0);
        int w = getWidth();
        int h = getHeight();
        boolean focus = isFocusOwner();
        Theme.fillRound(g, 0, 0, w, h, RADIUS, focus ? Theme.SURFACE_2 : Theme.INPUT);
        if (focus) {
            Theme.drawRound(g, 1.4, 1.4, w - 2.8, h - 2.8, RADIUS - 0.7, Theme.alpha(Theme.ACCENT, 55), 3f);
        }
        Color border = focus ? Theme.alpha(Theme.ACCENT, 205)
                : (inField || hover) ? Theme.alpha(Theme.ACCENT, 95) : Theme.BORDER;
        Theme.drawRound(g, 0.5, 0.5, w - 1, h - 1, RADIUS - 0.5, border, focus ? 1.5f : 1f);
        Icons.paint(g, "search", 13, (h - 17) / 2.0, 17, focus ? Theme.lighten(Theme.ACCENT, 0.32) : Theme.MUTED);
        g.dispose();

        super.paintComponent(g0);

        Graphics2D g2 = Theme.prep(g0);
        if (getText().isEmpty()) {
            int ty = (h + g2.getFontMetrics(getFont()).getAscent() - g2.getFontMetrics(getFont()).getDescent()) / 2;
            if (shortcut != null) {
                Font kf = Theme.font(Font.BOLD, 10f);
                FontMetrics kfm = g2.getFontMetrics(kf);
                int kw = kfm.stringWidth(shortcut) + 16;
                int kh = 20;
                int kx = w - 9 - kw, ky = (h - kh) / 2;
                Theme.fillRound(g2, kx, ky, kw, kh, 7, new Color(0x252C44));
                Theme.drawRound(g2, kx + 0.5, ky + 0.5, kw - 1, kh - 1, 6.5, Theme.alpha(Theme.BORDER, 230), 1f);
                g2.setFont(kf);
                g2.setColor(Theme.TEXT_2);
                g2.drawString(shortcut, kx + 8, ky + (kh + kfm.getAscent() - kfm.getDescent()) / 2);
                g2.setFont(getFont());
            }
            FontMetrics fm = g2.getFontMetrics();
            g2.setColor(Theme.MUTED);
            int maxW = w - 38 - rightPad() - 4;
            g2.drawString(clip(placeholder, fm, Math.max(20, maxW)), 38, ty);
        } else {
            Rectangle r = clearRect();
            Theme.fillRound(g2, r.x, r.y, r.width, r.height, 10, hover ? Theme.DANGER : Theme.SURFACE_3);
            Icons.paint(g2, "close", r.x + 4.5, r.y + 4.5, 11, hover ? Color.WHITE : Theme.TEXT_2);
        }
        g2.dispose();
    }

    private static String clip(String s, FontMetrics fm, int maxW) {
        if (fm.stringWidth(s) <= maxW) return s;
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            if (fm.stringWidth(sb.toString() + s.charAt(i) + "…") > maxW) break;
            sb.append(s.charAt(i));
        }
        return sb + "…";
    }
}
