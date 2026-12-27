import com.pccare.AllowedPrograms;
import com.pccare.AppData;
import com.pccare.PuaScanner;

import java.nio.file.Files;
import java.nio.file.Path;

public class SafeWhitelistTest {
    static void check(boolean ok, String label) {
        System.out.println(label + "=" + ok);
        if (!ok) throw new AssertionError(label);
    }

    public static void main(String[] args) throws Exception {
        Path javaExe = Path.of(System.getProperty("java.home"), "bin", "java.exe");
        check(Files.isRegularFile(javaExe), "java_exists");
        check(AllowedPrograms.isAllowed(javaExe), "java_runtime_trusted");
        check(AllowedPrograms.isAllowed(Path.of("C:\\Windows\\System32\\svchost.exe")), "system_svchost_trusted");
        check(AllowedPrograms.isAllowed(AppData.home().resolve("PC Care.exe")), "pc_care_home_trusted");
        check(AllowedPrograms.isAllowed(Path.of("C:\\Users\\PUPU\\Desktop\\rytut\\PC Care.exe")), "pc_care_launcher_trusted");

        Path temp = Files.createTempDirectory("pccare-whitelist-test-");
        Path fakeJava = temp.resolve("java.exe");
        Path fakeCode = temp.resolve("code.exe");
        Path unknown = temp.resolve("unknown.exe");
        Files.writeString(fakeJava, "not java");
        Files.writeString(fakeCode, "not code");
        Files.writeString(unknown, "unknown");
        check(!AllowedPrograms.isAllowed(fakeJava), "fake_java_in_temp_not_trusted");
        check(!AllowedPrograms.isAllowed(fakeCode), "fake_code_in_temp_not_trusted");
        check(!AllowedPrograms.isAllowed(unknown), "unknown_not_trusted");

        check(PuaScanner.matchReason("Java(TM) SE Development Kit 27.0.1.1 (64-bit)", "Oracle Corporation",
                "C:\\Program Files\\Java\\jdk-27.0.1.1\\") == null, "pua_java_excluded");
        check(!PuaScanner.isPuaText("\"C:\\Program Files\\Java\\jdk-27.0.1.1\\bin\\javaw.exe\" -jar app.jar"),
                "pua_java_path_excluded");
        check(PuaScanner.matchReason("360 Total Security", "Qihoo 360", "") != null, "pua_360_still_detected");

        try { Files.deleteIfExists(fakeJava); Files.deleteIfExists(fakeCode); Files.deleteIfExists(unknown); Files.deleteIfExists(temp); }
        catch (Exception ignored) {}
        System.out.println("SAFE_WHITELIST_TEST=OK");
    }
}
