import com.pccare.WinSoftware;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * Дочерний процесс для TraceGenericTest: ищет следы программы в подменённом окружении
 * (LOCALAPPDATA/APPDATA/ProgramData/ProgramFiles/профиль задаются родителем).
 */
public class TraceGenericChild {
    public static void main(String[] args) throws Exception {
        Path out = Path.of(args[0]);
        String name = args[1], publisher = args[2], loc = args[3], icon = args[4];
        WinSoftware.Program p = new WinSoftware.Program(name, publisher, "", loc, "", "", 0L, "", icon,
                "", "", "", "");
        StringBuilder sb = new StringBuilder();
        List<WinSoftware.Trace> ts = WinSoftware.findTraces(p);
        for (WinSoftware.Trace t : ts) {
            sb.append(t.strong ? "STRONG" : "weak").append('\t').append(t.kind).append('\t')
              .append(t.path).append('\n');
        }
        Files.writeString(out, sb.toString(), StandardCharsets.UTF_8);
    }
}
