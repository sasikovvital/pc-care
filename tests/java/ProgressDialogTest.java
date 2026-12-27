import com.pccare.ProgressDialog;
import javax.swing.*;
import java.awt.*;
import java.io.File;
import javax.imageio.ImageIO;

public class ProgressDialogTest {
    public static void main(String[] args) throws Exception {
        final String shot = args[0];
        SwingUtilities.invokeAndWait(() -> {
            ProgressDialog pd = ProgressDialog.open(null, "Проверка прогресса", "Тестовое удаление программы «CleanPro»");
            pd.stage("Удаление 2 из 5: CleanPro");
            pd.step(2, 5, "Удаляется папка: C:\\Program Files (x86)\\CleanPro\nЕщё строка для проверки переноса длинного пути");
            Timer shotT = new Timer(700, e -> {
                ((Timer) e.getSource()).stop();
                try {
                    Rectangle r = new Rectangle(Toolkit.getDefaultToolkit().getScreenSize());
                    ImageIO.write(new Robot().createScreenCapture(r), "png", new File(shot));
                    System.out.println("SHOT=OK");
                } catch (Throwable t) { System.out.println("SHOT_ERR=" + t); }
            });
            shotT.setRepeats(false);
            shotT.start();
            Timer midT = new Timer(1000, e -> {
                ((Timer) e.getSource()).stop();
                pd.indeterminate("Ожидание завершения удаления…", "Ожидание завершения удаления… 10 с");
            });
            midT.setRepeats(false);
            midT.start();
            Timer closeT = new Timer(1700, e -> {
                ((Timer) e.getSource()).stop();
                pd.finish();
            });
            closeT.setRepeats(false);
            closeT.start();
        });
        Thread.sleep(3000);
        SwingUtilities.invokeAndWait(() -> {
            int visible = 0;
            for (Window w : Window.getWindows()) if (w.isVisible()) visible++;
            System.out.println("VISIBLE_WINDOWS_AFTER=" + visible);
        });
        System.out.println("PROGRESS_DIALOG_TEST=OK");
        System.exit(0);
    }
}
