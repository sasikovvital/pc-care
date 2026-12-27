package com.pccare;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.awt.geom.RoundRectangle2D;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Модальное окно хода операции: этап, что именно удаляется сейчас, полоса прогресса,
 * проценты и журнал шагов. Закрывается автоматически по завершении операции.
 */
public final class ProgressDialog implements ProgressSink {
    private final JDialog dlg;
    private final JLabel stageLbl;
    private final JTextArea detailArea;
    private final JLabel percentLbl;
    private final JTextArea logArea;
    private final Bar bar;
    private final Timer timer;
    private final AtomicBoolean closed = new AtomicBoolean(false);
    private String lastLog = "";

    private ProgressDialog(Component parent, String title, String header, Color accent) {
        Window owner = parent == null ? null : (parent instanceof Window w ? w : SwingUtilities.getWindowAncestor(parent));
        if (owner instanceof Frame f) dlg = new JDialog(f, title, true);
        else if (owner instanceof Dialog d) dlg = new JDialog(d, title, true);
        else dlg = new JDialog((Frame) null, title, true);
        dlg.setModal(true);
        dlg.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);

        JPanel root = new JPanel(new BorderLayout(0, 12));
        root.setBackground(Theme.BG);
        root.setBorder(new EmptyBorder(20, 24, 14, 24));

        JPanel top = new JPanel();
        top.setOpaque(false);
        top.setLayout(new BoxLayout(top, BoxLayout.Y_AXIS));
        JLabel head = Theme.htmlLabel("<b>" + esc(header) + "</b>", 610, 15.5f, Theme.TEXT);
        head.setAlignmentX(Component.LEFT_ALIGNMENT);
        stageLbl = Theme.plain("Подготовка…", 13.5f, Theme.TEXT);
        stageLbl.setFont(Theme.font(Font.BOLD, 13.5f));
        stageLbl.setAlignmentX(Component.LEFT_ALIGNMENT);
        top.add(head);
        top.add(Box.createVerticalStrut(8));
        top.add(stageLbl);
        root.add(top, BorderLayout.NORTH);

        JPanel center = new JPanel();
        center.setOpaque(false);
        center.setLayout(new BoxLayout(center, BoxLayout.Y_AXIS));

        bar = new Bar(accent == null ? Theme.DANGER : accent);
        bar.setAlignmentX(Component.LEFT_ALIGNMENT);
        bar.setPreferredSize(new Dimension(620, 18));
        bar.setMaximumSize(new Dimension(Integer.MAX_VALUE, 18));
        percentLbl = Theme.plain("Подготовка…", 12.5f, Theme.TEXT);
        percentLbl.setFont(Theme.font(Font.BOLD, 12.5f));
        percentLbl.setHorizontalAlignment(SwingConstants.RIGHT);
        percentLbl.setPreferredSize(new Dimension(150, 18));
        JPanel barRow = new JPanel(new BorderLayout(10, 0));
        barRow.setOpaque(false);
        barRow.setAlignmentX(Component.LEFT_ALIGNMENT);
        barRow.setMaximumSize(new Dimension(Integer.MAX_VALUE, 22));
        barRow.add(bar, BorderLayout.CENTER);
        barRow.add(percentLbl, BorderLayout.EAST);
        center.add(barRow);
        center.add(Box.createVerticalStrut(8));

        detailArea = new JTextArea(2, 60);
        detailArea.setEditable(false);
        detailArea.setFocusable(false);
        detailArea.setOpaque(false);
        detailArea.setForeground(Theme.MUTED);
        detailArea.setFont(Theme.font(Font.PLAIN, 12.5f));
        detailArea.setLineWrap(true);
        detailArea.setWrapStyleWord(true);
        detailArea.setBorder(null);
        detailArea.setAlignmentX(Component.LEFT_ALIGNMENT);
        detailArea.setMaximumSize(new Dimension(Integer.MAX_VALUE, 40));
        center.add(detailArea);
        center.add(Box.createVerticalStrut(10));

        logArea = Theme.outputArea(7);
        logArea.setFont(new Font("Consolas", Font.PLAIN, 12));
        logArea.setText(header + "\n");
        lastLog = header;
        JPanel logCard = Theme.outputCard(logArea, 145);
        logCard.setAlignmentX(Component.LEFT_ALIGNMENT);
        logCard.setMaximumSize(new Dimension(Integer.MAX_VALUE, 155));
        center.add(logCard);
        root.add(center, BorderLayout.CENTER);

        JPanel south = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        south.setOpaque(false);
        JLabel note = Theme.plain("Идёт операция — окно закроется автоматически. Не закрывайте PC Care.", 11.5f, Theme.MUTED);
        south.add(note);
        root.add(south, BorderLayout.SOUTH);

        dlg.setContentPane(root);
        dlg.setSize(700, 420);
        dlg.setResizable(false);
        dlg.setLocationRelativeTo(owner == null ? parent : owner);

