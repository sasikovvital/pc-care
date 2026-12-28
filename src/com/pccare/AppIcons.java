package com.pccare;

import javax.imageio.ImageIO;
import javax.swing.ImageIcon;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Иконки программ и процессов для интерфейса.
 * Извлекаются через .NET (System.Drawing) из exe/ярлыков/ico и из логотипов Store-приложений,
 * кэшируются на диске в data\icons (портативно) и в памяти. Если иконки нет — рисуется цветная
 * иконка-буква по названию программы, чтобы строки всё равно различались.
 */
public final class AppIcons {
    private AppIcons() {}

    private static final Map<String, byte[]> MEM = new ConcurrentHashMap<>();
    private static final Map<String, ImageIcon> SCALED = new ConcurrentHashMap<>();
    private static final byte[] NONE = new byte[0];

    private static final Color[] PALETTE = {
            new Color(0x10B981), new Color(0x3B82F6), new Color(0x8B5CF6), new Color(0xF59E0B), new Color(0xEC4899),
            new Color(0x06B6D4), new Color(0x6366F1), new Color(0xEF4444), new Color(0x14B8A6), new Color(0xA855F7),
            new Color(0x0EA5E9), new Color(0x84CC16)
    };

    private static final String PS_ICONS = """
            Add-Type -AssemblyName System.Drawing
            $icx = @'
            using System;
            using System.Drawing;
            using System.Runtime.InteropServices;
            public static class PcCareIconExtract {
                [DllImport("user32.dll", CharSet=CharSet.Unicode)]
                static extern uint PrivateExtractIcons(string lpszFile, int nIconIndex, int cxIcon, int cyIcon,
                    IntPtr[] phicon, uint[] piconid, uint nIcons, uint flags);
                [DllImport("user32.dll")]
                static extern bool DestroyIcon(IntPtr hIcon);
                public static Bitmap Extract(string path, int size) {
                    IntPtr[] h = new IntPtr[1];
                    uint[] id = new uint[1];
                    uint n = PrivateExtractIcons(path, 0, size, size, h, id, 1, 0);
                    if (n == 0 || h[0] == IntPtr.Zero) return null;
                    try {
                        using (Icon ic = Icon.FromHandle(h[0])) return ic.ToBitmap();
                    } finally { DestroyIcon(h[0]); }
                }
            }
            '@
            try { Add-Type -TypeDefinition $icx -ReferencedAssemblies System.Drawing } catch {}
            try { $list = Get-Content -LiteralPath %s -Encoding UTF8 } catch { $list = @() }
            foreach ($raw in $list) {
              if ([string]::IsNullOrWhiteSpace($raw)) { continue }
              $p = $raw.Trim()
              try {
                if (-not (Test-Path -LiteralPath $p)) { continue }
                $bmp = $null
                if ($p.ToLower().EndsWith('.ico')) {
                  try { $ico = New-Object System.Drawing.Icon($p); if ($ico) { $bmp = $ico.ToBitmap() } } catch {}
                } else {
                  foreach ($sz in @(256, 128, 64, 48, 32)) {
                    try {
                      $b = [PcCareIconExtract]::Extract($p, $sz)
                      if ($null -ne $b) { $bmp = $b; break }
                    } catch {}
                  }
                }
                if ($null -eq $bmp) { continue }
                $ms = New-Object System.IO.MemoryStream
                $bmp.Save($ms, [System.Drawing.Imaging.ImageFormat]::Png)
                $b64 = [Convert]::ToBase64String($ms.ToArray())
                Write-Output ($b64 + "`t" + $p)
              } catch {}
            }
            """;

