package com.pccare;

import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

/** Установленные программы: список, деинсталляция, поиск и очистка следов. */
public final class WinSoftware {
    private WinSoftware() {}

    public static final class Program {
        public final String name, publisher, version, installLocation, uninstallString, quietUninstallString, regPath;
        public final long sizeKb;
        public final String displayIcon;
        public final String comments, installDate, urlInfo, fileDescription;

        public Program(String name, String publisher, String version, String installLocation,
                       String uninstallString, String quietUninstallString, long sizeKb, String regPath,
                       String displayIcon, String comments, String installDate, String urlInfo, String fileDescription) {
            this.name = name;
            this.publisher = publisher;
            this.version = version;
            this.installLocation = installLocation;
            this.uninstallString = uninstallString;
            this.quietUninstallString = quietUninstallString;
            this.sizeKb = sizeKb;
            this.regPath = regPath;
            this.displayIcon = displayIcon == null ? "" : displayIcon;
            this.comments = comments == null ? "" : comments;
            this.installDate = installDate == null ? "" : installDate;
            this.urlInfo = urlInfo == null ? "" : urlInfo;
            this.fileDescription = fileDescription == null ? "" : fileDescription;
        }
    }

    /** Найденный след удалённой программы: папка, файл или ключ реестра. */
    public static final class Trace {
        public final String kind;   // folder | file | registry
        public final String path;
        public final String note;
        public final boolean strong; // true — явный след (отмечен заранее), false — совпадение по названию

        public Trace(String kind, String path, String note, boolean strong) {
            this.kind = kind;
            this.path = path;
            this.note = note;
            this.strong = strong;
        }
    }

    /** Короткие понятные описания «для чего программа» для распространённых приложений. */
    private static final String[][] PURPOSES = {
            {"git", "Git — система управления версиями: сохраняет историю изменений кода и синхронизирует проекты с GitHub/GitLab."},
            {"java(tm)", "Java (JDK/JRE) — среда выполнения и разработки программ на Java. Нужна для запуска Java-приложений (например, игр и программ вроде PC Care)."},
            {"java ", "Java — среда выполнения Java-программ."},
            {"jdk", "JDK — набор разработчика Java (компилятор javac, запуск Java-программ)."},
            {"python", "Python — язык программирования и среда выполнения Python-скриптов и программ."},
            {"node.js", "Node.js — среда выполнения JavaScript вне браузера (нужна для веб-разработки и многих инструментов)."},
            {".net runtime", "Microsoft .NET Runtime — библиотека, необходимая для запуска программ, написанных для .NET."},
            {".net sdk", "Microsoft .NET SDK — средства разработки и сборки программ для .NET."},
            {"visual c++", "Visual C++ Redistributable — системные библиотеки C++, которые нужны многим программам и играм."},
            {"directx", "DirectX — компоненты для работы графики и звука в играх и мультимедиа."},
            {"microsoft edge", "Microsoft Edge — браузер для просмотра сайтов."},
            {"google chrome", "Google Chrome — браузер для просмотра сайтов."},
            {"yandex", "Яндекс.Браузер / сервисы Яндекса — браузер и сопутствующие программы."},
            {"firefox", "Mozilla Firefox — браузер для просмотра сайтов."},
            {"winrar", "WinRAR — архиватор: создаёт и распаковывает архивы RAR, ZIP и другие."},
            {"7-zip", "7-Zip — бесплатный архиватор для создания и распаковки архивов."},
            {"office", "Microsoft Office — пакет программ для работы с документами, таблицами и презентациями (Word, Excel, PowerPoint)."},
            {"steam", "Steam — магазин и клиент для установки и запуска компьютерных игр."},
            {"discord", "Discord — программа для голосовой, видео- и текстовой связи (чаты, игровые сообщества)."},
            {"telegram", "Telegram — мессенджер для переписки и звонков."},
            {"vlc", "VLC media player — проигрыватель видео и аудио почти любых форматов."},
            {"obs", "OBS Studio — программа для записи экрана и потоковых трансляций."},
            {"visual studio code", "Visual Studio Code — редактор кода для разработки программ."},
            {"notepad++", "Notepad++ — текстовый редактор для кода и заметок."},
            {"zoom", "Zoom — программа для видеоконференций и онлайн-встреч."},
            {"anydesk", "AnyDesk — программа удалённого доступа к рабочему столу."},
            {"teamviewer", "TeamViewer — программа удалённого доступа и поддержки."},
            {"kaspersky", "Kaspersky — антивирусная защита компьютера."},
            {"dr.web", "Dr.Web — антивирусная защита компьютера."},
            {"adobe", "Adobe — программы для работы с PDF, фото и видео (Acrobat, Photoshop и др.)."},
            {"utorrent", "µTorrent — клиент для загрузки файлов через торрент-сети."},
            {"qbittorrent", "qBittorrent — клиент для загрузки файлов через торрент-сети."},
            {"koda", "Koda Desktop — приложение (установлено отдельно; подробности см. на сайте разработчика)."},
            {"max", "MAX — мессенджер (Communication Platform LLC)."},
            {"microsoft visual studio", "Visual Studio — среда разработки программ от Microsoft."},
            {"windows sdk", "Windows SDK — средства разработки для Windows."},
            {"powertoys", "Microsoft PowerToys — набор полезных утилит для Windows."},
            {"libreoffice", "LibreOffice — офисный пакет для документов, таблиц и презентаций."}
    };

