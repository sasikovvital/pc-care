package com.pccare;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.awt.event.AWTEventListener;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.WindowEvent;
import java.awt.geom.Point2D;
import java.awt.image.BufferedImage;
import java.util.LinkedHashMap;
import java.util.Map;

/** Главное окно: боковое меню, верхняя панель и переключение экранов. */
@SuppressWarnings("serial")
public final class MainFrame extends JFrame {
    private static final String[][] NAV = {
            {"dash", "🏠", "Главная"},
            {"junk", "🧹", "Очистка мусора"},
            {"startup", "🚀", "Автозагрузка"},
            {"processes", "📊", "Процессы"},
            {"programs", "🧰", "Программы"},
            {"pua", "🛡", "PUA-проверка"},
            {"apps", "📦", "Store-приложения"},
            {"python", "🐍", "Python и PATH"},
            {"cookies", "🍪", "Куки браузера"},
            {"hosts", "🌐", "Файл hosts"},
            {"localhost", "🖥", "Локальный хост"},
            {"registry", "🔧", "Реестр"},
            {"maint", "🛠", "Обслуживание"},
            {"backup", "💾", "Резервные копии"},
    };

    /** Группы бокового меню: первый элемент — заголовок группы (null — без заголовка). */
    private static final String[][] NAV_GROUPS = {
            {null, "dash"},
            {"ОЧИСТКА И ЗАЩИТА", "junk", "startup", "processes", "programs", "pua", "apps", "python"},
            {"БРАУЗЕР И СЕТЬ", "cookies", "hosts", "localhost"},
            {"СИСТЕМА", "registry", "maint", "backup"},
    };

    private final JPanel cards = new JPanel(new CardLayout());
    private final Map<String, Theme.SideButton> navButtons = new LinkedHashMap<>();
    private final Map<String, JPanel> pages = new LinkedHashMap<>();
    private final Map<String, String> navTitles = new LinkedHashMap<>();
    private final boolean admin = Utils.isAdmin();
    private final SearchField headerSearch = new SearchField("Поиск по разделу…", 36).shortcut("Ctrl F");
    private final JLabel crumbCurrent = new JLabel("Главная");
    private String activeKey = "dash";
    /** Своя тёмная шапка окна вместо системной светлой рамки Windows. */
    private boolean maximized = false;
    private Rectangle restoreBounds = null;
    private WinButton maxButton = null;
    private WindowResizeListener resizeListener = null;

    public MainFrame() {
        super("PC Care — уход за компьютером");
        setUndecorated(true);
        setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
        Runnable onExit = () -> {
            // затираем следы работы: временные файлы приложения удаляются при выходе
            AppData.cleanupTemp();
            dispose();
            System.exit(0);
        };
        TraySupport.install(this, onExit);
        addWindowListener(new java.awt.event.WindowAdapter() {
            @Override
            public void windowClosing(java.awt.event.WindowEvent e) {
                if (TraySupport.isInstalled() && GuardMonitor.enabled()) {
                    TraySupport.minimizeToTray();
                } else {
                    TraySupport.exit();
                }
            }
            @Override
            public void windowIconified(java.awt.event.WindowEvent e) {
                if (TraySupport.isInstalled()) TraySupport.minimizeToTray();
            }
        });
        setMinimumSize(new Dimension(1180, 720));
        setSize(1500, 900);
        setLocationRelativeTo(null);
        setIconImage(buildIcon());

        for (String[] item : NAV) navTitles.put(item[0], item[2]);

        register("dash", new DashboardPanel(this::show, this::checkInstaller));
        register("junk", new JunkPanel());
        register("cookies", new CookiesPanel());
        register("startup", new AutoRunPanel());
        register("processes", new ProcessesPanel());
        register("programs", new ProgramsPanel());
        register("pua", new PuaPanel());
        register("apps", new AppsPanel());
        register("python", new PythonPanel());
        register("hosts", new HostsPanel());
        register("localhost", new LocalHostPanel());
        register("registry", new RegistryPanel());
        register("maint", new MaintenancePanel());
        register("backup", new BackupsPanel());

        JLabel globalStatus = new JLabel("PC Care готова к работе");
        StatusProgress statusProgress = new StatusProgress();

        JPanel main = new JPanel(new BorderLayout());
        main.setOpaque(false);
        main.add(buildTopbar(), BorderLayout.NORTH);
        cards.setOpaque(false);
        main.add(cards, BorderLayout.CENTER);
        main.add(buildStatusBar(globalStatus, statusProgress), BorderLayout.SOUTH);

        NeonBackdrop root = new NeonBackdrop(new BorderLayout());
        root.add(buildSidebar(), BorderLayout.WEST);
        root.add(main, BorderLayout.CENTER);

        TraySupport.addBusyListener((busy, reason, count) -> SwingUtilities.invokeLater(() -> {
            if (busy) {
                globalStatus.setText(reason == null || reason.isBlank() ? "Выполняется действие…" : reason);
                statusProgress.setActive(true);
            } else {
                globalStatus.setText("Готово");
                statusProgress.setActive(false);
            }
        }));
        // Внешняя рамка окна: своя тёмная шапка + содержимое, без системного белого заголовка Windows
        JPanel shell = new JPanel(new BorderLayout());
        shell.setBackground(Theme.BG);
        shell.setBorder(BorderFactory.createLineBorder(new Color(0x232A3F), 1));
        shell.add(buildTitleBar(), BorderLayout.NORTH);
        shell.add(root, BorderLayout.CENTER);
        setContentPane(shell);
        installWindowResize();
        show("dash");
        installShortcuts();
        Theme.installFlatScrollBars(root);
        Theme.installCopyRecursively(root);
    }

