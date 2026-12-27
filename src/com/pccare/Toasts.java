package com.pccare;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Iterator;

/**
 * Маленькие всплывающие уведомления в правом нижнем углу экрана (не перехватывают фокус).
 * Показываются, в том числе когда окно PC Care свёрнуто в трей; клик открывает PC Care
 * или выполняет действие, переданное уведомлению (например, окно решения по установщику).
 */
public final class Toasts {
    private Toasts() {}

    private static final Deque<ToastWindow> ACTIVE = new ArrayDeque<>();
    private static final int MARGIN = 14;
    private static final int GAP = 8;
    private static final int MAX_TOASTS = 4;
    private static final int TIMEOUT_MS = 6500;

    public static void info(String title, String text) { show(title, text, Theme.ACCENT); }
    public static void warn(String title, String text) { show(title, text, Theme.WARN); }
    public static void error(String title, String text) { show(title, text, Theme.DANGER); }
    public static void muted(String title, String text) { show(title, text, Theme.MUTED); }
    public static void warn(String title, String text, Runnable onClick) { show(title, text, Theme.WARN, onClick); }

    public static void show(String title, String text, Color accent) {
        show(title, text, accent, null);
    }

    public static void show(String title, String text, Color accent, Runnable onClick) {
        if (!SwingUtilities.isEventDispatchThread()) {
            SwingUtilities.invokeLater(() -> show(title, text, accent, onClick));
            return;
        }
        ToastWindow t = new ToastWindow(title, text, accent, onClick);
        ACTIVE.addLast(t);
        while (ACTIVE.size() > MAX_TOASTS) {
            ToastWindow old = ACTIVE.pollFirst();
            if (old != null) old.dispose();
        }
        layoutAll();
        t.setVisible(true);
        Timer timer = new Timer(TIMEOUT_MS, e -> dismiss(t));
        timer.setRepeats(false);
        timer.start();
    }

    private static void dismiss(ToastWindow t) {
        if (ACTIVE.remove(t)) {
            t.dispose();
            layoutAll();
        }
    }

    private static void layoutAll() {
        Rectangle area;
        try {
            area = GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
        } catch (Exception e) {
            Dimension scr = Toolkit.getDefaultToolkit().getScreenSize();
            area = new Rectangle(0, 0, scr.width, scr.height - 40);
        }
        int y = area.y + area.height - MARGIN;
        Iterator<ToastWindow> it = ACTIVE.descendingIterator();
        while (it.hasNext()) {
            ToastWindow t = it.next();
            Dimension d = t.getPreferredSize();
            int w = Math.max(360, d.width);
            int h = Math.max(64, d.height);
            int x = area.x + area.width - w - MARGIN;
            y -= h;
            t.setBounds(x, y, w, h);
            y -= GAP;
        }
    }

    private static String escapeHtml(String s) {
        return s == null ? "" : s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\n", "<br>");
    }

    @SuppressWarnings("serial")
    private static final class ToastWindow extends JWindow {
        ToastWindow(String title, String text, Color accent, Runnable onClick) {
            try {
                setFocusableWindowState(false);
                setAutoRequestFocus(false);
                setAlwaysOnTop(true);
            } catch (Exception ignored) {}
            JPanel card = new JPanel(new BorderLayout(0, 5));
            card.setBackground(Theme.CARD);
            card.setBorder(BorderFactory.createCompoundBorder(
                    BorderFactory.createMatteBorder(0, 4, 0, 0, accent),
                    new EmptyBorder(10, 12, 10, 12)));
            JLabel lTitle = new JLabel(title == null ? "" : title);
            lTitle.setFont(Theme.font(Font.BOLD, 13f));
            lTitle.setForeground(Theme.TEXT);
            card.add(lTitle, BorderLayout.NORTH);
            JLabel lText = Theme.htmlLabel(escapeHtml(text), 320, 12f, Theme.MUTED);
            card.add(lText, BorderLayout.CENTER);
            setContentPane(card);
            pack();
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            MouseAdapter click = new MouseAdapter() {
                @Override
                public void mouseClicked(MouseEvent e) {
                    dismiss(ToastWindow.this);
                    if (onClick != null) {
                        try { onClick.run(); } catch (Throwable ignored) {}
                    } else {
                        TraySupport.restore();
                    }
                }
            };
            addMouseListener(click);
            addClick(card, click);
        }

        private static void addClick(Component c, MouseAdapter ma) {
            c.addMouseListener(ma);
            if (c instanceof Container cont) {
                for (Component ch : cont.getComponents()) addClick(ch, ma);
            }
        }
    }
}
