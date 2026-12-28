import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;

/**
 * Проверка универсальности поиска следов: «чужие» программы (другие издатели, названия, версии, русские имена)
 * в искусственном окружении. Ничего не удаляется — только findTraces в дочернем процессе с подменёнными
 * переменными окружения (AppData/Program Files/профиль указывают на временное дерево в PCCARE_HOME).
 */
public class TraceGenericTest {
    static int failures = 0;

    static void check(boolean ok, String label) {
        System.out.println(label + "=" + ok);
        if (!ok) failures++;
    }

    static final class Env {
        Path local, roaming, programData, pf, pf86, profile, pub, home;
    }

    static Env env;

    static void touch(Path p) throws Exception {
        Files.createDirectories(p.getParent());
        if (!Files.exists(p)) Files.writeString(p, "x");
    }

    static String b64(String s) {
        return Base64.getEncoder().encodeToString((s == null ? "" : s).getBytes(StandardCharsets.UTF_8));
    }

    static List<String> run(String name, String publisher, String loc, String icon) throws Exception {
        String javaExe = Path.of(System.getProperty("java.home"), "bin", "java.exe").toString();
        String cp = System.getProperty("java.class.path");
        Path outFile = env.home.resolve("out.txt");
        Files.deleteIfExists(outFile);
        // Аргументы передаём в Base64 (UTF-8): на англоязычной Windows кириллица в командной строке
        // java.exe может искажаться кодовой страницей ANSI (например, «ЗвероПочта» → «????????»).
        List<String> cmd = new ArrayList<>(List.of(javaExe, "-Dfile.encoding=UTF-8",
                "-Duser.home=" + env.profile, "-cp", cp, "TraceGenericChild",
                b64(outFile.toString()), b64(name), b64(publisher), b64(loc), b64(icon)));
        ProcessBuilder pb = new ProcessBuilder(cmd);
        pb.redirectErrorStream(true);
        pb.environment().put("LOCALAPPDATA", env.local.toString());
        pb.environment().put("APPDATA", env.roaming.toString());
        pb.environment().put("ProgramData", env.programData.toString());
        pb.environment().put("ProgramFiles", env.pf.toString());
        pb.environment().put("ProgramFiles(x86)", env.pf86.toString());
        pb.environment().put("USERPROFILE", env.profile.toString());
        pb.environment().put("PUBLIC", env.pub.toString());
        pb.environment().put("PCCARE_HOME", env.home.toString());
        Process p = pb.start();
        String output = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        int code = p.waitFor();
        if (code != 0) throw new RuntimeException("child exit " + code + ": " + output);
        return Files.exists(outFile) ? Files.readAllLines(outFile, StandardCharsets.UTF_8) : List.of();
    }

    static boolean has(List<String> lines, String state, String path) {
        String want = path.toLowerCase();
        for (String l : lines) {
            String[] f = l.split("\t", 3);
            if (f.length < 3) continue;
            if (!f[0].equals(state)) continue;
            if (f[2].toLowerCase().equals(want)) return true;
        }
        return false;
    }

    static boolean strongInside(List<String> lines, String dir) {
        String pref = dir.toLowerCase() + "\\";
        for (String l : lines) {
            String[] f = l.split("\t", 3);
            if (f.length < 3 || !f[0].equals("STRONG")) continue;
            if (f[2].toLowerCase().startsWith(pref)) return true;
        }
        return false;
    }

