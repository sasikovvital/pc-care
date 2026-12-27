import com.pccare.ProgressDialog;
import javax.swing.*;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.File;
import javax.imageio.ImageIO;

public class ProgressDialogPaintTest {
    public static void main(String[] args) throws Exception {
        final String shot = args[0];
        SwingUtilities.invokeAndWait(() -> {
            ProgressDialog pd = ProgressDialog.open(null, "Удаление программы", "Удаление программы «CleanPro»");
            pd.stage("Удаление 2 из 5: CleanPro");
            pd.step(2, 5, "Удаляется папка: C:\\Program Files (x86)\\CleanPro");
            pd.info("Найдено следов: 5");
            Timer shotT = new Timer(700, e -> {
                ((Timer) e.getSource()).stop();
                try {
                    for (Window w : Window.getWindows()) {
                        if (w instanceof JDialog d && d.isVisible()) {
                            d.getContentPane().doLayout();
                            BufferedImage img = new BufferedImage(d.getWidth(), d.getHeight(), BufferedImage.TYPE_INT_ARGB);
                            Graphics2D g = img.createGraphics();
                            d.getContentPane().printAll(g);
                            g.dispose();
                            ImageIO.write(img, "png", new File(shot));
                            System.out.println("PAINTED=" + d.getWidth() + "x" + d.getHeight());
                        }
                    }
                } catch (Throwable t) { System.out.println("PAINT_ERR=" + t); }
            });
            shotT.setRepeats(false);
            shotT.start();
            Timer closeT = new Timer(1300, e -> {
                ((Timer) e.getSource()).stop();
                pd.finish();
            });
            closeT.setRepeats(false);
            closeT.start();
        });
        Thread.sleep(2300);
        System.out.println("PROGRESS_PAINT_TEST=OK");
        System.exit(0);
    }
}
