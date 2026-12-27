import com.pccare.ClamAv;
import com.pccare.SandboxTraces;
import com.pccare.Utils;
import com.pccare.WinSoftware;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

public class SandboxTracesTest {
    static void check(boolean ok, String label) {
        System.out.println(label + "=" + ok);
        if (!ok) throw new AssertionError(label);
    }

    static String sha(Path p) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        byte[] d = md.digest(Files.readAllBytes(p));
        StringBuilder sb = new StringBuilder();
        for (byte b : d) sb.append(String.format("%02x", b));
        return sb.toString();
    }

    static void deleteTree(Path root) {
        try (Stream<Path> s = Files.walk(root)) {
            s.sorted(Comparator.reverseOrder()).forEach(p -> {
                try { Files.deleteIfExists(p); } catch (Exception ignored) {}
            });
        } catch (Exception ignored) {}
    }

    public static void main(String[] args) throws Exception {
        Path base = Path.of(System.getenv("TEMP"), "pccare-traces-test-" + System.nanoTime());
        Path sandbox = base.resolve("sandbox");
        Path instDir = base.resolve("Programs").resolve("TraceTestApp");
        Files.createDirectories(sandbox);
        Files.createDirectories(instDir);
        Files.writeString(sandbox.resolve("traceA.exe"), "MZ test payload A " + System.nanoTime());
        Files.writeString(sandbox.resolve("traceB.dll"), "MZ test payload B " + System.nanoTime());
        Path fileA = sandbox.resolve("traceA.exe");
        Path fileB = sandbox.resolve("traceB.dll");
        String hashA = sha(fileA);
        String hashB = sha(fileB);

        String sig = "PUA.Win.Trojan.Winlock-6629293-0";
        ClamAv.Result scan = new ClamAv.Result(true, true,
                "ClamAV: УГРОЗА — " + sig, "ClamAV: ОБНАРУЖЕНЫ УГРОЗЫ", "#F87171",
                List.of(new ClamAv.Threat(fileA.toString(), sig), new ClamAv.Threat(fileB.toString(), sig)));
        int count = SandboxTraces.recordFromSandbox(scan, null, "test-installer.exe");
        check(count == 3, "traces_recorded_count_3");
        check(Files.isRegularFile(SandboxTraces.traceFile()), "traces_file_saved");
        SandboxTraces.TraceSet set = SandboxTraces.load();
        check(set.signatures.contains(sig), "trace_signature_saved");
        check(set.files.size() == 2, "trace_files_saved_2");
        boolean hashFound = false;
        for (SandboxTraces.TraceFile tf : set.files) if (hashA.equalsIgnoreCase(tf.sha256)) hashFound = true;
        check(hashFound, "trace_sha256_saved");

        Files.copy(fileA, instDir.resolve("traceA.exe"), StandardCopyOption.REPLACE_EXISTING);
        Files.writeString(instDir.resolve("readme.txt"), "not a trace");
        WinSoftware.Program prog = new WinSoftware.Program(
                "TraceTestApp", "Test", "1.0", instDir.toString(), "", "", 0,
                "HKCU\\Software\\Microsoft\\Windows\\CurrentVersion\\Uninstall\\TraceTestApp",
                "", "", "", "", "");
        SandboxTraces.SearchResult found = SandboxTraces.search(List.of(prog), msg -> System.out.println("LOG=" + msg));
        SandboxTraces.Found match = null;
        for (SandboxTraces.Found f : found.found) {
            if (f.file != null && f.file.toAbsolutePath().normalize().equals(instDir.resolve("traceA.exe").toAbsolutePath().normalize())) {
                match = f;
                break;
            }
        }
        check(match != null, "trace_found_in_program");
        if (match != null) {
            check(match.exactHash, "trace_found_by_exact_sha256");
            check(match.program == prog, "trace_linked_to_program");
            check(match.reason.toLowerCase(Locale.ROOT).contains("sha-256"), "trace_reason_sha256");
        }

        Path outside = base.resolve("outside").resolve("renamed-copy.exe");
        Files.createDirectories(outside.getParent());
        Files.copy(fileA, outside, StandardCopyOption.REPLACE_EXISTING);
        SandboxTraces.Found standalone = new SandboxTraces.Found(null, outside, "тест", true);
        String rep = SandboxTraces.removeFound(List.of(standalone), Utils.newBackupSession("traces-test"), msg -> System.out.println("LOG=" + msg));
        check(!Files.exists(outside), "exact_trace_file_removed");
        check(rep.contains("[OK] Удалён файл-след"), "remove_report_ok");

        Path wrong = base.resolve("outside").resolve("wrong.exe");
        Files.writeString(wrong, "different content");
        SandboxTraces.Found notExact = new SandboxTraces.Found(null, wrong, "тест", false);
        String rep2 = SandboxTraces.removeFound(List.of(notExact), Utils.newBackupSession("traces-test"), null);
        check(Files.exists(wrong), "non_exact_file_kept");
        check(rep2.contains("[ОСТАВЛЕН]"), "non_exact_report");

        deleteTree(base);
        System.out.println("SANDBOX_TRACES_TEST=OK");
    }
}