    /** Понятное описание «для чего программа». Всегда возвращает текст. */
    public static String purposeOf(Program p) {
        String ln = p.name.toLowerCase(Locale.ROOT);
        for (String[] e : PURPOSES) if (ln.contains(e[0])) return e[1];
        if (p.comments != null && !p.comments.isBlank() && !p.comments.equalsIgnoreCase(p.name)) {
            return "Описание от разработчика: " + p.comments;
        }
        if (p.fileDescription != null && !p.fileDescription.isBlank() && !p.fileDescription.equalsIgnoreCase(p.name)) {
            return p.fileDescription + (p.publisher.isEmpty() ? "." : " (издатель: " + p.publisher + ").");
        }
        return "Разработчик не указал описание назначения. "
                + (p.publisher.isEmpty() ? "" : "Издатель: " + p.publisher + ". ")
                + "Чтобы узнать, что это за программа, откройте папку установки или сайт издателя.";
    }

    private static final String PS_PROGRAMS = """
            $keys = @('HKCU:\\Software\\Microsoft\\Windows\\CurrentVersion\\Uninstall','HKLM:\\Software\\Microsoft\\Windows\\CurrentVersion\\Uninstall','HKLM:\\Software\\WOW6432Node\\Microsoft\\Windows\\CurrentVersion\\Uninstall')
            foreach ($k in $keys) {
              try {
                if (Test-Path $k) {
                  Get-ChildItem -Path $k -ErrorAction SilentlyContinue | ForEach-Object {
                    try {
                      $p = Get-ItemProperty -Path $_.PSPath -ErrorAction Stop
                      $disp = [string]$p.DisplayName
                      if (-not [string]::IsNullOrWhiteSpace($disp)) {
                        $un = [string]$p.UninstallString
                        $qun = [string]$p.QuietUninstallString
                        $loc = [string]$p.InstallLocation
                        $ver = [string]$p.DisplayVersion
                        $sz = 0
                        try { $sz = [int64]$p.EstimatedSize } catch {}
                        $sc = 0
                        try { $sc = [int]$p.SystemComponent } catch {}
                        $pk = ([string]$p.ParentKeyName) -replace "`t", " "
                        $di = ([string]$p.DisplayIcon) -replace "`t", " "
                        $reg = $_.PSPath
                        $reg = $reg -replace '^Microsoft\\.PowerShell\\.Core\\\\Registry::', ''
                        $reg = $reg -replace '^HKEY_CURRENT_USER', 'HKCU'
                        $reg = $reg -replace '^HKEY_LOCAL_MACHINE', 'HKLM'
                        $disp = $disp -replace "`t", " "
                        $loc = $loc -replace "`t", " "
                        $un = $un -replace "`t", " "
                        $qun = $qun -replace "`t", " "
                        $pub = ([string]$p.Publisher) -replace "`t", " "
                        $ver = $ver -replace "`t", " "
                        $cm = ([string]$p.Comments) -replace "`t", " "
                        $id = ([string]$p.InstallDate) -replace "`t", " "
                        $url = ([string]$p.URLInfoAbout) -replace "`t", " "
                        $fd = ''
                        try {
                          $exe = $di.Trim('"')
                          $ci = $exe.IndexOf(',')
                          if ($ci -gt 0) { $exe = $exe.Substring(0, $ci) }
                          if ($exe -ne '' -and (Test-Path -LiteralPath $exe)) {
                            $vi = [System.Diagnostics.FileVersionInfo]::GetVersionInfo($exe)
                            $fd = ([string]$vi.FileDescription) -replace "`t", " "
                          }
                        } catch {}
                        Write-Output ("U`t" + $disp + "`t" + $pub + "`t" + $ver + "`t" + $loc + "`t" + $un + "`t" + $qun + "`t" + $sz + "`t" + $reg + "`t" + $sc + "`t" + $pk + "`t" + $di + "`t" + $cm + "`t" + $id + "`t" + $url + "`t" + $fd)
                      }
                    } catch {}
                  }
                }
              } catch {}
            }
            """;

