import com.zalimberk.ipwebcam.TsMuxer;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Paths;

/**
 * Host driver: reads access units (8-byte BE ptsUs, 4-byte BE len, payload) and writes MPEG-TS.
 * java TsDriver <au-file> <out.ts>
 */
public class TsDriver {
    public static void main(String[] args) throws Exception {
        byte[] all = Files.readAllBytes(Paths.get(args[0]));
        DataInputStream in = new DataInputStream(new ByteArrayInputStream(all));
        OutputStream out = new FileOutputStream(args[1]);
        TsMuxer mux = new TsMuxer(out);
        int n = 0;
        while (in.available() > 0) {
            long pts = in.readLong();
            int len = in.readInt();
            byte[] d = new byte[len];
            in.readFully(d);
            mux.writeAccessUnit(pts, d, 0, len);
            n++;
        }
        out.close();
        System.out.println("muxed " + n + " access units");
    }
}
