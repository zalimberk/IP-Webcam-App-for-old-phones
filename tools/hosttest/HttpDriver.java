import com.zalimberk.ipwebcam.FrameHub;
import com.zalimberk.ipwebcam.MiniHttpServer;
import com.zalimberk.ipwebcam.StatusInfo;

import java.io.OutputStream;
import java.util.concurrent.BlockingQueue;

/** Host driver: loopback-only test server. java HttpDriver <port> */
public class HttpDriver {
    public static void main(String[] args) throws Exception {
        int port = Integer.parseInt(args[0]);
        final FrameHub<byte[]> hub = new FrameHub<byte[]>(3);
        MiniHttpServer server = new MiniHttpServer(port, "127.0.0.1", new MiniHttpServer.Handler() {
            public void handle(MiniHttpServer.Request req, MiniHttpServer.Response res) throws Exception {
                if (req.path.equals("/")) {
                    res.send(200, "text/html; charset=utf-8", "<h1>hi</h1>".getBytes("UTF-8"));
                } else if (req.path.equals("/status.json")) {
                    StatusInfo s = new StatusInfo();
                    s.running = true;
                    s.port = 18099;
                    res.send(200, "application/json", s.toJson().getBytes("UTF-8"));
                } else if (req.path.equals("/video")) {
                    OutputStream out = res.stream(200, "multipart/x-mixed-replace; boundary=ipwebcamframe", null);
                    BlockingQueue<byte[]> q = hub.subscribe();
                    try {
                        while (true) {
                            out.write(q.take());
                            out.flush();
                        }
                    } catch (Exception ignored) {
                    } finally {
                        hub.unsubscribe(q);
                    }
                } else {
                    res.sendText(404, "nope");
                }
            }
        });
        server.start();
        Thread producer = new Thread(new Runnable() {
            public void run() {
                try {
                    for (int i = 0; i < 30; i++) {
                        hub.publish(part(("FAKEJPEG-" + i).getBytes("ISO-8859-1")));
                        Thread.sleep(40);
                    }
                } catch (Exception ignored) {
                }
            }
        });
        producer.setDaemon(true);
        producer.start();
        System.out.println("READY " + server.getPort());
        Thread.sleep(120000);
    }

    private static byte[] part(byte[] jpeg) throws Exception {
        byte[] head = ("--ipwebcamframe\r\nContent-Type: image/jpeg\r\nContent-Length: "
            + jpeg.length + "\r\n\r\n").getBytes("ISO-8859-1");
        byte[] p = new byte[head.length + jpeg.length + 2];
        System.arraycopy(head, 0, p, 0, head.length);
        System.arraycopy(jpeg, 0, p, head.length, jpeg.length);
        p[p.length - 2] = '\r';
        p[p.length - 1] = '\n';
        return p;
    }
}
