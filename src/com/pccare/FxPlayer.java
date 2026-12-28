package com.pccare;

import javafx.application.Platform;
import javafx.embed.swing.JFXPanel;
import javafx.scene.Scene;
import javafx.scene.layout.StackPane;
import javafx.scene.text.Text;
import javafx.scene.media.Media;
import javafx.scene.media.MediaPlayer;
import javafx.scene.media.MediaView;
import javafx.util.Duration;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;

/** Встроенный JavaFX-плеер PC Care (порт механизма CookieVault). */
public final class FxPlayer {
    private FxPlayer() {}
    private static boolean started;

    private static synchronized boolean ensureFx() {
        if (started) return true;
        try {
            Platform.startup(() -> {});
            Platform.setImplicitExit(false);
            started = true;
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    public static void open(Component parent, String url, String title, boolean video, Runnable fallback) {
        if (!ensureFx()) {
            if (fallback != null) fallback.run();
            else Theme.info(parent, "Встроенный плеер", "JavaFX недоступен — не удалось запустить встроенный проигрыватель.");
            return;
        }
        Window owner = parent == null ? null : SwingUtilities.getWindowAncestor(parent);
        JDialog dlg = owner instanceof Frame f
                ? new JDialog(f, "Просмотр: " + title, false)
                : new JDialog((Frame) null, "Просмотр: " + title, false);
        dlg.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        Color bg = Theme.BG;
        JPanel root = new JPanel(new BorderLayout());
        root.setBackground(bg);
        JFXPanel fx = new JFXPanel();
        fx.setBackground(bg);
        root.add(fx, BorderLayout.CENTER);

        JPanel controls = new JPanel(new BorderLayout(10, 0));
        controls.setBackground(Theme.SURFACE);
        controls.setBorder(new EmptyBorder(8, 12, 8, 12));
        Theme.PillButton play = new Theme.PillButton("Пауза", Theme.ACCENT_DARK, Color.WHITE, new Theme.EmojiIcon("⏸", 14));
        JSlider seek = new JSlider(0, 1000, 0);
        seek.setOpaque(false);
        seek.setForeground(Theme.ACCENT);
        JLabel time = Theme.plain("0:00 / 0:00", 12f, Theme.TEXT_2);
        Theme.PillButton close = new Theme.PillButton("Закрыть", new Color(0x2A3A57), Theme.TEXT, new Theme.EmojiIcon("✖", 14));
        JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        right.setOpaque(false);
        right.add(time);
        right.add(close);
        controls.add(play, BorderLayout.WEST);
        controls.add(seek, BorderLayout.CENTER);
        controls.add(right, BorderLayout.EAST);
        root.add(controls, BorderLayout.SOUTH);
        dlg.setContentPane(root);
        dlg.setSize(video ? 960 : 640, video ? 620 : 320);
        dlg.setLocationRelativeTo(parent);

        final MediaPlayer[] playerRef = new MediaPlayer[1];
        play.addActionListener(e -> Platform.runLater(() -> {
            MediaPlayer p = playerRef[0];
            if (p == null) return;
            if (p.getStatus() == MediaPlayer.Status.PLAYING) {
                p.pause();
                play.setButtonText("Продолжить");
                play.setIconName("▶");
            } else {
                p.play();
                play.setButtonText("Пауза");
                play.setIconName("⏸");
            }
        }));
        close.addActionListener(e -> dlg.dispose());
        seek.addMouseListener(new MouseAdapter() {
            @Override public void mouseReleased(MouseEvent e) {
                Platform.runLater(() -> {
                    MediaPlayer p = playerRef[0];
                    if (p != null && p.getTotalDuration() != null && !p.getTotalDuration().isUnknown()) {
                        p.seek(p.getTotalDuration().multiply(seek.getValue() / 1000.0));
                    }
                });
            }
        });

        Platform.runLater(() -> {
            try {
                Media media = new Media(url);
                MediaPlayer player = new MediaPlayer(media);
                playerRef[0] = player;
                if (video) {
                    MediaView view = new MediaView(player);
                    view.setPreserveRatio(true);
                    StackPane pane = new StackPane(view);
                    pane.setStyle("-fx-background-color: #0D0F16;");
                    Scene scene = new Scene(pane, 920, 520);
                    view.fitWidthProperty().bind(scene.widthProperty());
                    view.fitHeightProperty().bind(scene.heightProperty());
                    fx.setScene(scene);
                } else {
                    Text lbl = new Text("Аудио: " + title);
                    lbl.setFill(javafx.scene.paint.Color.web("#ECEFF8"));
                    lbl.setStyle("-fx-font-size: 18px;");
                    StackPane pane = new StackPane(lbl);
                    pane.setStyle("-fx-background-color: #0D0F16;");
                    fx.setScene(new Scene(pane, 580, 200));
                }
                player.setOnError(() -> {
                    String msg = player.getError() == null ? "" : String.valueOf(player.getError().getMessage());
                    SwingUtilities.invokeLater(() -> {
                        time.setText("Ошибка воспроизведения");
                        showErrorFallback(dlg, msg, fallback);
                    });
                });
                player.play();
            } catch (Throwable t) {
                SwingUtilities.invokeLater(() -> showErrorFallback(dlg, String.valueOf(t.getMessage()), fallback));
            }
        });

        Timer timer = new Timer(300, e -> Platform.runLater(() -> {
            MediaPlayer p = playerRef[0];
            if (p == null) return;
            Duration total = p.getTotalDuration();
            Duration cur = p.getCurrentTime();
            if (total != null && !total.isUnknown() && total.toMillis() > 0) {
                int v = (int) Math.max(0, Math.min(1000, Math.round(cur.toMillis() * 1000.0 / total.toMillis())));
                if (!seek.getValueIsAdjusting()) seek.setValue(v);
                String s = fmt(cur) + " / " + fmt(total);
                SwingUtilities.invokeLater(() -> time.setText(s));
            }
        }));
        timer.start();
        dlg.addWindowListener(new WindowAdapter() {
            @Override public void windowClosed(WindowEvent e) {
                timer.stop();
                Platform.runLater(() -> {
                    MediaPlayer p = playerRef[0];
                    if (p != null) {
                        try { p.stop(); p.dispose(); } catch (Throwable ignored) {}
                    }
                });
            }
        });
        dlg.setVisible(true);
    }

    private static String fmt(Duration d) {
        long s = Math.max(0, (long) (d.toMillis() / 1000));
        return String.format("%d:%02d", s / 60, s % 60);
    }

    private static void showErrorFallback(JDialog dlg, String message, Runnable fallback) {
        if (dlg == null || !dlg.isDisplayable()) return;
        String extra = message == null || message.isBlank() ? "" : "<br>" + esc(message);
        if (Theme.confirm(dlg, "Встроенный плеер",
                "Не удалось воспроизвести этот файл встроенным плеером." + extra
                        + "<br><br>Открыть системным проигрывателем?",
                "Открыть", false)) {
            dlg.dispose();
            if (fallback != null) fallback.run();
        } else {
            dlg.dispose();
        }
    }

    private static String esc(String s) {
        return s == null ? "" : s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }
}
