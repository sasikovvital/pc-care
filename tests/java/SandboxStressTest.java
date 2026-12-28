import com.pccare.InstallWatcher;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * Нагрузочный тест авто-перехвата установщиков PC Care (5 шагов: 20, 40, 60, 80, 100 одновременно).
 * На каждом шаге потоки запускают безопасные «установщики» — копии PING.EXE с именами setup_*.exe
 * во временной папке. Включается режим нагрузочного перехвата InstallWatcher: перехват = остановка
 * процесса (как это делает авто-песочница перед отправкой в Sandboxie, но без GUI-сценария).
 * Считаем: сколько запущено потоков, сколько перехвачено (остановлено PC Care), сколько прорвалось.
 */
public class SandboxStressTest {
    private static final int[] STEPS = {20, 40, 60, 80, 100};
    private static final long QUIET_MS = 4000L;
    private static final long MAX_WAIT_MS = 60000L;

    static int countAlive(Process[] procs) {
        int n = 0;
        for (Process p : procs) if (p != null && p.isAlive()) n++;
        return n;
    }

    static void deleteTree(Path root) {
        try (var s = Files.walk(root)) {
            s.sorted(Comparator.reverseOrder()).forEach(p -> {
                try { Files.deleteIfExists(p); } catch (Exception ignored) {}
            });
        } catch (Exception ignored) {}
    }

    public static void main(String[] args) throws Exception {
        Path ping = Path.of("C:\\Windows\\System32\\PING.EXE");
        if (!Files.isRegularFile(ping)) {
            System.out.println("PING_NOT_FOUND");
            System.exit(2);
        }
        Path base = Path.of(System.getenv("TEMP"), "pccare-stress-" + System.nanoTime());
        Files.createDirectories(base);

        InstallWatcher.setAutoEnabled(true);
        InstallWatcher.setAutoSandboxEnabled(true);
        InstallWatcher.setStressInterceptOnly(true);
        InstallWatcher.start();
        Thread.sleep(700);

        System.out.println("== Стресс-тест перехвата установщиков (5 шагов) ==");
        System.out.println("STEP;THREADS;LAUNCHED;CAUGHT;SLIPPED;TIME_MS");

        int totalLaunched = 0, totalCaught = 0, totalSlipped = 0;
        for (int n : STEPS) {
            Path dir = base.resolve("step-" + n);
            Files.createDirectories(dir);
            List<Path> files = new ArrayList<>();
            for (int i = 0; i < n; i++) {
                Path exe = dir.resolve(String.format("setup_%d_%03d.exe", n, i));
                Files.copy(ping, exe, StandardCopyOption.REPLACE_EXISTING);
                files.add(exe);
            }
            Process[] procs = new Process[n];
            final CountDownLatch ready = new CountDownLatch(n);
            final CountDownLatch go = new CountDownLatch(1);
            final CountDownLatch started = new CountDownLatch(n);
            for (int i = 0; i < n; i++) {
                final int idx = i;
                Thread t = new Thread(() -> {
                    ready.countDown();
                    try { go.await(); } catch (InterruptedException ignored) {}
                    try {
                        procs[idx] = new ProcessBuilder(files.get(idx).toString(), "-n", "90", "127.0.0.1")
                                .redirectErrorStream(true)
                                .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                                .start();
                    } catch (Exception ignored) {}
                    started.countDown();
                }, "stress-launch-" + i);
                t.setDaemon(true);
                t.start();
            }
            ready.await(15, TimeUnit.SECONDS);
            long t0 = System.currentTimeMillis();
            go.countDown();
            started.await(60, TimeUnit.SECONDS);
            int launched = 0;
            for (Process p : procs) if (p != null) launched++;

            int alive = countAlive(procs);
            int prev = alive;
            long lastChange = System.currentTimeMillis();
            long deadline = t0 + MAX_WAIT_MS;
            while (alive > 0 && System.currentTimeMillis() < deadline) {
                Thread.sleep(250);
                alive = countAlive(procs);
                if (alive != prev) {
                    prev = alive;
                    lastChange = System.currentTimeMillis();
                } else if (System.currentTimeMillis() - lastChange >= QUIET_MS) {
                    break;
                }
            }
            long took = System.currentTimeMillis() - t0;
            int slipped = alive;
            int caught = launched - slipped;
            totalLaunched += launched;
            totalCaught += caught;
            totalSlipped += slipped;
            System.out.println(n + ";" + n + ";" + launched + ";" + caught + ";" + slipped + ";" + took
                    + "   (перехвачено " + caught + " из " + launched + ", прорвалось " + slipped + ")");

            for (Process p : procs) {
                if (p != null && p.isAlive()) {
                    try { p.descendants().forEach(ProcessHandle::destroyForcibly); } catch (Exception ignored) {}
                    try { p.destroyForcibly(); } catch (Exception ignored) {}
                }
            }
            for (Process p : procs) {
                if (p != null) { try { p.waitFor(3, TimeUnit.SECONDS); } catch (Exception ignored) {} }
            }
            deleteTree(dir);
            Thread.sleep(1500);
        }

        System.out.println("TOTAL launched=" + totalLaunched + " caught=" + totalCaught + " slipped=" + totalSlipped);
        System.out.println("watcher_intercepted_counter=" + InstallWatcher.stressInterceptedCount());
        System.out.println("SANDBOX_STRESS_TEST=OK");
        System.exit(0);
    }
}