    public static List<Program> listPrograms() {
        Map<String, Program> map = new LinkedHashMap<>();
        Utils.Proc p = Utils.ps(PS_PROGRAMS, 90);
        for (String line : Utils.lines(p.out())) {
            if (!line.startsWith("U\t")) continue;
            String[] f = Utils.tabs(line, 16);
            String name = f[1].trim();
            if (name.isEmpty()) continue;
            String low = name.toLowerCase(Locale.ROOT);
            if (low.matches("^kb\\d+.*") || low.startsWith("security update") || low.startsWith("update for") || low.startsWith("hotfix")) continue;
            String reg = f[8].trim();
            if (reg.isEmpty()) continue;
            // скрытые компоненты MSI и записи-обновления (как в «Программах и компонентах» Windows) не показываем
            if ("1".equals(f[9].trim()) || !f[10].trim().isEmpty()) continue;
            long sz = 0;
            try { sz = Long.parseLong(f[7].trim()); } catch (Exception ignored) {}
            String loc = f[4].trim().replace("\"", "").trim();
            map.putIfAbsent(reg.toLowerCase(Locale.ROOT),
                    new Program(name, f[2].trim(), f[3].trim(), loc, f[5].trim(), f[6].trim(), sz, reg, f[11].trim(),
                            f[12].trim(), f[13].trim(), f[14].trim(), f[15].trim()));
        }
        List<Program> list = new ArrayList<>(map.values());
        list.sort((a, b) -> a.name.compareToIgnoreCase(b.name));
        return list;
    }

    /**
     * Находит программы по конкретным ключам Uninstall через reg.exe — без PowerShell.
     * Используется при откате, когда антивирус блокирует запуск powershell.exe.
     */
    public static List<Program> programsByUninstallKeys(List<String> regPaths) {
        List<Program> res = new ArrayList<>();
        if (regPaths == null) return res;
        Set<String> seen = new HashSet<>();
        for (String raw : regPaths) {
            if (raw == null || raw.isBlank()) continue;
            String regPath = raw.trim();
            if (!seen.add(regPath.toLowerCase(Locale.ROOT))) continue;
            Program p = programFromUninstallKey(regPath);
            if (p != null) res.add(p);
        }
        return res;
    }

    private static Program programFromUninstallKey(String regPath) {
        Utils.Proc r = Utils.run(List.of("reg.exe", "query", regPath), 15, Utils.OEM);
        if (!r.ok()) return null;
        String name = "", publisher = "", version = "", loc = "", uninstall = "", quiet = "";
        for (String line : Utils.lines(r.out())) {
            int pos = line.indexOf("REG_");
            if (pos < 0) continue;
            String valueName = line.substring(0, pos).trim();
            int q = pos;
            while (q < line.length() && !Character.isWhitespace(line.charAt(q))) q++;
            String data = line.substring(q).trim();
            if (valueName.equalsIgnoreCase("DisplayName")) name = data;
            else if (valueName.equalsIgnoreCase("Publisher")) publisher = data;
            else if (valueName.equalsIgnoreCase("DisplayVersion")) version = data;
            else if (valueName.equalsIgnoreCase("InstallLocation")) loc = data;
            else if (valueName.equalsIgnoreCase("UninstallString")) uninstall = data;
            else if (valueName.equalsIgnoreCase("QuietUninstallString")) quiet = data;
        }
        if (name.isBlank()) return null;
        loc = loc.replace("\"", "").trim();
        return new Program(name, publisher, version, loc, uninstall, quiet, 0, regPath,
                "", "", "", "", "");
    }

    /** Разбивает командную строку на аргументы с учётом кавычек. */
    public static List<String> splitCommand(String command) {
        List<String> out = new ArrayList<>();
        if (command == null) return out;
        StringBuilder cur = new StringBuilder();
        boolean inQ = false;
        for (int i = 0; i < command.length(); i++) {
            char ch = command.charAt(i);
            if (ch == '"') { inQ = !inQ; continue; }
            if (Character.isWhitespace(ch) && !inQ) {
                if (cur.length() > 0) { out.add(cur.toString()); cur.setLength(0); }
            } else {
                cur.append(ch);
            }
        }
        if (cur.length() > 0) out.add(cur.toString());
        return out;
    }

