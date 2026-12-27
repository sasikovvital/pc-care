package com.pccare;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Процессы Windows: список, классификация (нужен/можно закрыть/неизвестный), завершение. */
public final class WinProcs {
    private WinProcs() {}

    public static final class Proc {
        public final int pid;
        public final String name, path, description, company;
        public final long memBytes;
        public final int sessionId;
        public final String level;   // critical | system | app | unknown | suspicious
        public final String verdict;
        public final String about;
        public final int ppid;
        public final String parentName, cmdline;

        public Proc(int pid, String name, String path, String description, String company,
                    long memBytes, int sessionId, String level, String verdict, String about,
                    int ppid, String parentName, String cmdline) {
            this.pid = pid;
            this.name = name;
            this.path = path;
            this.description = description;
            this.company = company;
            this.memBytes = memBytes;
            this.sessionId = sessionId;
            this.level = level;
            this.verdict = verdict;
            this.about = about;
            this.ppid = ppid;
            this.parentName = parentName == null ? "" : parentName;
            this.cmdline = cmdline == null ? "" : cmdline;
        }

        /** Кто запустил процесс, по-человечески. */
        public String whoLaunched() {
            if (ppid <= 0 || parentName.isEmpty()) return "неизвестно (родительский процесс уже завершён или нет доступа)";
            String pn = parentName.toLowerCase(Locale.ROOT);
            String role;
            switch (pn) {
                case "explorer.exe": role = "запущено пользователем (Проводник)"; break;
                case "services.exe": role = "запущено службой Windows"; break;
                case "wininit.exe": role = "системный запуск Windows"; break;
                case "smss.exe": role = "запуск на этапе загрузки Windows"; break;
                case "svchost.exe": role = "запущено из службы Windows"; break;
                case "taskeng.exe": case "taskhostw.exe": case "taskhost.exe": role = "запущено планировщиком задач"; break;
                case "cmd.exe": case "powershell.exe": case "pwsh.exe": role = "запущено из командной строки/скрипта"; break;
                default: role = "родительский процесс";
            }
            return parentName + " (PID " + ppid + ") — " + role;
        }
    }

    private static final Map<String, String[]> KB = new HashMap<>();

    private static void crit(String n, String about) { KB.put(n, new String[]{"critical", about}); }
    private static void sys(String n, String about) { KB.put(n, new String[]{"system", about}); }
    private static void app(String n, String about) { KB.put(n, new String[]{"app", about}); }

