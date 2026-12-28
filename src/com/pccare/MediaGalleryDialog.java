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
import java.io.IOException;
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
public final class MediaGalleryDialog extends JPanel implements Screen, Searchable {
    private String searchQuery = "";

    @Override
    public void setSearchQuery(String query) {
        searchQuery = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        if (searchStarted) render();
    }
    private static final int PAGE_SIZE = 300;
    private static final int MAX_IMAGE_BYTES = 12 * 1024 * 1024;
    private static final java.util.concurrent.Semaphore EDGE_SEM = new java.util.concurrent.Semaphore(2);
    static {
        try { ImageIO.scanForPlugins(); } catch (Throwable ignored) {}
    }

    static final class MediaItem {
        String browser = "", profile = "", domain = "", title = "", fileName = "", url = "", kind = "", dateText = "", localPath = "";
        boolean direct, fromCookie, fromDownload, fromCache, selected;
        volatile int onlineState; // 0 — не проверено, 1 — доступно из интернета, 2 — недоступно
    }

    private final List<MediaItem> items = new ArrayList<>();
    private final JPanel gallery = new JPanel(new GridLayout(0, 4, 14, 14));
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
    private final CardLayout centerCard = new CardLayout();
    private final JPanel centerHost = new JPanel(centerCard);
    private final JPanel resultsRow = new JPanel();
    private final Map<Integer, Chip> filterChips = new LinkedHashMap<>();
    private boolean searchStarted;
    private boolean toastPending;
    private JWindow toastWindow;
    private boolean dragExportStarted;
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
                toastPending = true;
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
        int w = getWidth() > 0 ? getWidth() : 700;
        if (w <= 0) w = 700;
        return Math.max(1, Math.min(5, Math.max(2, (w - 20) / 212)));
    }

    private void updateColumnsIfNeeded() {
        if (calcCols() != lastCols) render();
    }

    private void toggleFullscreen(Theme.PillButton btn) {
        Window w = SwingUtilities.getWindowAncestor(this);
        if (w instanceof JFrame f) {
            boolean max = f.getExtendedState() == JFrame.MAXIMIZED_BOTH;
            f.setExtendedState(max ? JFrame.NORMAL : JFrame.MAXIMIZED_BOTH);
            btn.setText(max ? "Весь экран" : "Обычный размер");
        } else if (w != null) {
            Rectangle maxBounds = GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
            boolean max = w.getWidth() >= maxBounds.width - 30 && w.getHeight() >= maxBounds.height - 30;
            if (max) { w.setSize(1180, 820); w.setLocationRelativeTo(null); }
            else { w.setBounds(maxBounds); }
            btn.setText(max ? "Весь экран" : "Обычный размер");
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
                    // Страницы без прямого файла: видео и аудио открываются в браузере (не теряем аудио-страницы).
                    boolean vid = h.mediaKinds.contains("Видео");
                    boolean aud = h.mediaKinds.contains("Аудио");
                    if (!vid && !aud) continue;
                    kind = vid ? "Видео" : "Аудио";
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
        // Приоритет: реально доступные локальные фото (кэш/существующие загрузки) → рабочие прямые ссылки →
        // удалённые загрузки с исходной ссылкой → битые локальные ссылки (blob:/localhost) → страницы-ссылки.
        // Так первая страница заполняется фото с превью, а не «нет превью» от удалённых файлов.
        items.sort((a, b) -> {
            int pa = availabilityRank(a), pb = availabilityRank(b);
            if (pa != pb) return Integer.compare(pa, pb);
            return Integer.compare(kindRank(a.kind), kindRank(b.kind));
        });
    }

    /** Доступность локального источника: файл загрузки/кэша или file:-ссылка существует на диске. */
    private static boolean isFileUrlAvailable(MediaItem it) {
        String u = it == null || it.url == null ? "" : it.url.trim();
        if (!u.toLowerCase(Locale.ROOT).startsWith("file:")) return false;
        try { return Files.isRegularFile(Path.of(URI.create(u))); } catch (Exception e) { return false; }
    }

    private static boolean isLocalOk(MediaItem it) {
        return isLocalAvailable(it) || isFileUrlAvailable(it);
    }

    /** Ссылка, которую нельзя скачать (браузерный blob:, локальный сервер, пустая). */
    private static boolean isDeadLocalUrl(MediaItem it) {
        String u = it == null || it.url == null ? "" : it.url.trim().toLowerCase(Locale.ROOT);
        return u.isEmpty() || u.startsWith("blob:") || u.startsWith("data:")
                || u.startsWith("http://127.0.0.1") || u.startsWith("http://localhost")
                || u.startsWith("https://127.0.0.1") || u.startsWith("https://localhost");
    }

    private static int availabilityRank(MediaItem it) {
        if (isLocalOk(it)) return 0;
        String u = it.url == null ? "" : it.url.trim().toLowerCase(Locale.ROOT);
        if (it.direct) {
            if (u.startsWith("http://") || u.startsWith("https://")) return it.fromDownload ? 2 : 1;
            return 4;
        }
        return 3;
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
                        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                        g2.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
                        g2.setColor(Theme.INPUT); g2.fillRect(0, 0, getWidth(), getHeight());
                        Theme.paintChevronDown(g2, getWidth() / 2.0, getHeight() / 2.0, 4.2, Theme.NEON_CYAN);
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
        JPanel root = new JPanel(new BorderLayout(0, 8));
        root.setOpaque(false);
        root.setBorder(new EmptyBorder(4, 0, 0, 0));

        JPanel top = new JPanel();
        top.setOpaque(false);
        top.setLayout(new BoxLayout(top, BoxLayout.Y_AXIS));

        // Шапка раздела: розовый кружок с иконкой, «Медиа» и подзаголовок
        JPanel header = new JPanel(new BorderLayout(12, 0));
        header.setOpaque(false);
        header.setAlignmentX(Component.LEFT_ALIGNMENT);
        JPanel brand = new JPanel(new FlowLayout(FlowLayout.LEFT, 12, 0));
        brand.setOpaque(false);
        brand.add(circleIcon("media", Theme.MEDIA, 38));
        JPanel titles = new JPanel();
        titles.setOpaque(false);
        titles.setLayout(new BoxLayout(titles, BoxLayout.Y_AXIS));
        JLabel t1 = new JLabel("Медиа");
        t1.setFont(Theme.font(Font.BOLD, 17.5f));
        t1.setForeground(Theme.TEXT);
        t1.setAlignmentX(Component.LEFT_ALIGNMENT);
        titles.add(t1);
        brand.add(titles);
        header.add(brand, BorderLayout.WEST);
        JPanel infoWrap = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 8));
        infoWrap.setOpaque(false);
        infoWrap.add(iconCircleButton("help", "Как работает поиск медиа", () ->
                Theme.info(this, "Медиа",
                        "Картинки, видео и аудио из истории и куков выбранного браузера.<br><br>"
                                + "Поиск идёт только по локальной истории и cookies выбранного браузера — сайты не опрашиваются.<br><br>"
                                + "Клик по карточке — отметить. Ctrl+клик — добавить/убрать из выбора. Протяжка мышью — выделить несколько. Двойной клик — открыть.<br>"
                                + "Перетащите карточку на папку справа — файл скачается в неё.")));
        header.add(infoWrap, BorderLayout.EAST);
        top.add(header);
        top.add(Box.createVerticalStrut(10));

        // Строка поиска: кнопка «Поиск» и подсказка
        JPanel searchRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 0));
        searchRow.setOpaque(false);
        searchRow.setAlignmentX(Component.LEFT_ALIGNMENT);
        Theme.PillButton searchBtn = new Theme.PillButton("Поиск", new Color(0x4C1D95), Color.WHITE, new Theme.EmojiIcon("🔍", 14));
        searchBtn.setToolTipText("Найти картинки, видео и аудио в истории и куках");
        searchBtn.addActionListener(e -> startSearch());
        searchRow.add(searchBtn);
        top.add(searchRow);
        top.add(Box.createVerticalStrut(8));

        // Строка результатов: чипсы-фильтры, счётчик и действия
        resultsRow.setLayout(new WrapLayout(FlowLayout.LEFT, 6, 6));
        resultsRow.setOpaque(false);
        resultsRow.setAlignmentX(Component.LEFT_ALIGNMENT);
        String[] fLabels = {"Все", "Фото", "Видео", "Аудио"};
        String[] fIcons = {"media", "image", "media", "music"};
        for (int i = 0; i < fLabels.length; i++) {
            final int idx = i;
            Chip chip = new Chip(fLabels[i], fIcons[i], Theme.MEDIA, () -> selectFilter(idx));
            chip.setSelected(i == 0);
            filterChips.put(idx, chip);
            resultsRow.add(chip);
        }
        countLabel.setFont(Theme.font(Font.PLAIN, 12f));
        countLabel.setForeground(Theme.MUTED);
        countLabel.setBorder(new EmptyBorder(0, 8, 0, 4));
        resultsRow.add(countLabel);
        resultsRow.add(linkAction("check", "Выбрать все", this::toggleSelectAll));
        selectBtn.setVisible(false);
        selectBtn.addActionListener(e -> toggleSelectAll());
        downloadBtn.addActionListener(e -> downloadSelected());
        resultsRow.add(downloadBtn);
        resultsRow.setVisible(false);
        top.add(resultsRow);
        top.add(Box.createVerticalStrut(4));
        statusLabel.setAlignmentX(Component.LEFT_ALIGNMENT);
        statusLabel.setFont(Theme.font(Font.PLAIN, 11.5f));
        statusLabel.setText("");
        statusLabel.setVisible(true);
        top.add(statusLabel);
        progressBar.setStringPainted(true);
        progressBar.setString("");
        progressBar.setForeground(Theme.MEDIA);
        progressBar.setBackground(Theme.INPUT);
        progressBar.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(Theme.BORDER, 1, true), new EmptyBorder(2, 4, 2, 4)));
        progressBar.setAlignmentX(Component.LEFT_ALIGNMENT);
        progressBar.setMaximumSize(new Dimension(Integer.MAX_VALUE, 18));
        progressBar.setVisible(false);
        top.add(Box.createVerticalStrut(4));
        top.add(progressBar);
        root.add(top, BorderLayout.NORTH);

        // Центр: пустое состояние и сетка карточек
        centerHost.setOpaque(false);
        centerHost.add(buildEmptyState(), "empty");
        centerHost.add(buildGridPanel(), "grid");
        root.add(centerHost, BorderLayout.CENTER);
        add(root, BorderLayout.CENTER);
        addComponentListener(new java.awt.event.ComponentAdapter() {
            @Override public void componentResized(java.awt.event.ComponentEvent e) { updateColumnsIfNeeded(); }
        });
        showCenter();
    }

    private void startSearch() {
        toastPending = true;
        if (liveLoad && !loaded && !busy) {
            searchStarted = true;
            showCenter();
            reload();
            return;
        }
        searchStarted = true;
        displayLimit = PAGE_SIZE;
        showCenter();
    }

    private void showCenter() {
        resultsRow.setVisible(searchStarted);
        centerCard.show(centerHost, searchStarted ? "grid" : "empty");
        if (searchStarted) render();
        else countLabel.setText("");
        revalidate();
        repaint();
    }

    private void selectFilter(int idx) {
        for (Map.Entry<Integer, Chip> en : filterChips.entrySet()) en.getValue().setSelected(en.getKey() == idx);
        filterBox.setSelectedIndex(Math.max(0, Math.min(3, idx)));
        displayLimit = PAGE_SIZE;
        render();
    }

    private JComponent buildGridPanel() {
        Theme.RoundedPanel wrap = new Theme.RoundedPanel(14, new Color(0x10131D), Theme.BORDER_SOFT);
        wrap.setLayout(new BorderLayout());
        gallery.setOpaque(false);
        gallery.setBorder(new EmptyBorder(14, 14, 14, 14));
        JScrollPane sp = new JScrollPane(gallery);
        sp.setBorder(null);
        sp.setOpaque(false);
        sp.getViewport().setOpaque(false);
        sp.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        sp.getVerticalScrollBar().setUI(new FlatScrollBarUI());
        sp.getVerticalScrollBar().setUnitIncrement(22);
        wrap.add(sp, BorderLayout.CENTER);
        JPanel foot = new JPanel(new FlowLayout(FlowLayout.CENTER, 10, 6));
        foot.setOpaque(false);
        moreBtn.addActionListener(e -> { displayLimit += PAGE_SIZE; render(); });
        foot.add(moreBtn);
        wrap.add(foot, BorderLayout.SOUTH);
        return wrap;
    }

    private JComponent buildEmptyState() {
        JPanel p = new JPanel(new GridBagLayout());
        p.setOpaque(false);
        JPanel box = new JPanel();
        box.setOpaque(false);
        box.setLayout(new BoxLayout(box, BoxLayout.Y_AXIS));

        JComponent circle = new JComponent() {
            @Override protected void paintComponent(Graphics g) {
                Graphics2D g2 = Theme.prep(g);
                int w = getWidth(), h = getHeight();
                Theme.fillRound(g2, 0, 0, w, h, w / 2.0, Theme.alpha(Theme.MEDIA, 30));
                Icons.paint(g2, "play", (w - 30) / 2.0, (h - 30) / 2.0, 30, Theme.MEDIA);
                g2.dispose();
            }
            @Override public Dimension getPreferredSize() { return new Dimension(76, 76); }
            @Override public Dimension getMaximumSize() { return getPreferredSize(); }
            @Override public Dimension getMinimumSize() { return getPreferredSize(); }
        };
        circle.setAlignmentX(Component.CENTER_ALIGNMENT);
        box.add(circle);
        box.add(Box.createVerticalStrut(16));

        JLabel title = new JLabel("Найдите картинки, видео и аудио в истории и куках");
        title.setFont(Theme.font(Font.BOLD, 18f));
        title.setForeground(Theme.TEXT);
        title.setAlignmentX(Component.CENTER_ALIGNMENT);
        box.add(title);
        box.add(Box.createVerticalStrut(12));

        JLabel text = Theme.htmlLabel(
                "PC Care просмотрит локальную историю и куки выбранного браузера —<br>"
                        + "видео, фото, аудио и ссылки на них. Ничего не проверяется в интернете<br>"
                        + "и не открывается без вашего действия.<br><br>"
                        + "Найденные файлы можно открыть, скачать выбранные<br>"
                        + "или перетащить карточку на папку сохранения справа.", 520, 12.5f, Theme.MUTED);
        text.setAlignmentX(Component.CENTER_ALIGNMENT);
        text.setHorizontalAlignment(SwingConstants.CENTER);
        box.add(text);
        box.add(Box.createVerticalStrut(18));

        Theme.PillButton go = new Theme.PillButton("Поиск", new Color(0x4C1D95), Color.WHITE, new Theme.EmojiIcon("🔍", 14));
        go.setAlignmentX(Component.CENTER_ALIGNMENT);
        go.setToolTipText("Найти картинки, видео и аудио в истории и куках выбранного браузера");
        go.addActionListener(e -> startSearch());
        JPanel goWrap = new JPanel(new FlowLayout(FlowLayout.CENTER, 0, 0));
        goWrap.setOpaque(false);
        goWrap.setAlignmentX(Component.CENTER_ALIGNMENT);
        goWrap.add(go);
        box.add(goWrap);

        p.add(box);
        return p;
    }

    @SuppressWarnings("serial")
    private static JComponent circleIcon(String icon, Color accent, int size) {
        return new JComponent() {
            @Override protected void paintComponent(Graphics g) {
                Graphics2D g2 = Theme.prep(g);
                int w = getWidth(), h = getHeight();
                Theme.fillRound(g2, 0, 0, w, h, w / 2.0, Theme.alpha(accent, 46));
                Theme.drawRound(g2, 0.5, 0.5, w - 1, h - 1, w / 2.0, Theme.alpha(accent, 120), 1f);
                double s = Math.min(18, w * 0.5);
                Icons.paint(g2, icon, (w - s) / 2.0, (h - s) / 2.0, s, accent);
                g2.dispose();
            }
            @Override public Dimension getPreferredSize() { return new Dimension(size, size); }
            @Override public Dimension getMinimumSize() { return getPreferredSize(); }
        };
    }

    private static JComponent iconCircleButton(String icon, String tip, Runnable action) {
        JComponent b = new JComponent() {
            private boolean hover;
            {
                setPreferredSize(new Dimension(34, 34));
                setToolTipText(tip);
                setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
                addMouseListener(new java.awt.event.MouseAdapter() {
                    @Override public void mouseEntered(java.awt.event.MouseEvent e) { hover = true; repaint(); }
                    @Override public void mouseExited(java.awt.event.MouseEvent e) { hover = false; repaint(); }
                    @Override public void mouseClicked(java.awt.event.MouseEvent e) {
                        if (SwingUtilities.isLeftMouseButton(e)) action.run();
                    }
                });
            }
            @Override protected void paintComponent(Graphics g) {
                Graphics2D g2 = Theme.prep(g);
                int w = getWidth(), h = getHeight();
                Theme.fillRound(g2, 0, 0, w, h, w / 2.0, hover ? Theme.SURFACE_3 : new Color(0x141824));
                Theme.drawRound(g2, 0.5, 0.5, w - 1, h - 1, w / 2.0, hover ? Theme.BORDER : Theme.BORDER_SOFT, 1f);
                Icons.paint(g2, icon, (w - 16) / 2.0, (h - 16) / 2.0, 16, hover ? Theme.TEXT : Theme.TEXT_2);
                g2.dispose();
            }
        };
        b.setOpaque(false);
        return b;
    }

    /** Текстовая кнопка-ссылка с иконкой (как «✕ Остановить поиск», «✓ Выбрать все» на скринах). */
    private static JComponent linkAction(String icon, String text, Runnable action) {
        JComponent b = new JComponent() {
            private boolean hover;
            {
                setFont(Theme.font(Font.PLAIN, 12.5f));
                setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
                addMouseListener(new java.awt.event.MouseAdapter() {
                    @Override public void mouseEntered(java.awt.event.MouseEvent e) { hover = true; repaint(); }
                    @Override public void mouseExited(java.awt.event.MouseEvent e) { hover = false; repaint(); }
                    @Override public void mouseClicked(java.awt.event.MouseEvent e) {
                        if (SwingUtilities.isLeftMouseButton(e)) action.run();
                    }
                });
            }
            @Override public Dimension getPreferredSize() {
                FontMetrics fm = getFontMetrics(getFont());
                return new Dimension(12 + 14 + 5 + fm.stringWidth(text) + 12, 32);
            }
            @Override protected void paintComponent(Graphics g) {
                Graphics2D g2 = Theme.prep(g);
                int w = getWidth(), h = getHeight();
                if (hover) Theme.fillRound(g2, 0, 0, w, h, 10, Theme.SURFACE_2);
                Color fg = hover ? Theme.TEXT : Theme.TEXT_2;
                Icons.paint(g2, icon, 8, (h - 13) / 2.0, 13, fg);
                g2.setFont(getFont());
                g2.setColor(fg);
                FontMetrics fm = g2.getFontMetrics();
                g2.drawString(text, 8 + 14 + 5, (h + fm.getAscent() - fm.getDescent()) / 2);
                g2.dispose();
            }
        };
        b.setOpaque(false);
        return b;
    }

    private static boolean hasInternetUrl(MediaItem it) {
        String u = it == null || it.url == null ? "" : it.url.trim().toLowerCase(Locale.ROOT);
        if (!(u.startsWith("http://") || u.startsWith("https://"))) return false;
        return !(u.startsWith("http://127.0.0.1") || u.startsWith("http://localhost")
                || u.startsWith("https://127.0.0.1") || u.startsWith("https://localhost"));
    }

    private static boolean isLocalAvailable(MediaItem it) {
        if (it == null) return false;
        try {
            return it.localPath != null && !it.localPath.isBlank() && Files.isRegularFile(Path.of(it.localPath));
        } catch (Exception e) { return false; }
    }

    private String filterBrowser, filterProfile;

    /** Фильтр по выбранному браузеру/профилю из левой колонки. */
    public void setSourceFilter(String browser, String profile) {
        this.filterBrowser = browser;
        this.filterProfile = profile;
        if (searchStarted) {
            displayLimit = PAGE_SIZE;
            render();
        }
    }

    /** Освободить потоки загрузки превью при пересоздании вкладки. */
    public void dispose() {
        try { pool.shutdownNow(); } catch (Throwable ignored) {}
    }

    private boolean matches(MediaItem it, String q, int filter) {
        if (filterBrowser != null && (!filterBrowser.equals(it.browser)
                || (filterProfile != null && !filterProfile.equals(it.profile)))) return false;
        if (filter >= 1 && filter <= 3) {
            String want = filter == 1 ? "Фото" : filter == 2 ? "Видео" : "Аудио";
            if (!want.equals(it.kind)) return false;
        } else if (filter == 4) {
            if (!isLocalOk(it)) return false;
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
        if (!searchStarted) return;
        String q = searchQuery;
        int filter = filterBox.getSelectedIndex();
        if ((filter == 6 || filter == 7) && !availabilityRunning) startAvailabilityCheck();
        List<MediaItem> matched = new ArrayList<>();
        int photo = 0, video = 0, audio = 0;
        for (MediaItem it : items) {
            if (!matches(it, q, filter)) continue;
            matched.add(it);
            if ("Фото".equals(it.kind)) photo++; else if ("Видео".equals(it.kind)) video++; else if ("Аудио".equals(it.kind)) audio++;
        }
        int shown = 0;
        if (matched.isEmpty()) {
            gallery.setLayout(new GridLayout(1, 1));
            JLabel nothing = Theme.plain("Ничего не найдено — измените запрос или выберите другой фильтр.", 13f, Theme.MUTED);
            nothing.setHorizontalAlignment(SwingConstants.CENTER);
            JPanel holder = new JPanel(new GridBagLayout());
            holder.setOpaque(false);
            holder.add(nothing);
            gallery.add(holder);
        } else {
            int cols = calcCols();
            lastCols = cols;
            gallery.setLayout(new GridLayout(0, cols, 14, 14));
            for (MediaItem it : matched) {
                if (shown >= displayLimit) break;
                gallery.add(makeCard(it));
                shown++;
            }
        }
        gallery.revalidate();
        gallery.repaint();
        int remaining = matched.size() - shown;
        countLabel.setText("Найдено: " + matched.size() + " · фото " + photo + " · видео " + video + " · аудио " + audio
                + (remaining > 0 ? " · показано " + shown : ""));
        moreBtn.setVisible(remaining > 0);
        if (remaining > 0) moreBtn.setText("Показать ещё (" + Math.min(PAGE_SIZE, remaining) + ")");
        if (toastPending && !matched.isEmpty()) {
            toastPending = false;
            showToast("Найдено файлов: " + matched.size() + " · фото " + photo + " · видео " + video + " · аудио " + audio);
        }
        updateSelectButton();
    }

    /** Всплывающее уведомление внизу окна: «Найдено файлов: …». */
    private void showToast(String text) {
        Window owner = SwingUtilities.getWindowAncestor(this);
        if (owner == null || !owner.isShowing()) return;
        if (toastWindow != null) {
            try { toastWindow.dispose(); } catch (Throwable ignored) {}
            toastWindow = null;
        }
        final JWindow w = new JWindow(owner);
        try { w.setFocusableWindowState(false); } catch (Throwable ignored) {}
        Theme.RoundedPanel panel = new Theme.RoundedPanel(22, new Color(0x1B202E), Theme.BORDER);
        panel.setLayout(new BorderLayout(8, 0));
        panel.setBorder(new EmptyBorder(10, 14, 10, 16));
        JComponent check = new JComponent() {
            { setPreferredSize(new Dimension(20, 20)); setOpaque(false); }
            @Override protected void paintComponent(Graphics g) {
                Graphics2D g2 = Theme.prep(g);
                Theme.fillRound(g2, 0, 0, 20, 20, 10, Theme.SUCCESS);
                g2.setColor(new Color(0x082018));
                g2.setStroke(new BasicStroke(2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                g2.drawLine(5, 10, 9, 14);
                g2.drawLine(9, 14, 15, 7);
                g2.dispose();
            }
        };
        panel.add(check, BorderLayout.WEST);
        JLabel lbl = new JLabel(text);
        lbl.setFont(Theme.font(Font.PLAIN, 12.5f));
        lbl.setForeground(Theme.TEXT);
        panel.add(lbl, BorderLayout.CENTER);
        w.setContentPane(panel);
        w.pack();
        try {
            Point loc = owner.getLocationOnScreen();
            w.setLocation(loc.x + (owner.getWidth() - w.getWidth()) / 2, loc.y + owner.getHeight() - w.getHeight() - 84);
            w.setVisible(true);
            toastWindow = w;
            javax.swing.Timer t = new javax.swing.Timer(3500, e -> {
                w.dispose();
                if (toastWindow == w) toastWindow = null;
            });
            t.setRepeats(false);
            t.start();
        } catch (Throwable ignored) {}
    }

    private void updateSelectButton() {
        boolean any = false, all = true;
        for (MediaItem it : items) {
            if (!matches(it, searchQuery, filterBox.getSelectedIndex())) continue;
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
        Theme.RoundedPanel card = new Theme.RoundedPanel(14, Theme.CARD, it.selected ? Theme.MEDIA : Theme.BORDER_SOFT);
        card.setLayout(new BorderLayout(0, 6));
        card.setBorder(new EmptyBorder(8, 8, 8, 8));
        card.setPreferredSize(new Dimension(220, 224));

        final Thumb thumb = new Thumb();
        thumb.badge = it.kind == null ? "" : it.kind.toUpperCase(Locale.ROOT);
        thumb.badgeColor = "Фото".equals(it.kind) ? Theme.MEDIA : ("Видео".equals(it.kind) ? Theme.CYAN : Theme.SUCCESS);
        thumb.selected = it.selected;
        thumb.setPreferredSize(new Dimension(204, 124));
        card.add(thumb, BorderLayout.CENTER);

        JPanel bottom = new JPanel(new BorderLayout(0, 2));
        bottom.setOpaque(false);
        String fileText = it.fileName == null || it.fileName.isBlank() ? it.title : it.fileName;
        JLabel title = new JLabel(shorten(fileText, 30));
        title.setFont(Theme.font(Font.BOLD, 12.5f));
        title.setForeground(Theme.TEXT);
        JLabel domain = Theme.plain(shorten(it.domain == null || it.domain.isBlank() ? "—" : it.domain, 30), 11f, Theme.MUTED);
        JPanel texts = new JPanel();
        texts.setOpaque(false);
        texts.setLayout(new BoxLayout(texts, BoxLayout.Y_AXIS));
        title.setAlignmentX(Component.LEFT_ALIGNMENT);
        domain.setAlignmentX(Component.LEFT_ALIGNMENT);
        texts.add(title);
        texts.add(Box.createVerticalStrut(1));
        texts.add(domain);
        bottom.add(texts, BorderLayout.NORTH);

        JPanel actions = new JPanel(new FlowLayout(FlowLayout.RIGHT, 2, 0));
        actions.setOpaque(false);
        if (it.url != null && !it.url.isBlank()) {
            actions.add(new MiniIconButton("link", "Копировать ссылку", false, () -> {
                Theme.copyText(it.url);
                statusLabel.setText("Ссылка скопирована: " + shorten(it.url, 70));
            }));
        }
        actions.add(new MiniIconButton("external", "Открыть", false, () -> openMedia(it)));
        actions.add(new MiniIconButton("download", "Скачать в папку сохранения", true, () -> downloadOne(it)));
        bottom.add(actions, BorderLayout.SOUTH);
        card.add(bottom, BorderLayout.SOUTH);

        String tt = "<html><b>" + esc(shorten(fileText, 70)) + "</b><br>"
                + "<span style='color:#9AA4BC;font-size:10px'>" + esc(shorten(it.url, 115)) + "</span><br><br>"
                + "Двойной клик — " + ("Фото".equals(it.kind) ? "открыть изображение" : "запустить воспроизведение")
                + " в окне просмотра. Клик — отметить.<br>"
                + "Перетащите на папку справа, чтобы скачать в неё.</html>";
        card.setToolTipText(tt);
        cardMap.put(it, card);
        java.awt.event.MouseAdapter mouse = new java.awt.event.MouseAdapter() {
            @Override public void mousePressed(java.awt.event.MouseEvent e) {
                if (!SwingUtilities.isLeftMouseButton(e)) return;
                dragSelecting = true;
                dragMoved = false;
                dragExportStarted = false;
                suppressNextClick = false;
                dragAdditive = e.isControlDown();
                dragStartGallery = SwingUtilities.convertPoint(card, e.getPoint(), gallery);
                dragBaseSelection.clear();
                if (dragAdditive) for (MediaItem x : items) if (x.selected) dragBaseSelection.add(x);
            }
            @Override public void mouseDragged(java.awt.event.MouseEvent e) {
                if (dragExportStarted) return;
                if (dragSelecting && (e.getX() < -24 || e.getX() > card.getWidth() + 24
                        || e.getY() < -24 || e.getY() > card.getHeight() + 24)) {
                    dragExportStarted = true;
                    dragSelecting = false;
                    suppressNextClick = true;
                    dragStartGallery = null;
                    TransferHandler th = new TransferHandler() {
                        @Override public int getSourceActions(JComponent c) { return COPY; }
                        @Override protected java.awt.datatransfer.Transferable createTransferable(JComponent c) {
                            return new SaveFolderPanel.PayloadTransferable(dir -> {
                                final Path targetDir = dir;
                                Thread t = new Thread(() -> {
                                    try {
                                        Path f = saveItemTo(it, targetDir);
                                        SwingUtilities.invokeLater(() -> statusLabel.setText("Сохранено: " + f.getFileName() + " → " + targetDir.getFileName()));
                                    } catch (Throwable ex) {
                                        SwingUtilities.invokeLater(() -> statusLabel.setText("Не удалось сохранить: " + ex.getMessage()));
                                    }
                                }, "pc-care-media-drop");
                                t.setDaemon(true);
                                t.start();
                            });
                        }
                    };
                    card.setTransferHandler(th);
                    th.exportAsDrag(card, e, TransferHandler.COPY);
                    return;
                }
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
                        c.setBorderColor(want ? Theme.MEDIA : Theme.BORDER_SOFT);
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
            boolean missingDownload = it.fromDownload && !isLocalAvailable(it);
            // WebP теперь декодируется плагином ImageIO; Edge-заглушка нужна только для SVG/AVIF из кэша.
            boolean slowCacheThumb = it.fromCache && (src.toLowerCase(Locale.ROOT).endsWith(".avif")
                    || src.toLowerCase(Locale.ROOT).endsWith(".svg"));
            if (src.isEmpty()) {
                thumb.setMessage(missingDownload ? "файл удалён с диска" : "Файл не найден");
            } else if (slowCacheThumb) {
                String ext = it.fileName != null && it.fileName.contains(".")
                        ? it.fileName.substring(it.fileName.lastIndexOf('.') + 1).toUpperCase(Locale.ROOT) : "ФОТО";
                thumb.setMessage(ext + " · двойной клик");
            } else {
                ImageIcon cached = thumbCache.get(src);
                if (cached != null) thumb.setImage(cached);
                else {
                    thumb.setMessage("загружаю превью…");
                    pool.submit(() -> {
                        BufferedImage img = loadImage(src, 190, 110);
                        if (img == null) {
                            SwingUtilities.invokeLater(() -> {
                                if (thumb.isDisplayable()) thumb.setMessage(missingDownload ? "файл удалён, нет превью" : "нет превью");
                            });
                        } else {
                            ImageIcon ic = new ImageIcon(img);
                            thumbCache.put(src, ic);
                            SwingUtilities.invokeLater(() -> {
                                if (thumb.isDisplayable()) thumb.setImage(ic);
                            });
                        }
                    });
                }
            }
        } else if (it.direct) {
            // Видео/аудио: без вечного «загружаю превью…» — подсказка, что делать.
            if (isLocalOk(it)) {
                thumb.setMessage("двойной клик — играть");
            } else if (it.fromDownload && isDeadLocalUrl(it)) {
                thumb.setMessage("файл удалён с диска");
            } else if (it.fromDownload && hasInternetUrl(it)) {
                thumb.setMessage("файл удалён · двойной клик");
            } else {
                thumb.setMessage("двойной клик — играть");
            }
        } else {
            thumb.setMessage("откроется в браузере");
        }
        return card;
    }

    /** Превью карточки: скруглённое изображение или заглушка с бейджем «ФОТО» и кружком выбора. */
    private static final class Thumb extends JComponent {
        ImageIcon image;
        String badge = "";
        String message = "";
        Color badgeColor = Theme.MEDIA;
        boolean selected;

        void setImage(ImageIcon ic) { image = ic; message = ""; repaint(); }
        void setMessage(String m) { message = m == null ? "" : m; image = null; repaint(); }

        @Override protected void paintComponent(Graphics g0) {
            Graphics2D g = Theme.prep(g0);
            int w = getWidth(), h = getHeight();
            Theme.fillRound(g, 0, 0, w, h, 10, new Color(0x1A1528));
            Shape old = g.getClip();
            g.setClip(new java.awt.geom.RoundRectangle2D.Double(0, 0, w, h, 20, 20));
            if (image != null && image.getIconWidth() > 0 && image.getIconHeight() > 0) {
                double sc = Math.max((double) w / image.getIconWidth(), (double) h / image.getIconHeight());
                int dw = (int) Math.ceil(image.getIconWidth() * sc), dh = (int) Math.ceil(image.getIconHeight() * sc);
                g.drawImage(image.getImage(), (w - dw) / 2, (h - dh) / 2, dw, dh, null);
            } else {
                g.setClip(old);
                double ic = 32;
                Icons.paint(g, "image", (w - ic) / 2.0, h / 2.0 - ic - 2, ic, new Color(0xB4487E));
                g.setFont(Theme.font(Font.PLAIN, 11f));
                g.setColor(Theme.MUTED);
                FontMetrics fm = g.getFontMetrics();
                String msg = message.isEmpty() ? "нет превью" : message;
                g.drawString(msg, (w - fm.stringWidth(msg)) / 2, h / 2 + fm.getAscent() + 2);
            }
            g.setClip(old);
            // Бейдж типа (ФОТО / ВИДЕО / АУДИО) в левом верхнем углу
            if (badge != null && !badge.isEmpty()) {
                g.setFont(Theme.font(Font.BOLD, 9.5f));
                FontMetrics fm = g.getFontMetrics();
                int bw = fm.stringWidth(badge) + 16, bh = 18;
                Theme.fillRound(g, 8, 8, bw, bh, 9, Theme.alpha(Theme.BG, 215));
                Theme.drawRound(g, 8.5, 8.5, bw - 1, bh - 1, 8.5, Theme.alpha(badgeColor, 200), 1f);
                g.setColor(badgeColor);
                g.drawString(badge, 8 + 8, 8 + (bh + fm.getAscent() - fm.getDescent()) / 2);
            }
            // Кружок выбора в правом верхнем углу
            int cx = w - 8 - 18, cy = 8;
            if (selected) {
                Theme.fillRound(g, cx, cy, 18, 18, 9, Theme.MEDIA);
                g.setColor(Color.WHITE);
                g.setStroke(new BasicStroke(1.8f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                g.drawLine(cx + 4, cy + 9, cx + 8, cy + 13);
                g.drawLine(cx + 8, cy + 13, cx + 14, cy + 6);
            } else {
                Theme.fillRound(g, cx, cy, 18, 18, 9, Theme.alpha(Theme.BG, 170));
                Theme.drawRound(g, cx + 0.5, cy + 0.5, 17, 17, 8.5, Theme.alpha(Color.WHITE, 140), 1.2f);
            }
            g.dispose();
        }
    }

    /** Маленькая кнопка-иконка внизу карточки (ссылка, открыть, скачать). */
    private final class MiniIconButton extends JComponent {
        private final String icon;
        private final boolean accent;
        private final Runnable action;
        private boolean hover;
        private final java.awt.event.MouseAdapter ma;

        MiniIconButton(String icon, String tip, boolean accent, Runnable action) {
            this.icon = icon;
            this.accent = accent;
            this.action = action;
            setOpaque(false);
            setPreferredSize(new Dimension(26, 26));
            setToolTipText(tip);
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            ma = new java.awt.event.MouseAdapter() {
                @Override public void mouseEntered(java.awt.event.MouseEvent e) { hover = true; repaint(); }
                @Override public void mouseExited(java.awt.event.MouseEvent e) { hover = false; repaint(); }
                @Override public void mouseClicked(java.awt.event.MouseEvent e) {
                    if (SwingUtilities.isLeftMouseButton(e)) MiniIconButton.this.action.run();
                }
            };
            addMouseListener(ma);
        }

        @Override protected void paintComponent(Graphics g) {
            Graphics2D g2 = Theme.prep(g);
            int w = getWidth(), h = getHeight();
            if (accent) {
                Theme.fillRound(g2, 2, 2, w - 4, h - 4, (w - 4) / 2.0, hover ? Theme.lighten(Theme.SUCCESS, 0.12) : Theme.SUCCESS);
                Icons.paint(g2, icon, (w - 13) / 2.0, (h - 13) / 2.0, 13, new Color(0x082018));
            } else {
                if (hover) Theme.fillRound(g2, 2, 2, w - 4, h - 4, 8, Theme.SURFACE_3);
                Icons.paint(g2, icon, (w - 14) / 2.0, (h - 14) / 2.0, 14, hover ? Theme.TEXT : Theme.TEXT_2);
            }
            g2.dispose();
        }
    }

    /** Скачать одну карточку в указанную папку (без диалога). */
    private Path saveItemTo(MediaItem it, Path dir) throws Exception {
        Files.createDirectories(dir);
        if (!it.direct) {
            String base = safeName(it.fileName == null || it.fileName.isBlank() ? it.title : it.fileName);
            Path file = ExportFolders.unique(dir, base + ".url");
            Files.writeString(file, "[InternetShortcut]\r\nURL=" + (it.url == null ? "" : it.url) + "\r\n", java.nio.charset.StandardCharsets.UTF_8);
            return file;
        }
        Path target = ExportFolders.unique(dir, safeName(it.fileName == null || it.fileName.isBlank() ? "media" : it.fileName));
        if ((it.fromDownload || it.fromCache) && it.localPath != null && !it.localPath.isBlank()
                && Files.isRegularFile(Path.of(it.localPath))) {
            Files.copy(Path.of(it.localPath), target, StandardCopyOption.REPLACE_EXISTING);
        } else if (it.url != null && !it.url.isBlank() && !isDeadLocalUrl(it)) {
            downloadToFile(it.url, target);
        } else if (it.fromDownload) {
            throw new IllegalStateException("файл удалён с диска, исходная ссылка недоступна");
        } else {
            throw new IllegalStateException("нет источника файла");
        }
        long size = 0; try { size = Files.size(target); } catch (Exception ignored) {}
        MediaDownloadLog.add("Скачано", target.getFileName().toString(), size, it.browser, it.profile, it.domain, it.fromCookie, "карточка медиа → папка сохранения");
        return target;
    }

    private void downloadOne(MediaItem it) {
        final Path dir = ExportFolders.active();
        statusLabel.setText("Скачивание: " + shorten(it.fileName, 50) + " → " + dir.getFileName() + "…");
        Thread t = new Thread(() -> {
            try {
                Path f = saveItemTo(it, dir);
                SwingUtilities.invokeLater(() -> statusLabel.setText("Сохранено: " + f.getFileName() + " → " + dir.getFileName()));
            } catch (Throwable ex) {
                SwingUtilities.invokeLater(() -> statusLabel.setText("Не удалось скачать: " + ex.getMessage()));
            }
        }, "pc-care-media-download-one");
        t.setDaemon(true);
        t.start();
    }

    private void toggleSelected(MediaItem it, Theme.RoundedPanel card) {
        it.selected = !it.selected;
            card.setBorderColor(it.selected ? Theme.MEDIA : Theme.BORDER_SOFT);
        card.repaint();
        updateSelectButton();
    }

    private void selectSingle(MediaItem it, Theme.RoundedPanel card) {
        for (MediaItem x : items) {
            if (x == it) continue;
            if (x.selected) {
                x.selected = false;
                Theme.RoundedPanel c = cardMap.get(x);
                if (c != null) { c.setBorderColor(Theme.BORDER_SOFT); c.repaint(); }
            }
        }
        it.selected = !it.selected;
            card.setBorderColor(it.selected ? Theme.MEDIA : Theme.BORDER_SOFT);
        card.repaint();
        updateSelectButton();
    }

    private void selectForDownload(MediaItem it) {
        for (MediaItem x : items) {
            x.selected = (x == it);
            Theme.RoundedPanel c = cardMap.get(x);
            if (c != null) { c.setBorderColor(x.selected ? Theme.MEDIA : Theme.BORDER_SOFT); c.repaint(); }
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
            if (c != null) { c.setBorderColor(Theme.BORDER_SOFT); c.repaint(); }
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
        String q = searchQuery;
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
                if (Files.isRegularFile(local)) { openLocalMedia(local, it); return; }
            } catch (Exception ignored) {}
        }
        String rawUrl = it.url == null ? "" : it.url.trim();
        String lowUrl = rawUrl.toLowerCase(Locale.ROOT);
        if (lowUrl.startsWith("file:")) {
            try {
                Path local = Path.of(URI.create(rawUrl));
                if (Files.isRegularFile(local)) { openLocalMedia(local, it); return; }
                statusLabel.setText("Файл не найден на диске: " + shorten(it.fileName, 50));
                return;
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
                    if (img != null) { statusLabel.setText("Изображение открыто: " + shorten(it.fileName, 50)); MediaPreview.show(MediaGalleryDialog.this, it, img, dl -> downloadOne(dl)); }
                    else {
                        String low = it.url == null ? "" : it.url.toLowerCase(Locale.ROOT);
                        boolean deadSource = low.startsWith("blob:") || low.startsWith("http://127.0.0.1") || low.startsWith("http://localhost")
                                || low.startsWith("https://127.0.0.1") || low.startsWith("https://localhost");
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
        // Видео/аудио: если файл удалён, а ссылка браузерная (blob:/localhost) — понятное сообщение.
        if (it.fromDownload && !isLocalAvailable(it) && isDeadLocalUrl(it)) {
            MediaDownloadLog.add("Пропуск", it.fileName, 0, it.browser, it.profile, it.domain, it.fromCookie, "файл загрузки удалён с диска, ссылка недоступна");
            statusLabel.setText("Файл «" + shorten(it.fileName, 40) + "» был удалён с диска — исходная ссылка браузера уже недоступна.");
            return;
        }
        boolean internet = lowUrl.startsWith("http://") || lowUrl.startsWith("https://");
        if (!internet && !lowUrl.startsWith("file:")) {
            statusLabel.setText("Ссылка недоступна для воспроизведения: " + shorten(it.url, 70));
            return;
        }
        // Видео/аудио: скачиваем во временную папку и открываем встроенным плеером.
        statusLabel.setText("Загрузка " + it.kind.toLowerCase(Locale.ROOT) + ": " + shorten(it.fileName, 50) + "…");
        Thread t = new Thread(() -> {
            try {
                Path f = downloadToTemp(it.url, it.fileName);
                long size = 0; try { size = Files.size(f); } catch (Exception ignored) {}
                MediaDownloadLog.add("Проигрывание", f.getFileName().toString(), size, it.browser, it.profile, it.domain, it.fromCookie, "");
                final long shownSize = size;
                SwingUtilities.invokeLater(() -> {
                    statusLabel.setText("Открываю: " + shorten(f.getFileName().toString(), 50) + (shownSize > 0 ? " · " + Utils.bytes(shownSize) : ""));
                    FxPlayer.open(this, f.toUri().toString(), it.fileName, !"Аудио".equals(it.kind), () -> {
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
                });
            } catch (Throwable ex) {
                MediaDownloadLog.add("Ошибка", it.fileName, 0, it.browser, it.profile, it.domain, it.fromCookie, "проигрывание: " + ex.getMessage());
                SwingUtilities.invokeLater(() -> statusLabel.setText("Не удалось загрузить медиа: " + ex.getMessage()));
            }
        }, "pc-care-media-play");
        t.setDaemon(true);
        t.start();
    }

    /** Открыть локальный файл медиа: фото — в окне просмотра, видео/аудио — встроенным JavaFX-плеером. */
    private void openLocalMedia(Path local, MediaItem it) {
        if ("Фото".equals(it.kind)) {
            statusLabel.setText("Открытие файла: " + shorten(it.fileName, 50) + "…");
            String fileUrl = local.toUri().toString();
            pool.submit(() -> {
                BufferedImage img = loadImageBytes(fileUrl);
                SwingUtilities.invokeLater(() -> {
                    if (img != null) {
                        statusLabel.setText("Изображение открыто: " + shorten(it.fileName, 50));
                        MediaPreview.show(MediaGalleryDialog.this, it, img, dl -> downloadOne(dl));
                    } else {
                        openLocalFile(local, it);
                    }
                });
            });
            return;
        }
        statusLabel.setText("Открытие файла: " + shorten(it.fileName, 50));
        try { MediaDownloadLog.add("Проигрывание", it.fileName, Files.size(local), it.browser, it.profile, it.domain, false, it.fromCache ? "локальный файл (кэш)" : "локальный файл загрузки"); } catch (Exception ignored) {}
        FxPlayer.open(this, local.toUri().toString(), it.fileName, !"Аудио".equals(it.kind), () -> {
            try {
                if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.OPEN)) Desktop.getDesktop().open(local.toFile());
                else openInBrowser(it.url);
            } catch (Exception ex) {
                MediaDownloadLog.add("Ошибка", it.fileName, 0, it.browser, it.profile, it.domain, it.fromCookie, "открытие проигрывателя: " + ex.getMessage());
                statusLabel.setText("Не удалось открыть медиа: " + ex.getMessage());
            }
        });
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

    private void downloadSelected() {
        List<MediaItem> chosen = selectedItems();
        if (chosen.isEmpty()) { statusLabel.setText("Отметьте карточки для скачивания."); return; }
        final Path dir = ExportFolders.active();
        final int total = chosen.size();
        statusLabel.setText("Скачивание выбранных: " + total + " → " + dir.getFileName() + "…");
        Thread t = new Thread(() -> {
            int ok = 0, fail = 0, skip = 0;
            for (MediaItem it : chosen) {
                if (!it.direct) {
                    skip++;
                    MediaDownloadLog.add("Пропуск", it.fileName, 0, it.browser, it.profile, it.domain, it.fromCookie, "не прямой медиафайл (страница)");
                    continue;
                }
                try {
                    Path target = uniqueTarget(dir, safeName(it.fileName));
                    if ((it.fromDownload || it.fromCache) && it.localPath != null && !it.localPath.isBlank() && Files.isRegularFile(Path.of(it.localPath))) {
                        Files.copy(Path.of(it.localPath), target, StandardCopyOption.REPLACE_EXISTING);
                    } else {
                        downloadToFile(it.url, target);
                    }
                    long size = 0; try { size = Files.size(target); } catch (Exception ignored) {}
                    MediaDownloadLog.add("Скачано", target.getFileName().toString(), size, it.browser, it.profile, it.domain, it.fromCookie, "");
                    ok++;
                    final int done = ok + fail + skip;
                    SwingUtilities.invokeLater(() -> statusLabel.setText("Скачано " + done + " из " + total + "…"));
                } catch (Throwable ex) {
                    fail++;
                    MediaDownloadLog.add("Ошибка", it.fileName, 0, it.browser, it.profile, it.domain, it.fromCookie, String.valueOf(ex.getMessage() == null ? ex.getClass().getSimpleName() : ex.getMessage()));
                }
            }
            final int fOk = ok, fFail = fail, fSkip = skip;
            SwingUtilities.invokeLater(() -> {
                statusLabel.setText("Готово: скачано " + fOk + " → " + dir.getFileName() + ", ошибок " + fFail + (fSkip > 0 ? ", пропущено страниц " + fSkip : ""));
                Theme.info(this, "Скачивание медиа", "Скачано файлов: <b>" + fOk + "</b><br>Ошибок: <b>" + fFail + "</b>"
                        + (fSkip > 0 ? "<br>Пропущено записей-страниц (не прямые файлы): <b>" + fSkip + "</b>" : "")
                        + "<br><br>Папка: <span style='font-family:Consolas;font-size:11px'>" + esc(dir.toString()) + "</span>");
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
        conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0 Safari/537.36");
        conn.setRequestProperty("Accept", "*/*");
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
        Exception last = null;
        for (int attempt = 0; attempt < 2; attempt++) {
            HttpURLConnection hc = null;
            try {
                URLConnection conn = new URL(url).openConnection();
                conn.setConnectTimeout(connectMs + attempt * 500);
                conn.setReadTimeout(readMs + attempt * 1500);
                conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0 Safari/537.36");
                conn.setRequestProperty("Accept", "image/avif,image/webp,image/apng,image/svg+xml,image/*,*/*;q=0.8");
                conn.setRequestProperty("Accept-Language", "ru,en;q=0.9");
                if (conn instanceof HttpURLConnection) {
                    hc = (HttpURLConnection) conn;
                    hc.setInstanceFollowRedirects(true);
                    int code = hc.getResponseCode();
                    if ((code == 429 || code == 503 || code == 500) && attempt == 0) {
                        hc.disconnect();
                        try { Thread.sleep(700); } catch (InterruptedException ignored) {}
                        continue;
                    }
                    if (code >= 400) throw new IOException("HTTP " + code);
                }
                try (InputStream in = hc != null ? hc.getInputStream() : conn.getInputStream()) {
                    return in.readNBytes(MAX_IMAGE_BYTES);
                }
            } catch (Exception e) {
                last = e;
                if (hc != null) hc.disconnect();
            }
        }
        throw last != null ? last : new IOException("не удалось загрузить " + url);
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
            byte[] bytes = fetchBytes(url, quick ? 3000 : 5000, quick ? 6000 : 10000);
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