    public static void main(String[] args) throws Exception {
        Path testHome = Path.of(System.getenv("PCCARE_HOME"));
        Path fake = testHome.resolve("fake");
        env = new Env();
        env.local = fake.resolve("Local");
        env.roaming = fake.resolve("Roaming");
        env.programData = fake.resolve("ProgramData");
        env.pf = fake.resolve("ProgramFiles");
        env.pf86 = fake.resolve("ProgramFilesX86");
        env.profile = fake.resolve("UserProfile");
        env.pub = fake.resolve("Public");
        env.home = fake.resolve("Home");
        for (Path d : new Path[]{env.local, env.roaming, env.programData, env.pf, env.pf86, env.profile, env.pub, env.home})
            Files.createDirectories(d);

        // --- Сценарий 1: «Acme Turbo Cleaner 3.1.2 (x64)» — вложенные папки издателя, меню «Пуск», рабочий стол ---
        Path acmeInstall = env.pf.resolve("Acme").resolve("TurboCleaner");
        touch(acmeInstall.resolve("cleaner.exe"));
        touch(env.local.resolve("TurboCleaner").resolve("cache.dat"));
        touch(env.local.resolve("Acme").resolve("TurboCleaner").resolve("data.bin"));
        Path otherApp = env.local.resolve("Acme").resolve("OtherApp");
        touch(otherApp.resolve("data.bin"));
        touch(env.roaming.resolve("Acme Turbo Cleaner").resolve("settings.ini"));
        touch(env.programData.resolve("Acme").resolve("Turbo Cleaner").resolve("logs").resolve("log.txt"));
        Path menuAcme = env.roaming.resolve("Microsoft").resolve("Windows").resolve("Start Menu").resolve("Programs").resolve("Acme Turbo Cleaner");
        touch(menuAcme.resolve("Acme Turbo Cleaner.lnk"));
        Path deskAcme = env.pub.resolve("Desktop").resolve("Acme Turbo Cleaner.lnk");
        touch(deskAcme);

        List<String> a = run("Acme Turbo Cleaner 3.1.2 (x64)", "Acme Software", acmeInstall.toString(), acmeInstall.resolve("cleaner.exe").toString());
        check(has(a, "STRONG", acmeInstall.toString()), "acme_install_dir");
        check(has(a, "STRONG", env.local.resolve("TurboCleaner").toString()), "acme_local_app");
        check(has(a, "STRONG", env.local.resolve("Acme").resolve("TurboCleaner").toString()), "acme_nested_vendor");
        check(has(a, "STRONG", env.roaming.resolve("Acme Turbo Cleaner").toString()), "acme_roaming");
        check(has(a, "STRONG", env.programData.resolve("Acme").resolve("Turbo Cleaner").toString()), "acme_programdata_nested");
        check(has(a, "STRONG", menuAcme.toString()), "acme_start_menu_folder");
        check(has(a, "STRONG", deskAcme.toString()), "acme_desktop_shortcut");
        check(!has(a, "STRONG", env.local.resolve("Acme").resolve("OtherApp").toString()), "acme_other_app_not_strong");
        check(!strongInside(a, otherApp.toString()), "acme_other_app_children_not_strong");
        check(!has(a, "STRONG", env.local.resolve("Acme").toString()), "acme_shared_vendor_not_strong");

        // --- Сценарий 2: контейнер версий «MossKit» (MossKit51 / MossKit52) ---
        Path moss51 = env.local.resolve("Programs").resolve("MossKit").resolve("MossKit51");
        Path moss52 = env.local.resolve("Programs").resolve("MossKit").resolve("MossKit52");
        touch(moss51.resolve("mosskit.exe"));
        touch(moss52.resolve("mosskit.exe"));
        List<String> b = run("MossKit 5.1 (64-bit)", "MossWorks", moss51.toString(), moss51.resolve("mosskit.exe").toString());
        check(has(b, "STRONG", moss51.toString()), "moss_actual_version_strong");
        check(!has(b, "STRONG", env.local.resolve("Programs").resolve("MossKit").toString()), "moss_container_not_strong");
        check(!has(b, "STRONG", moss52.toString()), "moss_other_version_not_strong");
        check(!strongInside(b, moss52.toString()), "moss_other_version_children_not_strong");

        // --- Сценарий 3: русское название «ЗвероПочта 7.4 (64-бит)» ---
        Path beastInstall = env.pf.resolve("ЗвероПочта");
        touch(beastInstall.resolve("mail.exe"));
        touch(env.local.resolve("ЗвероПочта").resolve("cache.dat"));
        touch(env.roaming.resolve("ЗвероПочта").resolve("settings.ini"));
        touch(env.programData.resolve("ЗвероПочта").resolve("logs").resolve("log.txt"));
        Path foreign = env.local.resolve("ДругаяПрограмма");
        touch(foreign.resolve("data.bin"));
        List<String> c = run("ЗвероПочта 7.4 (64-бит)", "ЗвероСофт", beastInstall.toString(), beastInstall.resolve("mail.exe").toString());
        check(has(c, "STRONG", beastInstall.toString()), "cyr_install_dir");
        check(has(c, "STRONG", env.local.resolve("ЗвероПочта").toString()), "cyr_local_app");
        check(has(c, "STRONG", env.roaming.resolve("ЗвероПочта").toString()), "cyr_roaming");
        check(has(c, "STRONG", env.programData.resolve("ЗвероПочта").toString()), "cyr_programdata");
        check(!has(c, "STRONG", foreign.toString()), "cyr_other_program_not_strong");

        // --- Сценарий 4: общая папка издателя Vega, вложенная только нужная программа ---
        Path vegaReader = env.local.resolve("Vega").resolve("Vega Reader");
        Path vegaNotes = env.local.resolve("Vega").resolve("Vega Notes");
        touch(vegaReader.resolve("data.bin"));
        touch(vegaNotes.resolve("data.bin"));
        List<String> d = run("Vega Reader 2.0", "Vega Corp", "", "");
        check(has(d, "STRONG", vegaReader.toString()), "vega_nested_product_strong");
        check(!has(d, "STRONG", env.local.resolve("Vega").toString()), "vega_shared_vendor_not_strong");
        check(!has(d, "STRONG", vegaNotes.toString()), "vega_sibling_product_not_strong");

        // --- Сценарий 5: идентификатор приложения (обратный домен), как ru.doka.desktop.doka2 / com.cleocode.desktop.dev ---
        Path zebraId = env.local.resolve("ru.zebra.desktop.zebra2");
        touch(zebraId.resolve("EBWebView").resolve("Default").resolve("History"));
        Path zebraOtherId = env.local.resolve("com.othertool.desktop.othertool");
        touch(zebraOtherId.resolve("data.bin"));
        Path nimbusId = env.local.resolve("com.nimbus.desktop.app");
        touch(nimbusId.resolve("cache.dat"));
        Path normalDotted = env.local.resolve("Nimbus.Sync.4");
        touch(normalDotted.resolve("data.bin"));
        Path zebraHome = env.profile.resolve(".zebra");
        touch(zebraHome.resolve("chats").resolve("chat.json"));
        Path zebraDump = env.local.resolve("CrashDumps").resolve("zebra-desktop.exe.1234.dmp");
        touch(zebraDump);
        Path zebraWer = env.programData.resolve("Microsoft").resolve("Windows").resolve("WER").resolve("ReportQueue").resolve("AppCrash_zebra-desktop.exe_abc123");
        touch(zebraWer.resolve("Report.wer"));
        Path otherDump = env.local.resolve("CrashDumps").resolve("othertool-desktop.exe.99.dmp");
        touch(otherDump);
        Path gitHome = env.profile.resolve(".git");
        touch(gitHome.resolve("config"));
        List<String> e = run("Zebra 2.1", "ZebraSoft", "", "");
        check(has(e, "STRONG", zebraId.toString()), "bundle_id_app2_strong");
        check(!has(e, "STRONG", zebraOtherId.toString()), "bundle_id_other_app_not_strong");
        check(has(e, "STRONG", zebraHome.toString()), "profile_dot_folder_strong");
        check(has(e, "STRONG", zebraDump.toString()), "crashdump_strong");
        check(has(e, "STRONG", zebraWer.toString()), "wer_report_strong");
        check(!has(e, "STRONG", otherDump.toString()), "other_app_crashdump_not_strong");
        List<String> f = run("Nimbus Sync 1.0", "Nimbus", "", "");
        check(has(f, "STRONG", nimbusId.toString()), "bundle_id_generic_suffix_strong");
        check(!has(f, "STRONG", normalDotted.toString()), "normal_dotted_folder_not_strong");
        List<String> g = run("Git 2.40", "Git", "", "");
        check(!has(g, "STRONG", gitHome.toString()), "protected_git_folder_not_strong");

        if (failures > 0) {
            System.out.println("failures=" + failures);
            System.exit(1);
        }
        System.out.println("TRACE_GENERIC_TEST=OK");
    }
}
