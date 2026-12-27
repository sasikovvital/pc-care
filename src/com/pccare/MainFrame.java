package com.pccare;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.util.LinkedHashMap;
import java.util.Map;

/** Главное окно: боковое меню и переключение экранов. */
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

    private final JPanel cards = new JPanel(new CardLayout());
    private final Map<String, Theme.SideButton> navButtons = new LinkedHashMap<>();
    private final Map<String, JPanel> pages = new LinkedHashMap<>();
    private final boolean admin = Utils.isAdmin();

    public MainFrame() {
        super("PC Care — уход за компьютером");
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
        setMinimumSize(new Dimension(1080, 700));
        setSize(1260, 820);
        setLocationRelativeTo(null);
        setIconImage(buildIcon());

        register("dash", new DashboardPanel(this::show));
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

        JPanel main = new JPanel(new BorderLayout());
        main.setOpaque(false);
        cards.setOpaque(false);
        main.add(cards, BorderLayout.CENTER);

        JPanel root = new NeonBackdrop(new BorderLayout());
        root.add(buildSidebar(), BorderLayout.WEST);
        root.add(main, BorderLayout.CENTER);
        setContentPane(root);
        show("dash");
    }

    private void register(String key, JPanel panel) {
        pages.put(key, panel);
        cards.add(panel instanceof MediaGalleryDialog ? panel : wrap(panel), key);
    }

    private static JComponent wrap(JComponent panel) {
        JScrollPane sp = new JScrollPane(panel);
        sp.setBorder(null);
        sp.setOpaque(false);
        sp.getViewport().setOpaque(false);
        sp.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        sp.getVerticalScrollBar().setUnitIncrement(18);
        return sp;
    }

    private JComponent buildSidebar() {
        JPanel sb = new NeonSidebar();
        sb.setPreferredSize(new Dimension(238, 0));
        sb.setBorder(new EmptyBorder(22, 0, 18, 0));

        JPanel logo = new JPanel(new FlowLayout(FlowLayout.LEFT, 12, 0));
        logo.setOpaque(false);
        logo.setBorder(new EmptyBorder(0, 18, 0, 10));
        logo.add(new JLabel(new ImageIcon(Brand.icon(42))));

        JPanel names = new JPanel();
        names.setOpaque(false);
        names.setLayout(new BoxLayout(names, BoxLayout.Y_AXIS));
        JLabel n1 = new JLabel("PC Care");
        n1.setFont(Theme.font(Font.BOLD, 18f));
        n1.setForeground(Theme.TEXT);
        n1.setAlignmentX(Component.LEFT_ALIGNMENT);
        JLabel n2 = new JLabel("уход за компьютером");
        n2.setFont(Theme.font(Font.PLAIN, 11.5f));
        n2.setForeground(Theme.MUTED);
        n2.setAlignmentX(Component.LEFT_ALIGNMENT);
        names.add(n1);
        names.add(n2);
        logo.add(names);
        sb.add(logo, BorderLayout.NORTH);

        JPanel nav = new JPanel();
        nav.setOpaque(false);
        nav.setLayout(new BoxLayout(nav, BoxLayout.Y_AXIS));
        nav.setBorder(new EmptyBorder(20, 0, 0, 0));
        for (String[] item : NAV) {
            Theme.SideButton b = new Theme.SideButton(item[1], item[2]);
            b.setAlignmentX(Component.LEFT_ALIGNMENT);
            b.addActionListener(e -> show(item[0]));
            navButtons.put(item[0], b);
            nav.add(b);
            nav.add(Box.createVerticalStrut(3));
        }
        sb.add(nav, BorderLayout.CENTER);

        JPanel foot = new JPanel();
        foot.setOpaque(false);
        foot.setLayout(new BoxLayout(foot, BoxLayout.Y_AXIS));
        foot.setBorder(new EmptyBorder(0, 26, 0, 16));
        JLabel adminLbl = new JLabel(admin ? "●  Права администратора" : "●  Обычный режим");
        adminLbl.setFont(Theme.font(Font.BOLD, 12.5f));
        adminLbl.setForeground(admin ? Theme.ACCENT : Theme.WARN);
        adminLbl.setAlignmentX(Component.LEFT_ALIGNMENT);
        JLabel tipLbl = Theme.htmlLabel(admin
                ? "Доступны все функции."
                : "Для hosts, реестра HKLM и системных папок запустите run.bat (от имени администратора).", 185, 11.5f, Theme.MUTED);
        tipLbl.setAlignmentX(Component.LEFT_ALIGNMENT);
        JLabel ver = new JLabel("PC Care 1.1 · Java " + System.getProperty("java.version"));
        ver.setFont(Theme.font(Font.PLAIN, 11f));
        ver.setForeground(Theme.MUTED);
        ver.setAlignmentX(Component.LEFT_ALIGNMENT);
        foot.add(adminLbl);
        foot.add(Box.createVerticalStrut(4));
        foot.add(tipLbl);
        foot.add(Box.createVerticalStrut(10));
        foot.add(ver);
        sb.add(foot, BorderLayout.SOUTH);
        return sb;
    }

    /** Открывает экран по ключу и уведомляет его через Screen.onShown(). */
    public void show(String key) {
        for (Map.Entry<String, Theme.SideButton> e : navButtons.entrySet()) {
            e.getValue().setActive(e.getKey().equals(key));
        }
        JPanel page = pages.get(key);
        if (page == null) return;
        ((CardLayout) cards.getLayout()).show(cards, key);
        if (page instanceof Screen s) s.onShown();
    }

    @SuppressWarnings("serial")
    private static final class NeonBackdrop extends JPanel {
        NeonBackdrop(LayoutManager lm) {
            super(lm);
            setOpaque(true);
            setBackground(Theme.BG);
        }

        @Override protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            int w = getWidth(), h = getHeight();
            g2.setPaint(new GradientPaint(0, 0, new Color(0x04050A), w, h, new Color(0x080B15)));
            g2.fillRect(0, 0, w, h);
            // мягкое неоновое свечение: бирюза сверху слева, фиолетовый снизу справа
            float r1 = Math.max(260f, w * 0.42f);
            g2.setPaint(new RadialGradientPaint(new java.awt.geom.Point2D.Float(w * 0.12f, -h * 0.08f), r1,
                    new float[]{0f, 1f}, new Color[]{new Color(34, 211, 238, 30), new Color(34, 211, 238, 0)}));
            g2.fillRect(0, 0, w, h);
            float r2 = Math.max(280f, w * 0.45f);
            g2.setPaint(new RadialGradientPaint(new java.awt.geom.Point2D.Float(w * 0.95f, h * 1.02f), r2,
                    new float[]{0f, 1f}, new Color[]{new Color(168, 85, 247, 28), new Color(168, 85, 247, 0)}));
            g2.fillRect(0, 0, w, h);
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
            Graphics2D g2 = (Graphics2D) g.create();
            int w = getWidth(), h = getHeight();
            g2.setPaint(new GradientPaint(0, 0, new Color(0x070911), 0, h, new Color(0x03050A)));
            g2.fillRect(0, 0, w, h);
            g2.setColor(new Color(34, 211, 238, 55));
            g2.fillRect(w - 1, 0, 1, h);
            g2.setPaint(new GradientPaint(0, h * 0.25f, new Color(34, 211, 238, 0), 0, h * 0.65f, new Color(34, 211, 238, 130)));
            g2.fillRect(w - 2, (int) (h * 0.25f), 2, (int) (h * 0.40f));
            g2.dispose();
        }
    }

    private static BufferedImage buildIcon() {
        return Brand.icon(128);
    }
}
