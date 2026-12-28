package com.pccare;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/** Вкладка «Архив»: дерево папок сохранения слева и ZIP-архивы справа. */
@SuppressWarnings("serial")
public final class ArchiveTabPanel extends JPanel {
    private final DefaultListModel<String> folderModel = new DefaultListModel<>();
    private final JList<String> folderList = new JList<>(folderModel);
    private final DefaultListModel<String> archiveModel = new DefaultListModel<>();
    private final JList<String> archiveList = new JList<>(archiveModel);
    private final List<Path> folderPaths = new ArrayList<>();
    private final List<Path> archives = new ArrayList<>();
    private final JLabel status = Theme.plain("Готово", 12f, Theme.MUTED);

    public ArchiveTabPanel() {
        setLayout(new BorderLayout(0, 10));
        setOpaque(false);
        setBorder(new EmptyBorder(2, 0, 0, 0));
        add(buildArchiveHeader(), BorderLayout.NORTH);
        add(buildArchives(), BorderLayout.CENTER);
        reloadArchives();
    }

    private JComponent buildArchiveHeader() {
        JPanel header = new JPanel(new BorderLayout(12, 0));
        header.setOpaque(false);
        JPanel brand = new JPanel(new FlowLayout(FlowLayout.LEFT, 12, 0));
        brand.setOpaque(false);
        JComponent circle = new JComponent() {
            @Override protected void paintComponent(Graphics g) {
                Graphics2D g2 = Theme.prep(g);
                int w = getWidth(), h = getHeight();
                Theme.fillRound(g2, 0, 0, w, h, w / 2.0, Theme.alpha(Theme.ARCHIVE, 46));
                Theme.drawRound(g2, 0.5, 0.5, w - 1, h - 1, w / 2.0, Theme.alpha(Theme.ARCHIVE, 120), 1f);
                Icons.paint(g2, "archive", (w - 18) / 2.0, (h - 18) / 2.0, 18, Theme.ARCHIVE);
                g2.dispose();
            }
            @Override public Dimension getPreferredSize() { return new Dimension(38, 38); }
        };
        brand.add(circle);
        JPanel titles = new JPanel();
        titles.setOpaque(false);
        titles.setLayout(new BoxLayout(titles, BoxLayout.Y_AXIS));
        JLabel h = new JLabel("Архив");
        h.setFont(Theme.font(Font.BOLD, 17.5f));
        h.setForeground(Theme.TEXT);
        h.setAlignmentX(Component.LEFT_ALIGNMENT);
        titles.add(h);
        brand.add(titles);
        header.add(brand, BorderLayout.WEST);
        JPanel helpWrap = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 4));
        helpWrap.setOpaque(false);
        helpWrap.add(Theme.helpButton("Архив",
                "ZIP-архивы папки сохранения exports — создание, распаковка и удаление.<br><br>"
                        + "Создание архива из файлов папки, распаковка выбранного архива в папку сохранения и удаление архива."
                        + "<br><br>Слева — дерево папок сохранения: выбранная папка становится активной для скачивания и экспорта."));
        header.add(helpWrap, BorderLayout.EAST);
        return header;
    }

    private static Path archivesDir() {
        Path d = AppData.dataDir().resolve("archives");
        try { Files.createDirectories(d); } catch (Exception ignored) {}
        return d;
    }

    private JComponent buildFolders() {
        Theme.RoundedPanel card = new Theme.RoundedPanel(16, Theme.SURFACE, Theme.BORDER_SOFT);
        card.setPreferredSize(new Dimension(250, 520));
        card.setLayout(new BorderLayout(0, 8));
        card.setBorder(new EmptyBorder(14, 14, 14, 14));
        JLabel title = new JLabel("Папки сохранения");
        title.setFont(Theme.font(Font.BOLD, 13.5f));
        title.setForeground(Theme.TEXT);
        JLabel sub = new JLabel("data\\exports — активная папка");
        sub.setFont(Theme.font(Font.PLAIN, 11f));
        sub.setForeground(Theme.MUTED);
        JPanel head = new JPanel();
        head.setOpaque(false);
        head.setLayout(new BoxLayout(head, BoxLayout.Y_AXIS));
        title.setAlignmentX(Component.LEFT_ALIGNMENT);
        sub.setAlignmentX(Component.LEFT_ALIGNMENT);
        head.add(title);
        head.add(Box.createVerticalStrut(2));
        head.add(sub);
        card.add(head, BorderLayout.NORTH);

        folderList.setOpaque(false);
        folderList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        folderList.setFont(Theme.font(Font.PLAIN, 13f));
        folderList.setForeground(Theme.TEXT);
        folderList.setSelectionBackground(Theme.alpha(Theme.ACCENT, 70));
        folderList.setSelectionForeground(Color.WHITE);
        folderList.setFixedCellHeight(30);
        folderList.setCellRenderer(new DefaultListCellRenderer() {
            @Override public Component getListCellRendererComponent(JList<?> list, Object value, int index, boolean sel, boolean focus) {
                JLabel l = (JLabel) super.getListCellRendererComponent(list, value, index, sel, focus);
                l.setOpaque(sel);
                l.setBackground(sel ? Theme.alpha(Theme.ACCENT, 64) : new Color(0, 0, 0, 0));
                l.setForeground(sel ? Theme.lighten(Theme.ACCENT, 0.25) : Theme.TEXT);
                l.setBorder(new EmptyBorder(0, 8, 0, 8));
                return l;
            }
        });
        folderList.addListSelectionListener(e -> {
            if (e.getValueIsAdjusting()) return;
            int i = folderList.getSelectedIndex();
            if (i >= 0 && i < folderPaths.size()) ExportFolders.setActive(folderPaths.get(i));
        });
        setupFolderDrop();
        JScrollPane sp = new JScrollPane(folderList);
        sp.setBorder(null);
        sp.setOpaque(false);
        sp.getViewport().setOpaque(false);
        sp.getVerticalScrollBar().setUI(new FlatScrollBarUI());
        card.add(sp, BorderLayout.CENTER);

        JPanel btns = new JPanel(new GridLayout(2, 2, 6, 6));
        btns.setOpaque(false);
        Theme.PillButton add = new Theme.PillButton("Новая папка", Theme.ACCENT_DARK, Color.WHITE, new Theme.EmojiIcon("plus", 14));
        Theme.PillButton ren = new Theme.PillButton("Переименовать", new Color(0x2A3A57), Theme.TEXT);
        Theme.PillButton del = new Theme.PillButton("Удалить", Theme.DANGER_DARK, Color.WHITE, new Theme.EmojiIcon("trash", 14));
        Theme.PillButton open = new Theme.PillButton("Открыть", new Color(0x2A3A57), Theme.TEXT, new Theme.EmojiIcon("openFolder", 14));
        add.addActionListener(e -> newFolder());
        ren.addActionListener(e -> renameFolder());
        del.addActionListener(e -> deleteFolder());
        open.addActionListener(e -> {
            try { Desktop.getDesktop().open(ExportFolders.active().toFile()); } catch (Exception ignored) {}
        });
        btns.add(add);
        btns.add(ren);
        btns.add(del);
        btns.add(open);
        card.add(btns, BorderLayout.SOUTH);
        return card;
    }

    private void setupFolderDrop() {
        folderList.setDropMode(DropMode.ON);
        folderList.setTransferHandler(new TransferHandler() {
            @Override public boolean canImport(TransferSupport s) {
                return s.isDataFlavorSupported(java.awt.datatransfer.DataFlavor.javaFileListFlavor);
            }
            @Override public boolean importData(TransferSupport s) {
                try {
                    if (!canImport(s)) return false;
                    @SuppressWarnings("unchecked")
                    java.util.List<java.io.File> files = (java.util.List<java.io.File>) s.getTransferable()
                            .getTransferData(java.awt.datatransfer.DataFlavor.javaFileListFlavor);
                    JList.DropLocation dl = folderList.getDropLocation();
                    if (dl != null) {
                        int idx = dl.getIndex();
                        if (idx >= 0 && idx < folderPaths.size()) ExportFolders.setActive(folderPaths.get(idx));
                    }
                    Path dest = ExportFolders.active();
                    int n = 0;
                    for (java.io.File f : files) n += copyInto(f.toPath(), dest);
                    reloadFolders();
                    status.setText("Перетащено в «" + dest.getFileName() + "»: объектов " + n);
                    return true;
                } catch (Exception ex) {
                    status.setText("Ошибка перетаскивания: " + ex.getMessage());
                    return false;
                }
            }
        });
    }

    private static int copyInto(Path src, Path destDir) throws Exception {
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

    private void reloadFolders() {
        folderModel.clear();
        folderPaths.clear();
        Path root = ExportFolders.root().toAbsolutePath().normalize();
        List<Path> dirs = new ArrayList<>();
        try (var st = Files.walk(root, 4)) {
            st.filter(Files::isDirectory).sorted(Comparator.comparing(Path::toString)).forEach(dirs::add);
        } catch (Exception ignored) {}
        Path active = ExportFolders.active();
        int sel = 0;
        for (Path p : dirs) {
            if (p.equals(root)) folderModel.addElement("exports (корень)");
            else {
                String rel = root.relativize(p).toString().replace('\\', '/');
                int depth = rel.split("/").length;
                folderModel.addElement("  ".repeat(Math.min(6, depth)) + rel);
            }
            folderPaths.add(p);
            if (p.equals(active)) sel = folderPaths.size() - 1;
        }
        if (sel < folderModel.size()) folderList.setSelectedIndex(sel);
    }

    private void newFolder() {
        String name = Theme.prompt(this, "Новая папка", "Имя папки:", "Новая папка");
        if (name == null || name.isBlank()) return;
        try {
            Path dir = ExportFolders.unique(ExportFolders.active(), name.trim());
            Files.createDirectory(dir);
            ExportFolders.setActive(dir);
            reloadFolders();
            status.setText("Создана папка: " + dir.getFileName());
        } catch (Exception e) {
            Theme.info(this, "Папки сохранения", "Не удалось создать папку: " + e.getMessage());
        }
    }

    private void renameFolder() {
        Path cur = ExportFolders.active();
        if (cur == null || cur.equals(ExportFolders.root())) {
            Theme.info(this, "Папки сохранения", "Корневую папку exports переименовать нельзя.");
            return;
        }
        String name = Theme.prompt(this, "Переименовать папку", "Новое имя:", cur.getFileName().toString());
        if (name == null || name.isBlank()) return;
        try {
            Path dest = cur.resolveSibling(name.trim());
            Files.move(cur, dest);
            ExportFolders.setActive(dest);
            reloadFolders();
            status.setText("Переименовано: " + dest.getFileName());
        } catch (Exception e) {
            Theme.info(this, "Папки сохранения", "Не удалось переименовать: " + e.getMessage());
        }
    }

    private void deleteFolder() {
        Path cur = ExportFolders.active();
        if (cur == null || cur.equals(ExportFolders.root())) {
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
            reloadFolders();
            status.setText("Папка удалена");
        } catch (Exception e) {
            Theme.info(this, "Папки сохранения", "Не удалось удалить: " + e.getMessage());
        }
    }

    private JComponent buildArchives() {
        Theme.RoundedPanel card = new Theme.RoundedPanel(14, new Color(0x141824), Theme.BORDER_SOFT);
        card.setLayout(new BorderLayout(0, 10));
        card.setBorder(new EmptyBorder(14, 16, 14, 16));
        JPanel head = new JPanel(new BorderLayout());
        head.setOpaque(false);
        JLabel title = new JLabel("ZIP-архивы резервных копий");
        title.setFont(Theme.font(Font.BOLD, 13.5f));
        title.setForeground(Theme.TEXT);
        head.add(title, BorderLayout.WEST);
        JLabel path = Theme.plain(archivesDir().toString(), 11f, Theme.MUTED);
        head.add(path, BorderLayout.EAST);
        card.add(head, BorderLayout.NORTH);

        archiveList.setOpaque(false);
        archiveList.setFont(Theme.font(Font.PLAIN, 13f));
        archiveList.setForeground(Theme.TEXT);
        archiveList.setSelectionBackground(Theme.alpha(Theme.ACCENT, 70));
        archiveList.setSelectionForeground(Color.WHITE);
        archiveList.setFixedCellHeight(32);
        archiveList.setCellRenderer(new DefaultListCellRenderer() {
            @Override public Component getListCellRendererComponent(JList<?> list, Object value, int index, boolean sel, boolean focus) {
                JLabel l = (JLabel) super.getListCellRendererComponent(list, value, index, sel, focus);
                l.setOpaque(sel);
                l.setBackground(sel ? Theme.alpha(Theme.ACCENT, 64) : new Color(0, 0, 0, 0));
                l.setForeground(sel ? Theme.lighten(Theme.ACCENT, 0.2) : Theme.TEXT);
                l.setBorder(new EmptyBorder(0, 10, 0, 10));
                return l;
            }
        });
        JScrollPane sp = new JScrollPane(archiveList);
        sp.setBorder(null);
        sp.setOpaque(false);
        sp.getViewport().setOpaque(false);
        sp.getVerticalScrollBar().setUI(new FlatScrollBarUI());
        card.add(sp, BorderLayout.CENTER);

        JPanel south = new JPanel(new BorderLayout(0, 8));
        south.setOpaque(false);
        JPanel btns = new JPanel(new GridLayout(1, 4, 8, 0));
        btns.setOpaque(false);
        Theme.PillButton create = new Theme.PillButton("Создать ZIP-архив", Theme.ACCENT_DARK, Color.WHITE, new Theme.EmojiIcon("archive", 14));
        Theme.PillButton extract = new Theme.PillButton("Распаковать", new Color(0x2A3A57), Theme.TEXT, new Theme.EmojiIcon("openFolder", 14));
        Theme.PillButton del = new Theme.PillButton("Удалить", Theme.DANGER_DARK, Color.WHITE, new Theme.EmojiIcon("trash", 14));
        Theme.PillButton refresh = new Theme.PillButton("Обновить", new Color(0x2A3A57), Theme.TEXT, new Theme.EmojiIcon("refresh", 14));
        create.addActionListener(e -> createArchive());
        extract.addActionListener(e -> extractArchive());
        del.addActionListener(e -> deleteArchive());
        refresh.addActionListener(e -> reloadArchives());
        btns.add(create);
        btns.add(extract);
        btns.add(del);
        btns.add(refresh);
        south.add(btns, BorderLayout.NORTH);
        south.add(status, BorderLayout.SOUTH);
        card.add(south, BorderLayout.SOUTH);
        return card;
    }

    private void reloadArchives() {
        archiveModel.clear();
        archives.clear();
        List<Path> list = new ArrayList<>();
        try (var st = Files.list(archivesDir())) {
            st.filter(Files::isRegularFile).filter(p -> p.getFileName().toString().toLowerCase().endsWith(".zip")).forEach(list::add);
        } catch (Exception ignored) {}
        list.sort(Comparator.comparingLong((Path p) -> {
            try { return Files.getLastModifiedTime(p).toMillis(); } catch (Exception e) { return 0L; }
        }).reversed());
        for (Path p : list) {
            long size = 0;
            try { size = Files.size(p); } catch (Exception ignored) {}
            archiveModel.addElement(p.getFileName() + "  ·  " + human(size));
            archives.add(p);
        }
        if (archives.isEmpty()) archiveModel.addElement("Архивов пока нет — нажмите «Создать ZIP-архив»");
    }

    private static String human(long n) {
        if (n < 1024) return n + " Б";
        if (n < 1024 * 1024) return String.format(java.util.Locale.ROOT, "%.1f КБ", n / 1024.0);
        return String.format(java.util.Locale.ROOT, "%.1f МБ", n / 1048576.0);
    }

    private void createArchive() {
        String stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"));
        Path zip = archivesDir().resolve("pc-care-export-" + stamp + ".zip");
        Path root = ExportFolders.root();
        int[] count = {0};
        try (ZipOutputStream zos = new ZipOutputStream(new FileOutputStream(zip.toFile()), StandardCharsets.UTF_8)) {
            if (Files.isDirectory(root)) {
                try (var st = Files.walk(root)) {
                    for (Path p : st.filter(Files::isRegularFile).sorted().toList()) {
                        String rel = "exports/" + root.relativize(p).toString().replace('\\', '/');
                        zos.putNextEntry(new ZipEntry(rel));
                        Files.copy(p, zos);
                        zos.closeEntry();
                        count[0]++;
                    }
                }
            }
            status.setText("Создан архив: " + zip.getFileName() + " · файлов: " + count[0]);
            reloadArchives();
        } catch (Exception e) {
            status.setText("Ошибка создания архива: " + e.getMessage());
        }
    }

    private void extractArchive() {
        int i = archiveList.getSelectedIndex();
        if (i < 0 || i >= archives.size()) {
            status.setText("Выберите архив в списке");
            return;
        }
        Path zip = archives.get(i);
        String name = zip.getFileName().toString().replaceFirst("(?i)\\.zip$", "");
        Path target = archivesDir().resolve("extracted").resolve(name);
        int[] count = {0};
        try {
            Files.createDirectories(target);
            try (ZipInputStream zis = new ZipInputStream(new FileInputStream(zip.toFile()), StandardCharsets.UTF_8)) {
                ZipEntry e;
                while ((e = zis.getNextEntry()) != null) {
                    Path out = target.resolve(e.getName()).normalize();
                    if (!out.startsWith(target)) continue;
                    if (e.isDirectory()) Files.createDirectories(out);
                    else {
                        Files.createDirectories(out.getParent());
                        Files.copy(zis, out, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                        count[0]++;
                    }
                }
            }
            status.setText("Распаковано файлов: " + count[0] + " → " + target);
            try { Desktop.getDesktop().open(target.toFile()); } catch (Exception ignored) {}
        } catch (Exception e) {
            status.setText("Ошибка распаковки: " + e.getMessage());
        }
    }

    private void deleteArchive() {
        int i = archiveList.getSelectedIndex();
        if (i < 0 || i >= archives.size()) {
            status.setText("Выберите архив в списке");
            return;
        }
        Path zip = archives.get(i);
        if (!Theme.confirm(this, "Удалить архив", "Удалить «" + zip.getFileName() + "»?", "Удалить", true)) return;
        try {
            Files.deleteIfExists(zip);
            status.setText("Архив удалён");
            reloadArchives();
        } catch (Exception e) {
            status.setText("Не удалось удалить: " + e.getMessage());
        }
    }
}
