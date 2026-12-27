import com.pccare.ProgressSink;
import com.pccare.UnlockDelete;

import java.nio.file.Files;
import java.nio.file.Path;

public class UnlockDeleteTest {
    public static void main(String[] args) throws Exception {
        Path target = Path.of(args[0]);
        boolean folder = args.length > 1 && "folder".equals(args[1]);
        StringBuilder log = new StringBuilder();
        ProgressSink sink = new ProgressSink() {
            @Override public void step(int done, int total, String detail) {
                if (detail != null) System.out.println("SINK: " + detail);
            }
        };
        UnlockDelete.Result r = folder
                ? UnlockDelete.deleteTree(target, sink, log)
                : UnlockDelete.deleteFile(target, sink, log);
        System.out.println("existsAfter=" + Files.exists(target));
        System.out.println("deleted=" + r.deleted + " killed=" + r.killed + " scheduled=" + r.scheduled
                + " pending=" + r.pending + " failed=" + r.failed + " handledAll=" + r.handledAll());
        System.out.println("LOG:");
        System.out.println(log);
        if (Files.exists(target) || r.killed < 1 || r.deleted < 1) {
            System.out.println("UNLOCK_DELETE_TEST=FAIL");
            System.exit(1);
        }
        System.out.println("UNLOCK_DELETE_TEST=OK");
        System.exit(0);
    }
}
