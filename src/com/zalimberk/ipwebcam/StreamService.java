package com.zalimberk.ipwebcam;

import android.app.Notification;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.hardware.Camera;
import android.os.Binder;
import android.os.IBinder;
import android.os.PowerManager;

import java.io.IOException;
import java.io.OutputStream;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.BlockingQueue;

/**
 * Foreground service that owns the camera, the encoder pipeline and the HTTP server.
 * Screen-off streaming works because the preview runs on a dummy SurfaceTexture and a
 * partial wake lock keeps the CPU alive.
 */
public final class StreamService extends Service {

    public static final String ACTION_STOP = "com.zalimberk.ipwebcam.STOP";

    private final IBinder binder = new LocalBinder();

    public final class LocalBinder extends Binder {
        public StreamService service() {
            return StreamService.this;
        }
    }

    private CameraController camera;
    private MiniHttpServer server;
    private FrameHub<?> hub;
    private MjpegPipeline mjpeg;
    private H264Pipeline h264;
    private PowerManager.WakeLock wakeLock;
    private Settings settings;
    private final StatusInfo status = new StatusInfo();
    private volatile boolean running;
    private BroadcastReceiver stopReceiver;

    @Override
    public IBinder onBind(Intent intent) {
        return binder;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        stopReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                stopSelf();
            }
        };
        registerReceiver(stopReceiver, new IntentFilter(ACTION_STOP));
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (!running) {
            startStreaming();
        }
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        stopStreaming();
        try {
            unregisterReceiver(stopReceiver);
        } catch (RuntimeException ignored) {
        }
        super.onDestroy();
    }

    public synchronized boolean isRunning() {
        return running;
    }

    public StatusInfo getStatus() {
        StatusInfo s = new StatusInfo();
        synchronized (this) {
            s.running = running;
            s.error = status.error;
            s.ip = status.ip;
            s.port = status.port;
            s.codec = status.codec;
            s.width = status.width;
            s.height = status.height;
            s.sensorWidth = status.sensorWidth;
            s.sensorHeight = status.sensorHeight;
            s.fps = status.fps;
            s.jpegQuality = status.jpegQuality;
            s.bitrate = status.bitrate;
            s.rotation = status.rotation;
            s.mirror = status.mirror;
            s.zoom = status.zoom;
            s.maxZoom = status.maxZoom;
            s.facing = status.facing;
            s.aspect = status.aspect;
        }
        s.fpsActual = currentFpsActual();
        s.streamClients = hub != null ? hub.subscriberCount() : 0;
        s.httpClients = server != null ? server.getActiveClients() : 0;
        return s;
    }

    public String getStatusLine() {
        StatusInfo s = getStatus();
        if (!s.running) {
            return s.error != null && s.error.length() > 0 ? "Error: " + s.error : "Not streaming";
        }
        return s.baseUrl() + "\n" + s.codec.toUpperCase() + "  " + s.width + "x" + s.height + " @ " + s.fps
            + " fps (" + String.format("%.1f", s.fpsActual) + " actual)  |  clients: " + s.streamClients
            + (s.codec.equals("mjpeg") ? "  |  jpeg q" + s.jpegQuality : "  |  " + (s.bitrate / 1000) + " kbps");
    }

    public java.util.List<String> getSupportedResolutions() {
        java.util.List<String> out = new java.util.ArrayList<String>();
        CameraController.CamInfo info = CameraController.probe(settings != null ? settings.facing : "back");
        for (Camera.Size s : info.sizes) {
            out.add(s.width + "x" + s.height);
        }
        return out;
    }

    public int getMaxZoom() {
        CameraController.CamInfo info = CameraController.probe(settings != null ? settings.facing : "back");
        return info.maxZoom;
    }

    /** Applies settings that can change without restarting the camera/encoder. */
    public synchronized void applyLive(int zoom, boolean mirror, int jpegQuality) {
        if (camera != null) camera.setZoom(zoom);
        if (mjpeg != null) {
            mjpeg.setMirror(mirror);
            mjpeg.setQuality(jpegQuality);
        }
        if (h264 != null) {
            h264.setMirror(mirror);
        }
        status.zoom = zoom;
        status.mirror = mirror;
        status.jpegQuality = jpegQuality;
    }

    private double currentFpsActual() {
        if (mjpeg != null) return mjpeg.getFpsActual();
        if (h264 != null) return h264.getFpsActual();
        return 0;
    }

    private synchronized void startStreaming() {
        settings = Settings.load(this);
        status.error = "";
        status.ip = NetUtils.getLocalIpv4();
        status.port = settings.port;
        status.codec = settings.codec;
        status.fps = settings.fps;
        status.jpegQuality = settings.jpegQuality;
        status.bitrate = settings.bitrate;
        status.rotation = settings.rotation;
        status.mirror = settings.mirror;
        status.zoom = settings.zoom;
        status.facing = settings.facing;
        status.aspect = settings.aspect;
        try {
            camera = new CameraController();
            camera.open(settings.facing);
            CameraController.CamInfo info = camera.info();
            Camera.Size size = CameraController.pickSize(info.sizes, settings.resolution, settings.aspect);
            if (size == null) throw new IllegalStateException("camera has no preview sizes");
            camera.configure(size, settings.fps, settings.zoom);
            settings.resolution = size.width + "x" + size.height;
            status.sensorWidth = size.width;
            status.sensorHeight = size.height;
            status.maxZoom = info.maxZoom;

            if ("h264".equals(settings.codec)) {
                try {
                    FrameHub<H264Pipeline.Au> h = new FrameHub<H264Pipeline.Au>(3);
                    hub = h;
                    h264 = new H264Pipeline(size.width, size.height, settings.rotation, settings.mirror, settings.fps, settings.bitrate, h);
                    final H264Pipeline p = h264;
                    camera.setFrameListener(new CameraController.FrameListener() {
                        public void onFrame(byte[] nv21, long tsNs) {
                            p.onFrame(nv21, tsNs);
                        }
                    });
                } catch (Exception e) {
                    status.error = "H.264 encoder unavailable (" + e.getMessage() + "), using MJPEG";
                    settings.codec = "mjpeg";
                    status.codec = "mjpeg";
                    hub = null;
                    h264 = null;
                    FrameHub<byte[]> h = new FrameHub<byte[]>(3);
                    hub = h;
                    mjpeg = new MjpegPipeline(size.width, size.height, settings.rotation, settings.mirror, settings.fps, settings.jpegQuality, h);
                    final MjpegPipeline p = mjpeg;
                    camera.setFrameListener(new CameraController.FrameListener() {
                        public void onFrame(byte[] nv21, long tsNs) {
                            p.onFrame(nv21, tsNs);
                        }
                    });
                }
            } else {
                FrameHub<byte[]> h = new FrameHub<byte[]>(3);
                hub = h;
                mjpeg = new MjpegPipeline(size.width, size.height, settings.rotation, settings.mirror, settings.fps, settings.jpegQuality, h);
                final MjpegPipeline p = mjpeg;
                camera.setFrameListener(new CameraController.FrameListener() {
                    public void onFrame(byte[] nv21, long tsNs) {
                        p.onFrame(nv21, tsNs);
                    }
                });
            }

            int[] dims = Nv21Ops.rotatedDims(size.width, size.height, settings.rotation);
            status.width = dims[0];
            status.height = dims[1];

            camera.start();

            server = new MiniHttpServer(settings.port, new Router());
            server.start();

            if (settings.wakeLock) {
                PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
                wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ipwebcam:stream");
                wakeLock.acquire();
            }
            running = true;
            status.running = true;
            startForeground(1, buildNotification());
        } catch (Exception e) {
            status.error = e.getMessage() != null ? e.getMessage() : String.valueOf(e);
            status.running = false;
            cleanupLocked();
        }
    }

    private synchronized void stopStreaming() {
        running = false;
        status.running = false;
        stopForeground(true);
        cleanupLocked();
    }

    private void cleanupLocked() {
        if (server != null) {
            server.stop();
            server = null;
        }
        if (camera != null) {
            camera.setFrameListener(null);
            camera.stop();
            camera = null;
        }
        if (mjpeg != null) {
            mjpeg = null;
        }
        if (h264 != null) {
            h264.stop();
            h264 = null;
        }
        hub = null;
        if (wakeLock != null && wakeLock.isHeld()) {
            wakeLock.release();
        }
        wakeLock = null;
    }

    private Notification buildNotification() {
        Intent open = new Intent(this, MainActivity.class);
        PendingIntent pi = PendingIntent.getActivity(this, 0, open, 0);
        Intent stop = new Intent(ACTION_STOP);
        PendingIntent stopPi = PendingIntent.getBroadcast(this, 0, stop, 0);
        Notification.Builder b = new Notification.Builder(this)
            .setSmallIcon(android.R.drawable.ic_menu_camera)
            .setContentTitle("IP Webcam")
            .setContentText("streaming on " + status.ip + ":" + status.port)
            .setContentIntent(pi)
            .setOngoing(true)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Stop", stopPi);
        return b.build();
    }

    private byte[] snapshotJpeg() {
        if (mjpeg != null) {
            byte[] j = mjpeg.getLastJpeg();
            if (j != null) return j;
        }
        if (h264 != null) {
            return h264.snapshotJpeg(80);
        }
        return null;
    }

    private final class Router implements MiniHttpServer.Handler {
        public void handle(MiniHttpServer.Request req, MiniHttpServer.Response res) throws Exception {
            String path = req.path;
            if ("/".equals(path) || "/index.html".equals(path)) {
                res.send(200, "text/html; charset=utf-8", WebGui.renderPage().getBytes("UTF-8"));
            } else if ("/status.json".equals(path)) {
                res.send(200, "application/json", getStatus().toJson().getBytes("UTF-8"));
            } else if ("/shot.jpg".equals(path)) {
                byte[] j = snapshotJpeg();
                if (j == null) {
                    res.sendText(409, "no frame yet");
                } else {
                    res.send(200, "image/jpeg", j);
                }
            } else if ("/video".equals(path)) {
                if (mjpeg == null) {
                    res.sendText(409, "codec is h264; use /stream.ts");
                    return;
                }
                streamMjpeg(res);
            } else if ("/stream.ts".equals(path)) {
                if (h264 == null) {
                    res.sendText(409, "codec is mjpeg; use /video");
                    return;
                }
                streamTs(res);
            } else if ("/favicon.ico".equals(path)) {
                Map<String, String> h = new HashMap<String, String>();
                res.send(204, "image/x-icon", new byte[0]);
            } else {
                res.sendText(404, "not found: " + path);
            }
        }

        private void streamMjpeg(MiniHttpServer.Response res) throws IOException, InterruptedException {
            OutputStream out = res.stream(200, "multipart/x-mixed-replace; boundary=" + MjpegPipeline.BOUNDARY, null);
            @SuppressWarnings("unchecked")
            FrameHub<byte[]> h = (FrameHub<byte[]>) hub;
            BlockingQueue<byte[]> q = h.subscribe();
            try {
                while (true) {
                    byte[] part = q.take();
                    out.write(part);
                    out.flush();
                }
            } catch (Exception ignored) {
            } finally {
                h.unsubscribe(q);
            }
        }

        @SuppressWarnings("unchecked")
        private void streamTs(MiniHttpServer.Response res) throws IOException, InterruptedException {
            OutputStream out = res.stream(200, "video/mp2t", null);
            FrameHub<H264Pipeline.Au> h = (FrameHub<H264Pipeline.Au>) hub;
            BlockingQueue<H264Pipeline.Au> q = h.subscribe();
            try {
                TsMuxer muxer = new TsMuxer(out);
                while (true) {
                    H264Pipeline.Au au = q.take();
                    muxer.writeAccessUnit(au.ptsUs, au.data, 0, au.data.length);
                }
            } catch (Exception ignored) {
            } finally {
                h.unsubscribe(q);
            }
        }
    }
}