    /** Команда удаления программы (для MSI — msiexec /x {GUID}). null — деинсталлятора нет. */
    public static List<String> uninstallCommand(Program p) {
        String s = p.uninstallString == null ? "" : p.uninstallString.trim();
        if (s.isEmpty() && p.quietUninstallString != null) s = p.quietUninstallString.trim();
        if (s.isEmpty()) return null;
        String low = s.toLowerCase(Locale.ROOT);
        if (low.contains("msiexec")) {
            int b = s.indexOf('{');
            int e = b >= 0 ? s.indexOf('}', b) : -1;
            if (b >= 0 && e > b) return List.of("msiexec.exe", "/x", s.substring(b, e + 1));
        }
        List<String> parts = splitCommand(s);
        return parts.isEmpty() ? null : parts;
    }

    /**
     * Команда удаления программы без участия пользователя (тихий режим):
     * MSI — msiexec /x {GUID} /qn /norestart; QuietUninstallString — как указано;
     * Inno Setup (unins*.exe) — /VERYSILENT /SUPPRESSMSGBOXES /NORESTART /SP-; NSIS (uninst*.exe) — /S.
     * Если тихий режим неизвестен — обычная команда деинсталлятора (может открыть окно).
     */
    public static List<String> silentUninstallCommand(Program p) {
        String q = p.quietUninstallString == null ? "" : p.quietUninstallString.trim();
        if (!q.isEmpty()) {
            String ql = q.toLowerCase(Locale.ROOT);
            List<String> c = splitCommand(q);
            if (c.isEmpty()) return null;
            if (ql.contains("msiexec")) {
                boolean hasQuiet = false;
                for (String a : c) if (a.equalsIgnoreCase("/qn") || a.equalsIgnoreCase("/quiet") || a.equalsIgnoreCase("/q")) hasQuiet = true;
                if (!hasQuiet) { c.add("/qn"); c.add("/norestart"); }
            }
            return c;
        }
        String s = p.uninstallString == null ? "" : p.uninstallString.trim();
        if (s.isEmpty()) return null;
        String low = s.toLowerCase(Locale.ROOT);
        if (low.contains("msiexec")) {
            int b = s.indexOf('{');
            int e = b >= 0 ? s.indexOf('}', b) : -1;
            if (b >= 0 && e > b) return List.of("msiexec.exe", "/x", s.substring(b, e + 1), "/qn", "/norestart");
        }
        List<String> parts = splitCommand(s);
        if (parts.isEmpty()) return null;
        String exe = parts.get(0).toLowerCase(Locale.ROOT);
        String base = exe.contains("\\") ? exe.substring(exe.lastIndexOf('\\') + 1) : exe;
        if (base.matches("unins\\d+\\.exe")) {
            parts.add("/VERYSILENT"); parts.add("/SUPPRESSMSGBOXES"); parts.add("/NORESTART"); parts.add("/SP-");
        } else if (base.startsWith("uninst")) {
            parts.add("/S");
        }
        return parts;
    }

    /**
     * Пакетное удаление одной программы без участия: тихий деинсталлятор (или обычный, если тихий неизвестен),
     * ожидание завершения, затем автоматическая чистка явных следов (папки установки и данных, ярлыки, ключи реестра
     * с экспортом в .reg). Совпадения по названию (weak) не трогаются и перечисляются в отчёте.
     */
    public static String uninstallSilently(Program p, Path session) {
        return uninstallSilently(p, session, null);
    }