    static {
        // --- Критические: завершать нельзя ---
        crit("system", "Ядро Windows (PID 4). Завершить нельзя — это основа системы.");
        crit("idle", "System Idle Process — показывает долю простоя процессора, это не программа.");
        crit("registry", "Служебный процесс «Реестр Windows» (хранение реестра в памяти). Завершение приводит к синему экрану.");
        crit("memory compression", "Сжатие памяти Windows — экономит оперативную память.");
        crit("secure system", "Безопасная система (виртуализация безопасности Windows).");
        crit("smss", "Диспетчер сеансов Windows — критический системный процесс.");
        crit("csrss", "Клиент-серверная подсистема Windows — критический системный процесс.");
        crit("wininit", "Инициализация Windows — критический системный процесс.");
        crit("winlogon", "Вход в Windows — критический системный процесс.");
        crit("services", "Диспетчер служб Windows — критический системный процесс.");
        crit("lsass", "Диспетчер локальной проверки подлинности — критический процесс безопасности.");
        crit("lsm", "Диспетчер сеансов локальной службы — критический системный процесс.");
        crit("lsaiso", "Изолированная служба LSA — защита учётных данных.");
        crit("svchost", "Хост служб Windows: в одном процессе работают системные службы. Завершение критичного экземпляра ломает систему.");
        crit("dwm", "Диспетчер окон рабочего стола — отвечает за отрисовку окон. Без него пропадает интерфейс.");
        crit("fontdrvhost", "Хост шрифтовых драйверов — служебный процесс.");
        crit("msmpeng", "Microsoft Defender — встроенный антивирус Windows.");
        crit("msmpengcp", "Служба Microsoft Defender (ограничение нагрузки) — часть антивируса.");
        crit("nissrv", "Сетевая проверка Microsoft Defender.");
        crit("mpdefendercoreservice", "Основная служба Microsoft Defender.");
        crit("securityhealthservice", "Служба Центра безопасности Windows.");
        crit("sgrmbroker", "Брокер System Guard Runtime — защищённый системный процесс.");

        // --- Системные: нужны Windows, закрывать только при зависании ---
        sys("explorer", "Проводник Windows — рабочий стол, панель задач, окна папок. После завершения обычно перезапускается сам.");
        sys("taskhostw", "Хост задач Windows — выполняет фоновые задачи системы.");
        sys("taskhost", "Хост задач Windows (старый) — системный процесс.");
        sys("searchindexer", "Служба индексирования Windows — ускоряет поиск по файлам.");
        sys("searchhost", "Поиск Windows — окно и служба поиска.");
        sys("searchapp", "Интерфейс поиска Windows.");
        sys("searchui", "Интерфейс поиска Windows (SearchUI).");
        sys("runtimebroker", "Брокер WinRT-приложений — обслуживает приложения из Store.");
        sys("applicationframehost", "Хост окон приложений Store (UWP).");
        sys("shellexperiencehost", "Оболочка рабочего стола Windows — меню «Пуск», панель задач.");
        sys("startmenuexperiencehost", "Меню «Пуск» Windows.");
        sys("textinputhost", "Всплывающая панель ввода (эмодзи, рукописный ввод).");
        sys("ctfmon", "Служба ввода текста и языковой панели.");
        sys("conhost", "Окно консоли Windows — обслуживает командные окна.");
        sys("dllhost", "Хост COM-объектов (DLL).");
        sys("wmiprvse", "Инструментарий управления Windows (WMI).");
        sys("spoolsv", "Диспетчер печати — обслуживает принтеры. После завершения перезапускается.");
        sys("audiodg", "Изоляция аудиоустройств Windows — обработка звука. После завершения перезапускается.");
        sys("sihost", "Хост оболочки Windows.");
        sys("smartscreen", "Фильтр SmartScreen Windows.");
        sys("werfault", "Средство отчётов об ошибках Windows.");
        sys("lockapp", "Экран блокировки Windows.");
        sys("widgets", "Виджеты Windows (панель с новостями и погодой).");
        sys("widgetservice", "Служба виджетов Windows.");
        sys("phoneexperiencehost", "Связь с телефоном (Phone Link).");
        sys("msedgewebview2", "Microsoft Edge WebView2 — компонент показа веб-содержимого внутри программ.");
        sys("backgroundtaskhost", "Фоновые задачи приложений Store.");
        sys("compattelrunner", "Служба совместимости Windows (телеметрия совместимости).");
        sys("mousocoreworker", "Служба обновления Windows (USO).");
        sys("usocoreworker", "Служба обновления Windows.");
        sys("usoclient", "Клиент обновления Windows.");
        sys("wuauclt", "Клиент Windows Update.");
        sys("msiexec", "Установщик Windows (msiexec) — работает во время установки или удаления программ.");
        sys("trustedinstaller", "Обслуживание хранилища компонентов Windows.");
        sys("tiworker", "Рабочий процесс установки обновлений Windows.");
        sys("dismhost", "Хост DISM — обслуживание образа Windows.");
        sys("searchprotocolhost", "Индексатор Windows (обработка протоколов поиска).");
        sys("searchfilterhost", "Индексатор Windows (фильтрация).");
        sys("dashost", "Служба Device Association — устройства.");
        sys("unsecapp", "WMI-приложение (приём событий).");
        sys("securityhealthsystray", "Значок Центра безопасности Windows в трее.");
        sys("securityhealthhost", "Центр безопасности Windows (окно).");
        sys("gamebarpresencewriter", "Служба игровой панели Xbox.");
        sys("taskmgr", "Диспетчер задач Windows.");
        sys("mmc", "Консоль управления Microsoft (оснастки Windows).");
        sys("mscorsvw", "Служба .NET Framework — оптимизация сборок.");
        sys("vmmem", "Память виртуальной машины WSL (подсистема Linux). Закрытие завершит WSL.");
        sys("vmmemwsl", "Память виртуальной машины WSL2.");
        sys("systemsettings", "Приложение «Параметры» Windows.");
        sys("wudfhost", "Хост драйверов пользовательского режима.");
        sys("comppkgsrv", "Служба поддержки компонентов Windows (CompPkgSrv).");
        sys("logonui", "Экран входа в Windows (ввод пароля).");
        sys("rundll32", "Хост библиотек DLL — служебный процесс Windows.");
        sys("backgroundtransferhost", "Фоновая передача данных приложений Store.");

        // --- Программы пользователя: можно закрыть, если не используются ---
        app("chrome", "Google Chrome — браузер.");
        app("msedge", "Microsoft Edge — браузер.");
        app("firefox", "Mozilla Firefox — браузер.");
        app("opera", "Opera — браузер.");
        app("browser", "Браузер (например, Яндекс Браузер).");
        app("brave", "Brave — браузер.");
        app("vivaldi", "Vivaldi — браузер.");
        app("telegram", "Telegram — мессенджер.");
        app("discord", "Discord — голосовой чат и мессенджер.");
        app("skype", "Skype — мессенджер.");
        app("whatsapp", "WhatsApp — мессенджер.");
        app("zoom", "Zoom — видеозвонки.");
        app("teams", "Microsoft Teams — звонки и чаты.");
        app("ms-teams", "Microsoft Teams — звонки и чаты.");
        app("slack", "Slack — рабочий мессенджер.");
        app("code", "Visual Studio Code — редактор кода.");
        app("idea64", "IntelliJ IDEA — среда разработки.");
        app("pycharm64", "PyCharm — среда разработки Python.");
        app("webstorm64", "WebStorm — среда разработки.");
        app("goland64", "GoLand — среда разработки.");
        app("devenv", "Microsoft Visual Studio.");
        app("steam", "Steam — игровой клиент.");
        app("steamwebhelper", "Steam — вспомогательный процесс (встроенный браузер).");
        app("steamservice", "Служба Steam — нужна для игр; можно завершить, если не играете.");
        app("epicgameslauncher", "Epic Games Launcher.");
        app("uplay", "Ubisoft Connect (Uplay).");
        app("ubisoftconnect", "Ubisoft Connect.");
        app("origin", "EA Origin.");
        app("eadesktop", "EA App.");
        app("goggalaxy", "GOG Galaxy.");
        app("battle.net", "Battle.net — игровой клиент.");
        app("onedrive", "Microsoft OneDrive — синхронизация файлов. Можно закрыть, если не пользуетесь.");
        app("dropbox", "Dropbox — синхронизация файлов.");
        app("yandexdisk", "Яндекс Диск — синхронизация файлов.");
        app("skrinshoter", "Скриншотер — программа для скриншотов.");
        app("lightshot", "Lightshot — программа для скриншотов.");
        app("winrar", "WinRAR — архиватор.");
        app("7zfm", "7-Zip — архиватор.");
        app("vlc", "VLC — медиаплеер.");
        app("spotify", "Spotify — музыка.");
        app("acrord32", "Adobe Acrobat Reader — просмотр PDF.");
        app("photoshop", "Adobe Photoshop.");
        app("winword", "Microsoft Word.");
        app("excel", "Microsoft Excel.");
        app("powerpnt", "Microsoft PowerPoint.");
        app("outlook", "Microsoft Outlook.");
        app("onenote", "Microsoft OneNote.");
        app("mstsc", "Подключение к удалённому рабочему столу.");
        app("anydesk", "AnyDesk — удалённый доступ.");
        app("teamviewer", "TeamViewer — удалённый доступ.");
        app("rustdesk", "RustDesk — удалённый доступ.");
        app("python", "Python — интерпретатор. Закрывайте, только если сейчас не выполняется нужный скрипт.");
        app("pythonw", "Python без консоли — выполняет скрипт в фоне.");
        app("py", "Инициализатор Python (py launcher).");
        app("java", "Java — программа на Java.");
        app("javaw", "Java без консоли — программа на Java.");
        app("node", "Node.js — среда выполнения JavaScript.");
        app("qbittorrent", "qBittorrent — торрент-клиент.");
        app("utorrent", "µTorrent — торрент-клиент.");
        app("obs64", "OBS Studio — запись и трансляции.");
        app("obsidian", "Obsidian — заметки.");
        app("notion", "Notion — заметки.");
        app("notepad", "Блокнот.");
        app("mspaint", "Paint — графический редактор.");
        app("calculatorapp", "Калькулятор Windows.");
        app("calculator", "Калькулятор Windows.");
        app("regedit", "Редактор реестра.");
        app("cmd", "Командная строка Windows.");
        app("powershell", "Windows PowerShell — командная оболочка.");
        app("pwsh", "PowerShell 7.");
        app("windowsterminal", "Терминал Windows.");
        app("gamebar", "Игровая панель Xbox (Game Bar).");
        app("openvpn", "OpenVPN — VPN-клиент.");
        app("openvpn-gui", "OpenVPN GUI.");
        app("adb", "ADB — отладка Android-устройств.");
    }

