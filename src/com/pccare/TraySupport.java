package com.pccare;

import javax.swing.JPanel;
import javax.swing.JWindow;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.Ellipse2D;
import java.awt.image.BufferedImage;
import java.util.HashMap;
import java.util.Map;

/**
 * Значок PC Care в системном трее:
 *   — при сворачивании окно уходит в трей (программа продолжает работать в фоне);
 *   — левый клик по значку возвращает окно, правый клик — меню «Открыть / Свернуть в трей / Выход»;
 *   — «Всевидящее око» теперь живёт прямо в значке трея с первого запуска и всегда:
 *     в покое — красное медленно «наблюдает», при действии — меняет цвет и ускоряется,
 *     при опасности — мигает очень красным, после нормальной работы — зелёное «всё нормально»;
 *   — события установки сопровождаются маленькими всплывающими уведомлениями {@link Toasts}.
 */
public final class TraySupport {
    private TraySupport() {}

    private static MainFrame frame;
    private static Runnable exitHandler;
    private static TrayIcon trayIcon;
    private static boolean installed = false;
    private static boolean minimizeHintShown = false;

    private static BufferedImage idleFallback;
    private static final Map<String, BufferedImage[]> EYE_CACHE = new HashMap<>();
    private static final Map<String, BufferedImage[]> OVERLAY_CACHE = new HashMap<>();
    private static TrayOverlay overlay;
    private static final int EYE_SIZE = 32;
    private static final int EYE_FRAME_COUNT = 16;
    private static Timer spinTimer;
    private static Timer doneTimer;
    private static Timer dangerTimer;
    private static int spinFrame = 0;
    private static String activeCategory = "idle";
    private static volatile boolean doneShowing = false;
    private static volatile String dangerReason = "";
    private static int busyCount = 0;
    private static String busyReason = "";

    /** Слушатель фоновых операций: нижняя строка состояния и полоса прогресса. */
    public interface BusyListener { void busyChanged(boolean busy, String reason, int count); }
    private static final java.util.List<BusyListener> BUSY_LISTENERS = new java.util.concurrent.CopyOnWriteArrayList<>();

    public static void addBusyListener(BusyListener l) {
        if (l != null) BUSY_LISTENERS.add(l);
    }

    private static void fireBusy(boolean busy, String reason, int count) {
        for (BusyListener l : BUSY_LISTENERS) {
            try { l.busyChanged(busy, reason, count); } catch (Throwable ignored) {}
        }
    }
    private static final Object LOCK = new Object();

    public static boolean isAvailable() {
        try { return SystemTray.isSupported(); } catch (Exception e) { return false; }
    }

    public static boolean isInstalled() { return installed; }

    /** Создаёт значок в трее сразу с красным «наблюдающим» оком. */
    public static void install(MainFrame f, Runnable onExit) {
        frame = f;
        exitHandler = onExit;
        if (installed || !isAvailable()) return;
        try {
            idleFallback = Brand.icon(32);
            activeCategory = "idle";
            BufferedImage[] idleFrames = eyeFrames("idle");
            BufferedImage initial = idleFrames.length > 0 && idleFrames[0] != null ? idleFrames[0] : idleFallback;
            PopupMenu menu = new PopupMenu();
            MenuItem open = new MenuItem("Открыть PC Care");
            open.addActionListener(e -> restore());
            MenuItem hide = new MenuItem("Свернуть в трей");
            hide.addActionListener(e -> minimizeToTray());
            MenuItem check = new MenuItem("Проверить установщик…");
            check.addActionListener(e -> {
                restore();
                SwingUtilities.invokeLater(() -> { if (frame != null) frame.pickInstallerAndCheck(); });
            });
            MenuItem exit = new MenuItem("Выход");
            exit.addActionListener(e -> exit());
            menu.add(open);
            menu.add(check);
            menu.add(hide);
            menu.addSeparator();
            menu.add(exit);
            trayIcon = new TrayIcon(initial, "PC Care — наблюдает за системой", menu);
            trayIcon.setImageAutoSize(true);
            trayIcon.addMouseListener(new MouseAdapter() {
                @Override
                public void mouseClicked(MouseEvent e) {
                    if (e.getButton() == MouseEvent.BUTTON1) restore();
                }
            });
            SystemTray.getSystemTray().add(trayIcon);
            installed = true;
            startSpin();
            updateTooltip();
            // При первом запуске показываем око-бейдж над треем на несколько секунд
            SwingUtilities.invokeLater(() -> showBadgeAboveTray(false));
        } catch (Exception e) {
            installed = false;
            trayIcon = null;
        }
    }

