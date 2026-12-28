package com.pccare;

import javax.imageio.ImageIO;
import javax.imageio.ImageReadParam;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;
import javax.swing.Timer;
import javax.swing.WindowConstants;
import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Desktop;
import java.awt.Dialog;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.awt.geom.Arc2D;
import java.awt.geom.Ellipse2D;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.Iterator;
import java.util.Locale;
import java.util.function.Consumer;

/**
 * Окно просмотра изображения (открывается двойным кликом по карточке медиа).
 * Перенесено из CookieVault (cookievault.ui.MediaPreview) и адаптировано под классы PC Care.
 */
@SuppressWarnings({"serial", "this-escape"})
final class MediaPreview {
    private static final int MAX_BYTES = 30_000_000;
    private static final int FETCH_TIMEOUT_SECONDS = 20;
    /** Больше этого числа пикселей — декодируем с прореживанием, чтобы не съесть память. */
    private static final long MAX_PIXELS = 40_000_000L;

    private MediaPreview() {
    }

    static void show(Component parent, MediaGalleryDialog.MediaItem item, BufferedImage initialThumb, Consumer<MediaGalleryDialog.MediaItem> onDownload) {
        if (item == null) return;
        Window owner = parent == null ? null : SwingUtilities.getWindowAncestor(parent);
        JDialog dlg = new JDialog(owner, "Просмотр изображения", Dialog.ModalityType.APPLICATION_MODAL);
        dlg.setUndecorated(true);
        try {
            dlg.setBackground(new Color(0, 0, 0, 0));
        } catch (Exception ignored) {
        }
        dlg.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);

        JPanel outer = new JPanel(new BorderLayout());
        outer.setOpaque(false);
        outer.setBorder(BorderFactory.createEmptyBorder(18, 18, 18, 18));
        Card card = new Card(new BorderLayout(0, 12), 20, Theme.SURFACE, Theme.BORDER, 20);
        card.setCardRadius(18);
        outer.add(card, BorderLayout.CENTER);