    // ==================== Своя тёмная шапка окна ====================

    /** Шапка окна в стиле PC Care: логотип, название и кнопки свернуть/развернуть/закрыть. */
    private JComponent buildTitleBar() {
        JPanel bar = new JPanel(new BorderLayout()) {
            @Override protected void paintComponent(Graphics g) {
                Graphics2D g2 = Theme.prep(g);
                int w = getWidth(), h = getHeight();
                g2.setPaint(new GradientPaint(0, 0, new Color(0x0B0E17), 0, h, new Color(0x0D1019)));
                g2.fillRect(0, 0, w, h);
                try {
                    g2.setPaint(new RadialGradientPaint(new Point2D.Float(34f, h / 2f), 240f,
                            new float[]{0f, 1f}, new Color[]{Theme.alpha(Theme.ACCENT, 42), Theme.alpha(Theme.ACCENT, 0)}));
                    g2.fillRect(0, 0, Math.min(w, 420), h);
                } catch (Exception ignored) {}
                g2.setColor(Theme.BORDER_SOFT);
                g2.fillRect(0, h - 1, w, 1);
                g2.dispose();
            }
        };
        bar.setOpaque(false);
        bar.setPreferredSize(new Dimension(100, 42));

        JPanel left = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        left.setOpaque(false);
        left.setBorder(new EmptyBorder(0, 14, 0, 0));
        JLabel logo = new JLabel(new ImageIcon(Brand.icon(26)));
        JLabel appName = Theme.plain("PC Care", 14.5f, Theme.TEXT);
        appName.setFont(Theme.font(Font.BOLD, 14.5f));
        appName.setBorder(new EmptyBorder(0, 9, 0, 0));
        JLabel dot = Theme.plain("·", 13f, Theme.FAINT);
        dot.setBorder(new EmptyBorder(0, 7, 0, 7));
        JLabel subtitle = Theme.plain("уход за компьютером", 12f, Theme.MUTED);
        left.add(logo);
        left.add(appName);
        left.add(dot);
        left.add(subtitle);
        bar.add(left, BorderLayout.WEST);

        JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 0));
        right.setOpaque(false);
        WinButton minBtn = new WinButton(WinButton.Kind.MINIMIZE);
        minBtn.setToolTipText("Свернуть");
        minBtn.addActionListener(e -> minimizeWindow());
        maxButton = new WinButton(WinButton.Kind.MAXIMIZE);
        maxButton.setToolTipText("Развернуть");
        maxButton.addActionListener(e -> toggleMaximize());
        WinButton closeBtn = new WinButton(WinButton.Kind.CLOSE);
        closeBtn.setToolTipText("Закрыть");
        closeBtn.addActionListener(e -> closeWindow());
        right.add(minBtn);
        right.add(maxButton);
        right.add(closeBtn);
        bar.add(right, BorderLayout.EAST);

        // Перетаскивание окна за шапку, двойной клик — развернуть/восстановить
        MouseAdapter drag = new MouseAdapter() {
            private int px, py;
            private boolean dragging = false;

            @Override public void mousePressed(MouseEvent e) {
                if (!SwingUtilities.isLeftMouseButton(e)) return;
                if (e.getClickCount() == 2) {
                    toggleMaximize();
                    return;
                }
                px = e.getXOnScreen();
                py = e.getYOnScreen();
                dragging = true;
            }

            @Override public void mouseDragged(MouseEvent e) {
                if (!dragging) return;
                int dx = e.getXOnScreen() - px;
                int dy = e.getYOnScreen() - py;
                if (dx == 0 && dy == 0) return;
                if (maximized) {
                    // «отклеиваем» развёрнутое окно под курсором
                    Rectangle mb = maxBounds();
                    int w = restoreBounds != null ? restoreBounds.width : Math.min(1500, Math.max(1180, getWidth()));
                    int h = restoreBounds != null ? restoreBounds.height : 860;
                    double frac = Math.max(0.0, Math.min(1.0, (e.getXOnScreen() - mb.x) / (double) Math.max(1, mb.width)));
                    int nx = (int) Math.round(e.getXOnScreen() - frac * w);
                    int ny = Math.max(mb.y, e.getYOnScreen() - 21);
                    maximized = false;
                    if (maxButton != null) {
                        maxButton.setKind(WinButton.Kind.MAXIMIZE);
                        maxButton.setToolTipText("Развернуть");
                    }
                    setBounds(nx, ny, w, h);
                    px = e.getXOnScreen();
                    py = e.getYOnScreen();
                    validate();
                    return;
                }
                setLocation(getX() + dx, getY() + dy);
                px = e.getXOnScreen();
                py = e.getYOnScreen();
            }

            @Override public void mouseReleased(MouseEvent e) {
                dragging = false;
            }
        };
        for (Component c : new Component[]{bar, left, logo, appName, dot, subtitle}) {
            c.addMouseListener(drag);
            c.addMouseMotionListener(drag);
        }
        return bar;
    }

    private Rectangle maxBounds() {
        return GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
    }

    private void minimizeWindow() {
        if (TraySupport.isInstalled()) {
            TraySupport.minimizeToTray();
        } else {
            setExtendedState(Frame.ICONIFIED);
        }
    }

    private void closeWindow() {
        dispatchEvent(new WindowEvent(this, WindowEvent.WINDOW_CLOSING));
    }

    /** Развернуть окно на весь экран или вернуть прежние размеры. */
    public void toggleMaximize() {
        if (!maximized) {
            restoreBounds = getBounds();
            Rectangle mb = maxBounds();
            maximized = true;
            setBounds(mb);
            if (maxButton != null) {
                maxButton.setKind(WinButton.Kind.RESTORE);
                maxButton.setToolTipText("Восстановить");
            }
        } else {
            maximized = false;
            setBounds(restoreBounds != null ? restoreBounds : new Rectangle(
                    (Toolkit.getDefaultToolkit().getScreenSize().width - 1500) / 2,
                    (Toolkit.getDefaultToolkit().getScreenSize().height - 900) / 2, 1500, 900));
            if (maxButton != null) {
                maxButton.setKind(WinButton.Kind.MAXIMIZE);
                maxButton.setToolTipText("Развернуть");
            }
        }
        validate();
        repaint();
    }

    /** Изменение размера окна за края и углы (у окна без системной рамки). */
    private void installWindowResize() {
        resizeListener = new WindowResizeListener();
        Toolkit.getDefaultToolkit().addAWTEventListener(resizeListener,
                AWTEvent.MOUSE_EVENT_MASK | AWTEvent.MOUSE_MOTION_EVENT_MASK);
    }

    private final class WindowResizeListener implements AWTEventListener {
        private static final int EDGE = 6;
        private int edge = 0;
        private int sx, sy;
        private Rectangle start;

        @Override public void eventDispatched(AWTEvent ev) {
            if (!(ev instanceof MouseEvent)) return;
            MouseEvent me = (MouseEvent) ev;
            Component src = me.getComponent();
            if (src == null) return;
            Window w = src instanceof Window ? (Window) src : SwingUtilities.getWindowAncestor(src);
            if (w != MainFrame.this) return;
            Point p = me.getLocationOnScreen();
            int cur = edgeAt(p);
            if (me.getID() == MouseEvent.MOUSE_MOVED) {
                if (!maximized) setCursorForEdge(cur);
                return;
            }
            if (me.getID() == MouseEvent.MOUSE_PRESSED) {
                if (SwingUtilities.isLeftMouseButton(me) && cur != 0 && !maximized) {
                    edge = cur;
                    sx = p.x;
                    sy = p.y;
                    start = getBounds();
                }
                return;
            }
            if (me.getID() == MouseEvent.MOUSE_DRAGGED && start != null && edge != 0) {
                int dx = p.x - sx;
                int dy = p.y - sy;
                Dimension min = getMinimumSize() != null ? getMinimumSize() : new Dimension(1180, 720);
                int minW = Math.max(600, min.width), minH = Math.max(480, min.height);
                Rectangle r = new Rectangle(start);
                if ((edge & 1) != 0) { // запад
                    int nx = Math.min(start.x + dx, start.x + start.width - minW);
                    r.width = start.width + (start.x - nx);
                    r.x = nx;
                }
                if ((edge & 4) != 0) { // восток
                    r.width = Math.max(minW, start.width + dx);
                }
                if ((edge & 2) != 0) { // север
                    int ny = Math.min(start.y + dy, start.y + start.height - minH);
                    r.height = start.height + (start.y - ny);
                    r.y = ny;
                }
                if ((edge & 8) != 0) { // юг
                    r.height = Math.max(minH, start.height + dy);
                }
                setBounds(r);
                validate();
                return;
            }
            if (me.getID() == MouseEvent.MOUSE_RELEASED) {
                edge = 0;
                start = null;
                SwingUtilities.invokeLater(() -> {
                    Point q = MouseInfo.getPointerInfo() == null ? null : MouseInfo.getPointerInfo().getLocation();
                    if (q != null && !maximized) setCursorForEdge(edgeAt(q));
                });
            }
        }

        private int edgeAt(Point p) {
            if (!isVisible() || maximized) return 0;
            int e = 0;
            if (p.x <= getX() + EDGE) e |= 1;
            else if (p.x >= getX() + getWidth() - EDGE) e |= 4;
            if (p.y <= getY() + EDGE) e |= 2;
            else if (p.y >= getY() + getHeight() - EDGE) e |= 8;
            return e;
        }

        private void setCursorForEdge(int e) {
            int type = Cursor.DEFAULT_CURSOR;
            switch (e) {
                case 1:
                case 4: type = Cursor.E_RESIZE_CURSOR; break;
                case 2:
                case 8: type = Cursor.N_RESIZE_CURSOR; break;
                case 3:
                case 12: type = Cursor.NW_RESIZE_CURSOR; break;
                case 6:
                case 9: type = Cursor.NE_RESIZE_CURSOR; break;
                default: break;
            }
            Cursor c = Cursor.getPredefinedCursor(type);
            if (MainFrame.this.getCursor() == null || MainFrame.this.getCursor().getType() != type) {
                MainFrame.this.setCursor(c);
            }
        }
    }

    /** Кнопка окна (свернуть / развернуть / закрыть) в стиле PC Care. */
    @SuppressWarnings("serial")
    private static final class WinButton extends JComponent {
        enum Kind { MINIMIZE, MAXIMIZE, RESTORE, CLOSE }

        private Kind kind;
        private boolean hover = false;
        private final java.util.List<java.awt.event.ActionListener> listeners = new java.util.ArrayList<>();

        WinButton(Kind kind) {
            this.kind = kind;
            setPreferredSize(new Dimension(46, 42));
            setOpaque(false);
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            setFocusable(false);
            addMouseListener(new MouseAdapter() {
                @Override public void mouseEntered(MouseEvent e) { hover = true; repaint(); }
                @Override public void mouseExited(MouseEvent e) { hover = false; repaint(); }
                @Override public void mouseReleased(MouseEvent e) {
                    if (SwingUtilities.isLeftMouseButton(e) && contains(e.getPoint())) {
                        for (java.awt.event.ActionListener l : listeners) {
                            l.actionPerformed(new ActionEvent(WinButton.this, ActionEvent.ACTION_PERFORMED, "click"));
                        }
                    }
                }
            });
        }

        void addActionListener(java.awt.event.ActionListener l) {
            if (l != null) listeners.add(l);
        }

        void setKind(Kind k) {
            this.kind = k;
            repaint();
        }

        @Override protected void paintComponent(Graphics g) {
            Graphics2D g2 = Theme.prep(g);
            int w = getWidth(), h = getHeight();
            if (hover) {
                if (kind == Kind.CLOSE) {
                    g2.setColor(new Color(0xE5484D));
                    g2.fillRect(0, 0, w, h);
                } else {
                    g2.setColor(Theme.HOVER);
                    g2.fillRect(0, 0, w, h);
                }
            }
            Color fg = hover && kind == Kind.CLOSE ? Color.WHITE : Theme.TEXT_2;
            g2.setColor(fg);
            g2.setStroke(new BasicStroke(1.5f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            int cx = w / 2, cy = h / 2;
            switch (kind) {
                case MINIMIZE:
                    g2.drawLine(cx - 5, cy + 4, cx + 5, cy + 4);
                    break;
                case MAXIMIZE:
                    g2.drawRect(cx - 5, cy - 5, 10, 10);
                    break;
                case RESTORE:
                    g2.drawRect(cx - 4, cy - 6, 9, 9);
                    g2.drawRect(cx - 6, cy - 3, 9, 9);
                    break;
                default: // CLOSE
                    g2.drawLine(cx - 5, cy - 5, cx + 5, cy + 5);
                    g2.drawLine(cx - 5, cy + 5, cx + 5, cy - 5);
                    break;
            }
            g2.dispose();
        }
    }

    /** Горячие клавиши: Ctrl+F / Ctrl+K — поиск, Ctrl+1…9 — разделы, F1 — справка. */
    private void installShortcuts() {
        JRootPane rp = getRootPane();
        InputMap im = rp.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW);
        ActionMap am = rp.getActionMap();
        Action focusSearch = new AbstractAction() {
            @Override public void actionPerformed(ActionEvent e) {
                headerSearch.requestFocusInWindow();
                headerSearch.selectAll();
            }
        };
        am.put("pcCareFocusSearch", focusSearch);
        im.put(KeyStroke.getKeyStroke(KeyEvent.VK_F, InputEvent.CTRL_DOWN_MASK), "pcCareFocusSearch");
        im.put(KeyStroke.getKeyStroke(KeyEvent.VK_K, InputEvent.CTRL_DOWN_MASK), "pcCareFocusSearch");
        am.put("pcCareHelp", new AbstractAction() {
            @Override public void actionPerformed(ActionEvent e) { showHelp(); }
        });
        im.put(KeyStroke.getKeyStroke(KeyEvent.VK_F1, 0), "pcCareHelp");
        int n = Math.min(9, NAV.length);
        for (int i = 0; i < n; i++) {
            final String key = NAV[i][0];
            String id = "pcCareNav" + i;
            am.put(id, new AbstractAction() {
                @Override public void actionPerformed(ActionEvent e) { show(key); }
            });
            im.put(KeyStroke.getKeyStroke(KeyEvent.VK_1 + i, InputEvent.CTRL_DOWN_MASK), id);
        }
    }

    private JComponent buildStatusBar(JLabel statusLabel, StatusProgress progress) {
        JPanel bar = new JPanel(new BorderLayout(10, 0)) {
            @Override protected void paintComponent(Graphics g) {
                Graphics2D g2 = Theme.prep(g);
                g2.setColor(Theme.alpha(Theme.BG, 175));
                g2.fillRect(0, 0, getWidth(), getHeight());
                g2.setColor(Theme.BORDER_SOFT);
                g2.fillRect(0, 0, getWidth(), 1);
                g2.dispose();
            }
        };
        bar.setOpaque(false);
        bar.setBorder(new EmptyBorder(0, 28, 0, 24));
        bar.setPreferredSize(new Dimension(100, 32));
        JPanel left = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 8));
        left.setOpaque(false);
        JComponent dot = new JComponent() {
            { setPreferredSize(new Dimension(8, 8)); setOpaque(false); }
            @Override protected void paintComponent(Graphics g) {
                Graphics2D g2 = Theme.prep(g);
                Theme.fillRound(g2, 0, 0, 8, 8, 4, Theme.alpha(Theme.SUCCESS, 50));
                Theme.fillRound(g2, 1.5, 1.5, 5, 5, 2.5, Theme.SUCCESS);
                g2.dispose();
            }
        };
        statusLabel.setFont(Theme.font(Font.PLAIN, 11.5f));
        statusLabel.setForeground(Theme.MUTED);
        left.add(dot);
        left.add(statusLabel);
        bar.add(left, BorderLayout.WEST);
        JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 7));
        right.setOpaque(false);
        progress.setPreferredSize(new Dimension(180, 8));
        right.add(progress);
        JLabel folder = new JLabel("Папка программы");
        folder.setFont(Theme.font(Font.PLAIN, 11.5f));
        folder.setForeground(Theme.TEXT_2);
        folder.setIcon(new Theme.EmojiIcon("📁", 13));
        folder.setIconTextGap(6);
        folder.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        folder.setToolTipText(AppData.home().toString());
        folder.addMouseListener(new java.awt.event.MouseAdapter() {
            @Override public void mouseClicked(java.awt.event.MouseEvent e) {
                try { Desktop.getDesktop().open(AppData.home().toFile()); } catch (Exception ignored) {}
            }
        });
        right.add(folder);
        JLabel ver = new JLabel("v1.1.0");
        ver.setFont(Theme.font(Font.PLAIN, 11.5f));
        ver.setForeground(Theme.FAINT);
        right.add(ver);
        bar.add(right, BorderLayout.EAST);
        return bar;
    }

    private JComponent buildTopbar() {
        JPanel bar = new JPanel(new BorderLayout(16, 0)) {
            @Override protected void paintComponent(Graphics g) {
                Graphics2D g2 = Theme.prep(g);
                g2.setColor(Theme.alpha(Theme.BG, 150));
                g2.fillRect(0, 0, getWidth(), getHeight());
                g2.setColor(Theme.BORDER_SOFT);
                g2.fillRect(0, getHeight() - 1, getWidth(), 1);
                g2.dispose();
            }
        };
        bar.setOpaque(false);
        bar.setBorder(new EmptyBorder(13, 28, 13, 28));

        // Хлебные крошки: PC Care › Текущий раздел
        JPanel crumb = new JPanel(new GridBagLayout());
        crumb.setOpaque(false);
        JLabel rootLbl = Theme.plain("PC Care", 12.5f, Theme.MUTED);
        JLabel sep = new JLabel(Icons.swingIcon("chevronRight", Theme.FAINT, 13));
        crumbCurrent.setFont(Theme.font(Font.BOLD, 13.5f));
        crumbCurrent.setForeground(Theme.TEXT);
        GridBagConstraints gc = new GridBagConstraints();
        gc.gridy = 0;
        gc.anchor = GridBagConstraints.WEST;
        gc.gridx = 0; gc.insets = new Insets(0, 0, 0, 8); crumb.add(rootLbl, gc);
        gc.gridx = 1; gc.insets = new Insets(0, 0, 0, 6); crumb.add(sep, gc);
        gc.gridx = 2; gc.insets = new Insets(0, 0, 0, 0); crumb.add(crumbCurrent, gc);
        gc.gridx = 3; gc.weightx = 1; gc.fill = GridBagConstraints.HORIZONTAL; crumb.add(Box.createHorizontalGlue(), gc);
        bar.add(crumb, BorderLayout.WEST);

        JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        right.setOpaque(false);
        headerSearch.setPreferredSize(new Dimension(330, 36));
        headerSearch.setToolTipText("Быстрый поиск по активной вкладке (Ctrl+F). Esc — очистить.");
        headerSearch.addChangeListener(() -> applyHeaderSearch(headerSearch.getText()));
        right.add(headerSearch);
        Theme.PillButton help = new Theme.PillButton("Справка", new Color(0x2A3A57), Theme.TEXT, new Theme.EmojiIcon("❓", 14));
        help.setToolTipText("Справка по разделам и возможностям PC Care (F1)");
        help.addActionListener(e -> showHelp());
        right.add(help);
        bar.add(right, BorderLayout.EAST);
        return bar;
    }

    private void applyHeaderSearch(String text) {
        JPanel page = pages.get(activeKey);
        if (page instanceof Searchable s) s.setSearchQuery(text == null ? "" : text);
    }

    private void showHelp() {
        Theme.info(this, "Справка PC Care",
                "<b>PC Care</b> — портативная утилита ухода за компьютером.<br><br>"
                        + "<b>Разделы:</b> «Очистка мусора», «Куки браузера» (куки, история, медиа, загрузки, архив), "
                        + "«Автозагрузка», «Процессы», «Программы», «PUA-проверка», «Store-приложения», «Python и PATH», "
                        + "«Файл hosts», «Локальный хост», «Реестр», «Обслуживание», «Резервные копии».<br><br>"
                        + "<b>Быстрый поиск</b> в шапке фильтрует содержимое активной вкладки: <b>Ctrl+F</b> или <b>Ctrl+K</b>, "
                        + "<b>Esc</b> — очистить поле.<br>"
                        + "<b>Переход по разделам:</b> <b>Ctrl+1…9</b> — первые девять пунктов меню, <b>F1</b> — эта справка.<br>"
                        + "<b>Копирование:</b> правая кнопка мыши в текстовых полях, журналах и списках.<br>"
                        + "<b>Папки сохранения:</b> перетаскивайте файлы и папки из Проводника в дерево справа — "
                        + "они сохранятся в выбранную папку.<br>"
                        + "<b>Прогресс:</b> все фоновые операции показываются в нижней строке состояния.");
    }

    @SuppressWarnings("serial")
    private static final class StatusProgress extends JComponent {
        private boolean active;
        private float phase;
        private Timer timer;

        StatusProgress() {
            setOpaque(false);
            setVisible(false);
        }

        void setActive(boolean b) {
            if (active == b) return;
            active = b;
            setVisible(b);
            if (b) {
                if (timer == null) {
                    timer = new Timer(35, e -> { phase += 0.035f; if (phase > 1f) phase -= 1f; repaint(); });
                }
                timer.start();
            } else if (timer != null) {
                timer.stop();
            }
            repaint();
        }

        @Override protected void paintComponent(Graphics g) {
            if (!active) return;
            Graphics2D g2 = Theme.prep(g);
            int w = getWidth(), h = getHeight();
            Theme.fillRound(g2, 0, 0, w, h, h / 2.0, Theme.SURFACE_2);
            int seg = Math.max(42, (int) (w * 0.38));
            int x = (int) (-seg + (w + seg) * phase);
            Shape old = g2.getClip();
            g2.setClip(new java.awt.geom.RoundRectangle2D.Double(0, 0, w, h, h, h));
            Theme.gradientRound(g2, x, 0, seg, h, h / 2.0, Theme.ACCENT, Theme.ACCENT_2, true);
            g2.setClip(old);
            g2.dispose();
        }
    }

    private void register(String key, JPanel panel) {
        pages.put(key, panel);
        cards.add(panel instanceof MediaGalleryDialog || panel instanceof CookiesPanel ? panel : wrap(panel), key);
    }

    private static JComponent wrap(JComponent panel) {
        JScrollPane sp = new JScrollPane(panel);
        sp.setBorder(null);
        sp.setOpaque(false);
        sp.getViewport().setOpaque(false);
        sp.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        sp.getVerticalScrollBar().setUnitIncrement(18);
        sp.getVerticalScrollBar().setUI(new FlatScrollBarUI());
        return sp;
    }

    private JComponent buildSidebar() {
        JPanel sb = new NeonSidebar();
        sb.setLayout(new BorderLayout());
        sb.setPreferredSize(new Dimension(240, 0));

        // Логотип и название
        JPanel brand = new JPanel(new BorderLayout(12, 0));
        brand.setOpaque(false);
        brand.setBorder(new EmptyBorder(16, 18, 12, 16));
        JLabel logo = new JLabel(new ImageIcon(Brand.icon(40)));
        brand.add(logo, BorderLayout.WEST);
        JPanel brandText = new JPanel();
        brandText.setOpaque(false);
        brandText.setLayout(new BoxLayout(brandText, BoxLayout.Y_AXIS));
        JLabel appName = new JLabel("PC Care");
        appName.setFont(Theme.font(Font.BOLD, 19f));
        appName.setForeground(Theme.TEXT);
        appName.setAlignmentX(Component.LEFT_ALIGNMENT);
        JLabel tagline = new JLabel("УХОД ЗА КОМПЬЮТЕРОМ");
        tagline.setFont(Theme.font(Font.BOLD, 8.8f));
        tagline.setForeground(Theme.MUTED);
        tagline.setAlignmentX(Component.LEFT_ALIGNMENT);
        brandText.add(Box.createVerticalGlue());
        brandText.add(appName);
        brandText.add(Box.createVerticalStrut(3));
        brandText.add(tagline);
        brandText.add(Box.createVerticalGlue());
        brand.add(brandText, BorderLayout.CENTER);
        sb.add(brand, BorderLayout.NORTH);

        // Пункты меню по смысловым группам
        NavList nav = new NavList();
        nav.setBorder(new EmptyBorder(2, 0, 10, 0));
        int shortcutIndex = 0;
        for (String[] group : NAV_GROUPS) {
            String caption = group[0];
            if (caption != null) {
                JLabel cap = new JLabel(caption);
                cap.setFont(Theme.font(Font.BOLD, 9.5f));
                cap.setForeground(Theme.FAINT);
                cap.setBorder(new EmptyBorder(12, 26, 6, 10));
                cap.setAlignmentX(Component.LEFT_ALIGNMENT);
                nav.add(cap);
            }
            for (int i = 1; i < group.length; i++) {
                String key = group[i];
                Theme.SideButton b = null;
                for (String[] item : NAV) {
                    if (item[0].equals(key)) {
                        b = new Theme.SideButton(item[1], item[2]);
                        break;
                    }
                }
                if (b == null) continue;
                final String k = key;
                int idx = shortcutIndex++;
                b.setAlignmentX(Component.LEFT_ALIGNMENT);
                if (idx < 9) b.setToolTipText(navTitles.get(key) + "  ·  Ctrl+" + (idx + 1));
                b.addActionListener(e -> show(k));
                navButtons.put(key, b);
                nav.add(b);
                nav.add(Box.createVerticalStrut(2));
            }
        }
        JScrollPane navScroll = new JScrollPane(nav);
        navScroll.setBorder(null);
        navScroll.setOpaque(false);
        navScroll.getViewport().setOpaque(false);
        navScroll.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        navScroll.setVerticalScrollBarPolicy(ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED);
        navScroll.getVerticalScrollBar().setUnitIncrement(18);
        navScroll.getVerticalScrollBar().setOpaque(false);
        sb.add(navScroll, BorderLayout.CENTER);

        // Нижняя карточка: режим работы и версия
        JPanel footWrap = new JPanel(new BorderLayout());
        footWrap.setOpaque(false);
        footWrap.setBorder(new EmptyBorder(4, 12, 12, 12));
        Theme.RoundedPanel foot = new Theme.RoundedPanel(14, new Color(0x111522), Theme.BORDER_SOFT);
        foot.setLayout(new BoxLayout(foot, BoxLayout.Y_AXIS));
        foot.setBorder(new EmptyBorder(10, 12, 10, 12));
        JPanel statusRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        statusRow.setOpaque(false);
        statusRow.setAlignmentX(Component.LEFT_ALIGNMENT);
        statusRow.setMaximumSize(new Dimension(Integer.MAX_VALUE, 20));
        JComponent dot = new JComponent() {
            { setPreferredSize(new Dimension(8, 8)); setOpaque(false); }
            @Override protected void paintComponent(Graphics g) {
                Graphics2D g2 = Theme.prep(g);
                Color c = admin ? Theme.SUCCESS : Theme.WARN;
                Theme.fillRound(g2, 0, 0, 8, 8, 4, Theme.alpha(c, 55));
                Theme.fillRound(g2, 1.5, 1.5, 5, 5, 2.5, c);
                g2.dispose();
            }
        };
        JLabel adminLbl = new JLabel(admin ? "Администратор" : "Обычный режим");
        adminLbl.setFont(Theme.font(Font.BOLD, 12f));
        adminLbl.setForeground(admin ? Theme.SAFE_TEXT : Theme.WARN);
        statusRow.add(dot);
        statusRow.add(adminLbl);
        JLabel tipLbl = Theme.htmlLabel(admin
                ? "Доступны все функции."
                : "Для hosts, реестра HKLM и системных папок запустите run.bat от имени администратора.", 186, 11f, Theme.MUTED);
        tipLbl.setAlignmentX(Component.LEFT_ALIGNMENT);
        JLabel ver = new JLabel("PC Care 1.1 · Java " + System.getProperty("java.version"));
        ver.setFont(Theme.font(Font.PLAIN, 10.5f));
        ver.setForeground(Theme.FAINT);
        ver.setAlignmentX(Component.LEFT_ALIGNMENT);
        foot.add(statusRow);
        foot.add(Box.createVerticalStrut(3));
        foot.add(tipLbl);
        foot.add(Box.createVerticalStrut(7));
        foot.add(ver);
        footWrap.add(foot, BorderLayout.CENTER);
        sb.add(footWrap, BorderLayout.SOUTH);
        return sb;
    }

    /** Открывает экран по ключу и уведомляет его через Screen.onShown(). */
    public void show(String key) {
        activeKey = key;
        headerSearch.clear();
        JPanel page = pages.get(key);
        if (page instanceof Searchable s) s.setSearchQuery("");
        crumbCurrent.setText(navTitles.getOrDefault(key, key));
        for (Map.Entry<String, Theme.SideButton> e : navButtons.entrySet()) {
            e.getValue().setActive(e.getKey().equals(key));
        }
        if (page == null) return;
        ((CardLayout) cards.getLayout()).show(cards, key);
        Theme.installFlatScrollBars(page);
        if (page instanceof Screen s) s.onShown();
    }

    /** Открыть мастер «Проверить установщик» для файла (кнопка/перетаскивание на «Главной», меню трея). */
    public void checkInstaller(java.io.File file) {
        if (file == null || !file.isFile()) return;
        JPanel p = pages.get("programs");
        ProgramsPanel pp = p instanceof ProgramsPanel x ? x : null;
        InstallerCheckDialog.open(this, file, pp);
    }

    /** Диалог выбора установщика и открытие мастера проверки (пункт меню трея). */
    public void pickInstallerAndCheck() {
        JFileChooser fc = new JFileChooser();
        fc.setDialogTitle("Проверить установщик (.exe или .msi)");
        fc.setFileFilter(new javax.swing.filechooser.FileNameExtensionFilter("Установщики (*.exe, *.msi)", "exe", "msi"));
        if (fc.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) return;
        java.io.File f = fc.getSelectedFile();
        if (f != null && f.isFile()) checkInstaller(f);
    }

    /** Список пунктов меню в прокручиваемой области: ширина подстраивается под боковую панель. */
    @SuppressWarnings("serial")
    private static final class NavList extends JPanel implements Scrollable {
        NavList() {
            setOpaque(false);
            setLayout(new BoxLayout(this, BoxLayout.Y_AXIS));
        }
        @Override public Dimension getPreferredScrollableViewportSize() { return getPreferredSize(); }
        @Override public int getScrollableUnitIncrement(Rectangle r, int o, int d) { return 18; }
        @Override public int getScrollableBlockIncrement(Rectangle r, int o, int d) { return 120; }
        @Override public boolean getScrollableTracksViewportWidth() { return true; }
        @Override public boolean getScrollableTracksViewportHeight() { return false; }
    }

    @SuppressWarnings("serial")
    private static final class NeonBackdrop extends JPanel {
        NeonBackdrop(LayoutManager lm) {
            super(lm);
            setOpaque(true);
            setBackground(Theme.BG);
        }

        @Override protected void paintComponent(Graphics g) {
            Graphics2D g2 = Theme.prep(g);
            int w = getWidth(), h = getHeight();
            g2.setColor(Theme.BG);
            g2.fillRect(0, 0, w, h);
            // мягкое фиолетовое свечение сверху слева и голубое снизу справа
            try {
                g2.setPaint(new RadialGradientPaint(new Point2D.Float(w * 0.16f, -80f), Math.max(500f, w * 0.50f),
                        new float[]{0f, 1f}, new Color[]{Theme.alpha(Theme.ACCENT, 56), Theme.alpha(Theme.ACCENT, 0)}));
                g2.fillRect(0, 0, w, h);
                g2.setPaint(new RadialGradientPaint(new Point2D.Float(w * 0.94f, h * 1.0f), Math.max(420f, w * 0.40f),
                        new float[]{0f, 1f}, new Color[]{Theme.alpha(Theme.NEON_CYAN, 26), Theme.alpha(Theme.NEON_CYAN, 0)}));
                g2.fillRect(0, 0, w, h);
            } catch (Exception ignored) {}
            g2.dispose();
        }
    }

    @SuppressWarnings("serial")
    private static final class NeonSidebar extends JPanel {
        NeonSidebar() {
            super(new BorderLayout());
            setOpaque(false);
        }

        @Override protected void paintComponent(Graphics g) {
            Graphics2D g2 = Theme.prep(g);
            int w = getWidth(), h = getHeight();
            g2.setPaint(new GradientPaint(0, 0, new Color(0x0B0E17), 0, h, new Color(0x090B12)));
            g2.fillRect(0, 0, w, h);
            // мягкое свечение за логотипом
            try {
                g2.setPaint(new RadialGradientPaint(new Point2D.Float(38f, 36f), 230f,
                        new float[]{0f, 1f}, new Color[]{Theme.alpha(Theme.ACCENT, 44), Theme.alpha(Theme.ACCENT, 0)}));
                g2.fillRect(0, 0, w, 280);
            } catch (Exception ignored) {}
            g2.setColor(Theme.BORDER_SOFT);
            g2.fillRect(w - 1, 0, 1, h);
            g2.setPaint(new GradientPaint(0, h * 0.15f, Theme.alpha(Theme.ACCENT, 0), 0, h * 0.55f, Theme.alpha(Theme.ACCENT, 120)));
            g2.fillRect(w - 2, (int) (h * 0.15f), 2, (int) (h * 0.40f));
            g2.dispose();
        }
    }

    private static BufferedImage buildIcon() {
        return Brand.icon(128);
    }
}