    /** Сворачивает окно в трей (окно скрывается с панели задач, программа работает дальше). */
    public static void minimizeToTray() {
        if (!installed || frame == null) return;
        SwingUtilities.invokeLater(() -> {
            if (!frame.isVisible()) return;
            frame.setExtendedState(Frame.NORMAL);
            frame.setVisible(false);
            showBadgeAboveTray(true);
            if (!minimizeHintShown) {
                minimizeHintShown = true;
                Toasts.muted("PC Care свёрнута в трей",
                        "Программа продолжает работать в фоне — уведомления появятся на экране. Нажмите на значок в трее, чтобы открыть окно.");
            }
        });
    }

    /** Возвращает окно PC Care из трея. */
    public static void restore() {
        if (frame == null) return;
        SwingUtilities.invokeLater(() -> {
            hideBadgeAboveTray();
            frame.setVisible(true);
            frame.setExtendedState(Frame.NORMAL);
            frame.toFront();
            frame.requestFocus();
        });
    }

    /** Открыть мастер проверки установщика из уведомления о новом файле (окно PC Care восстанавливается). */
    public static void checkInstaller(java.io.File file) {
        if (file == null || !file.isFile()) return;
        restore();
        MainFrame f = frame;
        if (f != null) SwingUtilities.invokeLater(() -> f.checkInstaller(file));
    }

    /** Штатный выход из PC Care (в том числе из меню трея). */
    public static void exit() {
        if (overlay != null) {
            overlay.disposeBadge();
            overlay = null;
        }
        stopAllAnimations();
        try {
            if (trayIcon != null && installed) SystemTray.getSystemTray().remove(trayIcon);
        } catch (Exception ignored) {}
        installed = false;
        trayIcon = null;
        Runnable r = exitHandler;
        if (r != null) r.run();
        else System.exit(0);
    }

    /** Начало фоновой работы: цвет и скорость ока меняются под действие. */
    public static void beginBusy(String reason) {
        final String r;
        final int c;
        synchronized (LOCK) {
            busyCount++;
            if (reason != null && !reason.isBlank()) busyReason = reason;
            r = busyReason;
            c = busyCount;
        }
        SwingUtilities.invokeLater(() -> {
            fireBusy(true, r, c);
            if (doneTimer != null) { doneTimer.stop(); doneTimer = null; }
            if (dangerTimer != null) { dangerTimer.stop(); dangerTimer = null; }
            doneShowing = false;
            dangerReason = "";
            activeCategory = TrayPet.categoryForReason(r);
            startSpin();
            updateTooltip();
        });
    }

    /** Окончание фоновой работы (парный вызов к beginBusy). */
    public static void endBusy() {
        final boolean stop;
        final String r;
        final int c;
        synchronized (LOCK) {
            if (busyCount > 0) busyCount--;
            if (busyCount == 0) {
                busyReason = "";
                stop = true;
            } else {
                stop = false;
            }
            r = busyReason;
            c = busyCount;
        }
        SwingUtilities.invokeLater(() -> {
            fireBusy(c > 0, r, c);
            if (!dangerReason.isBlank()) {
                // Пока показывается опасность, не перебиваем её зелёным «нормально»
                updateTooltip();
                return;
            }
            if (stop) {
                startDoneAnimation();
                updateTooltip();
            } else {
                activeCategory = TrayPet.categoryForReason(r);
                startSpin();
                updateTooltip();
            }
        });
    }

