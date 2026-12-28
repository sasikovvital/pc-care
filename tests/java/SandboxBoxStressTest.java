import com.pccare.SandboxBridge;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

/**
 * Стресс-тест НАСТОЯЩЕЙ песочницы PC Care (портативный Sandboxie, ящик PCCareSandbox):
 * 5 шагов — 20, 40, 60, 80, 100 одновременных запусков «установщиков» в песочницу.
 * «Установщик» — безобидный stress-sleep.exe (sleep 120 секунд, без окна), скопированный под именем
 * setup_*.exe; запуск — Start.exe /box:PCCareSandbox (та же команда, что делает SandboxBridge.launchInBox,
 * только без PowerShell-обёртки с русской локалью, чтобы 100 потоков не упирались в PowerShell).
 *
 * Для каждого шага печатается: сколько запущено потоков, сколько Start.exe вернул код 0, сколько
 * процессов реально оказалось В ПЕСОЧНИЦЕ (есть в списке /listpids ящика), сколько МИМО ПЕСОЧНИЦЫ
 * (процесс работает, но его нет в списке ящика), сколько не появилось.
 *
 * Перед тестом вызывается SandboxBridge.preparePortableSandboxie() — поднимает службу/драйвер Sandboxie.
 * Если процесс не от администратора, Windows покажет обычный запрос UAC — его нужно подтвердить.
 */
public class SandboxBoxStressTest {
    private static final int[] STEPS = {20, 40, 60, 80, 100};

    static void deleteTree(Path root) {
        try (Stream<Path> s = Files.walk(root)) {
            s.sorted(Comparator.reverseOrder()).forEach(p -> {
                try { Files.deleteIfExists(p); } catch (Exception ignored) {}
            });
        } catch (Exception ignored) {}
    }

    /** Считает наши процессы по префиксу пути: [0] — в песочнице, [1] — вне песочницы. */
    static int[] countOur(String dirPrefix, Set<Integer> boxPids) {
        int inBox = 0, outside = 0;
        for (ProcessHandle ph : ProcessHandle.allProcesses().toList()) {
            String cmd = ph.info().command().orElse("");
            if (cmd.isBlank()) continue;
            String c = cmd.toLowerCase(Locale.ROOT).replace('/', '\\');
            if (!c.startsWith(dirPrefix)) continue;
            if (boxPids.contains((int) ph.pid())) inBox++; else outside++;
        }
        return new int[]{inBox, outside};
    }

