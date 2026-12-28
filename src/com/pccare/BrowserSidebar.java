package com.pccare;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;

/** Левая колонка браузеров и профилей в стиле CookieVault. */
@SuppressWarnings("serial")
public final class BrowserSidebar extends JPanel {
    public static final class Source {
        public final String browser, profile;
        public int cookies, history, decrypted, locked;
        public Source(String browser, String profile) {
            this.browser = browser == null ? "" : browser;
            this.profile = profile == null ? "" : profile;
        }
        public String key() { return browser + "|" + profile; }
        public String title() { return browser.isBlank() ? "Без браузера" : browser; }
    }

    private final JPanel list = new JPanel();
    private final List<Source> sources = new ArrayList<>();
    private final JLabel withData = new JLabel("0 с данными");
    private Source active;
    private Consumer<Source> listener;
    private Runnable onAddSource;

    public BrowserSidebar() {
        setLayout(new BorderLayout(0, 10));
        setOpaque(false);
        setPreferredSize(new Dimension(268, 560));
        setMinimumSize(new Dimension(230, 300));

        JPanel head = new JPanel();
        head.setOpaque(false);
        head.setLayout(new BoxLayout(head, BoxLayout.Y_AXIS));

        JPanel captions = new JPanel(new BorderLayout());
        captions.setOpaque(false);
        captions.setAlignmentX(Component.LEFT_ALIGNMENT);
        JLabel title = new JLabel("БРАУЗЕРЫ И ПРОФИЛИ");
        title.setFont(Theme.font(Font.BOLD, 10f));
        title.setForeground(Theme.MUTED);
        withData.setFont(Theme.font(Font.PLAIN, 10.5f));
        withData.setForeground(Theme.FAINT);
        captions.add(title, BorderLayout.WEST);
        captions.add(withData, BorderLayout.EAST);
        captions.setMaximumSize(new Dimension(Integer.MAX_VALUE, 18));
        head.add(captions);
        head.add(Box.createVerticalStrut(8));

        head.add(addSourceButton());
        add(head, BorderLayout.NORTH);

        list.setOpaque(false);
        list.setLayout(new BoxLayout(list, BoxLayout.Y_AXIS));
        JScrollPane sp = new JScrollPane(list);
        sp.setBorder(null);
        sp.setOpaque(false);
        sp.getViewport().setOpaque(false);
        sp.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        sp.getVerticalScrollBar().setUI(new FlatScrollBarUI());
        sp.getVerticalScrollBar().setUnitIncrement(18);
        add(sp, BorderLayout.CENTER);

        JLabel hint = Theme.htmlLabel("Перетащите папку профиля или базу в окно, чтобы добавить источник. F5 — перечитать выбранный.", 236, 10.5f, Theme.FAINT);
        hint.setBorder(new EmptyBorder(4, 2, 0, 2));
        add(hint, BorderLayout.SOUTH);

        rebuild();
    }

    public void setListener(Consumer<Source> l) { this.listener = l; }
    public void setOnAddSource(Runnable r) { this.onAddSource = r; }
    public Source active() { return active; }

    private JComponent addSourceButton() {
        JComponent b = new JComponent() {
            private boolean hover;
            {
                setPreferredSize(new Dimension(250, 34));
                setMaximumSize(new Dimension(Integer.MAX_VALUE, 34));
                setAlignmentX(Component.LEFT_ALIGNMENT);
                setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
                setToolTipText("Пересканировать браузеры и профили на этом компьютере");
                addMouseListener(new MouseAdapter() {
                    @Override public void mouseEntered(MouseEvent e) { hover = true; repaint(); }
                    @Override public void mouseExited(MouseEvent e) { hover = false; repaint(); }
                    @Override public void mouseClicked(MouseEvent e) {
                        if (SwingUtilities.isLeftMouseButton(e) && onAddSource != null) onAddSource.run();
                    }
                });
            }
            @Override protected void paintComponent(Graphics g) {
                Graphics2D g2 = Theme.prep(g);
                int w = getWidth(), h = getHeight();
                Theme.fillRound(g2, 0, 0, w, h, 10, hover ? Theme.SURFACE_3 : Theme.SURFACE_2);
                Theme.drawRound(g2, 0.5, 0.5, w - 1, h - 1, 9.5, Theme.BORDER_SOFT, 1f);
                g2.setFont(Theme.font(Font.BOLD, 12.5f));
                FontMetrics fm = g2.getFontMetrics();
                String t = "+  Добавить источник";
                int tw = fm.stringWidth(t);
                g2.setColor(hover ? Theme.TEXT : Theme.TEXT_2);
                g2.drawString(t, (w - tw) / 2, (h + fm.getAscent() - fm.getDescent()) / 2);
                g2.dispose();
            }
        };
        b.setOpaque(false);
        return b;
    }