    /** То же с сообщениями о ходе: запуск деинсталлятора, ожидание, чистка следов. */
    public static String uninstallSilently(Program p, Path session, ProgressSink sink) {
        StringBuilder log = new StringBuilder();
        log.append("=== ").append(p.name).append(" ===\n");
        List<String> cmd = silentUninstallCommand(p);
        if (cmd != null && !cmd.isEmpty()) {
            String cmdLine = String.join(" ", cmd);
            log.append("Запуск: ").append(cmdLine).append("\n");
            if (sink != null) sink.info("Запуск деинсталлятора: " + cmdLine);
            Utils.Proc r = Utils.run(cmd, 1800, Utils.OEM);
            if (sink != null) sink.detail("Деинсталлятор отработал — проверяю, удалена ли программа из реестра…");
            boolean gone;
            long deadline = System.currentTimeMillis() + 75_000L;
            long waitStart = System.currentTimeMillis();
            gone = !regKeyExists(p.regPath);
            int lastSec = -1;
            while (!gone && System.currentTimeMillis() < deadline) {
                if (sink != null) {
                    int sec = (int) ((System.currentTimeMillis() - waitStart) / 1000);
                    if (sec != lastSec) { lastSec = sec; sink.detail("Ожидание завершения удаления… " + sec + " с"); }
                }
                try { Thread.sleep(2000); } catch (InterruptedException e) { break; }
                gone = !regKeyExists(p.regPath);
            }
            if (gone) {
                log.append("[OK] Деинсталлятор завершил удаление.\n");
                if (sink != null) sink.info("[OK] Деинсталлятор завершил удаление.");
            } else {
                log.append("[ВНИМАНИЕ] Удаление не подтверждено: запись о программе осталась в реестре. ")
                        .append("Возможно, нужны права администратора или деинсталлятор не поддерживает тихий режим.\n");
                if (r.code() != 0) log.append("Код выхода деинсталлятора: ").append(r.code()).append("\n");
                if (sink != null) sink.info("Удаление не подтверждено: запись программы ещё в реестре.");
            }
        } else {
            log.append("[НЕТ ДЕИНСТАЛЛЯТОРА] Штатная команда удаления не найдена — чистим только следы.\n");
            if (sink != null) sink.info("Деинсталлятор не найден — очищаю следы программы.");
        }
        if (sink != null) sink.detail("Поиск оставшихся папок, ярлыков и ключей реестра: " + p.name);
        List<Trace> traces = findTraces(p);
        List<Trace> auto = new ArrayList<>();
        int weak = 0;
        for (Trace t : traces) {
            if (t.strong) auto.add(t); else weak++;
        }
        if (auto.isEmpty()) {
            log.append("Явных следов после удаления не найдено.\n");
            if (sink != null) sink.info("Явных следов после удаления не найдено.");
        } else {
            log.append("Автоматическая чистка следов: ").append(auto.size()).append("\n");
            if (sink != null) sink.info("Очистка найденных следов: " + auto.size());
            log.append(cleanTraces(auto, session, sink));
        }
        if (weak > 0) {
            log.append("Совпадений по названию не тронуто: ").append(weak)
                    .append(" (это могут быть данные других программ; при необходимости удалите вручную через «Удалить программу…»).\n");
        }
        log.append("\n");
        return log.toString();
    }

    /** Путь к файлу, из которого можно взять иконку программы (DisplayIcon → деинсталлятор → первый exe в папке). */
    public static String iconSource(Program p) {
        String d = AppIcons.cleanPath(p.displayIcon);
        if (!d.isEmpty()) {
            try { if (Files.exists(Path.of(d))) return d; } catch (Exception ignored) {}
        }
        List<String> cmd = uninstallCommand(p);
        if (cmd != null && !cmd.isEmpty()) {
            String exe = cmd.get(0);
            if (exe.toLowerCase(Locale.ROOT).endsWith(".exe")) {
                try { if (Files.isRegularFile(Path.of(exe))) return exe; } catch (Exception ignored) {}
            }
        }
        if (p.installLocation != null && !p.installLocation.isBlank()) {
            try {
                Path dir = Path.of(p.installLocation.trim());
                if (Files.isDirectory(dir)) {
                    try (DirectoryStream<Path> ds = Files.newDirectoryStream(dir, "*.exe")) {
                        for (Path f : ds) return f.toString();
                    }
                }
            } catch (Exception ignored) {}
        }
        return null;
    }

    public static boolean regKeyExists(String regPath) {
        Utils.Proc r = Utils.ps("if (Test-Path " + Utils.psq(Utils.psPath(regPath)) + ") { Write-Output 'YES' } else { Write-Output 'NO' }", 20);
        return r.out().trim().equals("YES");
    }

    /** Рекурсивно удаляет папку/файл. Возвращает число удалённых объектов. */
    public static int deleteTree(Path root) {
        int n = 0;
        try (Stream<Path> s = Files.walk(root)) {
            List<Path> list = s.sorted(Comparator.reverseOrder()).toList();
            for (Path p : list) {
                try { Files.deleteIfExists(p); n++; } catch (Exception ignored) {}
            }
        } catch (Exception ignored) {}
        return n;
    }

    // ---------------------------------------------------------------- следы

    private static final Set<String> STOP = Set.of(
            "microsoft", "windows", "corporation", "corp", "inc", "ltd", "llc", "gmbh", "the", "and", "for", "with",
            "pro", "free", "plus", "version", "edition", "professional", "home", "standard", "bit", "x64", "x86",
            "x32", "32", "64", "soft", "software", "app", "apps", "desktop", "of", "ru", "com", "net", "org");