        timer = new Timer(45, e -> bar.tick());
        timer.setCoalesce(true);
        SwingUtilities.invokeLater(() -> {
            if (closed.get()) return;
            try { dlg.setVisible(true); } catch (Exception ignored) {}
        });
        timer.start();
    }

    /** Открывает окно прогресса сразу и возвращает его для обновлений из фонового потока. */
    public static ProgressDialog open(Component parent, String title, String header) {
        return new ProgressDialog(parent, title, header, Theme.DANGER);
    }

    public static ProgressDialog open(Component parent, String title, String header, Color accent) {
        return new ProgressDialog(parent, title, header, accent);
    }

    private static String esc(String s) {
        return s == null ? "" : s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    private void appendLog(String line) {
        if (line == null) return;
        String t = line.trim();
        if (t.isEmpty() || t.equals(lastLog)) return;
        lastLog = t;
        logArea.append(t + "\n");
        logArea.setCaretPosition(logArea.getDocument().getLength());
    }

    /** Меняет жирный заголовок этапа. */
    public void stage(String text) {
        if (text == null || closed.get()) return;
        SwingUtilities.invokeLater(() -> {
            if (!closed.get()) stageLbl.setText(text);
        });
    }

    /** Меняет пояснение под полосой, не добавляя строку в журнал. */
    @Override public void detail(String text) {
        if (text == null || closed.get()) return;
        SwingUtilities.invokeLater(() -> {
            if (!closed.get()) detailArea.setText(text);
        });
    }

    /** Сообщение: обновляет пояснение и пишет строку в журнал. */
    @Override public void info(String text) {
        if (text == null || text.isBlank() || closed.get()) return;
        SwingUtilities.invokeLater(() -> {
            if (closed.get()) return;
            detailArea.setText(text);
            appendLog(text);
        });
    }

    /** Сообщение, ясно показывающее, что удаляется/делается сейчас. */
    @Override public void step(int done, int total, String text) {
        if (text != null && !text.isBlank()) {
            info(text);
        }
        if (total > 0 && done >= 0) {
            int d = Math.min(done, total);
            double ratio = Math.min(1.0, Math.max(0.0, (double) d / total));
            SwingUtilities.invokeLater(() -> {
                if (closed.get()) return;
                bar.setRatio(ratio);
                percentLbl.setText(d + " из " + total + " · " + (int) Math.round(ratio * 100) + "%");
            });
        }
    }

    /** Вложенный прогресс: доля одной программы внутри общего числа программ. */
    public void subStep(int outerDone, int outerTotal, int innerDone, int innerTotal, String text) {
        if (text != null && !text.isBlank()) {
            info(text);
        }
        double ratio = 0.0;
        if (outerTotal > 0) {
            double part = (innerTotal > 0 && innerDone >= 0)
                    ? Math.min(1.0, (double) innerDone / innerTotal) : 0.0;
            ratio = Math.min(1.0, (outerDone + part) / outerTotal);
        }
        final double r = ratio;
        SwingUtilities.invokeLater(() -> {
            if (closed.get()) return;
            bar.setRatio(r);
            percentLbl.setText("Общий прогресс · " + (int) Math.round(r * 100) + "%");
        });
    }

    /** Ожидание без числового прогресса (например, пока открыт деинсталлятор). */
    public void indeterminate(String stage, String detail) {
        if (closed.get()) return;
        SwingUtilities.invokeLater(() -> {
            if (closed.get()) return;
            if (stage != null) stageLbl.setText(stage);
            if (detail != null) detailArea.setText(detail);
            bar.indeterminate();
            percentLbl.setText("Выполняется…");
        });
    }

    /** Закрывает окно; безопасно вызывать многократно и из любого потока. */
    public void finish() {
        timer.stop();
        if (closed.compareAndSet(false, true)) {
            Runnable close = () -> {
                try {
                    dlg.setVisible(false);
                    dlg.dispose();
                } catch (Exception ignored) {}
            };
            if (SwingUtilities.isEventDispatchThread()) close.run();
            else SwingUtilities.invokeLater(close);
        }
    }

    /** Своя скруглённая полоса: с плавным заполнением и «бегущим» сегментом при ожидании. */
    @SuppressWarnings("serial")
    private static final class Bar extends JComponent {
        private final Color accent;
        private double ratio = -1; // -1 — бесконечный режим
        private int phase = 0;

        Bar(Color accent) {
            this.accent = accent;
            setOpaque(false);
        }

        void setRatio(double r) { ratio = Math.max(0.0, Math.min(1.0, r)); repaint(); }
        void indeterminate() { ratio = -1; repaint(); }
        void tick() {
            if (ratio < 0) {
                phase = (phase + 6) % 100;
                repaint();
            }
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            int w = getWidth(), h = getHeight();
            RoundRectangle2D track = new RoundRectangle2D.Float(0.5f, 0.5f, w - 1f, h - 1f, h, h);
            g2.setColor(Theme.INPUT);
            g2.fill(track);
            g2.setColor(Theme.BORDER);
            g2.draw(track);
            Shape old = g2.getClip();
            g2.clip(track);
            if (ratio < 0) {
                int seg = Math.max(90, w / 4);
                int x = (int) Math.round((phase / 100.0) * (w + seg)) - seg;
                g2.setColor(new Color(accent.getRed(), accent.getGreen(), accent.getBlue(), 190));
                g2.fillRoundRect(x, 2, seg, h - 4, h, h);
                g2.setColor(new Color(255, 255, 255, 55));
                g2.fillRoundRect(x + 10, 3, Math.max(0, seg - 20), Math.max(2, h / 3), h / 2, h / 2);
            } else if (ratio > 0) {
                int fw = Math.max(h, (int) Math.round(w * ratio));
                g2.setPaint(new GradientPaint(0, 0, accent.brighter(), w, 0, accent));
                g2.fillRoundRect(0, 0, fw, h, h, h);
                g2.setColor(new Color(255, 255, 255, 45));
                g2.fillRoundRect(3, 2, Math.max(0, fw - 6), Math.max(2, h / 3), h / 2, h / 2);
            }
            g2.setClip(old);
            g2.dispose();
        }
    }
}