    /**
     * Сигнал опасности: око становится очень красным и мигает несколько секунд.
     * Можно вызывать из любого потока.
     */
    public static void danger(String reason) {
        if (!installed) return;
        String msg = reason == null ? "" : reason.trim();
        if (msg.length() > 60) msg = msg.substring(0, 60);
        final String m = msg;
        dangerReason = m;
        SwingUtilities.invokeLater(() -> {
            if (!installed || trayIcon == null) return;
            if (doneTimer != null) { doneTimer.stop(); doneTimer = null; }
            doneShowing = false;
            activeCategory = "danger";
            startSpin();
            updateTooltip();
            if (dangerTimer != null) dangerTimer.stop();
            dangerTimer = new Timer(6000, e -> {
                dangerReason = "";
                if (busyCount > 0) activeCategory = TrayPet.categoryForReason(busyReason);
                else activeCategory = "idle";
                startSpin();
                updateTooltip();
            });
            dangerTimer.setRepeats(false);
            dangerTimer.start();
        });
    }

    /** Постоянная анимация ока в трее для текущего состояния/действия. */
    private static void startSpin() {
        if (!installed || trayIcon == null) return;
        BufferedImage[] frames = eyeFrames(activeCategory);
        if (frames.length == 0 || frames[0] == null) return;
        if (spinTimer == null) {
            spinTimer = new Timer(delayFor(activeCategory), e -> {
                BufferedImage[] fr = eyeFrames(activeCategory);
                if (fr.length == 0 || fr[0] == null) return;
                spinFrame = (spinFrame + 1) % fr.length;
                if (trayIcon != null) trayIcon.setImage(fr[spinFrame]);
            });
            spinTimer.setRepeats(true);
            spinTimer.start();
        } else {
            spinTimer.setDelay(delayFor(activeCategory));
        }
        spinFrame = 0;
        trayIcon.setImage(frames[0]);
    }

    /** После нормальной работы: зелёное «всё нормально» на несколько секунд, затем снова красное око. */
    private static void startDoneAnimation() {
        if (!installed || trayIcon == null) return;
        if (!dangerReason.isBlank()) return;
        activeCategory = "done";
        doneShowing = true;
        startSpin();
        if (doneTimer != null) doneTimer.stop();
        doneTimer = new Timer(3000, e -> {
            doneShowing = false;
            activeCategory = "idle";
            startSpin();
            updateTooltip();
        });
        doneTimer.setRepeats(false);
        doneTimer.start();
    }

    private static void stopAllAnimations() {
        if (spinTimer != null) { spinTimer.stop(); spinTimer = null; }
        if (doneTimer != null) { doneTimer.stop(); doneTimer = null; }
        if (dangerTimer != null) { dangerTimer.stop(); dangerTimer = null; }
        doneShowing = false;
        dangerReason = "";
        activeCategory = "idle";
    }

    private static int delayFor(String category) {
        switch (category == null ? "" : category) {
            case "danger": return 45;   // быстрое мигание
            case "idle": return 115;    // спокойное «наблюдение»
            case "done": return 65;
            default: return 75;
        }
    }

    private static void updateTooltip() {
        if (trayIcon == null) return;
        String tip;
        synchronized (LOCK) {
            if (!dangerReason.isBlank()) {
                tip = "PC Care — ОПАСНОСТЬ: " + dangerReason;
            } else if (doneShowing) {
                tip = "PC Care — всё нормально";
            } else if (busyCount > 0) {
                tip = "PC Care — работает" + (busyReason.isBlank() ? "…" : ": " + busyReason);
            } else {
                tip = "PC Care — наблюдает за системой";
            }
        }
        if (tip.length() > 127) tip = tip.substring(0, 127);
        trayIcon.setToolTip(tip);
    }

