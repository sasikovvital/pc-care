import com.pccare.ProgressSink;
import com.pccare.UnlockDelete;

import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

public class UnlockPendingTest {
    public static void main(String[] args) throws Exception {
        Path target = Path.of(args[0]);
        Path pending = Path.of(System.getenv("PCCARE_HOME")).resolve("data").resolve("pending-delete.txt");
        Files.createDirectories(pending.getParent());
        Files.writeString(pending, target.toString() + System.lineSeparator(), StandardCharsets.UTF_8);
        int removed = UnlockDelete.retryPending();
        System.out.println("PENDING_TARGET_EXISTS=" + Files.exists(target));
        System.out.println("PENDING_FILE_EXISTS=" + Files.exists(pending));
        System.out.println("PENDING_REMOVED=" + removed);

        Method m = UnlockDelete.class.getDeclaredMethod("scheduleAfterReboot", List.class, ProgressSink.class, StringBuilder.class);
        m.setAccessible(true);
        StringBuilder log = new StringBuilder();
        Object sr = m.invoke(null, List.of(Path.of("C:\\nonexistent-pccare-test-file.tmp")), null, log);
        System.out.println("SCHEDULE_SCRIPT_LOG_LENGTH=" + log.length());
        if (log.length() > 0) System.out.println("SCHEDULE_SCRIPT_LOG=" + log);

        if (!Files.exists(target) && !Files.exists(pending) && removed >= 1 && log.length() == 0) {
            System.out.println("PENDING_AND_SCHEDULE_TEST=OK");
            System.exit(0);
        }
        System.out.println("PENDING_AND_SCHEDULE_TEST=FAIL");
        System.exit(1);
    }
}
