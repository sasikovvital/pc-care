import com.pccare.WinSoftware;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.List;

/**
 * Дочерний процесс для TraceGenericTest: ищет следы программы в подменённом окружении
 * (LOCALAPPDATA/APPDATA/ProgramData/ProgramFiles/профиль задаются родителем).
 */
public class TraceGenericChild {
    static String unb64(String s) {
        return new String(Base64.getDecoder().decode(s), StandardCharsets.UTF_8);
    }

    public static void main(String[] args) throws Exception {
        Path out = Path.of(unb64(args[0]));
        String name = unb64(args[1]), publisher = unb64(args[2]), loc = unb64(args[3]), icon = unb64(args[4]);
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
