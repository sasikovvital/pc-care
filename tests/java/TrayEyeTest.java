import com.pccare.TrayPet;
import com.pccare.TraySupport;

import javax.swing.JWindow;
import javax.swing.SwingUtilities;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

public class TrayEyeTest {
    static void check(boolean ok, String label) {
        System.out.println(label + "=" + ok);
        if (!ok) throw new AssertionError(label);
    }

    static BufferedImage copy(Image img) {
        if (img instanceof BufferedImage bi) return bi;
        BufferedImage bi = new BufferedImage(img.getWidth(null), img.getHeight(null), BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = bi.createGraphics();
        g.drawImage(img, 0, 0, null);
        g.dispose();
        return bi;
    }

    static long hash(BufferedImage bi) {
        long h = 1469598103934665603L;
        for (int y = 0; y < bi.getHeight(); y++) {
            for (int x = 0; x < bi.getWidth(); x++) {
                h ^= bi.getRGB(x, y);
                h *= 1099511628211L;
            }
        }
        return h;
    }

    static double[] avgRgb(BufferedImage bi) {
        double r = 0, g = 0, b = 0; int n = 0;
        for (int y = 0; y < bi.getHeight(); y++) {
            for (int x = 0; x < bi.getWidth(); x++) {
                int p = bi.getRGB(x, y);
                int a = (p >>> 24) & 0xFF;
                if (a < 40) continue;
                r += (p >> 16) & 0xFF;
                g += (p >> 8) & 0xFF;
                b += p & 0xFF;
                n++;
            }
        }
        if (n == 0) n = 1;
        return new double[]{r / n, g / n, b / n};
    }

    static TrayIcon trayIcon() throws Exception {
        Field f = TraySupport.class.getDeclaredField("trayIcon");
        f.setAccessible(true);
        return (TrayIcon) f.get(null);
    }

    static boolean anyVisibleJWindow() throws Exception {
        final boolean[] r = {false};
        SwingUtilities.invokeAndWait(() -> {
            for (Window w : Window.getWindows()) {
                if (w instanceof JWindow && w.isVisible()) { r[0] = true; break; }
            }
        });
        return r[0];
    }

    static Rectangle firstVisibleJWindowBounds() throws Exception {
        final Rectangle[] r = {null};
        SwingUtilities.invokeAndWait(() -> {
            for (Window w : Window.getWindows()) {
                if (w instanceof JWindow && w.isVisible()) { r[0] = w.getBounds(); break; }
            }
        });
        return r[0];
    }

    public static void main(String[] args) throws Exception {
        check("sandbox".equals(TrayPet.categoryForReason("проверка в песочнице")), "category_sandbox");
        check("install".equals(TrayPet.categoryForReason("установка: setup.exe")), "category_install");
        check("scan".equals(TrayPet.categoryForReason("проверка ClamAV")), "category_scan");
        check("pua".equals(TrayPet.categoryForReason("удаление PUA: 360")), "category_pua");
        check("remove".equals(TrayPet.categoryForReason("очистка песочницы")), "category_remove");
        check("snapshot".equals(TrayPet.categoryForReason("снимок ПК")), "category_snapshot");
        check(TrayPet.paletteFor("idle") != null, "palette_idle");
        check(TrayPet.paletteFor("danger") != null, "palette_danger");
        Color sb = TrayPet.paletteFor("sandbox").glow;
        Color in = TrayPet.paletteFor("install").glow;
        Color dg = TrayPet.paletteFor("danger").glow;
        check(!sb.equals(in), "palettes_differ");
        check(dg.getRed() >= 250 && dg.getGreen() < 20 && dg.getBlue() < 20, "danger_palette_very_red");

        SwingUtilities.invokeAndWait(() -> TraySupport.install(null, () -> {}));
        check(TraySupport.isInstalled(), "tray_installed");
        TrayIcon ti = trayIcon();
        check(ti != null, "tray_icon_exists");

        // Око-бейдж над треем при старте
        Thread.sleep(400);
        check(anyVisibleJWindow(), "startup_badge_visible");
        Rectangle wa = GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
        Rectangle bb = firstVisibleJWindowBounds();
        check(bb != null && bb.x > wa.x + wa.width / 2 && bb.y > wa.y + wa.height / 2, "startup_badge_above_tray_right");
        long hideDeadline = System.currentTimeMillis() + 6500;
        while (System.currentTimeMillis() < hideDeadline && anyVisibleJWindow()) Thread.sleep(200);
        check(!anyVisibleJWindow(), "startup_badge_auto_hidden");

        Thread.sleep(150);
        BufferedImage idle1 = copy(ti.getImage());
        Thread.sleep(320);
        BufferedImage idle2 = copy(ti.getImage());
        check(hash(idle1) != hash(idle2), "idle_eye_animated_from_launch");
        double[] cidle = avgRgb(idle2);
        check(cidle[0] > cidle[1], "idle_eye_reddish");
        check(ti.getToolTip().contains("наблюдает"), "idle_tooltip_watching");

        SwingUtilities.invokeAndWait(() -> TraySupport.beginBusy("проверка в песочнице"));
        Thread.sleep(320);
        BufferedImage sandbox = copy(ti.getImage());
        check(hash(sandbox) != hash(idle2), "sandbox_icon_differs");
        double[] cs = avgRgb(sandbox);
        check(cs[0] > cs[1], "sandbox_icon_reddish_orange");
        check(ti.getToolTip().contains("песочниц"), "sandbox_tooltip");

        SwingUtilities.invokeAndWait(() -> TraySupport.beginBusy("установка: setup.exe"));
        Thread.sleep(320);
        BufferedImage install = copy(ti.getImage());
        double[] ci = avgRgb(install);
        check(hash(install) != hash(sandbox) || Math.abs(ci[1] - cs[1]) > 20, "install_icon_color_changed");
        check(ci[1] > ci[0], "install_icon_greenish");
        check(ti.getToolTip().contains("установ"), "install_tooltip");

        check(!anyVisibleJWindow(), "no_floating_window_during_actions");

        SwingUtilities.invokeAndWait(() -> { TraySupport.endBusy(); TraySupport.endBusy(); });
        Thread.sleep(300);
        check(ti.getToolTip().contains("всё нормально"), "done_normal_tooltip");
        BufferedImage doneImg = copy(ti.getImage());
        double[] cd = avgRgb(doneImg);
        check(cd[1] > cd[0], "done_icon_greenish");

        Thread.sleep(3300);
        check(ti.getToolTip().contains("наблюдает"), "idle_tooltip_restored_after_done");
        BufferedImage idleBack = copy(ti.getImage());
        double[] cb = avgRgb(idleBack);
        check(cb[0] > cb[1], "idle_eye_back_to_red");

        SwingUtilities.invokeAndWait(() -> TraySupport.danger("тестовая угроза"));
        Thread.sleep(250);
        check(ti.getToolTip().contains("ОПАСНОСТЬ"), "danger_tooltip");
        BufferedImage d1 = copy(ti.getImage());
        boolean dangerChanged = false;
        double bestRed = 0, bestDiff = -999;
        for (int i = 0; i < 16; i++) {
            Thread.sleep(35);
            BufferedImage dx = copy(ti.getImage());
            if (hash(dx) != hash(d1)) dangerChanged = true;
            double[] cdx = avgRgb(dx);
            if (cdx[0] > bestRed) { bestRed = cdx[0]; bestDiff = cdx[0] - cdx[1]; }
        }
        check(dangerChanged, "danger_icon_blinks");
        check(bestRed > 120 && bestDiff > 0, "danger_icon_very_red");

        // Закреплённый бейдж (показ при сворачивании) — не исчезает сам, скрывается при восстановлении
        Method showBadge = TraySupport.class.getDeclaredMethod("showBadgeAboveTray", boolean.class);
        showBadge.setAccessible(true);
        Method hideBadge = TraySupport.class.getDeclaredMethod("hideBadgeAboveTray");
        hideBadge.setAccessible(true);
        SwingUtilities.invokeAndWait(() -> {
            try { showBadge.invoke(null, true); } catch (Exception e) { throw new RuntimeException(e); }
        });
        Thread.sleep(350);
        check(anyVisibleJWindow(), "pinned_badge_visible");
        Thread.sleep(1200);
        check(anyVisibleJWindow(), "pinned_badge_stays");
        SwingUtilities.invokeAndWait(() -> {
            try { hideBadge.invoke(null); } catch (Exception e) { throw new RuntimeException(e); }
        });
        Thread.sleep(200);
        check(!anyVisibleJWindow(), "badge_hidden_after_restore");

        SwingUtilities.invokeAndWait(TraySupport::exit);
        System.out.println("TRAY_EYE_TEST=OK");
        System.exit(0);
    }
}
