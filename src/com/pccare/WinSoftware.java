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
        public final String kind;   // folder | file | registry | regvalue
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
        InstallWatcher.beginUninstall();
        try {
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
                long deadline = System.currentTimeMillis() + 30_000L;
                long waitStart = System.currentTimeMillis();
                gone = !regKeyExists(p.regPath);
                int lastSec = -1;
                while (!gone && System.currentTimeMillis() < deadline) {
                    if (sink != null) {
                        int sec = (int) ((System.currentTimeMillis() - waitStart) / 1000);
                        if (sec != lastSec) { lastSec = sec; sink.detail("Ожидание завершения удаления… " + sec + " с"); }
                    }
                    try { Thread.sleep(500); } catch (InterruptedException e) { break; }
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
        } finally {
            InstallWatcher.endUninstall();
        }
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
        if (regPath == null || regPath.isBlank()) return false;
        String p = regPath.trim();
        if (p.startsWith("HKEY_")) p = p.substring(5);           // HKEY_CURRENT_USER → CURRENT_USER
        if (p.startsWith("CURRENT_USER")) p = "HKCU" + p.substring("CURRENT_USER".length());
        else if (p.startsWith("LOCAL_MACHINE")) p = "HKLM" + p.substring("LOCAL_MACHINE".length());
        else if (p.startsWith("CLASSES_ROOT")) p = "HKCR" + p.substring("CLASSES_ROOT".length());
        else if (p.startsWith("USERS")) p = "HKU" + p.substring("USERS".length());
        else if (p.startsWith("CURRENT_CONFIG")) p = "HKCC" + p.substring("CURRENT_CONFIG".length());
        // reg.exe отвечает за 15–25 мс (PowerShell — около 750 мс на каждый вызов).
        Utils.Proc r = Utils.run(List.of("reg.exe", "query", p), 10, Utils.OEM);
        if (r.code() == 0) return true;
        if (r.code() == 1) return false;                          // ключ не найден
        Utils.Proc ps = Utils.ps("if (Test-Path " + Utils.psq(Utils.psPath(regPath)) + ") { Write-Output 'YES' } else { Write-Output 'NO' }", 20);
        return ps.out().trim().equals("YES");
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

    /** Сколько объектов (файлов и папок) осталось внутри папки. */
    private static int countTree(Path root) {
        if (root == null || !Files.exists(root)) return 0;
        try (Stream<Path> s = Files.walk(root)) {
            return (int) s.count();
        } catch (Exception e) {
            return 1;
        }
    }

    // ---------------------------------------------------------------- следы

    private static final Set<String> STOP = Set.of(
            "microsoft", "windows", "corporation", "corp", "inc", "ltd", "llc", "gmbh", "the", "and", "for", "with",
            "pro", "free", "plus", "version", "edition", "professional", "home", "standard", "bit", "x64", "x86",
            "x32", "32", "64", "soft", "software", "app", "apps", "desktop", "of", "ru", "com", "net", "org");

    private static final Set<String> RESERVED_DIRS = Set.of(
            "microsoft", "windows", "packages", "temp", "programs", "commonfiles", "applicationdata", "internetexplorer",
            "connecteddevicesplatform", "comms", "publishers", "crashdumps", "elevateddiagnostics", "pca", "history",
            "local", "locallow", "roaming", "desktop", "documents", "downloads",
            "windowsapps", "dotnet", "referenceassemblies", "modifiablewindowsapps", "winsxs", "system32", "syswow64",
            "programfiles", "programfilesx86", "programw6432", "windowsdefender", "windowsnt", "windowsmail");

    private static final Set<String> RESERVED_REG = Set.of(
            "microsoft", "windows", "policies", "classes", "clients", "registeredapplications", "wow6432node",
            "internetexplorer", "explorer", "schemes");

    /** Слова, которые не считаются отличительным именем программы (слишком общие). */
    private static final Set<String> GENERIC_WORDS = Set.of(
            "media", "player", "community", "personal", "classic", "lite", "mini", "full", "viewer", "reader",
            "editor", "manager", "client", "browser", "suite", "tools", "tool", "utility", "utilities", "cleaner",
            "installer", "uninstaller", "launcher", "helper", "sync", "cloud", "online", "web", "update", "updater",
            "studio", "games", "game", "center", "centre", "photo", "music", "video", "mail", "email", "file",
            "files", "pdf");

    /** Типовые каталоги установки и служебные части пути — не считаются именем программы. */
    private static final Set<String> GENERIC_PATH_PARTS = Set.of(
            "programfiles", "programfilesx86", "programw6432", "commonfiles", "application", "applications", "app",
            "apps", "bin", "binaries", "current", "version", "versions", "latest", "x64", "x86", "win64", "win32",
            "client", "desktop", "core", "lib", "libs", "runtime", "data", "resources", "support", "user", "users",
            "local", "roaming", "programdata", "windows", "system32", "syswow64", "drive", "community",
            "professional", "enterprise", "standard", "edition", "preview", "insiders", "beta", "stable", "launcher");

    /** Служебные папки в профиле пользователя (с точкой), которые нельзя считать следом программы. */
    private static final Set<String> PROTECTED_PROFILE_DIRS = Set.of(
            "git", "ssh", "gnupg", "config", "cache", "local", "npm", "nuget", "gradle", "m2", "vscode",
            "android", "docker", "aws", "azure", "kube", "dotnet", "vs", "idea", "terraform", "pki",
            "rustup", "cargo", "nvm", "yarn", "pnpmstore", "expo", "ollama", "gemini", "claude", "cursor",
            "vim", "emacs", "bashhistory", "wslconfig", "pythonhistory", "nodereplhistory", "lesshst",
            "appdata", "scoop", "chocolatey", "volta", "pyenv", "pypirc");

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
        String fullNd = norm(p.name);
        String baseName = baseProgramName(p.name);
        String baseNd = norm(baseName);
        // «TortoiseGit 2.19.3 (64 bit)» → основное имя «tortoisegit»: папки и ключи TortoiseGit — явные следы.
        String nd = baseNd.length() >= 3 ? baseNd : fullNd;
        boolean versionStripped = !nd.equals(fullNd);
        Set<String> tokens = new LinkedHashSet<>();
        for (String w : words(p.name)) if (w.length() >= 4 && !STOP.contains(w) && !GENERIC_WORDS.contains(w)) tokens.add(w);
        for (String w : words(p.publisher)) if (w.length() >= 4 && !STOP.contains(w) && !GENERIC_WORDS.contains(w)) tokens.add(w);
        tokens.remove(nd);
        tokens.remove(fullNd);

        // Явные имена (strong): базовое имя программы + имена из пути установки и значка
        // (например, VideoLAN\VLC → vlc, Python\Python312 → python312, chrome.exe → chrome).
        Set<String> strongKeys = new LinkedHashSet<>();
        if (!nd.isEmpty()) strongKeys.add(nd);
        strongKeys.addAll(installAliases(p.installLocation));
        strongKeys.addAll(iconAliases(p.displayIcon));
        // Для многословных имён без версии добавляем отличительное последнее слово
        // («Google Chrome» → chrome, «Visual Studio Code» → code); для имён с версией так не делаем,
        // чтобы не задеть другие версии (Python, Java).
        if (!versionStripped) {
            List<String> core = new ArrayList<>();
            for (String w : words(p.name)) {
                if (w.length() >= 4 && !STOP.contains(w) && !GENERIC_WORDS.contains(w) && !core.contains(w)) core.add(w);
            }
            if (core.size() > 1) strongKeys.add(core.get(core.size() - 1));
        }
        strongKeys.remove("");

        // 1. папка установки
        if (p.installLocation != null && !p.installLocation.isBlank()) {
            try {
                Path loc = Path.of(cleanPath(p.installLocation));
                if (Files.exists(loc)) {
                    String s = loc.toString();
                    if (seen.add(norm(s))) {
                        res.add(new Trace("folder", s, "Папка установки программы осталась после удаления. Будет удалена безвозвратно.", true));
                    }
                }
            } catch (Exception ignored) {}
        }

        // 2. данные в AppData / ProgramData / Program Files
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
        String pf = Windows.env("ProgramFiles", "");
        if (!pf.isEmpty() && Files.isDirectory(Path.of(pf))) roots.add(Path.of(pf));
        String pf86 = Windows.env("ProgramFiles(x86)", "");
        if (!pf86.isEmpty() && Files.isDirectory(Path.of(pf86))) roots.add(Path.of(pf86));
        String profile = Windows.env("USERPROFILE", "");
        if (!profile.isEmpty()) {
            Path ll = Path.of(profile, "AppData", "LocalLow");
            if (Files.isDirectory(ll)) roots.add(ll);
        }
        for (Path root : roots) {
            if (!Files.isDirectory(root)) continue;
            try (DirectoryStream<Path> ds = Files.newDirectoryStream(root)) {
                for (Path d : ds) {
                    if (!Files.isDirectory(d)) continue;
                    String n = norm(d.getFileName().toString());
                    if (n.isEmpty() || RESERVED_DIRS.contains(n)) continue;
                    boolean strongName = strongKeyMatch(n, strongKeys, !versionStripped)
                            || reverseDomainStrong(d.getFileName().toString(), strongKeys, !versionStripped);
                    // Папка-контейнер версий (например, Programs\Python с подпапками Python311, Python312)
                    // не удаляется целиком — чистим только конкретную версию.
                    boolean container = false;
                    if (strongName && versionStripped && isVersionContainerDir(d, nd)) {
                        strongName = false;
                        container = true;
                    }
                    if (!strongName && !container && !tokens.contains(n)) continue;
                    String s = d.toString();
                    if (seen.add(norm(s))) {
                        res.add(new Trace("folder", s,
                                strongName ? "Папка с данными программы — похоже на остатки (проверьте перед удалением)."
                                      : "Возможная папка с данными программы (совпало название). Проверьте, прежде чем удалять.",
                                strongName));
                    }
                    // Вложенные папки внутри папки производителя (например, AppData\Local\Yandex\Yandex.Disk.4):
                    // общая папка «Yandex» может принадлежать и браузеру, поэтому удаляются только явные вложенные следы.
                    if (!nd.isEmpty() && (tokens.contains(n) || strongName || container)) {
                        Set<String> remaining = new LinkedHashSet<>(tokens);
                        remaining.remove(n);
                        scanNestedFolders(d, nd, strongKeys, !versionStripped, remaining, res, seen, 2);
                    }
                }
            } catch (Exception ignored) {}
        }

        // 2б. Папки в профиле пользователя (например, C:\Users\<имя>\.doka — вход в аккаунт, история, кэш),
        //     аварийные дампы CrashDumps и отчёты об ошибках Windows (WER) — частые следы удалённых программ.
        if (!profile.isEmpty() && Files.isDirectory(Path.of(profile))) {
            try (DirectoryStream<Path> ds = Files.newDirectoryStream(Path.of(profile))) {
                for (Path d : ds) {
                    if (!Files.isDirectory(d)) continue;
                    String raw = d.getFileName().toString();
                    String n = norm(raw);
                    if (n.isEmpty() || RESERVED_DIRS.contains(n) || PROTECTED_PROFILE_DIRS.contains(n)) continue;
                    boolean st = strongKeyMatch(n, strongKeys, !versionStripped)
                            || reverseDomainStrong(raw, strongKeys, !versionStripped);
                    if (!st) continue;
                    String s = d.toString();
                    if (seen.add(norm(s))) {
                        res.add(new Trace("folder", s,
                                "Папка данных в профиле пользователя (вход в аккаунт, история, настройки, кэш) — остаток после удаления. Проверьте, нет ли там ваших данных.",
                                true));
                    }
                }
            } catch (Exception ignored) {}
        }
        if (!local.isEmpty()) {
            Path dumps = Path.of(local, "CrashDumps");
            if (Files.isDirectory(dumps)) {
                try (DirectoryStream<Path> ds = Files.newDirectoryStream(dumps)) {
                    for (Path f : ds) {
                        if (!Files.isRegularFile(f)) continue;
                        String fn = f.getFileName().toString();
                        if (!fn.toLowerCase(Locale.ROOT).endsWith(".dmp")) continue;
                        String base = fn.replaceAll("(?i)\\.exe(?:\\..*)?$", "");
                        String n = norm(base);
                        if (n.isEmpty()) continue;
                        boolean st = strongKeyMatch(n, strongKeys, true) || reverseDomainStrong(base, strongKeys, true);
                        if (!st) continue;
                        String s = f.toString();
                        if (seen.add(norm(s))) {
                            res.add(new Trace("file", s,
                                    "Аварийный дамп программы — остаток после удаления (можно удалить).", true));
                        }
                    }
                } catch (Exception ignored) {}
            }
        }
        if (!programdata.isEmpty()) {
            for (String werDir : new String[]{"ReportQueue", "ReportArchive"}) {
                Path wer = Path.of(programdata, "Microsoft", "Windows", "WER", werDir);
                if (!Files.isDirectory(wer)) continue;
                try (DirectoryStream<Path> ds = Files.newDirectoryStream(wer)) {
                    for (Path d : ds) {
                        if (!Files.isDirectory(d)) continue;
                        String raw = d.getFileName().toString();
                        String low = raw.toLowerCase(Locale.ROOT);
                        if (!low.startsWith("appcrash_") && !low.startsWith("apphang_")) continue;
                        String rest = raw.substring(raw.indexOf('_') + 1);
                        int exeCut = rest.toLowerCase(Locale.ROOT).indexOf(".exe");
                        if (exeCut > 0) rest = rest.substring(0, exeCut);
                        String n = norm(rest);
                        if (n.isEmpty()) continue;
                        boolean st = strongKeyMatch(n, strongKeys, true) || reverseDomainStrong(rest, strongKeys, true);
                        if (!st) continue;
                        String s = d.toString();
                        if (seen.add(norm(s))) {
                            res.add(new Trace("folder", s,
                                    "Отчёт об ошибке программы (WER) — остаток после удаления (можно удалить).", true));
                        }
                    }
                } catch (Exception ignored) {}
            }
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
                    if (strongKeyMatch(norm(d.getFileName().toString()), strongKeys, !versionStripped)
                            && seen.add(norm(d.toString()))) {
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
                    addShortcutTrace(res, seen, f, nd, strongKeys, !versionStripped, tokens);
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
                    addShortcutTrace(res, seen, f, nd, strongKeys, !versionStripped, tokens);
                }
            } catch (Exception ignored) {}
        }

        // 4. ключи реестра Software\<имя> и вложенные ключи Software\<Производитель>\<Программа>
        Utils.Proc r = Utils.ps(PS_SOFTWARE_KEYS, 40);
        for (String line : Utils.lines(r.out())) {
            if (!line.startsWith("K\t")) continue;
            String[] f = Utils.tabs(line, 4);
            String hive = f[1].trim(), sub = f[2].trim(), keyName = f[3].trim();
            String n = norm(keyName);
            if (RESERVED_REG.contains(n)) continue;
            String reg = hive + "\\" + sub;
            boolean strongName = strongKeyMatch(n, strongKeys, !versionStripped)
                    || reverseDomainStrong(keyName, strongKeys, !versionStripped);
            boolean container = false;
            if (strongName && versionStripped && isVersionContainerReg(reg, nd)) {
                strongName = false;
                container = true;
            }
            boolean ok = strongName || container || tokens.contains(n);
            if (!ok) continue;
            if (seen.add("reg:" + norm(reg))) {
                res.add(new Trace("registry", reg,
                        strongName ? "Ключ реестра программы — остаток после удаления. Перед удалением экспортируется в .reg."
                                   : "Возможный ключ реестра программы (совпало название). Перед удалением экспортируется в .reg.",
                        strongName));
            }
            // Вложенные подразделы ключа производителя (например, HKCU\Software\Yandex\Yandex.Disk.4):
            // общий ключ «Yandex» не трогаем автоматически, а явные подразделы программы вычищаем.
            if (!nd.isEmpty() && (strongName || container || tokens.contains(n))) {
                Set<String> remaining = new LinkedHashSet<>(tokens);
                remaining.remove(n);
                for (String subKey : regSubkeys(reg)) {
                    int cut = subKey.lastIndexOf('\\');
                    String skName = cut >= 0 ? subKey.substring(cut + 1) : subKey;
                    String sn = norm(skName);
                    if (sn.isEmpty()) continue;
                    boolean st = strongKeyMatch(sn, strongKeys, !versionStripped) || tokenStrongMatch(sn, remaining)
                            || reverseDomainStrong(skName, strongKeys, !versionStripped);
                    if (!st) continue;
                    String skReg = normalizeHive(subKey);
                    if (seen.add("reg:" + norm(skReg))) {
                        res.add(new Trace("registry", skReg,
                                "Вложенный ключ реестра программы — остаток после удаления. Перед удалением экспортируется в .reg.",
                                true));
                    }
                }
            }
        }

        // 4b. «App Paths»: HKEY_...\Software\Microsoft\Windows\CurrentVersion\App Paths\<exe>
        for (String ap : new String[]{"HKLM\\SOFTWARE\\Microsoft\\Windows\\CurrentVersion\\App Paths",
                                      "HKCU\\Software\\Microsoft\\Windows\\CurrentVersion\\App Paths"}) {
            for (String subKey : regSubkeys(ap)) {
                int cut = subKey.lastIndexOf('\\');
                String skName = cut >= 0 ? subKey.substring(cut + 1) : subKey;
                String sn = norm(skName);
                if (sn.endsWith("exe")) sn = sn.substring(0, sn.length() - 3);
                if (sn.isEmpty()) continue;
                boolean st = strongKeyMatch(sn, strongKeys, !versionStripped);
                boolean wk = !st && tokens.contains(sn);
                if (!st && !wk) continue;
                String skReg = normalizeHive(subKey);
                if (seen.add("reg:" + norm(skReg))) {
                    res.add(new Trace("registry", skReg,
                            st ? "Запись App Paths программы — остаток после удаления." : "Возможная запись App Paths программы (совпало название).",
                            st));
                }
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

        // 6. значения автозагрузки Run/RunOnce, указывающие на папку программы (в стиле Revo «Registry items and Key Values»)
        scanRunValues(p, res, seen);

        // 7. установочный файл программы и её резервные копии (бэкапы) — универсально для любых программ.
        scanInstallerAndBackups(p, nd, strongKeys, tokens, res, seen);

        // Убираем лишние вложенные следы: если уже удаляется вся папка, её подпапки и ярлыки не дублируем.
        List<Trace> filtered = new ArrayList<>();
        for (Trace t : res) {
            boolean covered = false;
            if ("folder".equals(t.kind) || "file".equals(t.kind)) {
                try {
                    Path tp = Path.of(t.path).toAbsolutePath().normalize();
                    for (Trace o : res) {
                        if (o == t || !"folder".equals(o.kind) || !o.strong) continue;
                        Path op = Path.of(o.path).toAbsolutePath().normalize();
                        if (!op.equals(tp) && tp.startsWith(op)) { covered = true; break; }
                    }
                } catch (Exception ignored) {}
            }
            if (!covered) filtered.add(t);
        }
        return filtered;
    }

    /**
     * Ищет установочный файл программы и её резервные копии (бэкапы) — для любых программ:
     *  - установщик (.exe/.msi/.msix/.appx) с именем программы и словом setup/install в «Загрузках», на рабочем столе,
     *    в «Документах», профиле пользователя и Temp;
     *  - сессии резервных копий PC Care в data\backups, относящиеся к этой программе (отчёт и экспорт реестра);
     *  - пользовательские файлы-бэкапы (.bak/.backup/.old и архивы с именем программы + backup/бэкап).
     * Все они добавляются как обычные следы с флагом «проверьте» (не отмечены заранее): удалять или оставить — решает пользователь.
     */
    private static void scanInstallerAndBackups(Program p, String nd, Set<String> strongKeys, Set<String> tokens,
                                                List<Trace> res, Set<String> seen) {
        String profile = Windows.env("USERPROFILE", "");
        if (profile.isEmpty()) profile = System.getProperty("user.home", "");
        String local = Windows.env("LOCALAPPDATA", "");
        String appdata = Windows.env("APPDATA", "");
        String temp = Windows.env("TEMP", "");
        String pub = Windows.env("PUBLIC", "C:\\Users\\Public");

        // 7а. установочные файлы программы
        List<Path> instDirs = new ArrayList<>();
        if (!profile.isEmpty()) {
            instDirs.add(Path.of(profile));
            for (String sub : new String[]{"Desktop", "Downloads", "Documents"}) instDirs.add(Path.of(profile, sub));
        }
        if (!pub.isEmpty()) instDirs.add(Path.of(pub, "Desktop"));
        if (!temp.isEmpty()) instDirs.add(Path.of(temp));
        for (Path dir : instDirs) {
            if (!Files.isDirectory(dir)) continue;
            try (DirectoryStream<Path> ds = Files.newDirectoryStream(dir)) {
                for (Path f : ds) {
                    if (!Files.isRegularFile(f)) continue;
                    String fn = f.getFileName().toString();
                    String low = fn.toLowerCase(Locale.ROOT);
                    boolean ext = low.endsWith(".exe") || low.endsWith(".msi") || low.endsWith(".msix")
                            || low.endsWith(".appx") || low.endsWith(".appinstaller");
                    if (!ext) continue;
                    String n = norm(stripExtension(fn));
                    if (n.isEmpty()) continue;
                    if (!strongKeyMatch(n, strongKeys, true)) continue;
                    boolean inst = low.contains("setup") || low.contains("install") || low.contains("установ")
                            || low.endsWith(".msi") || low.endsWith(".msix") || low.endsWith(".appx")
                            || low.endsWith(".appinstaller");
                    if (!inst) continue;
                    String s = f.toString();
                    if (seen.add(norm(s))) {
                        res.add(new Trace("file", s,
                                "Установочный файл программы — проверьте, нужен ли он вам ещё. Будет удалён безвозвратно.",
                                false));
                    }
                }
            } catch (Exception ignored) {}
        }

        // 7б. резервные копии PC Care по этой программе
        try {
            Path bakRoot = AppData.backupsDir();
            if (Files.isDirectory(bakRoot)) {
                try (DirectoryStream<Path> ds = Files.newDirectoryStream(bakRoot)) {
                    for (Path d : ds) {
                        if (!Files.isDirectory(d)) continue;
                        String n = norm(d.getFileName().toString());
                        if (n.isEmpty()) continue;
                        boolean match = nd.length() >= 3 && n.contains(nd);
                        if (!match) for (String k : strongKeys) { if (k.length() >= 3 && n.contains(k)) { match = true; break; } }
                        if (!match) for (String tk : tokens) { if (tk.length() >= 4 && n.contains(tk)) { match = true; break; } }
                        if (!match) continue;
                        String s = d.toString();
                        if (seen.add(norm(s))) {
                            res.add(new Trace("folder", s,
                                    "Резервная копия PC Care по этой программе (отчёт сканирования и экспорт реестра). Проверьте — удаляйте, только если она больше не нужна.",
                                    false));
                        }
                    }
                }
            }
        } catch (Exception ignored) {}

        // 7в. пользовательские бэкапы программы (.bak/.backup/.old, архивы со словом backup/бэкап)
        List<Path> bakDirs = new ArrayList<>();
        if (!profile.isEmpty()) {
            bakDirs.add(Path.of(profile));
            for (String sub : new String[]{"Desktop", "Documents", "Downloads"}) bakDirs.add(Path.of(profile, sub));
        }
        if (!local.isEmpty()) bakDirs.add(Path.of(local));
        if (!appdata.isEmpty()) bakDirs.add(Path.of(appdata));
        for (Path dir : bakDirs) {
            if (!Files.isDirectory(dir)) continue;
            try (DirectoryStream<Path> ds = Files.newDirectoryStream(dir)) {
                for (Path f : ds) {
                    if (!Files.isRegularFile(f)) continue;
                    String fn = f.getFileName().toString();
                    String low = fn.toLowerCase(Locale.ROOT);
                    boolean bakExt = low.endsWith(".bak") || low.endsWith(".backup") || low.endsWith(".old");
                    boolean archExt = low.endsWith(".zip") || low.endsWith(".7z") || low.endsWith(".rar");
                    if (!bakExt && !archExt) continue;
                    String n = norm(stripExtension(fn));
                    if (n.isEmpty()) continue;
                    if (!strongKeyMatch(n, strongKeys, true)) continue;
                    if (archExt) {
                        boolean bakWord = low.contains("backup") || low.contains("бэкап") || low.contains("бек")
                                || low.contains("резерв") || low.contains("копия");
                        if (!bakWord) continue;
                    }
                    String s = f.toString();
                    if (seen.add(norm(s))) {
                        res.add(new Trace("file", s,
                                "Резервная копия (бэкап) программы — проверьте, нужна ли она вам.",
                                false));
                    }
                }
            } catch (Exception ignored) {}
        }
    }

    private static String stripExtension(String fn) {
        if (fn == null) return "";
        int i = fn.lastIndexOf('.');
        return i > 0 ? fn.substring(0, i) : fn;
    }

    /** Имя программы без версии и разрядности: «TortoiseGit 2.19.3 (64 bit)» → «TortoiseGit». */
    static String baseProgramName(String name) {
        if (name == null) return "";
        String[] parts = name.trim().split("\\s+");
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < parts.length; i++) {
            String w = parts[i];
            if (w.isEmpty()) continue;
            boolean platform = isPlatformWord(w);
            boolean dottedVersion = w.matches("(?i)v?\\d+([.,]\\d+)+.*");
            boolean singleNumLast = false;
            if (w.matches("\\d+")) {
                // Одиночное число считаем версией, только если после него идут лишь платформенные слова
                // («AppName 5 (64 bit)», «… 411 (64-bit)»), но не «Java 8 Update …».
                singleNumLast = true;
                for (int j = i + 1; j < parts.length; j++) {
                    if (isPlatformWord(parts[j])) continue;
                    singleNumLast = false;
                    break;
                }
            }
            if (i > 0 && (platform || dottedVersion || singleNumLast)) break;
            if (sb.length() > 0) sb.append(' ');
            sb.append(w);
        }
        return sb.length() > 0 ? sb.toString() : name.trim();
    }

    private static boolean isPlatformWord(String w) {
        if (w == null) return false;
        String lw = w.toLowerCase(Locale.ROOT);
        return lw.startsWith("(") || lw.equals("x64") || lw.equals("x86") || lw.equals("x32")
                || lw.equals("бит") || lw.startsWith("64-бит") || lw.startsWith("32-бит")
                || lw.contains("bit") || lw.contains("разряд");
    }

    /** Убирает кавычки и пробелы вокруг пути из реестра. */
    private static String cleanPath(String s) {
        if (s == null) return "";
        String r = s.trim();
        while (r.length() >= 2 && r.startsWith("\"") && r.endsWith("\"")) r = r.substring(1, r.length() - 1).trim();
        return r;
    }

    private static boolean usableAlias(String n) {
        return n != null && n.length() >= 3 && !STOP.contains(n) && !RESERVED_DIRS.contains(n)
                && !GENERIC_PATH_PARTS.contains(n) && !GENERIC_WORDS.contains(n);
    }

    /** Имя папки/ключа из пути установки: «…\\VideoLAN\\VLC» → vlc, «…\\Python\\Python312» → python312. */
    private static Set<String> installAliases(String installLocation) {
        Set<String> out = new LinkedHashSet<>();
        if (installLocation == null || installLocation.isBlank()) return out;
        try {
            Path loc = Path.of(cleanPath(installLocation)).toAbsolutePath().normalize();
            for (int i = loc.getNameCount() - 1; i >= 0; i--) {
                String n = norm(loc.getName(i).toString());
                if (!usableAlias(n)) continue;
                out.add(n);
                break;
            }
        } catch (Exception ignored) {}
        return out;
    }

    /** Имя из значка/исполняемого файла: «…\\Google\\Chrome\\Application\\chrome.exe» → chrome. */
    private static Set<String> iconAliases(String displayIcon) {
        Set<String> out = new LinkedHashSet<>();
        if (displayIcon == null || displayIcon.isBlank()) return out;
        try {
            String cp = cleanPath(displayIcon);
            int comma = cp.indexOf(',');
            if (comma > 0) cp = cp.substring(0, comma).trim(); // «path,0» — номер значка
            Path f = Path.of(cp).toAbsolutePath().normalize();
            String fn = f.getFileName() == null ? "" : f.getFileName().toString();
            String low = fn.toLowerCase(Locale.ROOT);
            if (low.endsWith(".exe") || low.endsWith(".dll") || low.endsWith(".ico")) {
                fn = fn.substring(0, fn.lastIndexOf('.'));
            }
            String n = norm(fn);
            if (usableAlias(n)) out.add(n);
            if (f.getParent() != null) {
                Path p = f.getParent().getFileName();
                String pn = norm(p == null ? "" : p.toString());
                if (usableAlias(pn)) out.add(pn);
            }
        } catch (Exception ignored) {}
        return out;
    }

    /** Совпадает ли имя с одним из явных имён программы (с допуском суффикса: версия, Installer, Cache…). */
    private static boolean strongKeyMatch(String n, Set<String> strongKeys, boolean allowDigitSuffix) {
        if (n == null || n.isEmpty()) return false;
        for (String k : strongKeys) {
            if (looksLikeProgramName(n, k, allowDigitSuffix)) return true;
        }
        return false;
    }

    /** Домены верхнего уровня, с которых начинаются идентификаторы приложений (обратные домены). */
    private static final Set<String> REVERSE_TLDS = Set.of(
            "com", "org", "net", "io", "ru", "su", "de", "fr", "uk", "us", "info", "biz", "app", "dev", "me",
            "co", "tv", "ai", "gg", "xyz", "online", "site", "store", "tech", "cloud", "pro", "local", "lan",
            "jp", "cn", "br", "pl", "it", "es", "nl", "se", "fi", "no", "dk", "cz", "ua", "kz", "by", "ch",
            "at", "be", "ca", "au", "in", "kr", "tw", "hk", "sg");

    /**
     * Явный след с именем-идентификатором приложения (обратный домен): «ru.doka.desktop.doka2»,
     * «com.cleocode.desktop.dev», «org.telegram.desktop». Универсально для любых программ:
     * части идентификатора после домена верхнего уровня сверяются с явными именами программы.
     */
    private static boolean reverseDomainStrong(String raw, Set<String> strongKeys, boolean allowDigitSuffix) {
        if (raw == null || strongKeys == null || strongKeys.isEmpty()) return false;
        String name = raw.trim();
        if (name.length() < 5 || name.indexOf('.') < 0) return false;
        String[] seg = name.split("\\.");
        if (seg.length < 2) return false;
        if (!REVERSE_TLDS.contains(seg[0].toLowerCase(Locale.ROOT))) return false;
        List<String> parts = new ArrayList<>();
        for (int i = 1; i < seg.length; i++) {
            String t = norm(seg[i]);
            if (t.length() < 3 || t.matches("\\d+")) continue;
            if (RESERVED_DIRS.contains(t) || RESERVED_REG.contains(t) || GENERIC_PATH_PARTS.contains(t)
                    || GENERIC_WORDS.contains(t) || STOP.contains(t)) continue;
            parts.add(t);
        }
        if (parts.isEmpty()) return false;
        for (String t : parts) {
            for (String k : strongKeys) {
                if (partMatchesKey(t, k, allowDigitSuffix)) return true;
            }
        }
        String joined = String.join("", parts);
        for (String k : strongKeys) {
            if (k.length() >= 4 && looksLikeProgramName(joined, k, allowDigitSuffix)) return true;
        }
        return false;
    }

    /** Совпадает ли часть идентификатора приложения с явным именем программы (хвостовые цифры и служебный остаток допускаются). */
    private static boolean partMatchesKey(String t, String k, boolean allowDigitSuffix) {
        if (t == null || k == null || t.isEmpty() || k.length() < 3) return false;
        if (t.equals(k) || looksLikeProgramName(t, k, allowDigitSuffix)) return true;
        String base = t.replaceAll("\\d+$", "");
        if (!base.isEmpty() && !base.equals(t)) {
            if (base.equals(k) || looksLikeProgramName(base, k, true)) return true;
        }
        if (k.startsWith(t)) {
            // «telegram» + служебное «desktop» = «telegramdesktop»: часть идентификатора — начало имени программы
            String rest = k.substring(t.length());
            if (GENERIC_PATH_PARTS.contains(rest) || GENERIC_WORDS.contains(rest) || rest.matches("\\d+")) return true;
        }
        return false;
    }

    /** Совпадение вложенного имени с оставшимся словом программы (например, Google → Chrome, Adobe → Acrobat). */
    private static boolean tokenStrongMatch(String n, Set<String> remainingTokens) {
        if (n == null || n.isEmpty()) return false;
        for (String tk : remainingTokens) {
            if (tk.length() >= 4 && looksLikeProgramName(n, tk, true)) return true;
        }
        return false;
    }

    /** Похоже ли имя на явный след программы: точное имя или имя программы с уточняющим суффиксом (версия, Installer, Data…). */
    private static boolean looksLikeProgramName(String n, String nd, boolean allowDigitSuffix) {
        if (nd.isEmpty() || n == null || n.isEmpty()) return false;
        if (n.equals(nd)) return true;
        if (nd.length() < 3 || !n.startsWith(nd)) return false;
        String rest = n.substring(nd.length());
        if (rest.isEmpty()) return true;
        if (Character.isDigit(rest.charAt(0))) return allowDigitSuffix;
        for (String p : new String[]{"installer", "setup", "uninstall", "update", "updater", "data", "cache", "log",
                "logs", "profile", "profiles", "settings", "config", "backup", "backups", "temp", "tmp", "user", "users",
                "sync", "desktop", "app", "apps", "portable", "x64", "x86", "x32", "32", "64", "proc", "shell",
                "merge", "cmd", "gui", "cli"}) {
            if (rest.startsWith(p)) return true;
        }
        return false;
    }

    /** Дочернее имя выглядит как версия/вариант (python312 для python) — признак папки-контейнера версий. */
    private static boolean isVersionedName(String n, String key) {
        if (key == null || key.isEmpty() || n == null || !n.startsWith(key) || n.length() == key.length()) return false;
        String rest = n.substring(key.length());
        return rest.matches("\\d.*") || rest.matches("[._-].*");
    }

    private static boolean isVersionContainerDir(Path d, String key) {
        if (key == null || key.isEmpty()) return false;
        int cnt = 0;
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(d)) {
            for (Path c : ds) {
                if (++cnt > 300) break;
                if (Files.isDirectory(c) && isVersionedName(norm(c.getFileName().toString()), key)) return true;
            }
        } catch (Exception ignored) {}
        return false;
    }

    private static boolean isVersionContainerReg(String reg, String key) {
        if (key == null || key.isEmpty()) return false;
        for (String sub : regSubkeys(reg)) {
            int cut = sub.lastIndexOf('\\');
            String sn = norm(cut >= 0 ? sub.substring(cut + 1) : sub);
            if (isVersionedName(sn, key)) return true;
            for (String sub2 : regSubkeys(sub)) {
                int c2 = sub2.lastIndexOf('\\');
                String s2 = norm(c2 >= 0 ? sub2.substring(c2 + 1) : sub2);
                if (s2.matches("\\d+([.,]\\d+)*") || isVersionedName(s2, key)) return true;
            }
        }
        return false;
    }

    /** Ищет вложенные папки-следы внутри папки производителя (глубина до 2 уровней, без обхода всей глубины). */
    private static void scanNestedFolders(Path parent, String nd, Set<String> strongKeys, boolean allowDigitSuffix,
                                          Set<String> remainingTokens, List<Trace> res, Set<String> seen, int depth) {
        if (depth <= 0) return;
        int count = 0;
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(parent)) {
            for (Path d : ds) {
                if (!Files.isDirectory(d)) continue;
                if (++count > 500) break;
                String sn = norm(d.getFileName().toString());
                if (sn.isEmpty()) continue;
                boolean st = strongKeyMatch(sn, strongKeys, allowDigitSuffix) || tokenStrongMatch(sn, remainingTokens)
                        || reverseDomainStrong(d.getFileName().toString(), strongKeys, allowDigitSuffix);
                if (st) {
                    String s = d.toString();
                    if (seen.add(norm(s))) {
                        res.add(new Trace("folder", s,
                                "Вложенная папка с данными программы (совпало название). Похоже на остатки — будет удалена.",
                                true));
                    }
                } else if (depth > 1) {
                    scanNestedFolders(d, nd, strongKeys, allowDigitSuffix, remainingTokens, res, seen, depth - 1);
                }
            }
        } catch (Exception ignored) {}
    }

    /** Подключи ключа реестра через reg.exe query (без рекурсии). */
    private static List<String> regSubkeys(String reg) {
        List<String> out = new ArrayList<>();
        try {
            Utils.Proc r = Utils.run(List.of("reg.exe", "query", reg), 10, Utils.OEM);
            if (!r.ok()) return out;
            for (String line : Utils.lines(r.out())) {
                String t = line.trim();
                if (t.startsWith("HKEY_")) out.add(t);
            }
        } catch (Exception ignored) {}
        return out;
    }

    /** Приводит имя корневого раздела из reg.exe к короткому виду HKCU/HKLM/HKCR. */
    private static String normalizeHive(String key) {
        if (key == null) return "";
        if (key.startsWith("HKEY_CURRENT_USER\\")) return "HKCU\\" + key.substring("HKEY_CURRENT_USER\\".length());
        if (key.startsWith("HKEY_LOCAL_MACHINE\\")) return "HKLM\\" + key.substring("HKEY_LOCAL_MACHINE\\".length());
        if (key.startsWith("HKEY_CLASSES_ROOT\\")) return "HKCR\\" + key.substring("HKEY_CLASSES_ROOT\\".length());
        if (key.startsWith("HKEY_USERS\\")) return "HKU\\" + key.substring("HKEY_USERS\\".length());
        return key;
    }

    /** Значения автозагрузки Run/RunOnce, указывающие на папку программы: «HKCU|Software\\...\\Run|Имя». */
    private static void scanRunValues(Program p, List<Trace> res, Set<String> seen) {
        String loc = cleanPath(p.installLocation).toLowerCase(Locale.ROOT).replace('/', '\\');
        while (loc.endsWith("\\")) loc = loc.substring(0, loc.length() - 1);
        String exe = iconExePath(p.displayIcon);
        if (loc.length() < 5 && exe.isEmpty()) return;
        String[] keys = {
            "HKCU\\Software\\Microsoft\\Windows\\CurrentVersion\\Run",
            "HKCU\\Software\\Microsoft\\Windows\\CurrentVersion\\RunOnce",
            "HKLM\\SOFTWARE\\Microsoft\\Windows\\CurrentVersion\\Run",
            "HKLM\\SOFTWARE\\Microsoft\\Windows\\CurrentVersion\\RunOnce",
            "HKLM\\SOFTWARE\\WOW6432Node\\Microsoft\\Windows\\CurrentVersion\\Run",
            "HKLM\\SOFTWARE\\WOW6432Node\\Microsoft\\Windows\\CurrentVersion\\RunOnce"
        };
        for (String key : keys) {
            try {
                Utils.Proc r = Utils.run(List.of("reg.exe", "query", key), 10, Utils.OEM);
                if (!r.ok()) continue;
                for (String line : Utils.lines(r.out())) {
                    String t = line.trim();
                    if (t.isEmpty() || t.startsWith("HKEY_")) continue;
                    String[] parts = t.split("\\s{2,}", 3);
                    if (parts.length < 3) continue;
                    String vname = parts[0].trim();
                    String vdata = parts[2].trim().toLowerCase(Locale.ROOT).replace('/', '\\');
                    boolean refPath = (loc.length() >= 5 && vdata.contains(loc))
                            || (!exe.isEmpty() && vdata.contains(exe));
                    if (!refPath) continue;
                    String hive = key.substring(0, 4);
                    String sub = key.substring(5);
                    String id = hive + "|" + sub + "|" + vname;
                    if (seen.add("regvalue:" + norm(id))) {
                        res.add(new Trace("regvalue", id,
                                "Значение автозагрузки указывает на удалённую программу — остаток. Перед удалением экспортируется в .reg.",
                                true));
                    }
                }
            } catch (Exception ignored) {}
        }
    }

    private static String iconExePath(String displayIcon) {
        if (displayIcon == null || displayIcon.isBlank()) return "";
        try {
            String cp = cleanPath(displayIcon);
            int comma = cp.indexOf(',');
            if (comma > 0) cp = cp.substring(0, comma).trim();
            if (!cp.toLowerCase(Locale.ROOT).endsWith(".exe")) return "";
            return cp.toLowerCase(Locale.ROOT).replace('/', '\\');
        } catch (Exception e) {
            return "";
        }
    }

    private static void addShortcutTrace(List<Trace> res, Set<String> seen, Path f, String nd,
                                         Set<String> strongKeys, boolean allowDigitSuffix, Set<String> tokens) {
        String fn = f.getFileName().toString();
        int dot = fn.lastIndexOf('.');
        String base = dot > 0 ? fn.substring(0, dot) : fn;
        String nb = norm(base);
        boolean strong = strongKeyMatch(nb, strongKeys, allowDigitSuffix);
        if (!strong) {
            boolean weak = tokens.contains(nb);
            if (!weak && !tokens.isEmpty()) {
                for (String tk : tokens) if (nb.contains(tk)) { weak = true; break; }
            }
            if (!weak) return;
        }
        if (seen.add(norm(f.toString()))) {
            res.add(new Trace("file", f.toString(),
                    strong ? "Ярлык программы остался после удаления." : "Возможен лишний ярлык программы — проверьте.",
                    strong));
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
            String kind = "folder".equals(t.kind) ? "папка" : "file".equals(t.kind) ? "файл"
                    : "regvalue".equals(t.kind) ? "значение реестра" : "ключ реестра";
            if (sink != null) sink.step(i + 1, chosen.size(), "Удаляется " + kind + ": " + t.path);
            try {
                if ("folder".equals(t.kind)) {
                    Path dir = Path.of(t.path);
                    if (!Files.exists(dir)) {
                        log.append("[НЕТ] ").append(t.path).append(" — уже отсутствует\n");
                        continue;
                    }
                    if (isProtectedFolder(dir)) {
                        log.append("[ПРОПУЩЕНО] Защищённый системный или пользовательский путь не удаляется: ").append(t.path).append("\n");
                        continue;
                    }
                    UnlockDelete.Result dr = UnlockDelete.deleteTree(dir, sink, log);
                    boolean gone = !Files.exists(dir);
                    if (gone) {
                        log.append("[OK] Папка удалена (").append(dr.deleted).append(" объектов): ").append(t.path).append("\n");
                        if (dr.hasDeferred()) {
                            log.append("[ОЖИДАЕТ ПЕРЕЗАГРУЗКИ] ").append(dr.deferred())
                                    .append(" объектов папки будут удалены после перезагрузки: ").append(t.path).append("\n");
                        }
                        AppData.history("Удалена папка-след: " + t.path);
                    } else if (dr.hasDeferred()) {
                        // Папка ещё на диске: часть объектов удалена, остальные отложены до перезагрузки.
                        // Нельзя писать «удалена», пока папка существует.
                        log.append("[ОЖИДАЕТ ПЕРЕЗАГРУЗКИ] Папка ").append(t.path).append(": удалено ").append(dr.deleted)
                                .append(", ").append(dr.deferred()).append(" объектов будут удалены после перезагрузки\n");
                        AppData.history("Удаление папки после перезагрузки: " + t.path);
                    } else {
                        int left = countTree(dir);
                        log.append("[ОШИБКА] Папка: ").append(t.path).append(" — удалено ").append(dr.deleted)
                                .append(", не удалось ").append(Math.max(dr.failed, 1)).append(" объектов, осталось ")
                                .append(left).append(" (заняты или нет прав). Папка осталась на диске\n");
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
                    String rl = t.path == null ? "" : t.path.trim().toLowerCase(Locale.ROOT);
                    if (rl.equals("hkcu") || rl.equals("hklm") || rl.equals("hkcu\\software") || rl.equals("hklm\\software")
                            || rl.equals("hklm\\software\\wow6432node")) {
                        log.append("[ПРОПУЩЕНО] Слишком общий системный ключ реестра не удаляется: ").append(t.path).append("\n");
                        continue;
                    }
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
                } else if ("regvalue".equals(t.kind)) {
                    String[] pr = t.path == null ? new String[0] : t.path.split("\\|", 3);
                    if (pr.length < 3 || pr[0].isEmpty() || pr[1].isEmpty() || pr[2].isEmpty()) {
                        log.append("[ОШИБКА] Некорректное значение реестра: ").append(t.path).append("\n");
                        continue;
                    }
                    String regKey = pr[0] + "\\" + pr[1];
                    String valName = pr[2];
                    Path bak = session.resolve("trace-regval-" + sanitize(valName) + "-"
                            + Integer.toHexString((int) (System.nanoTime() & 0xffffff)) + ".reg");
                    Utils.Proc ex = Utils.run(List.of("reg.exe", "export", regKey, bak.toString(), "/y"), 20);
                    if (!ex.ok() || !Files.exists(bak)) {
                        log.append("[ОШИБКА] Резервная копия значения не создана — значение не тронуто: ").append(t.path).append("\n");
                        continue;
                    }
                    Utils.Proc del = Utils.ps("try { Remove-ItemProperty -Path " + Utils.psq(Utils.psPath(regKey))
                            + " -Name " + Utils.psq(valName)
                            + " -Force -ErrorAction Stop; Write-Output 'OK' } catch { Write-Output ('ERR: ' + $_.Exception.Message) }", 30);
                    String o = del.out().trim();
                    if (o.startsWith("OK")) {
                        log.append("[OK] Значение реестра удалено: ").append(t.path).append("\n");
                        AppData.history("Удалено значение реестра (след): " + t.path);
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

    /** Защита от случайного удаления системных и пользовательских каталогов верхнего уровня. */
    private static boolean isProtectedFolder(Path p) {
        try {
            Path abs = p.toAbsolutePath().normalize();
            if (abs.getParent() == null || abs.getNameCount() <= 1) return true; // корень диска или C:\Something
            // Сессию резервных копий PC Care (data\backups\<сессия>) можно удалить по выбору пользователя,
            // но саму папку data\backups — нельзя.
            Path bakRoot = AppData.backupsDir().toAbsolutePath().normalize();
            if (abs.equals(bakRoot)) return true;
            if (abs.startsWith(bakRoot)) return false;
            for (String env : new String[]{"WINDIR", "SystemRoot", "ProgramFiles", "ProgramFiles(x86)", "ProgramW6432",
                    "ProgramData", "LOCALAPPDATA", "APPDATA", "USERPROFILE", "PUBLIC"}) {
                String v = Windows.env(env, "");
                if (v.isEmpty()) continue;
                Path vp = Path.of(v).toAbsolutePath().normalize();
                if (abs.equals(vp)) return true;
            }
            Path win = Path.of(Windows.env("WINDIR", "C:\\Windows")).toAbsolutePath().normalize();
            if (abs.startsWith(win)) return true;
            Path home = Path.of(System.getProperty("user.home")).toAbsolutePath().normalize();
            for (String sub : new String[]{"Desktop", "Documents", "Downloads"}) {
                Path sp = home.resolve(sub).normalize();
                if (abs.equals(sp) || abs.startsWith(sp)) return true;
            }
        } catch (Exception ignored) {}
        return false;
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