    private static final String PS_APPX_ICONS = """
            try { $list = Get-Content -LiteralPath %s -Encoding UTF8 } catch { $list = @() }
            foreach ($raw in $list) {
              if ([string]::IsNullOrWhiteSpace($raw)) { continue }
              $parts = $raw -split "`t", 2
              if ($parts.Count -lt 2) { continue }
              $full = $parts[0].Trim(); $loc = $parts[1].Trim()
              try {
                $man = Join-Path $loc 'AppXManifest.xml'
                if (-not (Test-Path -LiteralPath $man)) { continue }
                [xml]$x = Get-Content -LiteralPath $man -Encoding UTF8
                $appsEl = @($x.Package.Applications.Application)
                $logo = $null
                foreach ($a in $appsEl) {
                  if ($null -eq $a) { continue }
                  $ve = $a.VisualElements
                  if ($null -ne $ve) {
                    if ($ve.Square44x44Logo) { $logo = [string]$ve.Square44x44Logo; break }
                    if ($ve.Square150x150Logo) { $logo = [string]$ve.Square150x150Logo; break }
                    if ($ve.Logo) { $logo = [string]$ve.Logo; break }
                  }
                }
                if (-not $logo) { continue }
                $cand = Join-Path $loc $logo
                $file = $null
                if (Test-Path -LiteralPath $cand) { $file = $cand }
                else {
                  $dir = Split-Path -Parent $cand
                  $base = [System.IO.Path]::GetFileNameWithoutExtension($cand)
                  $ext = [System.IO.Path]::GetExtension($cand)
                  if (Test-Path -LiteralPath $dir) {
                    $f = Get-ChildItem -LiteralPath $dir -Filter ($base + '*') -ErrorAction SilentlyContinue | Where-Object { $_.Name -like ('*' + $ext) } | Select-Object -First 1
                    if ($f) { $file = $f.FullName }
                  }
                }
                if (-not $file) { continue }
                $bytes = [System.IO.File]::ReadAllBytes($file)
                $b64 = [Convert]::ToBase64String($bytes)
                Write-Output ($b64 + "`t" + $full)
              } catch {}
            }
            """;

    /** Убирает кавычки и суффикс индекса иконки: "C:\a\app.exe",0 → C:\a\app.exe. */
    public static String cleanPath(String s) {
        if (s == null) return "";
        String r = s.trim();
        if (r.length() > 1 && r.startsWith("\"") && r.endsWith("\"")) r = r.substring(1, r.length() - 1);
        int comma = r.lastIndexOf(',');
        if (comma > 0) {
            String tail = r.substring(comma + 1).trim();
            if (tail.matches("-?\\d+")) r = r.substring(0, comma);
        }
        r = r.trim();
        if (r.length() > 1 && r.startsWith("\"") && r.endsWith("\"")) r = r.substring(1, r.length() - 1);
        return r.trim();
    }

    /** Версия формата кэша иконок: при смене способа извлечения старые файлы игнорируются. */
    private static final String KEY_VERSION = "v2|";

    public static String keyFor(String path) {
        return KEY_VERSION + cleanPath(path).replace('/', '\\').toLowerCase(Locale.ROOT);
    }

    private static Path iconsDir() {
        Path p = AppData.dataDir().resolve("icons");
        try { Files.createDirectories(p); } catch (Exception ignored) {}
        return p;
    }