    private static final String PS_PROCS = """
            $info = @{}
            try {
              Get-CimInstance Win32_Process -ErrorAction SilentlyContinue | ForEach-Object {
                try { $info[[int]$_.ProcessId] = $_ } catch {}
              }
            } catch {}
            Get-Process -ErrorAction SilentlyContinue | ForEach-Object {
              $p = $_
              $path = ''
              try { $path = [string]$p.Path } catch {}
              $desc = ''; $co = ''
              if ($path -ne '') {
                try { $vi = [System.Diagnostics.FileVersionInfo]::GetVersionInfo($path); $desc = [string]$vi.FileDescription; $co = [string]$vi.CompanyName } catch {}
              }
              $mem = 0
              try { $mem = [int64]$p.WorkingSet64 } catch {}
              $sess = 0
              try { $sess = [int]$p.SessionId } catch {}
              $ppid = 0; $pname = ''; $cmd = ''
              try {
                $ci = $info[[int]$p.Id]
                if ($ci -ne $null) {
                  $ppid = [int]$ci.ParentProcessId
                  $cmd = [string]$ci.CommandLine
                  if ($ppid -gt 0 -and $info.ContainsKey($ppid)) { $pname = [string]$info[$ppid].Name }
                }
              } catch {}
              $nm = [string]$p.ProcessName
              $pa = $path -replace "`t", " "
              $de = ($desc -replace "`t", " ") -replace "`r", " " -replace "`n", " "
              $cn = ($co -replace "`t", " ") -replace "`r", " " -replace "`n", " "
              $pn = ($pname -replace "`t", " ") -replace "`r", " " -replace "`n", " "
              $cm = ($cmd -replace "`t", " ") -replace "`r", " " -replace "`n", " "
              Write-Output ("P`t" + $p.Id + "`t" + $nm + "`t" + $mem + "`t" + $pa + "`t" + $de + "`t" + $cn + "`t" + $sess + "`t" + $ppid + "`t" + $pn + "`t" + $cm)
            }
            """;