    public void clearSelection() {
        active = null;
        rebuild();
        notifyListener();
    }

    private void notifyListener() {
        if (listener != null) {
            try { listener.accept(active); } catch (Throwable ignored) {}
        }
    }

    public void setData(List<BrowserCookies.Cookie> cookies, List<BrowserCookies.HistoryItem> history) {
        LinkedHashMap<String, Source> map = new LinkedHashMap<>();
        if (cookies != null) {
            for (BrowserCookies.Cookie c : cookies) {
                String key = safe(c.browser) + "|" + safe(c.profile);
                Source s = map.computeIfAbsent(key, k -> new Source(c.browser, c.profile));
                s.cookies++;
                if (c.decrypted) s.decrypted++;
                else if (c.encrypted) s.locked++;
            }
        }
        if (history != null) {
            for (BrowserCookies.HistoryItem h : history) {
                String key = safe(h.browser) + "|" + safe(h.profile);
                Source s = map.computeIfAbsent(key, k -> new Source(h.browser, h.profile));
                s.history++;
            }
        }
        sources.clear();
        sources.addAll(map.values());
        sources.sort((a, b) -> {
            int d = a.browser.compareToIgnoreCase(b.browser);
            return d != 0 ? d : a.profile.compareToIgnoreCase(b.profile);
        });
        if (active != null) {
            Source found = null;
            for (Source s : sources) if (s.key().equals(active.key())) { found = s; break; }
            active = found;
        }
        int data = 0;
        for (Source s : sources) if (s.cookies + s.history > 0) data++;
        withData.setText(data + " с данными");
        rebuild();
    }

    private static String safe(String s) { return s == null ? "" : s; }

