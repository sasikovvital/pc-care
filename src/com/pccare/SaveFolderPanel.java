package com.pccare;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.Transferable;
import java.awt.datatransfer.UnsupportedFlavorException;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

/** Закреплённая правая панель «Папка сохранения» в стиле CookieVault. */
@SuppressWarnings("serial")
public final class SaveFolderPanel extends JPanel {
    /** Задание на сохранение, которое можно перетащить на папку. */
    public interface SavePayload { void saveTo(Path dir) throws Exception; }

    /** Локальный flavor для перетаскивания заданий сохранения внутри приложения. */
    public static final DataFlavor PAYLOAD_FLAVOR = makeFlavor();

    private static DataFlavor makeFlavor() {
        try {
            return new DataFlavor("application/x-java-jvm-local-objectref;class=" + SavePayload.class.getName());
        } catch (Exception e) {
            return null;
        }
    }

    /** Transferable с заданием сохранения. */
    public static final class PayloadTransferable implements Transferable {
        private final SavePayload payload;
        public PayloadTransferable(SavePayload payload) { this.payload = payload; }
        @Override public DataFlavor[] getTransferDataFlavors() {
            return PAYLOAD_FLAVOR == null ? new DataFlavor[0] : new DataFlavor[]{PAYLOAD_FLAVOR};
        }
        @Override public boolean isDataFlavorSupported(DataFlavor f) {
            return PAYLOAD_FLAVOR != null && PAYLOAD_FLAVOR.equals(f);
        }
        @Override public Object getTransferData(DataFlavor f) throws UnsupportedFlavorException {
            if (!isDataFlavorSupported(f)) throw new UnsupportedFlavorException(f);
            return payload;
        }
    }

    private static final class Node {
        final Path path;
        final int depth;
        Node(Path p, int d) { path = p; depth = d; }
    }

    private static final Color PANEL_BG = new Color(0x10131D);
    private static final Color HINT_PINK = new Color(0xC08497);

    private final DefaultListModel<Node> model = new DefaultListModel<>();
    private final JList<Node> tree = new JList<>(model);
    private final JLabel activeLabel = new JLabel("exports (без подпапки)");
    private final List<Path> folders = new ArrayList<>();
    private Consumer<String> messenger = s -> {};

