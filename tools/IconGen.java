import com.pccare.Brand;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Генерирует иконку приложения: assets/pc-care.ico (многоразмерный, PNG внутри ICO) и assets/pc-care.png.
 * Запуск: java -cp out\classes tools\IconGen.java assets
 */
public class IconGen {
    public static void main(String[] args) throws Exception {
        Path outDir = Path.of(args.length > 0 ? args[0] : "assets");
        Files.createDirectories(outDir);
        int[] sizes = {16, 20, 24, 32, 40, 48, 64, 128, 256};
        List<byte[]> pngs = new ArrayList<>();
        for (int sz : sizes) {
            BufferedImage img = Brand.icon(sz);
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            ImageIO.write(img, "png", bos);
            pngs.add(bos.toByteArray());
            if (sz == 256) ImageIO.write(img, "png", outDir.resolve("pc-care.png").toFile());
        }
        int n = sizes.length;
        int headerSize = 6 + 16 * n;
        int offset = headerSize;
        ByteBuffer hdr = ByteBuffer.allocate(headerSize).order(ByteOrder.LITTLE_ENDIAN);
        hdr.putShort((short) 0);
        hdr.putShort((short) 1);
        hdr.putShort((short) n);
        for (int i = 0; i < n; i++) {
            int sz = sizes[i];
            hdr.put((byte) (sz >= 256 ? 0 : sz));
            hdr.put((byte) (sz >= 256 ? 0 : sz));
            hdr.put((byte) 0);
            hdr.put((byte) 0);
            hdr.putShort((short) 1);
            hdr.putShort((short) 32);
            hdr.putInt(pngs.get(i).length);
            hdr.putInt(offset);
            offset += pngs.get(i).length;
        }
        ByteArrayOutputStream ico = new ByteArrayOutputStream();
        ico.write(hdr.array());
        for (byte[] p : pngs) ico.write(p);
        Files.write(outDir.resolve("pc-care.ico"), ico.toByteArray());
        System.out.println("ICO OK: " + outDir.resolve("pc-care.ico") + " (" + ico.size() + " bytes, " + n + " sizes)");
    }
}