    private static final Set<String> RESERVED_DIRS = Set.of(
            "microsoft", "windows", "packages", "temp", "programs", "commonfiles", "applicationdata", "internetexplorer",
            "connecteddevicesplatform", "comms", "publishers", "crashdumps", "elevateddiagnostics", "pca", "history",
            "local", "locallow", "roaming", "desktop", "documents", "downloads");

    private static final Set<String> RESERVED_REG = Set.of(
            "microsoft", "windows", "policies", "classes", "clients", "registeredapplications", "wow6432node",
            "internetexplorer", "explorer", "schemes");

    static String norm(String s) {
        if (s == null) return "";
        StringBuilder sb = new StringBuilder();
        String l = s.toLowerCase(Locale.ROOT);
        for (int i = 0; i < l.length(); i++) {
            char c = l.charAt(i);
            if (Character.isLetterOrDigit(c)) sb.append(c);
        }
        return sb.toString();
    }

    static List<String> words(String s) {
        List<String> res = new ArrayList<>();
        if (s == null) return res;
        for (String w : s.toLowerCase(Locale.ROOT).split("[^\\p{L}\\p{N}]+")) {
            if (!w.isEmpty()) res.add(w);
        }
        return res;
    }

    private static final String PS_SOFTWARE_KEYS = """
            $roots = @('HKCU:\\Software','HKLM:\\Software','HKLM:\\Software\\WOW6432Node')
            foreach ($r in $roots) {
              try {
                Get-ChildItem -Path $r -ErrorAction SilentlyContinue | ForEach-Object {
                  $n = $_.PSChildName
                  $hv = $r.Substring(0,4)
                  Write-Output ("K`t" + $hv + "`t" + $r.Substring(6) + "\\" + $n + "`t" + $n)
                }
              } catch {}
            }
            """;

