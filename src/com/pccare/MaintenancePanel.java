package com.pccare;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** Экран обслуживания: SFC, DISM, сброс Store, DNS-кэш, оптимизация диска, корзина. */
@SuppressWarnings("serial")
public final class MaintenancePanel extends Page implements Screen {
    private record Op(String id, String emoji, String title, String desc, String btn, boolean danger, boolean needsAdmin) {}

    private static final List<Op> OPS = List.of(
            new Op("sfc", "🛡", "Проверка системных файлов (SFC)",
                    "Сканирует защищённые системные файлы Windows и по возможности восстанавливает повреждённые — это главный инструмент «ремонта» Windows. Занимает 5–20 минут, нужны права администратора.",
                    "Запустить SFC", false, true),
            new Op("dism", "🧱", "Восстановление образа Windows (DISM)",
                    "Проверяет хранилище компонентов Windows и восстанавливает повреждённые файлы (из Windows Update или локального источника). Занимает 10–30 минут, нужны интернет и права администратора.",
                    "Запустить DISM", false, true),
            new Op("wsreset", "🏪", "Сброс кэша Microsoft Store",
                    "Очищает кэш магазина приложений. Помогает, если Store не открывается или не устанавливает приложения. Окно магазина может открыться автоматически.",
                    "Сбросить Store", false, false),
            new Op("flushdns", "🌐", "Очистка DNS-кэша",
                    "Сбрасывает кэш DNS. Помогает, если сайты не открываются или открываются старые версии страниц. Быстро и безопасно.",
                    "Очистить DNS-кэш", false, false),
            new Op("optimize", "💽", "Оптимизация системного диска C:",
                    "Для жёсткого диска — дефрагментация, для SSD — команда TRIM. Может занять несколько минут, нужны права администратора. Прерывать нежелательно.",
                    "Оптимизировать C:", false, true),
            new Op("recycle", "🗑", "Очистка корзины",
                    "Безвозвратно очищает корзину. Убедитесь, что в ней нет нужных файлов: после очистки восстановить их нельзя.",
                    "Очистить корзину", true, false)
    );

    private final List<Theme.PillButton> buttons = new ArrayList<>();
    private final JLabel status = Theme.plain("", 12.5f, Theme.MUTED);
    private final JTextArea out = Theme.outputArea(16);
    private boolean busy = false;

    public MaintenancePanel() {
        addL(Theme.screenHeader("🛠", "Обслуживание",
                "Ремонт и обслуживание Windows: проверка системных файлов, восстановление образа, сброс Store, DNS-кэш, оптимизация диска."));
        gap(16);
        addL(Theme.tip("Каждая операция запускается только после подтверждения и показывает свой вывод ниже. SFC и DISM работают несколько минут — дождитесь завершения и не закрывайте окно. Отмена и прерывание не предусмотрены самой Windows."));
        gap(16);

        for (Op op : OPS) {
            Theme.RoundedPanel card = new Theme.RoundedPanel(14, Theme.CARD);
            card.setLayout(new BorderLayout(18, 0));
            card.setBorder(new EmptyBorder(14, 18, 14, 18));

            JPanel texts = new JPanel();
            texts.setOpaque(false);
            texts.setLayout(new BoxLayout(texts, BoxLayout.Y_AXIS));
            JLabel title = new JLabel(op.title, new Theme.EmojiIcon(op.emoji, 16), SwingConstants.LEFT);
            title.setFont(Theme.font(Font.BOLD, 15f));
            title.setForeground(Theme.TEXT);
            title.setIconTextGap(10);
            title.setAlignmentX(Component.LEFT_ALIGNMENT);
            JLabel desc = Theme.htmlLabel(op.desc, 620, 12.5f, Theme.MUTED);
            desc.setAlignmentX(Component.LEFT_ALIGNMENT);
            texts.add(title);
            texts.add(Box.createVerticalStrut(4));
            texts.add(desc);
            card.add(texts, BorderLayout.CENTER);

            Theme.PillButton btn = new Theme.PillButton(op.btn, op.danger ? Theme.DANGER_DARK : Theme.ACCENT_DARK, Color.WHITE);
            btn.addActionListener(e -> run(op));
            buttons.add(btn);
            card.add(btn, BorderLayout.EAST);
            Theme.onRightClick(card, me -> showMenu(op, me));

            addL(card);
            gap(12);
        }
        gap(4);
        addL(status);
        gap(8);
        addL(Theme.outputCard(out, 250));
        out.setText("Здесь появится вывод выбранной операции.");
    }

    @Override
    public void onShown() {
        // Экран статичен; вывод сохраняется между открытиями.
    }

    private void run(Op op) {
        if (busy) return;
        if (op.needsAdmin && !Utils.isAdmin()) {
            Theme.info(this, "Нужны права администратора",
                    "Для операции «" + op.title + "» нужны права администратора.<br><br>"
                            + "Закройте программу и запустите run.bat — откроется запрос контроля учётных записей (UAC), нажмите «Да».");
            return;
        }
        String extra = op.id.equals("sfc") || op.id.equals("dism")
                ? "<br><br><b>Операция занимает несколько минут.</b> Дождитесь завершения и не закрывайте окно." : "";
        if (!Theme.confirm(this, op.title, op.desc + extra, "Запустить", op.danger)) return;

        busy = true;
        for (Theme.PillButton b : buttons) b.setEnabled(false);
        status.setText("Выполняется: " + op.title + "…");
        out.setText("> " + op.title + "\nПожалуйста, подождите…\n");
        Theme.async(() -> {
            Windows.OpResult res = Windows.runOp(op.id);
            Path session = Utils.newBackupSession("обслуживание");
            Utils.appendLog(session, op.title + ": " + (res.ok() ? "успешно" : "с ошибками"));
            try {
                Files.writeString(session.resolve("output.txt"),
                        "\n--- " + op.title + " ---\n" + (res.output() == null ? "" : res.output()),
                        StandardCharsets.UTF_8, java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.APPEND);
            } catch (Exception ignored) {}
            final String text = res.output() == null ? "" : res.output().trim();
            final boolean ok = res.ok();
            SwingUtilities.invokeLater(() -> {
                String body = text.isEmpty() ? "(команда не вернула текста)" : text;
                String verdict = ok ? "Операция завершена успешно."
                        : "Операция завершилась с ошибками или не выполнена (возможно, нужны права администратора) — смотрите вывод выше.";
                AppData.history("Обслуживание: " + op.title + " — " + (ok ? "успешно" : "с ошибками"));
                out.setText("> " + op.title + "\n\n" + body + "\n\n" + verdict + "\n\nЛог сохранён: " + session.resolve("output.txt"));
                out.setCaretPosition(0);
                status.setText("Готово: " + op.title + (ok ? " — успешно" : " — с ошибками"));
                busy = false;
                for (Theme.PillButton b : buttons) b.setEnabled(true);
            });
        }, () -> {
            busy = false;
            for (Theme.PillButton b : buttons) b.setEnabled(true);
        });
    }

    /** Контекстное меню карточки обслуживания (правая кнопка мыши). */
    private void showMenu(Op op, java.awt.event.MouseEvent me) {
        JPopupMenu pm = Theme.popup();
        pm.add(Theme.item("Запустить: " + op.title, () -> run(op), !busy));
        pm.add(Theme.menuSeparator());
        pm.add(Theme.item("Копировать название", () -> Theme.copyText(op.title)));
        pm.add(Theme.item("Копировать описание", () -> Theme.copyText(op.desc)));
        pm.show(Theme.invokerOf(me, this), me.getX(), me.getY());
    }
}