    private static BufferedImage[] eyeFrames(String category) {
        String cat = category == null ? "generic" : category;
        BufferedImage[] cached = EYE_CACHE.get(cat);
        if (cached != null) return cached;
        TrayPet.Palette pal = TrayPet.paletteFor(cat);
        BufferedImage[] frames = buildEyeFrames(EYE_SIZE, EYE_FRAME_COUNT, pal, "danger".equals(cat));
        EYE_CACHE.put(cat, frames);
        return frames;
    }

    private static BufferedImage[] overlayFrames(String category) {
        String cat = category == null ? "generic" : category;
        BufferedImage[] cached = OVERLAY_CACHE.get(cat);
        if (cached != null) return cached;
        TrayPet.Palette pal = TrayPet.paletteFor(cat);
        BufferedImage[] frames = buildEyeFrames(96, EYE_FRAME_COUNT, pal, "danger".equals(cat));
        OVERLAY_CACHE.put(cat, frames);
        return frames;
    }

    private static void showBadgeAboveTray(boolean pinned) {
        if (!installed) return;
        if (overlay == null) overlay = new TrayOverlay();
        overlay.showBadge(pinned);
    }

    private static void hideBadgeAboveTray() {
        if (overlay != null) overlay.hideBadge();
    }

    /**
     * Небольшое анимированное око над треем (в отмеченном месте справа над панелью задач).
     * Появляется при старте программы на несколько секунд и при сворачивании — пока окно свёрнуто.
     * Клик по нему открывает PC Care.
     */
    @SuppressWarnings("serial")
    private static final class TrayOverlay extends JWindow {
        private static final int SIZE = 92;
        private final JPanel panel;
        private final Timer animTimer;
        private final Timer hideTimer;
        private int idx = 0;
        private boolean pinned = false;

        TrayOverlay() {
            try {
                setFocusableWindowState(false);
                setAutoRequestFocus(false);
                setAlwaysOnTop(true);
                setBackground(new Color(0, 0, 0, 0));
            } catch (Exception ignored) {}
            panel = new JPanel() {
                @Override protected void paintComponent(Graphics g0) {
                    super.paintComponent(g0);
                    Graphics2D g = (Graphics2D) g0;
                    g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                    g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
                    BufferedImage[] fr = overlayFrames(activeCategory);
                    if (fr.length > 0 && fr[0] != null) g.drawImage(fr[idx % fr.length], 0, 0, getWidth(), getHeight(), null);
                }
            };
            panel.setOpaque(false);
            panel.setPreferredSize(new Dimension(SIZE, SIZE));
            setContentPane(panel);
            pack();
            addMouseListener(new MouseAdapter() {
                @Override public void mouseClicked(MouseEvent e) {
                    hideBadge();
                    restore();
                }
            });
            animTimer = new Timer(95, e -> {
                BufferedImage[] fr = overlayFrames(activeCategory);
                if (fr.length > 0) {
                    idx = (idx + 1) % fr.length;
                    panel.repaint();
                }
            });
            animTimer.setRepeats(true);
            hideTimer = new Timer(4500, e -> { if (!pinned) hideBadge(); });
            hideTimer.setRepeats(false);
        }

        void showBadge(boolean pin) {
            pinned = pin;
            Rectangle wa;
            try { wa = GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds(); }
            catch (Exception e) { wa = new Rectangle(Toolkit.getDefaultToolkit().getScreenSize()); }
            int x = wa.x + wa.width - SIZE - 12;
            int y = wa.y + wa.height - SIZE - 8;
            setLocation(x, y);
            idx = 0;
            if (!isVisible()) setVisible(true);
            if (!animTimer.isRunning()) animTimer.start();
            hideTimer.stop();
            if (!pinned) hideTimer.restart();
            panel.repaint();
        }

        void hideBadge() {
            hideTimer.stop();
            pinned = false;
            animTimer.stop();
            if (isVisible()) setVisible(false);
        }

        void disposeBadge() {
            hideBadge();
            dispose();
        }
    }

    private static Color alpha(Color c, int a) {
        return new Color(c.getRed(), c.getGreen(), c.getBlue(), Math.max(0, Math.min(255, a)));
    }

