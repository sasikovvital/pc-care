package com.pccare;

import java.awt.Color;
import java.util.Locale;

/**
 * «Всевидящее око PC Care». Раньше это было отдельное плавающее окошко над треем;
 * теперь око рисуется прямо в значке системного трея, поэтому не мешает работе.
 * Класс хранит палитры и определяет цвет/категорию по действию PC Care.
 */
public final class TrayPet {
    private TrayPet() {}

    public static final class Palette {
        public final Color glow;   // основной цвет ореола/лучей
        public final Color bright; // яркие блики и кольцо
        public final Color dark;   // тёмный центр/контраст

        public Palette(Color glow, Color bright, Color dark) {
            this.glow = glow;
            this.bright = bright;
            this.dark = dark;
        }
    }

    /** Категория цвета по тексту действия (причине занятости PC Care). */
    public static String categoryForReason(String reason) {
        String r = reason == null ? "" : reason.toLowerCase(Locale.ROOT);
        if (r.contains("pua") || r.contains("нежелател")) return "pua";
        if (r.contains("откат") || r.contains("удал") || r.contains("очист") || r.contains("след")) return "remove";
        if (r.contains("песочниц") || r.contains("sandbox")) return "sandbox";
        if (r.contains("снимок") || r.contains("snapshot")) return "snapshot";
        if (r.contains("установ") || r.contains("install")) return "install";
        if (r.contains("провер") || r.contains("скан") || r.contains("clamav")
                || r.contains("антивирус") || r.contains("поиск")) return "scan";
        return "generic";
    }

    /** Палитра для категории действия. */
    public static Palette paletteFor(String category) {
        String c = category == null ? "generic" : category;
        switch (c) {
            case "idle":
                // спокойное состояние: красное око «наблюдает»
                return new Palette(new Color(0xE11D48), new Color(0xFF9F43), new Color(0x5A0808));
            case "danger":
                // опасность: очень красное мигающее око
                return new Palette(new Color(0xFF0000), new Color(0xFF6B6B), new Color(0x2B0000));
            case "sandbox":
                // «Всевидящее око» из песочницы — огненно-оранжевое/красное
                return new Palette(new Color(0xFF5A1F), new Color(0xFFD166), new Color(0x7A1400));
            case "install":
                return new Palette(new Color(0x10B981), new Color(0xA7F3D0), new Color(0x064E3B));
            case "scan":
                return new Palette(new Color(0x38BDF8), new Color(0xBAE6FD), new Color(0x0C4A6E));
            case "pua":
                return new Palette(new Color(0xA78BFA), new Color(0xDDD6FE), new Color(0x4C1D95));
            case "remove":
                return new Palette(new Color(0xEF4444), new Color(0xFECACA), new Color(0x7F1D1D));
            case "snapshot":
                return new Palette(new Color(0xF59E0B), new Color(0xFDE68A), new Color(0x78350F));
            case "done":
                return new Palette(new Color(0x34D399), new Color(0xD1FAE5), new Color(0x065F46));
            default:
                return new Palette(new Color(0x38BDF8), new Color(0xBAE6FD), new Color(0x0C4A6E));
        }
    }

    public static Palette paletteForReason(String reason) {
        return paletteFor(categoryForReason(reason));
    }
}
