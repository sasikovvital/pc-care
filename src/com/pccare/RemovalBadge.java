package com.pccare;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.awt.geom.RoundRectangle2D;

/**
 * Плавающий индикатор удаления программы: небольшое окно поверх всех окон,
 * видно даже когда окно PC Care свёрнуто в трей или перекрыто другими окнами.
 */
public final class RemovalBadge {
    private RemovalBadge() {}

    private static JWindow window;
    private static JLabel titleLbl;
    private static JLabel detailLbl;
    private static Strip strip;
    private static Timer timer;

    /** Показать индикатор удаления с заголовком и текущим этапом. */
    public static void show(String title, String detail) {
        if (!SwingUtilities.isEventDispatchThread()) {
            SwingUtilities.invokeLater(() -> show(title, detail));
            return;
        }
        if (window == null) build();
        titleLbl.setText(title == null || title.isBlank() ? "Удаление программы" : title);
        detailLbl.setText(detail == null ? "" : detail);
        position();
        if (!window.isVisible()) window.setVisible(true);
        if (strip != null) strip.active = true;
        if (timer != null && !timer.isRunning()) timer.start();
    }

    /** Обновить текущий этап удаления. */
    public static void update(String detail) {
        if (!SwingUtilities.isEventDispatchThread()) {
            SwingUtilities.invokeLater(() -> update(detail));
            return;
        }
        if (window != null && detail != null) detailLbl.setText(detail);
    }

    /** Скрыть и освободить индикатор. */
    public static void close() {
        if (!SwingUtilities.isEventDispatchThread()) {
            SwingUtilities.invokeLater(RemovalBadge::close);
            return;
        }
        if (timer != null) { timer.stop(); timer = null; }
        if (window != null) {
            window.setVisible(false);
            window.dispose();
            window = null;
            titleLbl = null;
            detailLbl = null;
            strip = null;
        }
    }

    private static void build() {
        window = new JWindow();
        try {
            window.setAlwaysOnTop(true);
            window.setFocusableWindowState(false);
            window.setAutoRequestFocus(false);
        } catch (Exception ignored) {}
        Theme.RoundedPanel card = new Theme.RoundedPanel(14, Theme.CARD, Theme.DANGER);
        card.setLayout(new BorderLayout(0, 6));
        card.setBorder(new EmptyBorder(10, 14, 10, 14));

        titleLbl = new JLabel("Удаление программы");
        titleLbl.setFont(Theme.font(Font.BOLD, 13f));
        titleLbl.setForeground(Theme.TEXT);
        detailLbl = new JLabel("");
        detailLbl.setFont(Theme.font(Font.PLAIN, 12f));
        detailLbl.setForeground(Theme.MUTED);

        JPanel texts = new JPanel(new BorderLayout(0, 2));
        texts.setOpaque(false);
        texts.add(titleLbl, BorderLayout.NORTH);
        texts.add(detailLbl, BorderLayout.SOUTH);

        strip = new Strip();
        strip.setPreferredSize(new Dimension(300, 6));

        card.add(texts, BorderLayout.CENTER);
        card.add(strip, BorderLayout.SOUTH);
        window.setContentPane(card);
        window.pack();
        window.setSize(Math.max(340, window.getWidth()), window.getHeight());

        timer = new Timer(35, e -> {
            if (strip != null) { strip.phase += 0.04f; if (strip.phase > 1f) strip.phase -= 1f; strip.repaint(); }
        });
        timer.setCoalesce(true);

        window.addMouseListener(new java.awt.event.MouseAdapter() {
            @Override public void mouseClicked(java.awt.event.MouseEvent e) { TraySupport.restore(); }
        });
    }

    private static void position() {
        Dimension d = window.getSize();
        // Если окно PC Care видно, ставим бейдж над его нижней строкой состояния,
        // чтобы он не накладывался на неё. Если окно свёрнуто/скрыто — в правый нижний угол экрана.
        Rectangle frameBounds = null;
        try {
            for (Window w : Window.getWindows()) {
                if (!(w instanceof MainFrame) || !w.isShowing()) continue;
                if (w instanceof Frame f && (f.getExtendedState() & Frame.ICONIFIED) != 0) continue;
                frameBounds = w.getBounds();
                break;
            }
        } catch (Exception ignored) {}
        int x, y;
        if (frameBounds != null) {
            int statusBar = 32; // высота нижней строки состояния MainFrame
            x = frameBounds.x + frameBounds.width - d.width - 16;
            y = frameBounds.y + frameBounds.height - statusBar - d.height - 10;
        } else {
            Rectangle area;
            try {
                area = GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
            } catch (Exception e) {
                area = new Rectangle(Toolkit.getDefaultToolkit().getScreenSize());
            }
            x = area.x + area.width - d.width - 16;
            y = area.y + area.height - d.height - 16;
        }
        window.setLocation(x, y);
    }

    /** Бегущая полоса прогресса (режим ожидания). */
    private static final class Strip extends JComponent {
        boolean active = true;
        float phase = 0f;

        @Override protected void paintComponent(Graphics g0) {
            if (!active) return;
            Graphics2D g = Theme.prep(g0);
            int w = getWidth(), h = getHeight();
            Theme.fillRound(g, 0, 0, w, h, h / 2.0, Theme.SURFACE_2);
            int seg = Math.max(40, (int) (w * 0.38));
            int x = (int) (-seg + (w + seg) * phase);
            Shape old = g.getClip();
            g.setClip(new RoundRectangle2D.Double(0, 0, w, h, h, h));
            Theme.gradientRound(g, x, 0, seg, h, h / 2.0, Theme.DANGER, Theme.WARN, true);
            g.setClip(old);
            g.dispose();
        }
    }
}