    /**
     * Кадры «Всевидящего ока»: цветной ореол, вращающиеся лучи, яркое кольцо,
     * вертикальный зрачок-щель и бегущий блик. Для danger нечётные кадры притухают — эффект мигания.
     */
    private static BufferedImage[] buildEyeFrames(int size, int count, TrayPet.Palette pal, boolean blink) {
        BufferedImage[] frames = new BufferedImage[count];
        float cx = size / 2f;
        float cy = size / 2f;
        for (int i = 0; i < count; i++) {
            BufferedImage img = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
            Graphics2D g = img.createGraphics();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);

            float phase = (float) (2 * Math.PI * i / count);
            float pulse = 0.88f + 0.12f * (float) Math.sin(phase * 2);
            float radius = size * 0.45f * pulse;

            // Внешний ореол
            RadialGradientPaint halo = new RadialGradientPaint(cx, cy, Math.max(1f, radius),
                    new float[]{0f, 0.55f, 1f},
                    new Color[]{alpha(pal.bright, 150), alpha(pal.glow, 90), alpha(pal.glow, 0)});
            g.setPaint(halo);
            g.fill(new Ellipse2D.Float(cx - radius, cy - radius, radius * 2f, radius * 2f));

            // Радужка
            float ir = size * 0.34f * pulse;
            RadialGradientPaint iris = new RadialGradientPaint(cx, cy, Math.max(1f, ir),
                    new float[]{0f, 0.45f, 1f},
                    new Color[]{alpha(pal.bright, 255), pal.glow, pal.dark});
            g.setPaint(iris);
            g.fill(new Ellipse2D.Float(cx - ir, cy - ir, ir * 2f, ir * 2f));

            // Вращающиеся лучи
            g.setStroke(new BasicStroke(Math.max(1f, size * 0.045f), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            int rays = 12;
            for (int k = 0; k < rays; k++) {
                double a = phase + k * (2 * Math.PI / rays);
                float r1 = ir * 0.72f;
                float r2 = ir * 1.06f;
                g.setColor(alpha(pal.bright, k % 2 == 0 ? 210 : 110));
                g.drawLine((int) Math.round(cx + Math.cos(a) * r1), (int) Math.round(cy + Math.sin(a) * r1),
                        (int) Math.round(cx + Math.cos(a) * r2), (int) Math.round(cy + Math.sin(a) * r2));
            }

            // Яркое кольцо
            g.setStroke(new BasicStroke(Math.max(1.2f, size * 0.055f)));
            g.setColor(alpha(pal.bright, 230));
            int ring = Math.max(2, Math.round(ir * 1.15f));
            g.drawOval(Math.round(cx - ring), Math.round(cy - ring), ring * 2, ring * 2);

            // Вертикальный зрачок-щель
            int pw = Math.max(2, Math.round(size * 0.12f));
            int ph = Math.max(4, Math.round(size * 0.40f * pulse));
            int px = Math.round(cx - pw / 2f);
            int py = Math.round(cy - ph / 2f);
            g.setColor(new Color(3, 5, 12, 245));
            g.fillOval(px, py, pw, ph);
            g.setStroke(new BasicStroke(Math.max(1f, size * 0.025f)));
            g.setColor(alpha(pal.bright, 180));
            g.drawOval(px, py, pw, ph);

            // Бегущий блик
            double ga = phase - Math.PI / 2;
            int gs = Math.max(2, Math.round(size * 0.085f));
            int gx = (int) Math.round(cx + Math.cos(ga) * ir * 0.30f - gs / 2.0);
            int gy = (int) Math.round(cy + Math.sin(ga) * ir * 0.30f - gs / 2.0);
            g.setColor(new Color(255, 255, 255, 225));
            g.fillOval(gx, gy, gs, gs);

            if (blink && (i % 2 == 1)) {
                g.setColor(new Color(0, 0, 0, 175));
                g.fillRect(0, 0, size, size);
            }

            g.dispose();
            frames[i] = img;
        }
        return frames;
    }
}
