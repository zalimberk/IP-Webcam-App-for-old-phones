import com.zalimberk.ipwebcam.Nv21Ops;

import java.nio.file.Files;
import java.nio.file.Paths;

/** Host driver: java Nv21Driver <op> <in> <w> <h> [deg] <out> */
public class Nv21Driver {
    public static void main(String[] args) throws Exception {
        String op = args[0];
        byte[] in = Files.readAllBytes(Paths.get(args[1]));
        int w = Integer.parseInt(args[2]);
        int h = Integer.parseInt(args[3]);
        byte[] out = new byte[in.length];
        switch (op) {
            case "rotate":
                Nv21Ops.rotate(in, out, w, h, Integer.parseInt(args[4]));
                break;
            case "flip":
                Nv21Ops.flipHorizontal(in, out, w, h);
                break;
            case "nv12":
                Nv21Ops.nv21ToNv12(in, out, w, h);
                break;
            case "i420":
                Nv21Ops.nv21ToI420(in, out, w, h);
                break;
            default:
                throw new IllegalArgumentException(op);
        }
        Files.write(Paths.get(args[args.length - 1]), out);
    }
}