        // ---------------- Шапка ----------------
        JPanel header = new JPanel(new BorderLayout(12, 0));
        header.setOpaque(false);
        JPanel titles = new JPanel();
        titles.setOpaque(false);
        titles.setLayout(new javax.swing.BoxLayout(titles, javax.swing.BoxLayout.Y_AXIS));
        String name = item.fileName == null || item.fileName.isBlank()
                ? (item.title == null || item.title.isBlank() ? fileNameFromUrl(item.url) : item.title)
                : item.fileName;
        JLabel title = label(trunc(name, 70), Theme.font(Font.BOLD, 15.5f), Theme.TEXT);
        JLabel sub = label(domainOf(item) + " · загрузка…", Theme.font(Font.PLAIN, 12f), Theme.MUTED);
        sub.setToolTipText(sourceUrl(item));
        title.setAlignmentX(Component.LEFT_ALIGNMENT);
        sub.setAlignmentX(Component.LEFT_ALIGNMENT);
        titles.add(title);
        titles.add(Box.createVerticalStrut(2));
        titles.add(sub);
        header.add(iconBadge("image", Theme.MEDIA, 40), BorderLayout.WEST);
        header.add(titles, BorderLayout.CENTER);
        UiButton close = new UiButton("", "close", UiButton.Style.GHOST);
        close.iconOnly();
        close.setToolTipText("Закрыть (Esc)");
        close.addActionListener(e -> dlg.dispose());
        JPanel closeWrap = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 0));
        closeWrap.setOpaque(false);
        closeWrap.add(close);
        header.add(closeWrap, BorderLayout.EAST);
        card.add(header, BorderLayout.NORTH);

        // ---------------- Картинка ----------------
        PreviewView view = new PreviewView(initialThumb);
        card.add(view, BorderLayout.CENTER);

        // ---------------- Кнопки ----------------
        JPanel footer = new JPanel(new BorderLayout(12, 0));
        footer.setOpaque(false);
        footer.add(label("Esc — закрыть · двойной клик по картинке — открыть в браузере", Theme.font(Font.PLAIN, 12f), Theme.MUTED), BorderLayout.WEST);
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        buttons.setOpaque(false);
        UiButton browser = new UiButton("В браузере", "external", UiButton.Style.SECONDARY).small();
        browser.setToolTipText("Открыть оригинал изображения в браузере");
        browser.addActionListener(e -> openInBrowser(item));
        UiButton download = new UiButton("Скачать", "download", UiButton.Style.SUCCESS).small();
        download.setToolTipText("Скачать оригинал в активную папку");
        download.addActionListener(e -> {
            dlg.dispose();
            if (onDownload != null) onDownload.accept(item);
        });
        UiButton ok = new UiButton("Закрыть", "check", UiButton.Style.PRIMARY).small();
        ok.addActionListener(e -> dlg.dispose());
        buttons.add(browser);
        buttons.add(download);
        buttons.add(ok);
        footer.add(buttons, BorderLayout.EAST);
        card.add(footer, BorderLayout.SOUTH);

        // Двойной клик по картинке — открыть оригинал в браузере
        view.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (SwingUtilities.isLeftMouseButton(e) && e.getClickCount() == 2 && view.hasImage()) {
                    openInBrowser(item);
                }
            }
        });

        // Перетаскивание окна за шапку
        MouseAdapter drag = new MouseAdapter() {
            int px, py;

            @Override
            public void mousePressed(MouseEvent e) {
                px = e.getXOnScreen();
                py = e.getYOnScreen();
            }

            @Override
            public void mouseDragged(MouseEvent e) {
                dlg.setLocation(dlg.getX() + e.getXOnScreen() - px, dlg.getY() + e.getYOnScreen() - py);
                px = e.getXOnScreen();
                py = e.getYOnScreen();
            }
        };
        header.addMouseListener(drag);
        header.addMouseMotionListener(drag);
        titles.addMouseListener(drag);
        titles.addMouseMotionListener(drag);
        title.addMouseListener(drag);
        title.addMouseMotionListener(drag);
        sub.addMouseListener(drag);
        sub.addMouseMotionListener(drag);

        dlg.setContentPane(outer);
        dlg.getRootPane().setOpaque(false);
        dlg.getRootPane().registerKeyboardAction(e -> dlg.dispose(), KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0),
                JComponent.WHEN_IN_FOCUSED_WINDOW);
        Dimension screen = Toolkit.getDefaultToolkit().getScreenSize();
        int w = Math.min(1060, Math.max(720, screen.width - 120));
        int h = Math.min(820, Math.max(540, screen.height - 120));
        dlg.setSize(w, h);
        dlg.setLocationRelativeTo(parent);

        // ---------------- Загрузка оригинала ----------------
        view.startLoading();
        SwingWorker<BufferedImage, Void> worker = new SwingWorker<>() {
            @Override
            protected BufferedImage doInBackground() throws Exception {
                String src = sourceUrl(item);
                if (src.isEmpty()) throw new IOException("нет ссылки на изображение");
                byte[] bytes = fetchBytes(src, MAX_BYTES, FETCH_TIMEOUT_SECONDS);
                if (bytes == null || bytes.length == 0) throw new IOException("сервер вернул пустой ответ");
                BufferedImage img = decode(bytes);
                if (img == null) throw new IOException("формат изображения не поддерживается");
                return img;
            }

            @Override
            protected void done() {
                if (!dlg.isShowing()) return;
                try {
                    BufferedImage img = get();
                    view.setImage(img);
                    sub.setText(domainOf(item) + " · " + img.getWidth() + " × " + img.getHeight() + " px");
                } catch (Exception ex) {
                    Throwable cause = ex instanceof java.util.concurrent.ExecutionException && ex.getCause() != null ? ex.getCause() : ex;
                    view.setError(brief(cause));
                    sub.setText(domainOf(item) + " · не удалось открыть");
                }
            }
        };
        dlg.addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosed(WindowEvent e) {
                worker.cancel(true);
                view.stopAnimation();
            }
        });
        worker.execute();
        dlg.setVisible(true);
    }

    // ------------------------------------------------------------------ источники и утилиты

    /** Источник для загрузки оригинала: локальный файл (если есть на диске), иначе ссылка. */
    private static String sourceUrl(MediaGalleryDialog.MediaItem it) {
        if (it == null) return "";
        if (it.localPath != null && !it.localPath.isBlank()) {
            try {
                Path p = Path.of(it.localPath);
                if (Files.isRegularFile(p)) return p.toUri().toString();
            } catch (Exception ignored) {}
        }
        String u = it.url == null ? "" : it.url.trim();
        if (u.isEmpty()) return "";
        String low = u.toLowerCase(Locale.ROOT);
        if (low.startsWith("http://") || low.startsWith("https://") || low.startsWith("data:image/") || low.startsWith("file:")) return u;
        return "";
    }

    private static String domainOf(MediaGalleryDialog.MediaItem it) {
        if (it == null) return "";
        if (it.domain != null && !it.domain.isBlank()) return it.domain;
        return hostFromUrl(sourceUrl(it));
    }

    private static void openInBrowser(MediaGalleryDialog.MediaItem it) {
        String src = sourceUrl(it);
        String raw = it.url == null ? "" : it.url.trim();
        try {
            if (!raw.isEmpty() && (raw.startsWith("http://") || raw.startsWith("https://"))) {
                Desktop.getDesktop().browse(URI.create(raw));
            } else if (src.startsWith("file:") && Desktop.isDesktopSupported()
                    && Desktop.getDesktop().isSupported(Desktop.Action.OPEN)) {
                Desktop.getDesktop().open(Path.of(URI.create(src)).toFile());
            } else if (!src.isEmpty()) {
                Desktop.getDesktop().browse(URI.create(src));
            }
        } catch (Exception ignored) {
        }
    }

    private static JLabel label(String text, Font font, Color color) {
        JLabel l = new JLabel(text == null ? "" : text);
        l.setFont(font);
        l.setForeground(color);
        l.setOpaque(false);
        return l;
    }

    private static JComponent iconBadge(String icon, Color color, int size) {
        JComponent c = new JComponent() {
            {
                setOpaque(false);
                setPreferredSize(new Dimension(size, size));
                setMinimumSize(new Dimension(size, size));
                setMaximumSize(new Dimension(size, size));
            }

            @Override
            protected void paintComponent(Graphics g0) {
                Graphics2D g = Theme.prep(g0);
                Theme.fillRound(g, 0, 0, size, size, size * 0.28, Theme.alpha(color, 38));
                Theme.drawRound(g, 0.5, 0.5, size - 1, size - 1, size * 0.28 - 0.5, Theme.alpha(color, 85), 1f);
                int is = (int) Math.round(size * 0.55);
                Icons.paint(g, icon, (size - is) / 2.0, (size - is) / 2.0, is, Theme.lighten(color, 0.12));
                g.dispose();
            }
        };
        return c;
    }

    private static String trunc(String s, int max) {
        if (s == null) return "";
        if (s.length() <= max) return s;
        return s.substring(0, Math.max(0, max - 1)) + "…";
    }

    private static String brief(Throwable e) {
        if (e == null) return "";
        String m = e.getMessage();
        if (m == null || m.isBlank()) m = e.getClass().getSimpleName();
        return m.length() > 180 ? m.substring(0, 180) + "…" : m;
    }

    private static String hostFromUrl(String url) {
        try {
            String u = url == null ? "" : url;
            int p = u.indexOf("://");
            if (p >= 0) u = u.substring(p + 3);
            int s = u.indexOf('/');
            if (s >= 0) u = u.substring(0, s);
            int q = u.indexOf('?');
            if (q >= 0) u = u.substring(0, q);
            int at = u.lastIndexOf('@');
            if (at >= 0) u = u.substring(at + 1);
            return u;
        } catch (Exception e) {
            return "";
        }
    }

    private static String fileNameFromUrl(String url) {
        try {
            URI u = URI.create(url == null ? "" : url);
            String path = u.getRawPath();
            if (path != null && !path.isEmpty()) {
                String last = path.substring(path.lastIndexOf('/') + 1);
                if (!last.isEmpty()) return java.net.URLDecoder.decode(last.replace("+", "%2B"), StandardCharsets.UTF_8);
            }
            String host = u.getHost();
            return host == null ? "media" : host;
        } catch (Exception e) {
            return "media";
        }
    }

    /** Загрузка байтов оригинала: file:, data:image/ и http(s). */
    private static byte[] fetchBytes(String rawUrl, int maxBytes, int timeoutSeconds) throws Exception {
        if (rawUrl == null || rawUrl.isBlank()) throw new IOException("нет ссылки");
        String low = rawUrl.toLowerCase(Locale.ROOT);
        if (low.startsWith("file:")) return Files.readAllBytes(Path.of(URI.create(rawUrl)));
        if (low.startsWith("data:image/")) {
            int comma = rawUrl.indexOf(',');
            if (comma < 0) throw new IOException("некорректная data-ссылка");
            String meta = rawUrl.substring(0, comma), data = rawUrl.substring(comma + 1);
            byte[] bytes = meta.contains(";base64") ? Base64.getDecoder().decode(data) : data.getBytes(StandardCharsets.ISO_8859_1);
            return bytes.length > maxBytes ? java.util.Arrays.copyOf(bytes, maxBytes) : bytes;
        }
        HttpURLConnection conn = (HttpURLConnection) new URL(rawUrl).openConnection();
        conn.setInstanceFollowRedirects(true);
        conn.setConnectTimeout(8000);
        conn.setReadTimeout(timeoutSeconds * 1000);
        conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0 Safari/537.36");
        conn.setRequestProperty("Accept", "image/avif,image/webp,image/apng,image/svg+xml,image/*,*/*;q=0.8");
        int code = conn.getResponseCode();
        if (code < 200 || code >= 300) throw new IOException("HTTP " + code);
        try (InputStream in = conn.getInputStream()) {
            ByteArrayOutputStream bos = new ByteArrayOutputStream(32768);
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) > 0) {
                int can = Math.min(n, maxBytes - bos.size());
                if (can > 0) bos.write(buf, 0, can);
                if (bos.size() >= maxBytes) break;
            }
            return bos.toByteArray();
        }
    }

    /** Безопасное декодирование: огромные картинки читаются с прореживанием пикселей. */
    private static BufferedImage decode(byte[] bytes) {
        try (ImageInputStream iis = ImageIO.createImageInputStream(new ByteArrayInputStream(bytes))) {
            if (iis == null) return null;
            Iterator<ImageReader> readers = ImageIO.getImageReaders(iis);
            if (!readers.hasNext()) return null;
            ImageReader reader = readers.next();
            try {
                reader.setInput(iis, true, true);
                int iw = reader.getWidth(0);
                int ih = reader.getHeight(0);
                ImageReadParam p = reader.getDefaultReadParam();
                long pixels = (long) iw * (long) ih;
                if (pixels > MAX_PIXELS) {
                    int sub = (int) Math.ceil(Math.sqrt(pixels / (double) MAX_PIXELS));
                    p.setSourceSubsampling(Math.max(2, sub), Math.max(2, sub), 0, 0);
                }
                return reader.read(0, p);
            } finally {
                reader.dispose();
            }
        } catch (Exception e) {
            return null;
        }
    }

    // ------------------------------------------------------------------ область просмотра

    private static final class PreviewView extends JComponent {
        private final BufferedImage initial;
        private BufferedImage image;
        private boolean loading;
        private String error;
        private int angle;
        private final Timer anim;

        PreviewView(BufferedImage initial) {
            this.initial = initial;
            setOpaque(false);
            setPreferredSize(new Dimension(940, 560));
            anim = new Timer(40, e -> {
                angle = (angle + 12) % 360;
                if (loading) repaint();
            });
        }

        boolean hasImage() {
            return image != null;
        }

        void startLoading() {
            loading = true;
            error = null;
            if (!anim.isRunning()) anim.start();
            repaint();
        }

        void setImage(BufferedImage img) {
            image = img;
            loading = false;
            error = null;
            anim.stop();
            repaint();
        }

        void setError(String message) {
            loading = false;
            error = message == null || message.isBlank() ? "не удалось загрузить изображение" : message;
            anim.stop();
            repaint();
        }

        void stopAnimation() {
            anim.stop();
        }

        @Override
        public void removeNotify() {
            anim.stop();
            super.removeNotify();
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = Theme.prep(g0);
            int w = getWidth();
            int h = getHeight();
            if (w <= 0 || h <= 0) {
                g.dispose();
                return;
            }
            Theme.fillRound(g, 0, 0, w, h, 14, new Color(0x0A0C13));

            BufferedImage shown = image != null ? image : initial;
            Shape oldClip = g.getClip();
            g.clip(new RoundRectangle2D.Double(1, 1, w - 2, h - 2, 14, 14));
            if (shown != null) {
                int iw = shown.getWidth();
                int ih = shown.getHeight();
                if (iw > 0 && ih > 0) {
                    double availW = Math.max(1, w - 28.0);
                    double availH = Math.max(1, h - 28.0);
                    double sc = Math.min(availW / iw, availH / ih);
                    sc = Math.min(sc, 2.5);
                    int dw = Math.max(1, (int) Math.round(iw * sc));
                    int dh = Math.max(1, (int) Math.round(ih * sc));
                    int dx = (w - dw) / 2;
                    int dy = (h - dh) / 2;
                    g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, sc < 1.0
                            ? RenderingHints.VALUE_INTERPOLATION_BICUBIC : RenderingHints.VALUE_INTERPOLATION_BILINEAR);
                    g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
                    g.drawImage(shown, dx, dy, dw, dh, null);
                }
            }
            g.setClip(oldClip);

            if (loading) drawLoading(g, w, h, shown != null);
            if (error != null && shown == null) drawError(g, w, h, error);

            Theme.drawRound(g, 0.5, 0.5, w - 1, h - 1, 13.5, Theme.BORDER_SOFT, 1f);
            g.dispose();
        }

        private void drawLoading(Graphics2D g, int w, int h, boolean hasPreview) {
            if (hasPreview) {
                // Миниатюра уже видна — показываем плашку внизу, пока грузится оригинал
                String text = "Загружаю полное изображение" + ".".repeat(1 + (angle / 12) % 3);
                Font f = Theme.font(Font.BOLD, 11.5f);
                g.setFont(f);
                FontMetrics fm = g.getFontMetrics();
                int tw = fm.stringWidth(text) + 26;
                int th = 28;
                int x = (w - tw) / 2;
                int y = h - th - 14;
                Theme.fillRound(g, x, y, tw, th, 14, new Color(10, 12, 20, 215));
                Theme.drawRound(g, x + 0.5, y + 0.5, tw - 1, th - 1, 13.5, Theme.alpha(Theme.ACCENT, 150), 1f);
                g.setColor(Theme.TEXT_2);
                g.drawString(text, x + 13, y + (th + fm.getAscent() - fm.getDescent()) / 2);
            } else {
                double cx = w / 2.0;
                double cy = h / 2.0 - 12;
                double r = 22;
                g.setStroke(new BasicStroke(3.2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                g.setColor(Theme.alpha(Theme.ACCENT, 45));
                g.draw(new Ellipse2D.Double(cx - r, cy - r, r * 2, r * 2));
                g.setColor(Theme.ACCENT);
                g.draw(new Arc2D.Double(cx - r, cy - r, r * 2, r * 2, -angle, 100, Arc2D.OPEN));
                g.setColor(Theme.CYAN);
                g.draw(new Arc2D.Double(cx - r, cy - r, r * 2, r * 2, -angle + 180, 40, Arc2D.OPEN));
                String text = "Загружаю изображение" + ".".repeat(1 + (angle / 12) % 3);
                g.setFont(Theme.font(Font.PLAIN, 13f));
                FontMetrics fm = g.getFontMetrics();
                g.setColor(Theme.MUTED);
                g.drawString(text, (float) (cx - fm.stringWidth(text) / 2.0), (float) (cy + r + 32));
            }
        }

        private void drawError(Graphics2D g, int w, int h, String message) {
            double cx = w / 2.0;
            double cy = h / 2.0;
            Icons.paint(g, "image", cx - 28, cy - 76, 56, Theme.alpha(Theme.MEDIA, 95));
            g.setFont(Theme.font(Font.BOLD, 14f));
            FontMetrics fm = g.getFontMetrics();
            String msg = "Не удалось открыть изображение: " + trunc(message, 90);
            g.setColor(Theme.TEXT_2);
            g.drawString(msg, (float) (cx - fm.stringWidth(msg) / 2.0), (float) (cy + 6));
            String hint = "Проверьте ссылку или нажмите «В браузере» — оригинал откроется в браузере.";
            g.setFont(Theme.font(Font.PLAIN, 12f));
            FontMetrics hm = g.getFontMetrics();
            g.setColor(Theme.MUTED);
            g.drawString(hint, (float) (cx - hm.stringWidth(hint) / 2.0), (float) (cy + 32));
        }
    }
}