    /** Разделитель разрядов пробелом: 2910 → «2 910». */
    public static String num(int n) {
        String s = String.valueOf(Math.abs(n));
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            if (i > 0 && (s.length() - i) % 3 == 0) b.append(' ');
            b.append(s.charAt(i));
        }
        return (n < 0 ? "-" : "") + b;
    }

    private void select(Source s) {
        active = (s != null && active != null && active.key().equals(s.key())) ? null : s;
        rebuild();
        notifyListener();
    }

    private void rebuild() {
        list.removeAll();
        for (Source s : sources) {
            list.add(item(s));
            list.add(Box.createVerticalStrut(8));
        }
        if (sources.isEmpty()) {
            JLabel empty = new JLabel("<html>Нажмите «Добавить источник»,<br>чтобы прочитать браузеры.</html>");
            empty.setFont(Theme.font(Font.PLAIN, 11.5f));
            empty.setForeground(Theme.MUTED);
            empty.setBorder(new EmptyBorder(10, 4, 10, 4));
            empty.setAlignmentX(Component.LEFT_ALIGNMENT);
            list.add(empty);
        }
        list.revalidate();
        list.repaint();
    }

    private Color brandColor(String browser) {
        String b = browser == null ? "" : browser.toLowerCase(Locale.ROOT);
        if (b.contains("yandex") || b.contains("яндекс")) return new Color(0xD9483E);
        if (b.contains("edge")) return new Color(0x1597A8);
        if (b.contains("chrome")) return new Color(0x4478E6);
        if (b.contains("firefox")) return new Color(0xD9741E);
        if (b.contains("opera")) return new Color(0xD63A3A);
        if (b.contains("brave")) return new Color(0xE05B2B);
        if (b.contains("vivaldi")) return new Color(0xC94F4F);
        if (b.contains("chromium")) return new Color(0x4A8CF7);
        return Theme.ACCENT;
    }

    private static String brandLetter(String browser) {
        String b = browser == null ? "" : browser.toLowerCase(Locale.ROOT);
        if (b.contains("yandex") || b.contains("яндекс")) return "Я";
        if (b.contains("edge")) return "M";
        if (b.contains("chrome")) return "G";
        if (b.contains("firefox")) return "M";
        if (b.contains("opera")) return "O";
        if (b.contains("brave")) return "B";
        if (b.contains("vivaldi")) return "V";
        if (b.contains("chromium")) return "C";
        String t = browser == null ? "" : browser.trim();
        return t.isEmpty() ? "?" : t.substring(0, 1).toUpperCase(Locale.ROOT);
    }

    private JComponent item(Source s) {
        boolean sel = active != null && active.key().equals(s.key());
        Color brand = brandColor(s.browser);
        Theme.RoundedPanel card = new Theme.RoundedPanel(12,
                sel ? Theme.mix(Theme.CARD, brand, 0.14) : Theme.CARD,
                sel ? Theme.alpha(brand, 200) : Theme.BORDER_SOFT);
        card.setLayout(new BorderLayout(10, 0));
        card.setBorder(new EmptyBorder(10, 10, 10, 10));
        card.setAlignmentX(Component.LEFT_ALIGNMENT);
        card.setMaximumSize(new Dimension(Integer.MAX_VALUE, 74));
        card.setPreferredSize(new Dimension(250, 70));

        // Буквенный значок браузера
        JComponent avatar = new JComponent() {
            { setPreferredSize(new Dimension(34, 34)); setOpaque(false); }
            @Override protected void paintComponent(Graphics g) {
                Graphics2D g2 = Theme.prep(g);
                Theme.fillRound(g2, 0, 0, 34, 34, 10, brand);
                g2.setFont(Theme.font(Font.BOLD, 15f));
                g2.setColor(Color.WHITE);
                String l = brandLetter(s.browser);
                FontMetrics fm = g2.getFontMetrics();
                g2.drawString(l, (34 - fm.stringWidth(l)) / 2, (34 + fm.getAscent() - fm.getDescent()) / 2);
                g2.dispose();
            }
        };
        JPanel west = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        west.setOpaque(false);
        west.add(avatar);
        card.add(west, BorderLayout.WEST);

        JPanel texts = new JPanel();
        texts.setOpaque(false);
        texts.setLayout(new BoxLayout(texts, BoxLayout.Y_AXIS));
        JLabel t = new JLabel(s.title());
        t.setFont(Theme.font(Font.BOLD, 13f));
        t.setForeground(sel ? Theme.TEXT : Theme.TEXT);
        JLabel b = new JLabel(s.profile.isBlank() ? "профиль по умолчанию" : s.profile);
        b.setFont(Theme.font(Font.PLAIN, 11f));
        b.setForeground(Theme.MUTED);
        JLabel status;
        if (s.locked > 0) {
            status = new JLabel(num(s.locked) + " куков зашифрованы App-Bound",
                    new SaveFolderPanel.IconView("lock", 11, Theme.WARN), SwingConstants.LEFT);
            status.setIconTextGap(4);
            status.setForeground(Theme.WARN);
        } else if (s.decrypted > 0) {
            status = new JLabel("расшифровано: " + num(s.decrypted));
            status.setForeground(Theme.SUCCESS);
        } else {
            status = new JLabel("нажмите, чтобы прочитать");
            status.setForeground(Theme.FAINT);
        }
        status.setFont(Theme.font(Font.PLAIN, 10.5f));
        t.setAlignmentX(Component.LEFT_ALIGNMENT);
        b.setAlignmentX(Component.LEFT_ALIGNMENT);
        status.setAlignmentX(Component.LEFT_ALIGNMENT);
        texts.add(t);
        texts.add(Box.createVerticalStrut(1));
        texts.add(b);
        texts.add(Box.createVerticalStrut(1));
        texts.add(status);
        card.add(texts, BorderLayout.CENTER);

        JLabel counts = new JLabel(sel ? num(s.cookies) + " / " + num(s.history) : "···");
        counts.setFont(Theme.font(sel ? Font.BOLD : Font.BOLD, 11f));
        counts.setForeground(sel ? Theme.TEXT_2 : Theme.FAINT);
        counts.setVerticalAlignment(SwingConstants.TOP);
        counts.setBorder(new EmptyBorder(2, 0, 0, 0));
        card.add(counts, BorderLayout.EAST);

        card.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        card.setToolTipText(s.title() + (s.profile.isBlank() ? "" : " — " + s.profile)
                + " · cookies: " + num(s.cookies) + ", истории: " + num(s.history)
                + (s.locked > 0 ? ", зашифровано App-Bound: " + num(s.locked) : "")
                + (sel ? ". Клик — снять выбор (все браузеры)." : ". Клик — выбрать источник."));
        MouseAdapter ma = new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent e) {
                if (SwingUtilities.isLeftMouseButton(e)) select(s);
            }
        };
        card.addMouseListener(ma);
        for (Component ch : card.getComponents()) addMouseListenerDeep(ch, ma);
        return card;
    }

    private static void addMouseListenerDeep(Component c, MouseAdapter ma) {
        c.addMouseListener(ma);
        if (c instanceof Container ct) for (Component ch : ct.getComponents()) addMouseListenerDeep(ch, ma);
    }
}