    public static List<Proc> list() {
        List<Proc> res = new ArrayList<>();
        Utils.Proc p = Utils.ps(PS_PROCS, 60);
        String sysRoot = Windows.env("SystemRoot", "C:\\Windows").toLowerCase(Locale.ROOT);
        if (!sysRoot.endsWith("\\")) sysRoot = sysRoot + "\\";
        for (String line : Utils.lines(p.out())) {
            if (!line.startsWith("P\t")) continue;
            String[] f = Utils.tabs(line, 11);
            int pid;
            try { pid = Integer.parseInt(f[1].trim()); } catch (Exception e) { continue; }
            String name = f[2].trim();
            long mem = 0;
            try { mem = Long.parseLong(f[3].trim()); } catch (Exception ignored) {}
            String path = f[4].trim();
            String desc = f[5].trim();
            String company = f[6].trim();
            int session = 0;
            try { session = Integer.parseInt(f[7].trim()); } catch (Exception ignored) {}
            int ppid = 0;
            try { ppid = Integer.parseInt(f[8].trim()); } catch (Exception ignored) {}
            String parentName = f[9].trim();
            String cmdline = f[10].trim();
            res.add(classify(pid, name, mem, path, desc, company, session, sysRoot, ppid, parentName, cmdline));
        }
        res.sort(Comparator.comparingInt((Proc x) -> rank(x.level))
                .thenComparing(x -> x.name.toLowerCase(Locale.ROOT))
                .thenComparingInt(x -> x.pid));
        return res;
    }