    public static void main(String[] args) throws Exception {
        Path helper = Path.of(args.length > 0 ? args[0] : "out\\tests\\stress-sleep.exe");
        System.out.println("helper=" + helper + " exists=" + Files.isRegularFile(helper));
        System.out.println("sandboxie_available=" + SandboxBridge.sandboxieAvailable());
        System.out.println("driver_before=" + SandboxBridge.sandboxieDriverRunning());
        boolean prepared = SandboxBridge.preparePortableSandboxie();
        System.out.println("prepare=" + prepared + " driver_after=" + SandboxBridge.sandboxieDriverRunning());
        if (!SandboxBridge.sandboxieDriverRunning()) {
            System.out.println("SANDBOX_NOT_READY");
            System.exit(2);
        }
        final Path start = SandboxBridge.sandboxieStart();
        System.out.println("start=" + start + " boxRoot=" + SandboxBridge.boxRoot());

        Path base = Path.of(System.getenv("TEMP"), "pccare-box-stress-" + System.nanoTime());
        Files.createDirectories(base);

        // прогревочная проверка: один запуск и проверка /listpids
        {
            Path wdir = base.resolve("warmup");
            Files.createDirectories(wdir);
            Path wexe = wdir.resolve("setup_warmup_000.exe");
            Files.copy(helper, wexe, StandardCopyOption.REPLACE_EXISTING);
            String warmPrefix = wdir.toAbsolutePath().normalize().toString().toLowerCase(Locale.ROOT) + "\\";
            Process w = new ProcessBuilder(start.toString(), "/box:PCCareSandbox", wexe.toString())
                    .redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
            w.waitFor(30, TimeUnit.SECONDS);
            int found = 0;
            for (int i = 0; i < 10 && found == 0; i++) {
                Thread.sleep(400);
                Set<Integer> bp = new HashSet<>(SandboxBridge.boxProcessIds());
                found = countOur(warmPrefix, bp)[0];
            }
            System.out.println("warmup_in_box=" + found + " box_pids=" + SandboxBridge.boxProcessIds().size());
            for (ProcessHandle ph : ProcessHandle.allProcesses().toList()) {
                String cmd = ph.info().command().orElse("").toLowerCase(Locale.ROOT).replace('/', '\\');
                if (cmd.startsWith(warmPrefix)) { try { ph.destroyForcibly(); } catch (Exception ignored) {} }
            }
            try { SandboxBridge.clearSandboxieBox(); } catch (Throwable ignored) {}
            deleteTree(wdir);
            Thread.sleep(800);
        }

        System.out.println("== Стресс-тест песочницы PCCareSandbox (5 шагов) ==");
        System.out.println("STEP;THREADS;START_OK;IN_BOX;OUTSIDE;MISSING;TIME_MS");

        for (int n : STEPS) {
            Path dir = base.resolve("step-" + n);
            Files.createDirectories(dir);
            List<Path> files = new ArrayList<>();
            for (int i = 0; i < n; i++) {
                Path exe = dir.resolve(String.format("setup_%d_%03d.exe", n, i));
                Files.copy(helper, exe, StandardCopyOption.REPLACE_EXISTING);
                files.add(exe);
            }
            String prefix = dir.toAbsolutePath().normalize().toString().toLowerCase(Locale.ROOT) + "\\";

            ExecutorService pool = Executors.newFixedThreadPool(n);
            final CountDownLatch gate = new CountDownLatch(1);
            List<Future<Integer>> futs = new ArrayList<>();
            for (final Path f : files) {
                futs.add(pool.submit(() -> {
                    gate.await();
                    try {
                        Process p = new ProcessBuilder(start.toString(), "/box:PCCareSandbox", f.toString())
                                .redirectErrorStream(true)
                                .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                                .start();
                        boolean done = p.waitFor(30, TimeUnit.SECONDS);
                        return (done && p.exitValue() == 0) ? 1 : 0;
                    } catch (Exception e) {
                        return 0;
                    }
                }));
            }
            long t0 = System.currentTimeMillis();
            gate.countDown();
            int startOk = 0;
            for (Future<Integer> fut : futs) {
                try { startOk += fut.get(120, TimeUnit.SECONDS); } catch (Exception ignored) {}
            }
            pool.shutdown();

            int inBox = 0, outside = 0;
            for (int attempt = 0; attempt < 40; attempt++) {
                Thread.sleep(400);
                Set<Integer> bp = new HashSet<>(SandboxBridge.boxProcessIds());
                int[] c = countOur(prefix, bp);
                inBox = c[0]; outside = c[1];
                if (inBox + outside >= n) break;
            }
            long took = System.currentTimeMillis() - t0;
            int missing = n - inBox - outside;
            System.out.println(n + ";" + n + ";" + startOk + ";" + inBox + ";" + outside + ";" + missing + ";" + took);

            for (ProcessHandle ph : ProcessHandle.allProcesses().toList()) {
                String cmd = ph.info().command().orElse("").toLowerCase(Locale.ROOT).replace('/', '\\');
                if (cmd.startsWith(prefix)) { try { ph.destroyForcibly(); } catch (Exception ignored) {} }
            }
            try { SandboxBridge.clearSandboxieBox(); } catch (Throwable t) { System.out.println("clear_err=" + t); }
            deleteTree(dir);
            Thread.sleep(800);
        }

        System.out.println("SANDBOX_BOX_STRESS_TEST=OK");
        System.exit(0);
    }
}