    public SaveFolderPanel() {
        super(new BorderLayout(0, 10));
        setOpaque(true);
        setBackground(PANEL_BG);
        setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(Theme.BORDER_SOFT, 1, true),
                new EmptyBorder(12, 12, 12, 12)));
        setPreferredSize(new Dimension(262, 540));
        setMinimumSize(new Dimension(230, 300));

        // Шапка: заголовок и 5 кнопок-иконок
        JPanel head = new JPanel(new BorderLayout(4, 0));
        head.setOpaque(false);
        JLabel title = new JLabel("СОХРАНЕНИЕ");
        title.setFont(Theme.font(Font.BOLD, 9.5f));
        title.setForeground(Theme.MUTED);
        title.setToolTipText("Папка сохранения экспортов и загрузок");
        head.add(title, BorderLayout.WEST);
        JPanel tools = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 0));
        tools.setOpaque(false);
        tools.add(iconButton("folderPlus", "Новая папка", this::newFolder));
        tools.add(iconButton("edit", "Переименовать папку", this::renameFolder));
        tools.add(iconButton("trash", "Удалить пустую папку", this::deleteFolder));
        tools.add(iconButton("refresh", "Обновить дерево папок", this::reload));
        tools.add(iconButton("openFolder", "Открыть папку в Проводнике", this::openFolder));
        head.add(tools, BorderLayout.EAST);
        add(head, BorderLayout.NORTH);

        // Активная папка
        Theme.RoundedPanel activeBox = new Theme.RoundedPanel(12, Theme.SURFACE_2, Theme.alpha(Theme.ACCENT, 120));
        activeBox.setLayout(new BorderLayout(8, 0));
        activeBox.setBorder(new EmptyBorder(9, 10, 9, 10));
        JLabel folderIcon = new JLabel(new IconView("folder", 15, Theme.lighten(Theme.ACCENT, 0.2)));
        activeBox.add(folderIcon, BorderLayout.WEST);
        activeLabel.setFont(Theme.font(Font.BOLD, 12.5f));
        activeLabel.setForeground(Theme.TEXT);
        activeBox.add(activeLabel, BorderLayout.CENTER);

        // Дерево папок
        tree.setOpaque(false);
        tree.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        tree.setFixedCellHeight(30);
        tree.setCellRenderer(new FolderRenderer());
        tree.setDropMode(DropMode.ON);
        tree.setTransferHandler(new DropHandler());
        tree.addListSelectionListener(e -> {
            if (e.getValueIsAdjusting()) return;
            Node n = tree.getSelectedValue();
            if (n != null) {
                ExportFolders.setActive(n.path);
                updateActiveLabel();
            }
        });
        JScrollPane sp = new JScrollPane(tree);
        sp.setBorder(null);
        sp.setOpaque(false);
        sp.getViewport().setOpaque(false);
        sp.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        sp.getVerticalScrollBar().setUI(new FlatScrollBarUI());
        sp.getVerticalScrollBar().setUnitIncrement(18);

        JPanel center = new JPanel(new BorderLayout(0, 10));
        center.setOpaque(false);
        center.add(activeBox, BorderLayout.NORTH);
        center.add(sp, BorderLayout.CENTER);
        add(center, BorderLayout.CENTER);

        JLabel hint = Theme.htmlLabel("Перетащите строку таблицы или миниатюру на папку — файл сохранится в неё. Клик по папке делает её активной.", 200, 10.5f, HINT_PINK);
        add(hint, BorderLayout.SOUTH);

        reload();
    }

    public void setMessenger(Consumer<String> m) { if (m != null) messenger = m; }

    /** Перечитать дерево папок и активную папку. */
    public void reload() {
        Path root = ExportFolders.root().toAbsolutePath().normalize();
        List<Path> dirs = new ArrayList<>();
        try (var st = Files.walk(root, 4)) {
            st.filter(Files::isDirectory).forEach(dirs::add);
        } catch (Exception ignored) {}
        dirs.sort(Comparator.comparingInt((Path p) -> p.equals(root) ? 0 : 1)
                .thenComparingInt(p -> p.getNameCount())
                .thenComparing(p -> p.getFileName().toString().toLowerCase(Locale.ROOT)));
        folders.clear();
        folders.addAll(dirs);
        model.clear();
        int activeIdx = -1;
        Path active = ExportFolders.active().toAbsolutePath().normalize();
        for (int i = 0; i < folders.size(); i++) {
            Path p = folders.get(i);
            int depth = p.equals(root) ? 0 : Math.max(1, p.getNameCount() - root.getNameCount());
            model.addElement(new Node(p, depth));
            if (p.equals(active)) activeIdx = i;
        }
        if (activeIdx >= 0) {
            tree.setSelectedIndex(activeIdx);
        } else if (!folders.isEmpty()) {
            tree.setSelectedIndex(0);
        }
        updateActiveLabel();
        tree.revalidate();
        tree.repaint();
    }

    private void updateActiveLabel() {
        Path root = ExportFolders.root().toAbsolutePath().normalize();
        Path a = ExportFolders.active().toAbsolutePath().normalize();
        if (a.equals(root)) activeLabel.setText("exports (без подпапки)");
        else {
            String rel = root.relativize(a).toString().replace('\\', '/');
            activeLabel.setText("exports / " + rel);
        }
        activeLabel.setToolTipText(a.toString());
    }

    private JComponent iconButton(String icon, String tip, Runnable action) {
        JComponent b = new JComponent() {
            private boolean hover;
            {
                setPreferredSize(new Dimension(22, 24));
                setToolTipText(tip);
                setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
                addMouseListener(new MouseAdapter() {
                    @Override public void mouseEntered(MouseEvent e) { hover = true; repaint(); }
                    @Override public void mouseExited(MouseEvent e) { hover = false; repaint(); }
                    @Override public void mouseClicked(MouseEvent e) {
                        if (SwingUtilities.isLeftMouseButton(e)) action.run();
                    }
                });
            }
            @Override protected void paintComponent(Graphics g) {
                Graphics2D g2 = Theme.prep(g);
                if (hover) Theme.fillRound(g2, 1, 1, getWidth() - 2, getHeight() - 2, 8, Theme.SURFACE_3);
                Icons.paint(g2, icon, (getWidth() - 13) / 2.0, (getHeight() - 13) / 2.0, 13, hover ? Theme.TEXT : Theme.TEXT_2);
                g2.dispose();
            }
        };
        b.setOpaque(false);
        return b;
    }

    private final class FolderRenderer extends JComponent implements ListCellRenderer<Node> {
        private Node node;
        private boolean selected, hover;

        @Override public Component getListCellRendererComponent(JList<? extends Node> list, Node value, int index, boolean isSelected, boolean cellHasFocus) {
            node = value;
            selected = isSelected;
            hover = false;
            setOpaque(false);
            setPreferredSize(new Dimension(10, 30));
            return this;
        }

        @Override protected void paintComponent(Graphics g) {
            if (node == null) return;
            Graphics2D g2 = Theme.prep(g);
            int w = getWidth(), h = getHeight();
            boolean root = node.depth == 0;
            int x0 = 6 + Math.max(0, node.depth - 1) * 18;
            if (selected) {
                Theme.fillRound(g2, x0, 3, w - x0 - 2, h - 6, 10, Theme.alpha(Theme.ACCENT, 46));
                Theme.drawRound(g2, x0 + 0.5, 3.5, w - x0 - 3, h - 7, 9.5, Theme.alpha(Theme.ACCENT, 190), 1f);
            }
            int ix = x0 + 10;
            int cy = h / 2;
            Color fg = selected ? Theme.lighten(Theme.ACCENT, 0.25) : Theme.TEXT_2;
            Icons.paint(g2, "folder", ix, cy - 7, 14, selected ? Theme.lighten(Theme.ACCENT, 0.25) : Theme.MUTED);
            String label = root ? "exports" : node.path.getFileName().toString();
            g2.setFont(Theme.font(root || selected ? Font.BOLD : Font.PLAIN, 12.5f));
            g2.setColor(root ? Theme.TEXT : fg);
            FontMetrics fm = g2.getFontMetrics();
            g2.drawString(label, ix + 21, cy + (fm.getAscent() - fm.getDescent()) / 2);
            if (root) {
                // ветви дерева для дочерних папок
                g2.setColor(Theme.alpha(Theme.BORDER, 200));
                g2.fillRect(ix + 6, cy + 8, 1, Math.max(0, h - cy - 10));
            }
            g2.dispose();
        }
    }

    private final class DropHandler extends TransferHandler {
        @Override public boolean canImport(TransferSupport s) {
            return s.isDataFlavorSupported(DataFlavor.javaFileListFlavor)
                    || (PAYLOAD_FLAVOR != null && s.isDataFlavorSupported(PAYLOAD_FLAVOR));
        }

        @Override public boolean importData(TransferSupport s) {
            if (!canImport(s)) return false;
            Path target = ExportFolders.active();
            try {
                JList.DropLocation dl = tree.getDropLocation();
                if (dl != null) {
                    int idx = dl.getIndex();
                    if (idx >= 0 && idx < folders.size()) target = folders.get(idx);
                }
                ExportFolders.setActive(target);
                Transferable t = s.getTransferable();
                if (PAYLOAD_FLAVOR != null && t.isDataFlavorSupported(PAYLOAD_FLAVOR)) {
                    Object p = t.getTransferData(PAYLOAD_FLAVOR);
                    if (p instanceof SavePayload sp) sp.saveTo(target);
                    reload();
                    return true;
                }
                if (t.isDataFlavorSupported(DataFlavor.javaFileListFlavor)) {
                    @SuppressWarnings("unchecked")
                    List<java.io.File> files = (List<java.io.File>) t.getTransferData(DataFlavor.javaFileListFlavor);
                    int n = 0;
                    for (java.io.File f : files) n += copyInto(f.toPath(), target);
                    reload();
                    messenger.accept("Перетащено в «" + target.getFileName() + "»: объектов " + n);
                    return true;
                }
            } catch (Exception ex) {
                messenger.accept("Ошибка сохранения: " + ex.getMessage());
            }
            return false;
        }
    }

    static int copyInto(Path src, Path destDir) throws Exception {
        Files.createDirectories(destDir);
        if (Files.isDirectory(src)) {
            Path sub = destDir.resolve(src.getFileName().toString());
            Files.createDirectories(sub);
            int n = 0;
            try (var st = Files.list(src)) {
                for (Path p : st.toList()) n += copyInto(p, sub);
            }
            return n;
        }
        Path out = ExportFolders.unique(destDir, src.getFileName().toString());
        Files.copy(src, out, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        return 1;
    }

    private void newFolder() {
        String name = Theme.prompt(this, "Новая папка", "Имя папки:", "Новая папка");
        if (name == null || name.isBlank()) return;
        try {
            Path dir = ExportFolders.unique(ExportFolders.active(), name.trim());
            Files.createDirectory(dir);
            ExportFolders.setActive(dir);
            reload();
            messenger.accept("Создана папка: " + dir.getFileName());
        } catch (Exception e) {
            Theme.info(this, "Папки сохранения", "Не удалось создать папку: " + e.getMessage());
        }
    }

    private void renameFolder() {
        Path cur = ExportFolders.active().toAbsolutePath().normalize();
        if (cur.equals(ExportFolders.root().toAbsolutePath().normalize())) {
            Theme.info(this, "Папки сохранения", "Корневую папку exports переименовать нельзя.");
            return;
        }
        String name = Theme.prompt(this, "Переименовать папку", "Новое имя:", cur.getFileName().toString());
        if (name == null || name.isBlank()) return;
        try {
            Path dest = cur.resolveSibling(name.trim());
            Files.move(cur, dest);
            ExportFolders.setActive(dest);
            reload();
            messenger.accept("Переименовано: " + dest.getFileName());
        } catch (Exception e) {
            Theme.info(this, "Папки сохранения", "Не удалось переименовать: " + e.getMessage());
        }
    }

    private void deleteFolder() {
        Path cur = ExportFolders.active().toAbsolutePath().normalize();
        if (cur.equals(ExportFolders.root().toAbsolutePath().normalize())) {
            Theme.info(this, "Папки сохранения", "Корневую папку exports удалить нельзя.");
            return;
        }
        try (var st = Files.list(cur)) {
            if (st.findAny().isPresent()) {
                Theme.info(this, "Папки сохранения", "Папка не пустая — сначала перенесите или удалите файлы.");
                return;
            }
        } catch (Exception ignored) {}
        if (!Theme.confirm(this, "Удалить папку", "Удалить пустую папку «" + cur.getFileName() + "»?", "Удалить", true)) return;
        try {
            Path parent = cur.getParent();
            Files.delete(cur);
            ExportFolders.setActive(parent);
            reload();
            messenger.accept("Папка удалена");
        } catch (Exception e) {
            Theme.info(this, "Папки сохранения", "Не удалось удалить: " + e.getMessage());
        }
    }

    private void openFolder() {
        try { Desktop.getDesktop().open(ExportFolders.active().toFile()); } catch (Exception ignored) {}
    }

    /** Иконка Icons.java как Swing Icon (для JLabel). */
    static final class IconView implements Icon {
        private final String name;
        private final int size;
        private final Color color;
        IconView(String name, int size, Color color) { this.name = name; this.size = size; this.color = color; }
        @Override public void paintIcon(Component c, Graphics g, int x, int y) {
            Graphics2D g2 = Theme.prep(g);
            Icons.paint(g2, name, x, y, size, color);
            g2.dispose();
        }
        @Override public int getIconWidth() { return size; }
        @Override public int getIconHeight() { return size; }
    }
}