    /** Ищет оставшиеся после удаления программы папки, ярлыки и ключи реестра. */
    public static List<Trace> findTraces(Program p) {
        List<Trace> res = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        String nd = norm(p.name);
        Set<String> tokens = new LinkedHashSet<>();
        for (String w : words(p.name)) if (w.length() >= 4 && !STOP.contains(w)) tokens.add(w);
        for (String w : words(p.publisher)) if (w.length() >= 4 && !STOP.contains(w)) tokens.add(w);
        tokens.remove(nd);

        // 1. папка установки
        if (p.installLocation != null && !p.installLocation.isBlank()) {
            try {
                Path loc = Path.of(p.installLocation.trim());
                if (Files.exists(loc)) {
                    String s = loc.toString();
                    if (seen.add(norm(s))) {
                        res.add(new Trace("folder", s, "Папка установки программы осталась после удаления. Будет удалена безвозвратно.", true));
                    }
                }
            } catch (Exception ignored) {}
        }

        // 2. данные в AppData / ProgramData
        String local = Windows.env("LOCALAPPDATA", "");
        String appdata = Windows.env("APPDATA", "");
        String programdata = Windows.env("ProgramData", "");
        List<Path> roots = new ArrayList<>();
        if (!local.isEmpty()) {
            roots.add(Path.of(local));
            Path pr = Path.of(local, "Programs");
            if (Files.isDirectory(pr)) roots.add(pr);
        }
        if (!appdata.isEmpty()) roots.add(Path.of(appdata));
        if (!programdata.isEmpty()) roots.add(Path.of(programdata));
        for (Path root : roots) {
            if (!Files.isDirectory(root)) continue;
            try (DirectoryStream<Path> ds = Files.newDirectoryStream(root)) {
                for (Path d : ds) {
                    if (!Files.isDirectory(d)) continue;
                    String n = norm(d.getFileName().toString());
                    if (RESERVED_DIRS.contains(n)) continue;
                    boolean exact = !nd.isEmpty() && n.equals(nd);
                    if (!exact && !tokens.contains(n)) continue;
                    String s = d.toString();
                    if (seen.add(norm(s))) {
                        res.add(new Trace("folder", s,
                                exact ? "Папка с данными программы — похоже на остатки (проверьте перед удалением)."
                                      : "Возможная папка с данными программы (совпало название). Проверьте, прежде чем удалять.",
                                exact));
                    }
                }
            } catch (Exception ignored) {}
        }

        // 3. ярлыки в меню «Пуск» и на рабочем столе; папки — только верхнего уровня меню «Пуск».
        //    Папки на рабочем столе НЕ трогаем: там могут быть пользовательские папки с такими же именами
        //    (например, папка проекта «.git» при удалении программы Git).
        List<Path> menuRoots = new ArrayList<>();
        if (!appdata.isEmpty()) menuRoots.add(Path.of(appdata, "Microsoft", "Windows", "Start Menu", "Programs"));
        if (!programdata.isEmpty()) menuRoots.add(Path.of(programdata, "Microsoft", "Windows", "Start Menu", "Programs"));
        for (Path root : menuRoots) {
            if (!Files.isDirectory(root)) continue;
            try (DirectoryStream<Path> ds = Files.newDirectoryStream(root)) {
                for (Path d : ds) {
                    if (!Files.isDirectory(d)) continue;
                    if (!nd.isEmpty() && norm(d.getFileName().toString()).equals(nd) && seen.add(norm(d.toString()))) {
                        res.add(new Trace("folder", d.toString(), "Папка программы в меню «Пуск» осталась после удаления.", true));
                    }
                }
            } catch (Exception ignored) {}
        }
        for (Path root : menuRoots) {
            if (!Files.isDirectory(root)) continue;
            try (Stream<Path> s = Files.walk(root, 3)) {
                for (Path f : s.toList()) {
                    if (!Files.isRegularFile(f)) continue;
                    String fn = f.getFileName().toString().toLowerCase(Locale.ROOT);
                    if (!fn.endsWith(".lnk") && !fn.endsWith(".url")) continue;
                    addShortcutTrace(res, seen, f, nd, tokens);
                }
            } catch (Exception ignored) {}
        }
        List<Path> desktopRoots = new ArrayList<>();
        desktopRoots.add(Path.of(Windows.env("PUBLIC", "C:\\Users\\Public"), "Desktop"));
        desktopRoots.add(Path.of(System.getProperty("user.home"), "Desktop"));
        for (Path root : desktopRoots) {
            if (!Files.isDirectory(root)) continue;
            try (DirectoryStream<Path> ds = Files.newDirectoryStream(root)) {
                for (Path f : ds) {
                    if (!Files.isRegularFile(f)) continue;
                    String fn = f.getFileName().toString().toLowerCase(Locale.ROOT);
                    if (!fn.endsWith(".lnk") && !fn.endsWith(".url")) continue;
                    addShortcutTrace(res, seen, f, nd, tokens);
                }
            } catch (Exception ignored) {}
        }

        // 4. ключи реестра Software\<имя>
        Utils.Proc r = Utils.ps(PS_SOFTWARE_KEYS, 40);
        for (String line : Utils.lines(r.out())) {
            if (!line.startsWith("K\t")) continue;
            String[] f = Utils.tabs(line, 4);
            String hive = f[1].trim(), sub = f[2].trim(), keyName = f[3].trim();
            String n = norm(keyName);
            if (RESERVED_REG.contains(n)) continue;
            boolean ok = (!nd.isEmpty() && n.equals(nd)) || tokens.contains(n);
            if (!ok) continue;
            String reg = hive + "\\" + sub;
            if (seen.add("reg:" + norm(reg))) {
                res.add(new Trace("registry", reg, "Возможный ключ реестра программы (совпало название). Перед удалением экспортируется в .reg.", false));
            }
        }

        // 5. оставшиеся записи «Программы и компоненты» с тем же названием
        for (Program q : listPrograms()) {
            if (q.name.equalsIgnoreCase(p.name) && !q.regPath.equalsIgnoreCase(p.regPath)) {
                if (seen.add("reg:" + norm(q.regPath))) {
                    res.add(new Trace("registry", q.regPath, "Оставшаяся запись «Программа и компоненты» с тем же названием.", true));
                }
            }
        }
        return res;
    }

    private static void addShortcutTrace(List<Trace> res, Set<String> seen, Path f, String nd, Set<String> tokens) {
        String fn = f.getFileName().toString();
        String base = fn.substring(0, fn.lastIndexOf('.'));
        boolean exact = !nd.isEmpty() && norm(base).equals(nd);
        if (!exact && !tokens.contains(norm(base))) return;
        if (seen.add(norm(f.toString()))) {
            res.add(new Trace("file", f.toString(),
                    exact ? "Ярлык программы остался после удаления." : "Возможен лишний ярлык программы — проверьте.",
                    exact));
        }
    }

    /** Удаляет выбранные следы. Ключи реестра перед удалением экспортируются в .reg в папку сессии. */
    public static String cleanTraces(List<Trace> chosen, Path session) {
        return cleanTraces(chosen, session, null);
    }