    private static String sha1(String s) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-1");
            byte[] d = md.digest(s.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : d) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (Exception e) {
            return Integer.toHexString(s.hashCode());
        }
    }

    private static byte[] readDisk(String key) {
        Path f = iconsDir().resolve(sha1(key) + ".png");
        if (!Files.exists(f)) return null;
        try { return Files.readAllBytes(f); } catch (Exception e) { return null; }
    }

    private static void writeDisk(String key, byte[] bytes) {
        try { Files.write(iconsDir().resolve(sha1(key) + ".png"), bytes); } catch (Exception ignored) {}
    }

    private static ImageIcon toIcon(byte[] png, String cacheKey, int size) {
        if (png == null || png.length == 0) return null;
        String k = cacheKey + "|" + size;
        ImageIcon cached = SCALED.get(k);
        if (cached != null) return cached;
        try {
            BufferedImage src = ImageIO.read(new ByteArrayInputStream(png));
            if (src == null) return null;
            BufferedImage dst = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
            Graphics2D g = dst.createGraphics();
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            double scale = Math.min((double) size / src.getWidth(), (double) size / src.getHeight());
            int w = Math.max(1, (int) Math.round(src.getWidth() * scale));
            int h = Math.max(1, (int) Math.round(src.getHeight() * scale));
            if (src.getWidth() >= size * 2) {
                // поэтапное уменьшение для крупных иконок — ровнее края
                BufferedImage cur = src;
                int cw = src.getWidth(), ch = src.getHeight();
                while (cw / 2 >= w) {
                    cw /= 2; ch /= 2;
                    BufferedImage half = new BufferedImage(cw, ch, BufferedImage.TYPE_INT_ARGB);
                    Graphics2D hg = half.createGraphics();
                    hg.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
                    hg.drawImage(cur, 0, 0, cw, ch, null);
                    hg.dispose();
                    cur = half;
                }
                g.drawImage(cur, (size - w) / 2, (size - h) / 2, w, h, null);
            } else {
                g.drawImage(src, (size - w) / 2, (size - h) / 2, w, h, null);
            }
            g.dispose();
            ImageIcon ic = new ImageIcon(dst);
            SCALED.put(k, ic);
            return ic;
        } catch (Exception e) {
            return null;
        }
    }

    /** Запасная иконка: цветной скруглённый квадрат с первой буквой названия. */
    public static ImageIcon letterIcon(String name, int size) {
        String n = name == null ? "" : name;
        String k = "letter|" + n + "|" + size;
        ImageIcon cached = SCALED.get(k);
        if (cached != null) return cached;
        BufferedImage img = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        Color c = PALETTE[Math.floorMod(n.toLowerCase(Locale.ROOT).hashCode(), PALETTE.length)];
        g.setPaint(new GradientPaint(0, 0, c.brighter(), 0, size, c.darker()));
        int arc = Math.max(4, size / 4);
        g.fillRoundRect(0, 0, size, size, arc, arc);
        String letter = firstLetter(n);
        g.setColor(Color.WHITE);
        g.setFont(new Font("Segoe UI", Font.BOLD, Math.round(size * 0.56f)));
        FontMetrics fm = g.getFontMetrics();
        int tx = Math.round((size - fm.stringWidth(letter)) / 2f);
        int ty = Math.round((size - fm.getHeight()) / 2f + fm.getAscent());
        g.drawString(letter, tx, ty);
        g.dispose();
        ImageIcon ic = new ImageIcon(img);
        SCALED.put(k, ic);
        return ic;
    }

    private static String firstLetter(String s) {
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (Character.isLetterOrDigit(ch)) return String.valueOf(Character.toUpperCase(ch));
        }
        return "?";
    }

    /** Загружает (в фоне!) иконки для списка путей к exe/ярлыкам/ico/png. */
    public static void preloadExe(Collection<String> sources) {
        List<String> need = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (String s : sources) {
            String p = cleanPath(s);
            if (p.isEmpty()) continue;
            String key = keyFor(p);
            if (!seen.add(key)) continue;
            if (MEM.containsKey(key)) continue;
            byte[] disk = readDisk(key);
            if (disk != null) {
                MEM.put(key, disk);
                continue;
            }
            need.add(p);
        }
        if (need.isEmpty()) return;
        List<String> forPs = new ArrayList<>();
        for (String p : need) {
            String low = p.toLowerCase(Locale.ROOT);
            if (low.endsWith(".png") || low.endsWith(".jpg") || low.endsWith(".jpeg") || low.endsWith(".bmp")) {
                String key = keyFor(p);
                try {
                    byte[] b = Files.readAllBytes(Path.of(p));
                    MEM.put(key, b);
                    writeDisk(key, b);
                } catch (Exception e) {
                    MEM.put(key, NONE);
                    writeDisk(key, NONE);
                }
            } else {
                forPs.add(p);
            }
        }
        if (forPs.isEmpty()) return;
        Path list = null;
        try {
            list = AppData.tempDir().resolve("iconpaths-" + System.nanoTime() + ".txt");
            Files.writeString(list, String.join("\n", forPs), StandardCharsets.UTF_8);
            Utils.Proc r = Utils.ps(PS_ICONS.formatted(Utils.psq(list.toString())), 90);
            Set<String> got = new HashSet<>();
            for (String line : Utils.lines(r.out())) {
                int tab = line.indexOf('\t');
                if (tab <= 0) continue;
                String b64 = line.substring(0, tab).trim();
                String path = line.substring(tab + 1).trim();
                try {
                    byte[] png = Base64.getDecoder().decode(b64);
                    if (png.length == 0) continue;
                    String key = keyFor(path);
                    MEM.put(key, png);
                    writeDisk(key, png);
                    got.add(key);
                } catch (Exception ignored) {}
            }
            for (String p : forPs) {
                String key = keyFor(p);
                if (!got.contains(key) && !MEM.containsKey(key)) {
                    MEM.put(key, NONE);
                    writeDisk(key, NONE);
                }
            }
        } catch (Exception e) {
            for (String p : forPs) MEM.putIfAbsent(keyFor(p), NONE);
        } finally {
            if (list != null) {
                try { Files.deleteIfExists(list); } catch (Exception ignored) {}
            }
        }
    }

    /** Иконка по пути к exe/ярлыку; если не найдена — иконка-буква. Вызывать после preloadExe. */
    public static ImageIcon get(String sourcePath, int size, String fallbackName) {
        String p = cleanPath(sourcePath);
        if (!p.isEmpty()) {
            String key = keyFor(p);
            byte[] b = MEM.get(key);
            if (b == null) {
                b = readDisk(key);
                if (b != null) MEM.put(key, b);
            }
            if (b != null && b.length > 0) {
                ImageIcon ic = toIcon(b, key, size);
                if (ic != null) return ic;
            }
        }
        return letterIcon(fallbackName, size);
    }

    /** Загружает (в фоне!) логотипы Store-приложений из их манифестов. */
    public static void preloadAppx(Collection<Windows.Appx> apps) {
        List<String> lines = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (Windows.Appx a : apps) {
            String key = "appx|" + a.fullName;
            if (!seen.add(key)) continue;
            if (MEM.containsKey(key)) continue;
            byte[] disk = readDisk(key);
            if (disk != null) {
                MEM.put(key, disk);
                continue;
            }
            if (a.installLocation == null || a.installLocation.isBlank()) {
                MEM.put(key, NONE);
                writeDisk(key, NONE);
                continue;
            }
            lines.add(a.fullName + "\t" + a.installLocation.replace("\t", " "));
        }
        if (lines.isEmpty()) return;
        Path list = null;
        try {
            list = AppData.tempDir().resolve("appxicons-" + System.nanoTime() + ".txt");
            Files.writeString(list, String.join("\n", lines), StandardCharsets.UTF_8);
            Utils.Proc r = Utils.ps(PS_APPX_ICONS.formatted(Utils.psq(list.toString())), 90);
            Set<String> got = new HashSet<>();
            for (String line : Utils.lines(r.out())) {
                int tab = line.indexOf('\t');
                if (tab <= 0) continue;
                String b64 = line.substring(0, tab).trim();
                String full = line.substring(tab + 1).trim();
                try {
                    byte[] png = Base64.getDecoder().decode(b64);
                    if (png.length == 0) continue;
                    String key = "appx|" + full;
                    MEM.put(key, png);
                    writeDisk(key, png);
                    got.add(key);
                } catch (Exception ignored) {}
            }
            for (String l : lines) {
                String full = l.split("\t", 2)[0];
                String key = "appx|" + full;
                if (!got.contains(key) && !MEM.containsKey(key)) {
                    MEM.put(key, NONE);
                    writeDisk(key, NONE);
                }
            }
        } catch (Exception e) {
            for (String l : lines) MEM.putIfAbsent("appx|" + l.split("\t", 2)[0], NONE);
        } finally {
            if (list != null) {
                try { Files.deleteIfExists(list); } catch (Exception ignored) {}
            }
        }
    }

    /** Иконка Store-приложения; если логотип не найден — иконка-буква. Вызывать после preloadAppx. */
    public static ImageIcon getAppx(Windows.Appx a, int size) {
        String key = "appx|" + a.fullName;
        byte[] b = MEM.get(key);
        if (b == null) {
            b = readDisk(key);
            if (b != null) MEM.put(key, b);
        }
        if (b != null && b.length > 0) {
            ImageIcon ic = toIcon(b, key, size);
            if (ic != null) return ic;
        }
        return letterIcon(a.name, size);
    }
}
