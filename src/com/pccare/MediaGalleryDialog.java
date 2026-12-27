package com.pccare;

import javax.imageio.ImageIO;
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import java.awt.*;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;
import java.net.URLConnection;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Галерея медиа из локальной истории и cookies: миниатюры, двойной клик — просмотр/прослушивание, скачивание. */
@SuppressWarnings({"serial", "this-escape"})
public final class MediaGalleryDialog extends JPanel implements Screen {
    private static final int PAGE_SIZE = 300;
    private static final int MAX_IMAGE_BYTES = 12 * 1024 * 1024;
    private static final java.util.concurrent.Semaphore EDGE_SEM = new java.util.concurrent.Semaphore(2);
    static {
        try { ImageIO.scanForPlugins(); } catch (Throwable ignored) {}
    }

    private static final class MediaItem {
        String browser = "", profile = "", domain = "", title = "", fileName = "", url = "", kind = "", dateText = "", localPath = "";
        boolean direct, fromCookie, fromDownload, fromCache, selected;
        volatile int onlineState; // 0 — не проверено, 1 — доступно из интернета, 2 — недоступно
    }

    private final List<MediaItem> items = new ArrayList<>();
    private final JPanel gallery = new JPanel(new GridLayout(0, 4, 14, 14));
    private final JTextField searchField = new JTextField();
    private final JComboBox<String> filterBox = new JComboBox<>(new String[]{
            "Все", "Фото", "Видео", "Аудио", "Локальные (кэш/загрузки)",
            "Только интернет-ссылки", "Доступные из интернета", "Недоступные из интернета"});
    private final JLabel countLabel = Theme.plain("", 12f, Theme.MUTED);
    private final JLabel statusLabel = Theme.plain("", 12f, Theme.MUTED);
    private final Theme.PillButton selectBtn = new Theme.PillButton("Выбрать все", new Color(0x2A3A57), Theme.TEXT);
    private final Theme.PillButton downloadBtn = new Theme.PillButton("Скачать выбранные", Theme.ACCENT_DARK, Color.WHITE);
    private final Theme.PillButton showAllBtn = new Theme.PillButton("Показать все", new Color(0x2A3A57), Theme.TEXT);
    private final Theme.PillButton moreBtn = new Theme.PillButton("Показать ещё", new Color(0x2A3A57), Theme.TEXT);
    private final JProgressBar progressBar = new JProgressBar(0, 100);
    private volatile boolean availabilityRunning;
    private final Map<MediaItem, Theme.RoundedPanel> cardMap = new java.util.IdentityHashMap<>();
    private javax.swing.Timer clickTimer;
    private boolean dragSelecting, dragMoved, dragAdditive, suppressNextClick;
    private Point dragStartGallery;
    private final java.util.Set<MediaItem> dragBaseSelection = new java.util.HashSet<>();
    private int displayLimit = PAGE_SIZE;
    private final Map<String, ImageIcon> thumbCache = new ConcurrentHashMap<>();
    private final ExecutorService pool = Executors.newFixedThreadPool(6, r -> {
        Thread t = new Thread(r, "pc-care-media");
        t.setDaemon(true);
        return t;
    });
    private final boolean liveLoad;
    private final boolean embedded;
    private final int initialFilter;
    private boolean loaded, busy;
    private int lastCols = 0;

    public MediaGalleryDialog(List<BrowserCookies.HistoryItem> history, List<BrowserCookies.Cookie> cookies, int initialFilter) {
        this(history, cookies, initialFilter, false);
    }

    /** Встроенная галерея для внутренней вкладки «Фото/Аудио/Видео» в разделе «Куки браузера». */
    public MediaGalleryDialog(List<BrowserCookies.HistoryItem> history, List<BrowserCookies.Cookie> cookies, int initialFilter, boolean embedded) {
        super(new BorderLayout());
        this.liveLoad = false;
        this.embedded = embedded;
        this.initialFilter = initialFilter;
        setOpaque(true); setBackground(Theme.BG);
        buildItems(history, cookies);
        buildUi();
        if (initialFilter > 0) filterBox.setSelectedIndex(initialFilter);
        render();
    }

    /** Конструктор для вкладки: данные загружаются при первом открытии и по кнопке «Обновить». */
    public MediaGalleryDialog(int initialFilter) {
        this(initialFilter, false);
    }

    public MediaGalleryDialog(int initialFilter, boolean embedded) {
        super(new BorderLayout());
        this.liveLoad = true;
        this.embedded = embedded;
        this.initialFilter = initialFilter;
        setOpaque(true); setBackground(Theme.BG);
        buildUi();
        if (initialFilter > 0) filterBox.setSelectedIndex(initialFilter);
        render();
    }

    /** Открыть галерею в отдельном окне из вкладки «Куки браузера». */
    public static void open(Component owner, List<BrowserCookies.HistoryItem> history, List<BrowserCookies.Cookie> cookies) {
        JDialog d = new JDialog(owner instanceof Frame ? (Frame) owner : null, "PC Care — Медиа", false);
        MediaGalleryDialog view = new MediaGalleryDialog(history, cookies, 0);
        d.setContentPane(view);
        d.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        d.setSize(1180, 820);
        d.setLocationRelativeTo(owner);
        d.addWindowListener(new WindowAdapter() {
            @Override public void windowClosed(WindowEvent e) { view.pool.shutdownNow(); }
        });
        d.setVisible(true);
    }

    @Override public void onShown() {
        if (liveLoad && !loaded && !busy) reload();
    }

    private void reload() {
        if (busy) return;
        BrowserProcessControl.CloseResult closed = BrowserProcessControl.promptCloseIfRunning(this);
        final boolean closedAny = closed.closed > 0;
        final String closedMsg = closed.message;
        busy = true;
        progressBar.setVisible(true);
        progressBar.setIndeterminate(true);
        progressBar.setValue(0);
        statusLabel.setText("Поиск: чтение cookies и истории браузеров…");
        BrowserCookies.Progress progress = (text, pct) -> SwingUtilities.invokeLater(() -> {
            statusLabel.setText(text);
            if (pct >= 0) { progressBar.setIndeterminate(false); progressBar.setValue(Math.max(0, Math.min(100, pct))); }
            else progressBar.setIndeterminate(true);
        });
        Theme.async(() -> {
            List<String> notes = new ArrayList<>();
            if (closedAny || closed.remaining > 0) notes.add(closedMsg);
            progress.status("Поиск: чтение cookies браузеров…", 0);
            List<BrowserCookies.Cookie> cs = BrowserCookies.loadAll(notes, progress);
            progress.status("Поиск: чтение истории и загрузок…", 0);
            List<BrowserCookies.HistoryItem> hs = BrowserCookies.loadHistory(notes, progress);
            SwingUtilities.invokeLater(() -> {
                items.clear();
                buildItems(hs, cs);
                displayLimit = PAGE_SIZE;
                loaded = true;
                busy = false;
                progressBar.setVisible(false);
                render();
                StringBuilder sb = new StringBuilder("Готово: cookies " + cs.size() + ", записей истории/загрузок/кэша " + hs.size());
                for (String n : notes) sb.append(" · ").append(n);
                statusLabel.setText(sb.toString());
            });
        }, () -> {
            busy = false;
            SwingUtilities.invokeLater(() -> progressBar.setVisible(false));
        });
    }