    private static int rank(String level) {
        switch (level) {
            case "suspicious": return 0;
            case "unknown": return 1;
            case "app": return 2;
            case "system": return 3;
            default: return 4;
        }
    }

    private static Proc classify(int pid, String name, long mem, String path, String desc, String company,
                                 int session, String sysRoot, int ppid, String parentName, String cmdline) {
        String key = name.toLowerCase(Locale.ROOT);
        if (key.endsWith(".exe")) key = key.substring(0, key.length() - 4);
        String[] k = KB.get(key);
        String level, about;
        if (k != null) {
            level = k[0];
            about = k[1];
        } else {
            level = "unknown";
            String d = desc.isEmpty() ? "Описание отсутствует" : desc;
            about = "Что это за программа, по базе определить не удалось. " + d
                    + (company.isEmpty() ? "" : " (издатель: " + company + ")")
                    + " Проверьте путь к файлу и папку, прежде чем завершать.";
        }
        boolean hasPath = !path.isEmpty();
        boolean inWindows = hasPath && path.toLowerCase(Locale.ROOT).startsWith(sysRoot);
        if (k != null && (level.equals("critical") || level.equals("system")) && hasPath && !inWindows) {
            level = "suspicious";
            about = "Внимание: имя похоже на системный процесс, но файл запущен вне папки Windows — возможна маскировка. " + about;
        }
        if (level.equals("unknown")) {
            String lp = path.toLowerCase(Locale.ROOT);
            if (hasPath && (lp.contains("\\temp\\") || lp.contains("\\downloads\\"))) {
                level = "suspicious";
                about = "Внимание: запущен из временной папки или «Загрузок» — проверьте, что это за программа. " + about;
            } else if (!hasPath && session == 0) {
                level = "system";
                about = "Системный процесс (путь к файлу недоступен). " + about;
            }
        }
        return new Proc(pid, name, path, desc, company, mem, session, level, verdictOf(level), about, ppid, parentName, cmdline);
    }

    public static String verdictOf(String level) {
        switch (level) {
            case "critical": return "завершать нельзя";
            case "system": return "системный процесс";
            case "app": return "программа";
            case "suspicious": return "подозрительный";
            default: return "неизвестный процесс";
        }
    }

    /** Завершает процессы. Возвращает текстовый отчёт (по строке на процесс). Защищённые PID не трогает. */
    public static String kill(List<Integer> pids) {
        StringBuilder sb = new StringBuilder();
        for (int pid : pids) {
            if (pid <= 4) {
                sb.append("[ЗАПРЕЩЕНО] PID ").append(pid).append(" — критический системный процесс\n");
                continue;
            }
            Utils.Proc r = Utils.ps("try { Stop-Process -Id " + pid + " -Force -ErrorAction Stop; Write-Output 'OK' } catch { Write-Output ('ERR: ' + $_.Exception.Message) }", 30);
            String o = r.out().trim();
            if (o.startsWith("OK")) sb.append("[OK] PID ").append(pid).append(" — процесс завершён\n");
            else sb.append("[ОШИБКА] PID ").append(pid).append(" — ").append(o.isEmpty() ? "не удалось завершить" : o).append("\n");
        }
        return sb.toString();
    }
}