    /** То же с сообщениями о ходе: что именно удаляется сейчас. */
    public static String cleanTraces(List<Trace> chosen, Path session, ProgressSink sink) {
        StringBuilder log = new StringBuilder();
        for (int i = 0; i < chosen.size(); i++) {
            Trace t = chosen.get(i);
            String kind = "folder".equals(t.kind) ? "папка" : "file".equals(t.kind) ? "файл" : "ключ реестра";
            if (sink != null) sink.step(i + 1, chosen.size(), "Удаляется " + kind + ": " + t.path);
            try {
                if ("folder".equals(t.kind)) {
                    Path dir = Path.of(t.path);
                    if (!Files.exists(dir)) {
                        log.append("[НЕТ] ").append(t.path).append(" — уже отсутствует\n");
                        continue;
                    }
                    UnlockDelete.Result dr = UnlockDelete.deleteTree(dir, sink, log);
                    if (dr.handledAll()) {
                        log.append("[OK] Папка удалена (").append(dr.deleted).append(" объектов): ").append(t.path).append("\n");
                        if (dr.hasDeferred()) {
                            log.append("[ОЖИДАЕТ ПЕРЕЗАГРУЗКИ] ").append(dr.deferred())
                                    .append(" объектов папки будут удалены после перезагрузки: ").append(t.path).append("\n");
                        }
                        AppData.history("Удалена папка-след: " + t.path);
                    } else {
                        log.append("[ОШИБКА] Папка: ").append(t.path).append(" — удалено ").append(dr.deleted)
                                .append(", не удалось ").append(dr.failed).append(" объектов\n");
                    }
                } else if ("file".equals(t.kind)) {
                    Path f = Path.of(t.path);
                    if (!Files.exists(f)) {
                        log.append("[НЕТ] ").append(t.path).append(" — уже отсутствует\n");
                        continue;
                    }
                    UnlockDelete.Result dr = UnlockDelete.deleteFile(f, sink, log);
                    if (dr.deleted > 0) {
                        log.append("[OK] Файл удалён: ").append(t.path).append("\n");
                        AppData.history("Удалён файл-след: " + t.path);
                    } else if (dr.hasDeferred()) {
                        log.append("[ОЖИДАЕТ ПЕРЕЗАГРУЗКИ] Файл ").append(t.path)
                                .append(" — будет удалён после перезагрузки\n");
                        AppData.history("Удаление файла после перезагрузки: " + t.path);
                    } else if (dr.failed > 0) {
                        log.append("[ОШИБКА] Файл: ").append(t.path).append(" — не удалось удалить (занят или нет прав)\n");
                    } else {
                        log.append("[НЕТ] ").append(t.path).append(" — уже отсутствует\n");
                    }
                } else if ("registry".equals(t.kind)) {
                    Path bak = session.resolve("trace-reg-" + sanitize(t.path) + "-"
                            + Integer.toHexString((int) (System.nanoTime() & 0xffffff)) + ".reg");
                    Utils.Proc ex = Utils.run(List.of("reg.exe", "export", t.path, bak.toString(), "/y"), 20);
                    if (!ex.ok() || !Files.exists(bak)) {
                        log.append("[ОШИБКА] Резервная копия ключа не создана — ключ не тронут: ").append(t.path).append("\n");
                        continue;
                    }
                    Utils.Proc del = Utils.ps("try { Remove-Item -Path " + Utils.psq(Utils.psPath(t.path))
                            + " -Recurse -Force -ErrorAction Stop; Write-Output 'OK' } catch { Write-Output ('ERR: ' + $_.Exception.Message) }", 30);
                    String o = del.out().trim();
                    if (o.startsWith("OK")) {
                        log.append("[OK] Ключ реестра удалён: ").append(t.path).append("\n");
                        AppData.history("Удалён ключ реестра (след): " + t.path);
                    } else {
                        log.append("[ОШИБКА] ").append(t.path).append(" — ").append(o).append("\n");
                    }
                }
            } catch (Exception e) {
                log.append("[ОШИБКА] ").append(t.path).append(" — ").append(e.getMessage()).append("\n");
            }
        }
        return log.toString();
    }

    private static String sanitize(String s) {
        if (s == null) return "trace";
        String r = s.replaceAll("[^a-zA-Zа-яА-Я0-9 _-]", "_").trim();
        if (r.length() > 40) r = r.substring(0, 40);
        return r.isEmpty() ? "trace" : r;
    }

    static Map<String, String> mapOf(String k, String v) {
        Map<String, String> m = new HashMap<>();
        m.put(k, v);
        return m;
    }
}