    private int calcCols() {
        int w = getWidth() > 0 ? getWidth() : 1180;
        return Math.max(1, Math.min(7, Math.max(2, (w - 40) / 250)));
    }

    private void updateColumnsIfNeeded() {
        if (calcCols() != lastCols) render();
    }

    private void toggleFullscreen(Theme.PillButton btn) {
        Window w = SwingUtilities.getWindowAncestor(this);
        if (w instanceof JFrame f) {
            boolean max = f.getExtendedState() == JFrame.MAXIMIZED_BOTH;
            f.setExtendedState(max ? JFrame.NORMAL : JFrame.MAXIMIZED_BOTH);
            btn.setText(max ? "⛶ Весь экран" : "🗗 Обычный размер");
        } else if (w != null) {
            Rectangle maxBounds = GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
            boolean max = w.getWidth() >= maxBounds.width - 30 && w.getHeight() >= maxBounds.height - 30;
            if (max) { w.setSize(1180, 820); w.setLocationRelativeTo(null); }
            else { w.setBounds(maxBounds); }
            btn.setText(max ? "⛶ Весь экран" : "🗗 Обычный размер");
        }
    }

    private static String esc(String s) {
        return s == null ? "" : s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    private static String shorten(String s, int max) {
        if (s == null) return "";
        String t = s.replace("\r", " ").replace("\n", " ").trim();
        return t.length() > max ? t.substring(0, max - 1) + "…" : t;
    }

    private static String safeName(String s) {
        String t = s == null ? "" : s.replaceAll("[\\\\/:*?\"<>|\\r\\n]", "_").trim();
        return t.isEmpty() ? "media" : t;
    }

    /** Локальный файл загрузки в виде file:-URI, если он реально существует. */
    private static String localFileUri(MediaItem it) {
        if (it == null || !(it.fromDownload || it.fromCache) || it.localPath == null || it.localPath.isBlank()) return "";
        try {
            Path p = Path.of(it.localPath);
            if (Files.isRegularFile(p)) return p.toUri().toString();
        } catch (Exception ignored) {}
        return "";
    }

    /** Источник для превью/открытия фото: сначала локальный файл загрузки, затем исходная ссылка. */
    private static String photoSource(MediaItem it) {
        if (it == null) return "";
        String local = localFileUri(it);
        if (!local.isEmpty()) return local;
        String u = it.url == null ? "" : it.url.trim();
        if (u.isEmpty()) return "";
        String low = u.toLowerCase(Locale.ROOT);
        if (low.startsWith("http://") || low.startsWith("https://") || low.startsWith("data:image/")) return u;
        if (!it.fromDownload) return u;
        return "";
    }

    private void buildItems(List<BrowserCookies.HistoryItem> history, List<BrowserCookies.Cookie> cookies) {
        Map<String, MediaItem> uniq = new LinkedHashMap<>();
        if (history != null) {
            for (BrowserCookies.HistoryItem h : history) {
                if (h.url == null || h.url.isBlank()) continue;
                String kind;
                if (h.direct) {
                    kind = h.mediaType == null ? "" : h.mediaType;
                    if (kind.isEmpty()) kind = BrowserCookies.mediaTypeOf(h.url);
                } else {
                    // Страницы без прямого файла показываем только в «Видео», без пустых превью.
                    if (!h.mediaKinds.contains("Видео")) continue;
                    kind = "Видео";
                }
                if (kind.isEmpty()) continue;
                MediaItem m = new MediaItem();
                m.fromCookie = false; m.fromDownload = h.fromDownload; m.fromCache = h.fromCache;
                m.localPath = h.localPath == null ? "" : h.localPath;
                m.browser = h.browser; m.profile = h.profile; m.domain = h.host;
                m.url = h.url; m.direct = h.direct; m.kind = kind;
                m.dateText = h.lastVisitText == null ? "" : h.lastVisitText;
                if (h.direct) {
                    m.fileName = h.fileName == null || h.fileName.isBlank() ? BrowserCookies.fileNameOf(h.url) : h.fileName;
                    m.title = m.fileName;
                    if (h.fromCache) m.title = shorten(h.title == null || h.title.isBlank() ? "Фото из кэша" : h.title, 28) + " · " + shorten(m.fileName, 20);
                } else {
                    m.title = h.title == null || h.title.isBlank() ? h.host : h.title;
                    m.fileName = safeName(m.title);
                }
                uniq.putIfAbsent(m.url + "|" + m.kind, m);
            }
        }
        if (cookies != null) {
            for (BrowserCookies.Cookie c : cookies) {
                if (c.value == null || c.value.length() < 10) continue;
                for (String u : BrowserCookies.directMediaUrls(c.value)) {
                    String kind = BrowserCookies.mediaTypeOf(u);
                    if (kind.isEmpty()) continue;
                    MediaItem m = new MediaItem();
                    m.fromCookie = true; m.browser = c.browser; m.profile = c.profile; m.domain = c.host;
                    m.url = u; m.direct = true; m.kind = kind;
                    m.fileName = BrowserCookies.fileNameOf(u); m.title = m.fileName;
                    m.dateText = !c.lastAccessText.isEmpty() ? c.lastAccessText : c.createdText;
                    uniq.putIfAbsent(m.url + "|" + m.kind, m);
                }
            }
        }
        items.addAll(uniq.values());
        // Приоритет: загрузки браузера → прямые медиафайлы истории/cookies → фото из кэша → страницы-ссылки.
        items.sort((a, b) -> {
            // Локальные фото (загрузки, кэш) идут первыми — они открываются быстро; удалённые ссылки истории — после них.
            int pa = a.fromDownload ? 0 : (a.fromCache ? 1 : (a.fromCookie ? 2 : (a.direct ? 3 : 4)));
            int pb = b.fromDownload ? 0 : (b.fromCache ? 1 : (b.fromCookie ? 2 : (b.direct ? 3 : 4)));
            if (pa != pb) return Integer.compare(pa, pb);
            return Integer.compare(kindRank(a.kind), kindRank(b.kind));
        });
    }

    private static int kindRank(String kind) {
        if ("Фото".equals(kind)) return 0;
        if ("Видео".equals(kind)) return 1;
        if ("Аудио".equals(kind)) return 2;
        return 3;
    }

    private static void styleField(JTextField f) {
        f.setBackground(Theme.INPUT); f.setForeground(Theme.TEXT); f.setCaretColor(Theme.TEXT);
        f.setFont(Theme.font(Font.PLAIN, 13.5f));
        f.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(Theme.BORDER, 1, true), new EmptyBorder(8, 10, 8, 10)));
        f.setPreferredSize(new Dimension(290, 36));
    }

    private static void styleCombo(JComboBox<String> cb) {
        cb.setUI(new javax.swing.plaf.basic.BasicComboBoxUI() {
            @Override protected JButton createArrowButton() {
                JButton b = new JButton("▾") {
                    @Override protected void paintComponent(Graphics g) {
                        Graphics2D g2 = (Graphics2D) g.create();
                        g2.setColor(Theme.INPUT); g2.fillRect(0, 0, getWidth(), getHeight());
                        g2.setColor(Theme.NEON_CYAN); g2.setFont(Theme.font(Font.BOLD, 13f));
                        FontMetrics fm = g2.getFontMetrics();
                        g2.drawString("▾", Math.max(2, (getWidth() - fm.stringWidth("▾")) / 2), (getHeight() - fm.getHeight()) / 2 + fm.getAscent());
                        g2.dispose();
                    }
                };
                b.setUI(new javax.swing.plaf.basic.BasicButtonUI());
                b.setOpaque(false); b.setContentAreaFilled(false); b.setFocusPainted(false);
                b.setBorder(new EmptyBorder(0, 7, 0, 7)); b.setPreferredSize(new Dimension(28, 24));
                return b;
            }
            @Override public void paintCurrentValueBackground(Graphics g, Rectangle bounds, boolean hasFocus) {
                g.setColor(Theme.INPUT); g.fillRect(bounds.x, bounds.y, bounds.width, bounds.height);
            }
        });
        cb.setOpaque(true); cb.setBackground(Theme.INPUT); cb.setForeground(Theme.TEXT);
        cb.setFont(Theme.font(Font.PLAIN, 13f));
        cb.setBorder(BorderFactory.createLineBorder(Theme.BORDER, 1, true));
        cb.setPreferredSize(new Dimension(270, 36));
        cb.setRenderer(new DefaultListCellRenderer() {
            @Override public Component getListCellRendererComponent(JList<?> list, Object value, int index, boolean isSelected, boolean cellHasFocus) {
                JLabel l = (JLabel) super.getListCellRendererComponent(list, value, index, isSelected, cellHasFocus);
                l.setBackground(isSelected ? new Color(0x17324A) : Theme.INPUT);
                l.setForeground(Theme.TEXT); l.setFont(Theme.font(Font.PLAIN, 13f));
                l.setBorder(new EmptyBorder(5, 8, 5, 8));
                return l;
            }
        });
    }

    private void buildUi() {
        JPanel root = new JPanel(new BorderLayout(0, 12));
        root.setBackground(Theme.BG);
        root.setBorder(new EmptyBorder(18, 20, 14, 20));

        JPanel top = new JPanel();
        top.setOpaque(false);
        top.setLayout(new BoxLayout(top, BoxLayout.Y_AXIS));

        JPanel header = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 0));
        header.setOpaque(false);
        header.setAlignmentX(Component.LEFT_ALIGNMENT);
        JLabel icon = new JLabel(new Theme.EmojiIcon("🎬", 24));
        icon.setForeground(Theme.TEXT);
        header.add(icon);
        JPanel titles = new JPanel();
        titles.setOpaque(false);
        titles.setLayout(new BoxLayout(titles, BoxLayout.Y_AXIS));
        JLabel t1 = new JLabel("Медиа");
        t1.setFont(Theme.font(Font.BOLD, 23f)); t1.setForeground(Theme.TEXT);
        JLabel t2 = Theme.plain("Картинки, видео и аудио из локальной истории и cookies браузеров. Выберите браузер в разделе «Куки браузера» и нажмите «Обновить».", 12.5f, Theme.MUTED);
        titles.add(t1); titles.add(t2);
        header.add(titles);
        header.setVisible(!embedded);
        top.add(header);
        if (!embedded) top.add(Box.createVerticalStrut(10));

        JPanel controls = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 0));
        controls.setOpaque(false);
        controls.setAlignmentX(Component.LEFT_ALIGNMENT);
        styleField(searchField);
        searchField.setToolTipText("Поиск по домену, названию, имени файла или браузеру");
        searchField.getDocument().addDocumentListener(new DocumentListener() {
            @Override public void insertUpdate(DocumentEvent e) { render(); }
            @Override public void removeUpdate(DocumentEvent e) { render(); }
            @Override public void changedUpdate(DocumentEvent e) { render(); }
        });
        controls.add(searchField);
        styleCombo(filterBox);
        filterBox.addActionListener(e -> render());
        controls.add(filterBox);
        controls.add(countLabel);
        top.add(controls);
        top.add(Box.createVerticalStrut(8));

        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 0));
        buttons.setOpaque(false);
        buttons.setAlignmentX(Component.LEFT_ALIGNMENT);
        selectBtn.addActionListener(e -> toggleSelectAll());
        downloadBtn.addActionListener(e -> downloadSelected());
        Theme.PillButton refreshBtn = new Theme.PillButton("Обновить", Theme.ACCENT_DARK, Color.WHITE, new Theme.EmojiIcon("🔄", 14));
        refreshBtn.addActionListener(e -> reload());
        Theme.PillButton fullBtn = new Theme.PillButton("⛶ Весь экран", new Color(0x2A3A57), Theme.TEXT);
        fullBtn.addActionListener(e -> toggleFullscreen(fullBtn));
        moreBtn.addActionListener(e -> { displayLimit += PAGE_SIZE; render(); });
        showAllBtn.addActionListener(e -> {
            searchField.setText("");
            filterBox.setSelectedIndex(0);
            displayLimit = PAGE_SIZE;
            render();
        });
        buttons.add(selectBtn);
        buttons.add(downloadBtn);
        buttons.add(refreshBtn);
        buttons.add(fullBtn);
        buttons.add(showAllBtn);
        buttons.add(moreBtn);
        top.add(buttons);
        top.add(Box.createVerticalStrut(6));
        statusLabel.setAlignmentX(Component.LEFT_ALIGNMENT);
        statusLabel.setText("Двойной клик по фото — открыть изображение, по аудио/видео — запустить; видео-страницы откроются в браузере. Одинарный клик — отметить.");
        top.add(statusLabel);
        progressBar.setStringPainted(true);
        progressBar.setString("");
        progressBar.setForeground(Theme.NEON_CYAN);
        progressBar.setBackground(Theme.INPUT);
        progressBar.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(Theme.BORDER, 1, true), new EmptyBorder(2, 4, 2, 4)));
        progressBar.setAlignmentX(Component.LEFT_ALIGNMENT);
        progressBar.setMaximumSize(new Dimension(Integer.MAX_VALUE, 20));
        progressBar.setVisible(false);
        top.add(Box.createVerticalStrut(4));
        top.add(progressBar);
        root.add(top, BorderLayout.NORTH);

        gallery.setOpaque(false);
        JScrollPane sp = new JScrollPane(gallery);
        sp.setBorder(null); sp.setOpaque(false); sp.getViewport().setOpaque(false);
        sp.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        sp.getVerticalScrollBar().setUnitIncrement(22);
        root.add(sp, BorderLayout.CENTER);
        add(root, BorderLayout.CENTER);
        addComponentListener(new java.awt.event.ComponentAdapter() {
            @Override public void componentResized(java.awt.event.ComponentEvent e) { updateColumnsIfNeeded(); }
        });
    }

    private static boolean hasInternetUrl(MediaItem it) {
        String u = it == null || it.url == null ? "" : it.url;
        return u.startsWith("http://") || u.startsWith("https://");
    }

    private static boolean isLocalAvailable(MediaItem it) {
        if (it == null) return false;
        try {
            return it.localPath != null && !it.localPath.isBlank() && Files.isRegularFile(Path.of(it.localPath));
        } catch (Exception e) { return false; }
    }

    private boolean matches(MediaItem it, String q, int filter) {
        if (filter >= 1 && filter <= 3) {
            String want = filter == 1 ? "Фото" : filter == 2 ? "Видео" : "Аудио";
            if (!want.equals(it.kind)) return false;
        } else if (filter == 4) {
            if (!isLocalAvailable(it)) return false;
        } else if (filter == 5) {
            if (!hasInternetUrl(it)) return false;
        } else if (filter == 6) {
            if (!hasInternetUrl(it) || it.onlineState != 1) return false;
        } else if (filter == 7) {
            if (!hasInternetUrl(it) || it.onlineState != 2) return false;
        }
        if (q.isEmpty()) return true;
        String hay = (it.browser + " " + it.profile + " " + it.domain + " " + it.title + " " + it.fileName + " " + it.kind).toLowerCase(Locale.ROOT);
        return hay.contains(q);
    }

    private void startAvailabilityCheck() {
        if (availabilityRunning) return;
        final List<MediaItem> pending = new ArrayList<>();
        for (MediaItem it : items) if (hasInternetUrl(it) && it.onlineState == 0) pending.add(it);
        if (pending.isEmpty()) return;
        availabilityRunning = true;
        final int total = pending.size();
        final int[] done = {0};
        progressBar.setVisible(true);
        progressBar.setIndeterminate(false);
        progressBar.setValue(0);
        statusLabel.setText("Проверка доступности из интернета: 0/" + total + "…");
        for (MediaItem it : pending) {
            pool.submit(() -> {
                boolean ok = checkUrlAvailable(it.url);
                it.onlineState = ok ? 1 : 2;
                final int d;
                synchronized (done) { d = ++done[0]; }
                SwingUtilities.invokeLater(() -> {
                    if (busy) return; // идёт основная загрузка — не мешаем её прогрессу
                    progressBar.setVisible(true);
                    progressBar.setIndeterminate(false);
                    progressBar.setValue(d * 100 / Math.max(1, total));
                    statusLabel.setText("Проверка доступности из интернета: " + d + "/" + total + "…");
                    if (d >= total) {
                        availabilityRunning = false;
                        progressBar.setVisible(false);
                        render();
                    }
                });
            });
        }
    }

    private static boolean checkUrlAvailable(String url) {
        final String ua = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0 Safari/537.36";
        try {
            HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
            c.setInstanceFollowRedirects(true);
            c.setConnectTimeout(1800);
            c.setReadTimeout(1800);
            c.setRequestMethod("HEAD");
            c.setRequestProperty("User-Agent", ua);
            c.setRequestProperty("Accept", "image/*,*/*;q=0.8");
            int code = c.getResponseCode();
            c.disconnect();
            if (code == 403 || code == 405 || code == 501) {
                HttpURLConnection g = (HttpURLConnection) new URL(url).openConnection();
                g.setInstanceFollowRedirects(true);
                g.setConnectTimeout(1800);
                g.setReadTimeout(1800);
                g.setRequestProperty("User-Agent", ua);
                g.setRequestProperty("Range", "bytes=0-0");
                code = g.getResponseCode();
                g.disconnect();
            }
            return code >= 200 && code < 400;
        } catch (Exception e) {
            return false;
        }
    }

    private void render() {
        gallery.removeAll();
        cardMap.clear();
        String q = searchField.getText() == null ? "" : searchField.getText().trim().toLowerCase(Locale.ROOT);
        int filter = filterBox.getSelectedIndex();
        if ((filter == 6 || filter == 7) && !availabilityRunning) startAvailabilityCheck();
        List<MediaItem> matched = new ArrayList<>();
        int photo = 0, video = 0, audio = 0;
        for (MediaItem it : items) {
            if (!matches(it, q, filter)) continue;
            matched.add(it);
            if ("Фото".equals(it.kind)) photo++; else if ("Видео".equals(it.kind)) video++; else if ("Аудио".equals(it.kind)) audio++;
        }
        int cols = calcCols();
        lastCols = cols;
        gallery.setLayout(new GridLayout(0, cols, 14, 14));
        int shown = 0;
        for (MediaItem it : matched) {
            if (shown >= displayLimit) break;
            gallery.add(makeCard(it));
            shown++;
        }
        gallery.revalidate();
        gallery.repaint();
        int remaining = matched.size() - shown;
        countLabel.setText("Найдено: " + matched.size() + " · фото " + photo + " · видео " + video + " · аудио " + audio
                + (remaining > 0 ? " · показано " + shown : ""));
        moreBtn.setVisible(remaining > 0);
        if (remaining > 0) moreBtn.setText("Показать ещё (" + Math.min(PAGE_SIZE, remaining) + ")");
        updateSelectButton();
    }

    private void updateSelectButton() {
        boolean any = false, all = true;
        for (MediaItem it : items) {
            if (!matches(it, searchField.getText() == null ? "" : searchField.getText().trim().toLowerCase(Locale.ROOT), filterBox.getSelectedIndex())) continue;
            any = true;
            if (!it.selected) { all = false; break; }
        }
        selectBtn.setText(any && all ? "Снять выбор" : "Выбрать все");
        int n = 0;
        for (MediaItem it : items) if (it.selected) n++;
        downloadBtn.setText(n == 0 ? "Скачать выбранные" : "Скачать выбранные (" + n + ")");
        downloadBtn.setEnabled(n > 0);
    }

    private JComponent makeCard(MediaItem it) {
        Theme.RoundedPanel card = new Theme.RoundedPanel(16, Theme.CARD, it.selected ? Theme.ACCENT : Theme.BORDER);
        card.setLayout(new BorderLayout(0, 6));
        card.setBorder(new EmptyBorder(8, 8, 8, 8));
        card.setPreferredSize(new Dimension(230, 214));

        JPanel preview = new JPanel(new BorderLayout());
        preview.setOpaque(false);
        JLabel thumb = new JLabel("", SwingConstants.CENTER);
        thumb.setOpaque(true);
        thumb.setBackground(new Color(0x070B14));
        thumb.setForeground(Theme.MUTED);
        thumb.setPreferredSize(new Dimension(210, 112));
        thumb.setFont(Theme.font(Font.BOLD, 13f));
        String placeholder = "Фото".equals(it.kind) ? "🖼 Фото" : ("Видео".equals(it.kind) ? (it.direct ? "🎬 Видео" : "▶ Видео на странице") : "🎵 Аудио");
        thumb.setText(it.direct && "Фото".equals(it.kind) ? "Загрузка…" : placeholder);
        preview.add(thumb, BorderLayout.CENTER);
        JLabel badge = new JLabel(" " + it.kind.toUpperCase(Locale.ROOT) + " ");
        badge.setOpaque(true);
        badge.setBackground("Фото".equals(it.kind) ? Theme.NEON_PINK : ("Видео".equals(it.kind) ? Theme.NEON_CYAN : Theme.NEON_LIME));
        badge.setForeground(new Color(0x0A0B12));
        badge.setFont(Theme.font(Font.BOLD, 10f));
        badge.setBorder(new EmptyBorder(2, 6, 2, 6));
        JPanel badgeWrap = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        badgeWrap.setOpaque(false);
        badgeWrap.add(badge);
        preview.add(badgeWrap, BorderLayout.NORTH);
        card.add(preview, BorderLayout.CENTER);

        JPanel texts = new JPanel();
        texts.setOpaque(false);
        texts.setLayout(new BoxLayout(texts, BoxLayout.Y_AXIS));
        JLabel title = new JLabel("<html><b>" + esc(shorten(it.title, 32)) + "</b></html>");
        title.setFont(Theme.font(Font.BOLD, 12.5f)); title.setForeground(Theme.TEXT);
        title.setAlignmentX(Component.LEFT_ALIGNMENT);
        JLabel domain = Theme.plain(shorten(it.domain.isEmpty() ? "—" : it.domain, 30)
                + (it.fromCookie ? " · cookie" : it.fromDownload ? " · загрузка" : it.fromCache ? " · кэш" : " · история"), 11.5f, Theme.MUTED);
        domain.setAlignmentX(Component.LEFT_ALIGNMENT);
        JLabel source = Theme.plain(shorten(it.browser + " / " + it.profile, 34), 10.5f, new Color(0x6F86A8));
        source.setAlignmentX(Component.LEFT_ALIGNMENT);
        JLabel dateLbl = Theme.plain(it.dateText == null || it.dateText.isEmpty() ? "дата: —" : "дата: " + it.dateText, 10.5f, new Color(0x6F86A8));
        dateLbl.setAlignmentX(Component.LEFT_ALIGNMENT);
        texts.add(title); texts.add(domain); texts.add(source); texts.add(dateLbl);
        card.add(texts, BorderLayout.SOUTH);

        card.setToolTipText("Двойной клик — " + ("Фото".equals(it.kind) ? "открыть изображение" :
                ("Видео".equals(it.kind) || "Аудио".equals(it.kind) ? "запустить воспроизведение" : "открыть"))
                + ". Клик — выбрать, Ctrl+клик — добавить/убрать из выбора, протяжка мышью — выделить несколько. Правая кнопка — меню.");
        cardMap.put(it, card);
        java.awt.event.MouseAdapter mouse = new java.awt.event.MouseAdapter() {
            @Override public void mousePressed(java.awt.event.MouseEvent e) {
                if (!SwingUtilities.isLeftMouseButton(e)) return;
                dragSelecting = true;
                dragMoved = false;
                suppressNextClick = false;
                dragAdditive = e.isControlDown();
                dragStartGallery = SwingUtilities.convertPoint(card, e.getPoint(), gallery);
                dragBaseSelection.clear();
                if (dragAdditive) for (MediaItem x : items) if (x.selected) dragBaseSelection.add(x);
            }
            @Override public void mouseDragged(java.awt.event.MouseEvent e) {
                if (!dragSelecting || dragStartGallery == null) return;
                Point p = SwingUtilities.convertPoint((Component) e.getSource(), e.getPoint(), gallery);
                if (!dragMoved && dragStartGallery.distance(p) < 4) return;
                dragMoved = true;
                Rectangle rect = new Rectangle(
                        Math.min(dragStartGallery.x, p.x), Math.min(dragStartGallery.y, p.y),
                        Math.abs(dragStartGallery.x - p.x), Math.abs(dragStartGallery.y - p.y));
                for (Map.Entry<MediaItem, Theme.RoundedPanel> en : cardMap.entrySet()) {
                    MediaItem x = en.getKey();
                    Theme.RoundedPanel c = en.getValue();
                    boolean touched = c.getBounds().intersects(rect);
                    boolean want = touched || (dragAdditive && dragBaseSelection.contains(x));
                    if (x.selected != want) {
                        x.selected = want;
                        c.setBorderColor(want ? Theme.ACCENT : Theme.BORDER);
                        c.repaint();
                    }
                }
                updateSelectButton();
            }
            @Override public void mouseReleased(java.awt.event.MouseEvent e) {
                if (!SwingUtilities.isLeftMouseButton(e)) return;
                if (dragSelecting && dragMoved) suppressNextClick = true;
                dragSelecting = false;
                dragMoved = false;
                dragStartGallery = null;
            }
            @Override public void mouseClicked(java.awt.event.MouseEvent e) {
                if (!SwingUtilities.isLeftMouseButton(e)) return;
                if (suppressNextClick) { suppressNextClick = false; return; }
                if (e.getClickCount() >= 2) {
                    if (clickTimer != null) clickTimer.stop();
                    openMedia(it);
                    return;
                }
                if (e.getClickCount() == 1) {
                    if (clickTimer != null) clickTimer.stop();
                    if (e.isControlDown()) {
                        toggleSelected(it, card);
                        return;
                    }
                    clickTimer = new javax.swing.Timer(230, ev -> selectSingle(it, card));
                    clickTimer.setRepeats(false);
                    clickTimer.start();
                }
            }
        };
        card.addMouseListener(mouse);
        card.addMouseMotionListener(mouse);
        attachPopup(card, it);

        if (it.direct && "Фото".equals(it.kind)) {
            final String src = photoSource(it);
            // WebP теперь декодируется плагином ImageIO; Edge-заглушка нужна только для SVG/AVIF из кэша.
            boolean slowCacheThumb = it.fromCache && (src.toLowerCase(Locale.ROOT).endsWith(".avif")
                    || src.toLowerCase(Locale.ROOT).endsWith(".svg"));
            if (src.isEmpty()) {
                thumb.setIcon(null);
                thumb.setText("🖼 Файл не найден");
            } else if (slowCacheThumb) {
                // WebP/AVIF из кэша не декодируем в миниатюру (ImageIO их не читает, Edge на сотни карточек звать нельзя).
                String ext = it.fileName != null && it.fileName.contains(".")
                        ? it.fileName.substring(it.fileName.lastIndexOf('.') + 1).toUpperCase(Locale.ROOT) : "ФОТО";
                thumb.setIcon(null);
                thumb.setText("🖼 " + ext + " — двойной клик");
            } else {
                ImageIcon cached = thumbCache.get(src);
                if (cached != null) { thumb.setIcon(cached); thumb.setText(""); }
                else {
                    thumb.setText("Загрузка…");
                    pool.submit(() -> {
                        BufferedImage img = loadImage(src, 190, 110);
                        if (img == null) {
                            SwingUtilities.invokeLater(() -> { if (thumb.isDisplayable()) { thumb.setIcon(null); thumb.setText("🖼 Фото (открыть)"); } });
                        } else {
                            ImageIcon ic = new ImageIcon(img);
                            thumbCache.put(src, ic);
                            SwingUtilities.invokeLater(() -> {
                                if (thumb.isDisplayable()) { thumb.setIcon(ic); thumb.setText(""); }
                            });
                        }
                    });
                }
            }
        } else if (!it.direct) {
            thumb.setText(placeholder);
        }
        return card;
    }

    private void toggleSelected(MediaItem it, Theme.RoundedPanel card) {
        it.selected = !it.selected;
        card.setBorderColor(it.selected ? Theme.ACCENT : Theme.BORDER);
        card.repaint();
        updateSelectButton();
    }

    private void selectSingle(MediaItem it, Theme.RoundedPanel card) {
        for (MediaItem x : items) {
            if (x == it) continue;
            if (x.selected) {
                x.selected = false;
                Theme.RoundedPanel c = cardMap.get(x);
                if (c != null) { c.setBorderColor(Theme.BORDER); c.repaint(); }
            }
        }
        it.selected = !it.selected;
        card.setBorderColor(it.selected ? Theme.ACCENT : Theme.BORDER);
        card.repaint();
        updateSelectButton();
    }

    private void selectForDownload(MediaItem it) {
        for (MediaItem x : items) {
            x.selected = (x == it);
            Theme.RoundedPanel c = cardMap.get(x);
            if (c != null) { c.setBorderColor(x.selected ? Theme.ACCENT : Theme.BORDER); c.repaint(); }
        }
        updateSelectButton();
    }

    private void attachPopup(Component c, MediaItem it) {
        c.addMouseListener(new java.awt.event.MouseAdapter() {
            @Override public void mousePressed(java.awt.event.MouseEvent e) { show(e); }
            @Override public void mouseReleased(java.awt.event.MouseEvent e) { show(e); }
            private void show(java.awt.event.MouseEvent e) {
                if (!e.isPopupTrigger()) return;
                e.consume();
                showCardMenu(it, e.getComponent(), e.getX(), e.getY());
            }
        });
        if (c instanceof Container ct) for (Component ch : ct.getComponents()) attachPopup(ch, it);
    }

    private void showCardMenu(MediaItem it, Component invoker, int x, int y) {
        JPopupMenu pm = Theme.popup();
        pm.add(Theme.item("Открыть для просмотра", () -> openMedia(it)));
        if (it.url != null && (it.url.startsWith("http://") || it.url.startsWith("https://"))) {
            pm.add(Theme.item("Открыть ссылку в браузере", () -> openInBrowser(it.url)));
        }
        boolean hasLocal = false;
        try { hasLocal = it.localPath != null && !it.localPath.isBlank() && Files.isRegularFile(Path.of(it.localPath)); } catch (Exception ignored) {}
        if (hasLocal) pm.add(Theme.item("Открыть папку с файлом", () -> openItemFolder(it)));
        pm.add(Theme.menuSeparator());
        pm.add(Theme.item("Скачать…", () -> { selectForDownload(it); downloadSelected(); }));
        if (it.url != null && !it.url.isBlank()) pm.add(Theme.item("Копировать ссылку", () -> Theme.copyText(it.url)));
        if (hasLocal) pm.add(Theme.item("Копировать путь", () -> Theme.copyText(it.localPath)));
        if (it.selected) pm.add(Theme.item("Снять выделение", () -> {
            it.selected = false;
            Theme.RoundedPanel c = cardMap.get(it);
            if (c != null) { c.setBorderColor(Theme.BORDER); c.repaint(); }
            updateSelectButton();
        }));
        pm.show(invoker, x, y);
    }

    private void openItemFolder(MediaItem it) {
        try {
            Path p = Path.of(it.localPath);
            new ProcessBuilder("explorer.exe", "/select," + p).start();
        } catch (Exception e) {
            Theme.info(this, "Папка файла", "Не удалось открыть папку: " + e.getMessage());
        }
    }

    private void toggleSelectAll() {
        String q = searchField.getText() == null ? "" : searchField.getText().trim().toLowerCase(Locale.ROOT);
        int filter = filterBox.getSelectedIndex();
        boolean all = true; boolean any = false;
        for (MediaItem it : items) {
            if (!matches(it, q, filter)) continue;
            any = true; if (!it.selected) { all = false; break; }
        }
        boolean target = !(any && all);
        for (MediaItem it : items) if (matches(it, q, filter)) it.selected = target;
        render();
    }

    private List<MediaItem> selectedItems() {
        List<MediaItem> res = new ArrayList<>();
        for (MediaItem it : items) if (it.selected) res.add(it);
        return res;
    }

    private void openMedia(MediaItem it) {
        if (it == null) return;
        if (it.url == null && (it.localPath == null || it.localPath.isBlank())) return;
        if ((it.fromDownload || it.fromCache) && it.localPath != null && !it.localPath.isBlank()) {
            try {
                Path local = Path.of(it.localPath);
                if (Files.isRegularFile(local)) {
                    if ("Фото".equals(it.kind)) {
                        statusLabel.setText("Открытие файла: " + shorten(it.fileName, 50) + "…");
                        String fileUrl = local.toUri().toString();
                        pool.submit(() -> {
                            BufferedImage img = loadImageBytes(fileUrl);
                            SwingUtilities.invokeLater(() -> {
                                if (img != null) { statusLabel.setText("Изображение открыто: " + shorten(it.fileName, 50)); showImageViewer(it, img); }
                                else openLocalFile(local, it);
                            });
                        });
                    } else {
                        statusLabel.setText("Открытие файла: " + shorten(it.fileName, 50));
                        try { MediaDownloadLog.add("Проигрывание", it.fileName, Files.size(local), it.browser, it.profile, it.domain, false, it.fromCache ? "локальный файл (кэш)" : "локальный файл загрузки"); } catch (Exception ignored) {}
                        openLocalFile(local, it);
                    }
                    return;
                }
            } catch (Exception ignored) {}
        }
        String photoSource = ("Фото".equals(it.kind) && it.direct) ? photoSource(it) : "";
        if (!it.direct) {
            if (it.url == null || it.url.isBlank()) { statusLabel.setText("Ссылка недоступна."); return; }
            openInBrowser(it.url);
            return;
        }
        if ("Фото".equals(it.kind)) {
            if (photoSource.isEmpty()) {
                statusLabel.setText("Файл загрузки не найден на диске: " + shorten(it.localPath, 70));
                return;
            }
            final String src = photoSource;
            boolean missingLocal = it.fromDownload;
            statusLabel.setText((missingLocal ? "Файл удалён с диска — загружаю по исходной ссылке: " : "Загрузка изображения: ") + shorten(it.fileName, 50) + "…");
            pool.submit(() -> {
                BufferedImage img = loadImageBytes(src);
                SwingUtilities.invokeLater(() -> {
                    if (img != null) { statusLabel.setText("Изображение открыто: " + shorten(it.fileName, 50)); showImageViewer(it, img); }
                    else {
                        String low = it.url == null ? "" : it.url.toLowerCase(Locale.ROOT);
                        boolean deadSource = low.startsWith("blob:") || low.startsWith("http://127.0.0.1") || low.startsWith("http://localhost");
                        if (it.url != null && !it.url.isBlank() && !deadSource) {
                            statusLabel.setText("Не удалось загрузить изображение как картинку — открываю ссылку в браузере.");
                            openInBrowser(it.url);
                        } else if (it.fromDownload) {
                            statusLabel.setText("Файл удалён с диска, исходная ссылка недоступна: " + shorten(it.fileName, 50));
                        } else {
                            statusLabel.setText("Не удалось открыть изображение: " + shorten(it.fileName, 50));
                        }
                    }
                });
            });
            return;
        }
        // Видео/аудио: скачиваем во временную папку и открываем системным проигрывателем.
        statusLabel.setText("Загрузка " + it.kind.toLowerCase(Locale.ROOT) + ": " + shorten(it.fileName, 50) + "…");
        Thread t = new Thread(() -> {
            try {
                Path f = downloadToTemp(it.url, it.fileName);
                long size = 0; try { size = Files.size(f); } catch (Exception ignored) {}
                MediaDownloadLog.add("Проигрывание", f.getFileName().toString(), size, it.browser, it.profile, it.domain, it.fromCookie, "");
                final long shownSize = size;
                SwingUtilities.invokeLater(() -> {
                    statusLabel.setText("Открываю: " + shorten(f.getFileName().toString(), 50) + (shownSize > 0 ? " · " + Utils.bytes(shownSize) : ""));
                    try {
                        if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.OPEN)) {
                            Desktop.getDesktop().open(f.toFile());
                        } else {
                            openInBrowser(it.url);
                        }
                    } catch (Exception ex) {
                        MediaDownloadLog.add("Ошибка", it.fileName, 0, it.browser, it.profile, it.domain, it.fromCookie, "открытие проигрывателя: " + ex.getMessage());
                        statusLabel.setText("Не удалось открыть медиа: " + ex.getMessage());
                    }
                });
            } catch (Throwable ex) {
                MediaDownloadLog.add("Ошибка", it.fileName, 0, it.browser, it.profile, it.domain, it.fromCookie, "проигрывание: " + ex.getMessage());
                SwingUtilities.invokeLater(() -> statusLabel.setText("Не удалось загрузить медиа: " + ex.getMessage()));
            }
        }, "pc-care-media-play");
        t.setDaemon(true);
        t.start();
    }

    private void openLocalFile(Path local, MediaItem it) {
        try {
            if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.OPEN)) Desktop.getDesktop().open(local.toFile());
            else if (it.url != null && !it.url.isBlank()) openInBrowser(it.url);
            else statusLabel.setText("Файл не найден: " + local);
        } catch (Exception e) {
            statusLabel.setText("Не удалось открыть файл: " + e.getMessage());
        }
    }

    private void openInBrowser(String url) {
        try {
            if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
                Desktop.getDesktop().browse(URI.create(url));
                statusLabel.setText("Открыто в браузере: " + shorten(url, 80));
            } else statusLabel.setText("Не удалось открыть ссылку в браузере.");
        } catch (Exception e) {
            statusLabel.setText("Не удалось открыть: " + e.getMessage());
        }
    }

    private void showImageViewer(MediaItem it, BufferedImage img) {
        Window ownerWin = SwingUtilities.getWindowAncestor(this);
        JDialog dlg = new JDialog(ownerWin instanceof Frame ? (Frame) ownerWin : null, "Просмотр: " + shorten(it.fileName, 60), true);
        dlg.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        JPanel root = new JPanel(new BorderLayout(0, 10));
        root.setBackground(Theme.BG);
        root.setBorder(new EmptyBorder(14, 16, 12, 16));
        double scale = Math.min(1.0, Math.min(980.0 / img.getWidth(), 660.0 / img.getHeight()));
        ImageIcon shown;
        if (scale < 1.0) {
            int w = Math.max(1, (int) Math.round(img.getWidth() * scale));
            int h = Math.max(1, (int) Math.round(img.getHeight() * scale));
            BufferedImage scaled = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
            Graphics2D g = scaled.createGraphics();
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.drawImage(img, 0, 0, w, h, null);
            g.dispose();
            shown = new ImageIcon(scaled);
        } else shown = new ImageIcon(img);
        JLabel pic = new JLabel(shown);
        JScrollPane sp = new JScrollPane(pic);
        sp.setBorder(null); sp.setOpaque(false); sp.getViewport().setOpaque(false);
        root.add(sp, BorderLayout.CENTER);
        JPanel foot = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 0));
        foot.setOpaque(false);
        Theme.PillButton save = new Theme.PillButton("Сохранить…", Theme.ACCENT_DARK, Color.WHITE);
        save.addActionListener(e -> saveImage(img, it));
        Theme.PillButton close = new Theme.PillButton("Закрыть", new Color(0x2A3A57), Theme.TEXT);
        close.addActionListener(e -> dlg.dispose());
        foot.add(save); foot.add(close);
        root.add(foot, BorderLayout.SOUTH);
        dlg.setContentPane(root);
        dlg.pack();
        dlg.setSize(Math.min(1100, dlg.getWidth()), Math.min(780, dlg.getHeight()));
        dlg.setLocationRelativeTo(this);
        dlg.setVisible(true);
    }

    private void saveImage(BufferedImage img, MediaItem it) {
        JFileChooser fc = new JFileChooser();
        fc.setDialogTitle("Сохранить изображение");
        fc.setSelectedFile(new File(safeName(it.fileName)));
        if (fc.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) return;
        File out = fc.getSelectedFile();
        String low = out.getName().toLowerCase(Locale.ROOT);
        String fmt = low.endsWith(".jpg") || low.endsWith(".jpeg") ? "jpg" : "png";
        if (!low.contains(".")) out = new File(out.getParentFile(), out.getName() + "." + fmt);
        try {
            if (ImageIO.write(img, fmt, out)) {
                statusLabel.setText("Сохранено: " + out.getAbsolutePath());
                MediaDownloadLog.add("Скачано", out.getName(), out.length(), it.browser, it.profile, it.domain, it.fromCookie, "сохранение изображения");
            } else {
                statusLabel.setText("Не удалось сохранить изображение.");
                MediaDownloadLog.add("Ошибка", it.fileName, 0, it.browser, it.profile, it.domain, it.fromCookie, "не удалось записать изображение");
            }
        } catch (Exception e) {
            MediaDownloadLog.add("Ошибка", it.fileName, 0, it.browser, it.profile, it.domain, it.fromCookie, "сохранение: " + e.getMessage());
            JOptionPane.showMessageDialog(this, "Не удалось сохранить: " + e.getMessage(), "Ошибка", JOptionPane.ERROR_MESSAGE);
        }
    }

    private void downloadSelected() {
        List<MediaItem> chosen = selectedItems();
        if (chosen.isEmpty()) { statusLabel.setText("Отметьте карточки для скачивания."); return; }
        JFileChooser fc = new JFileChooser();
        fc.setDialogTitle("Куда сохранить выбранные медиа");
        fc.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
        if (fc.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) return;
        File dir = fc.getSelectedFile();
        if (dir == null || !dir.isDirectory()) { statusLabel.setText("Папка не выбрана."); return; }
        statusLabel.setText("Скачивание выбранных: " + chosen.size() + "…");
        Thread t = new Thread(() -> {
            int ok = 0, fail = 0, skip = 0;
            for (MediaItem it : chosen) {
                if (!it.direct) {
                    skip++;
                    MediaDownloadLog.add("Пропуск", it.fileName, 0, it.browser, it.profile, it.domain, it.fromCookie, "не прямой медиафайл (страница)");
                    continue;
                }
                try {
                    Path target = uniqueTarget(dir.toPath(), safeName(it.fileName));
                    if ((it.fromDownload || it.fromCache) && it.localPath != null && !it.localPath.isBlank() && Files.isRegularFile(Path.of(it.localPath))) {
                        Files.copy(Path.of(it.localPath), target, StandardCopyOption.REPLACE_EXISTING);
                    } else {
                        downloadToFile(it.url, target);
                    }
                    long size = 0; try { size = Files.size(target); } catch (Exception ignored) {}
                    MediaDownloadLog.add("Скачано", target.getFileName().toString(), size, it.browser, it.profile, it.domain, it.fromCookie, "");
                    ok++;
                    final int done = ok + fail + skip;
                    SwingUtilities.invokeLater(() -> statusLabel.setText("Скачано " + done + " из " + chosen.size() + "…"));
                } catch (Throwable ex) {
                    fail++;
                    MediaDownloadLog.add("Ошибка", it.fileName, 0, it.browser, it.profile, it.domain, it.fromCookie, String.valueOf(ex.getMessage() == null ? ex.getClass().getSimpleName() : ex.getMessage()));
                }
            }
            final int fOk = ok, fFail = fail, fSkip = skip;
            SwingUtilities.invokeLater(() -> {
                statusLabel.setText("Готово: скачано " + fOk + ", ошибок " + fFail + (fSkip > 0 ? ", пропущено страниц " + fSkip : ""));
                Theme.info(this, "Скачивание медиа", "Скачано файлов: <b>" + fOk + "</b><br>Ошибок: <b>" + fFail + "</b>"
                        + (fSkip > 0 ? "<br>Пропущено записей-страниц (не прямые файлы): <b>" + fSkip + "</b>" : "")
                        + "<br><br>Папка: <span style='font-family:Consolas;font-size:11px'>" + esc(dir.getAbsolutePath()) + "</span>");
            });
        }, "pc-care-media-download");
        t.setDaemon(true);
        t.start();
    }

    private static Path uniqueTarget(Path dir, String name) {
        Path p = dir.resolve(name);
        int n = 1;
        String base = name, ext = "";
        int dot = name.lastIndexOf('.');
        if (dot > 0) { base = name.substring(0, dot); ext = name.substring(dot); }
        while (Files.exists(p)) p = dir.resolve(base + " (" + (n++) + ")" + ext);
        return p;
    }

    private static Path downloadToTemp(String url, String fileName) throws Exception {
        Path dir = AppData.tempDir().resolve("media-preview");
        Files.createDirectories(dir);
        Path target = uniqueTarget(dir, safeName(fileName));
        downloadToFile(url, target);
        return target;
    }

    private static void downloadToFile(String url, Path target) throws Exception {
        if (url.toLowerCase(Locale.ROOT).startsWith("file:")) {
            Files.copy(Path.of(URI.create(url)), target, StandardCopyOption.REPLACE_EXISTING);
            return;
        }
        URLConnection conn = new URL(url).openConnection();
        conn.setConnectTimeout(6000);
        conn.setReadTimeout(30000);
        conn.setRequestProperty("User-Agent", "Mozilla/5.0 (PC Care)");
        if (conn instanceof HttpURLConnection hc) hc.setInstanceFollowRedirects(true);
        try (InputStream in = conn.getInputStream()) {
            Files.copy(in, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private static byte[] fetchBytes(String url) throws Exception { return fetchBytes(url, 4000, 6000); }

    private static byte[] fetchBytes(String url, int connectMs, int readMs) throws Exception {
        String low = url.toLowerCase(Locale.ROOT);
        if (low.startsWith("file:")) return Files.readAllBytes(Path.of(URI.create(url)));
        if (low.startsWith("data:image/")) {
            int comma = url.indexOf(',');
            if (comma < 0) return null;
            String meta = url.substring(0, comma), data = url.substring(comma + 1);
            if (meta.contains(";base64")) return java.util.Base64.getDecoder().decode(data);
            return data.getBytes(java.nio.charset.StandardCharsets.ISO_8859_1);
        }
        URLConnection conn = new URL(url).openConnection();
        conn.setConnectTimeout(connectMs);
        conn.setReadTimeout(readMs);
        conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0 Safari/537.36");
        conn.setRequestProperty("Accept", "image/avif,image/webp,image/apng,image/svg+xml,image/*,*/*;q=0.8");
        if (conn instanceof HttpURLConnection hc) hc.setInstanceFollowRedirects(true);
        try (InputStream in = conn.getInputStream()) {
            return in.readNBytes(MAX_IMAGE_BYTES);
        }
    }

    private static BufferedImage loadImage(String url, int w, int h) {
        BufferedImage img = loadImageBytes(url, true);
        if (img == null) return null;
        double scale = Math.min((double) w / img.getWidth(), (double) h / img.getHeight());
        int nw = Math.max(1, (int) Math.round(img.getWidth() * scale));
        int nh = Math.max(1, (int) Math.round(img.getHeight() * scale));
        BufferedImage out = new BufferedImage(nw, nh, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = out.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.drawImage(img, 0, 0, nw, nh, null);
        g.dispose();
        return out;
    }

    private static BufferedImage loadImageBytes(String url) { return loadImageBytes(url, false); }

    private static BufferedImage loadImageBytes(String url, boolean quick) {
        try {
            byte[] bytes = fetchBytes(url, quick ? 1500 : 4000, quick ? 2500 : 6000);
            if (bytes != null && bytes.length > 0) {
                BufferedImage img = ImageIO.read(new ByteArrayInputStream(bytes));
                if (img != null) return img;
            }
        } catch (Throwable ignored) {}
        // Headless Edge — только для локальных файлов (SVG и т.п.). Для удалённых ссылок не запускаем:
        // иначе сотни недоступных картинок создают очередь «Загрузка…» на минуты, а при ошибке открывается браузер.
        String low = url == null ? "" : url.toLowerCase(Locale.ROOT);
        if (low.startsWith("file:")) return renderWithEdge(url, 640, 400);
        return null;
    }

    private static BufferedImage renderWithEdge(String url, int w, int h) {
        if (url == null) return null;
        String low = url.toLowerCase(Locale.ROOT);
        if (!(low.startsWith("http://") || low.startsWith("https://") || low.startsWith("file:"))) return null;
        String pf = System.getenv("ProgramFiles"), pf86 = System.getenv("ProgramFiles(x86)");
        String[] exes = {
                (pf86 == null ? "" : pf86) + "\\Microsoft\\Edge\\Application\\msedge.exe",
                (pf == null ? "" : pf) + "\\Microsoft\\Edge\\Application\\msedge.exe",
                (pf == null ? "" : pf) + "\\Google\\Chrome\\Application\\chrome.exe",
                (pf86 == null ? "" : pf86) + "\\Google\\Chrome\\Application\\chrome.exe"
        };
        String exe = null;
        for (String e : exes) { try { if (Files.isRegularFile(Path.of(e))) { exe = e; break; } } catch (Exception ignored) {} }
        if (exe == null) return null;
        boolean acquired = false;
        try {
            acquired = EDGE_SEM.tryAcquire(20, java.util.concurrent.TimeUnit.SECONDS);
            if (!acquired) return null;
            Path dir = AppData.tempDir().resolve("edge-preview");
            Files.createDirectories(dir);
            String id = java.util.UUID.randomUUID().toString().substring(0, 8);
            Path png = dir.resolve("p-" + id + ".png");
            Path prof = dir.resolve("profile-" + id);
            ProcessBuilder pb = new ProcessBuilder(exe, "--headless=new", "--disable-gpu", "--hide-scrollbars",
                    "--no-first-run", "--disable-extensions", "--user-data-dir=" + prof,
                    "--window-size=" + w + "," + h, "--screenshot=" + png, url);
            pb.redirectErrorStream(true);
            pb.redirectOutput(ProcessBuilder.Redirect.DISCARD);
            Process p = pb.start();
            boolean fin = p.waitFor(20, java.util.concurrent.TimeUnit.SECONDS);
            if (!fin) p.destroyForcibly();
            if (Files.isRegularFile(png)) {
                BufferedImage img = ImageIO.read(png.toFile());
                try { Files.deleteIfExists(png); } catch (Exception ignored) {}
                return img;
            }
        } catch (Throwable ignored) {
        } finally {
            if (acquired) EDGE_SEM.release();
        }
        return null;
    }
}
