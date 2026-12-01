package com.zalimberk.ipwebcam;

import android.graphics.ImageFormat;
import android.graphics.SurfaceTexture;
import android.hardware.Camera;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Camera1 wrapper tuned for old devices (Galaxy S4 / Android 5.0.1).
 * Preview is attached to a dummy SurfaceTexture so frames keep flowing with the screen off.
 * Frames are delivered as NV21 through setPreviewCallbackWithBuffer.
 */
public final class CameraController {

    public interface FrameListener {
        void onFrame(byte[] nv21, long timestampNs);
    }

    /** Snapshot of camera capabilities, gathered without holding the camera open. */
    public static final class CamInfo {
        public int facing;
        public List<Camera.Size> sizes = new ArrayList<Camera.Size>();
        public List<int[]> fpsRanges = new ArrayList<int[]>();
        public boolean zoomSupported;
        public int maxZoom;
    }

    private Camera camera;
    private SurfaceTexture dummyTexture;
    private FrameListener listener;
    private int width;
    private int height;

    public static int facingId(String facing) {
        return "front".equals(facing) ? Camera.CameraInfo.CAMERA_FACING_FRONT : Camera.CameraInfo.CAMERA_FACING_BACK;
    }

    public static CamInfo probe(String facing) {
        CamInfo info = new CamInfo();
        info.facing = facingId(facing);
        Camera c = null;
        try {
            c = Camera.open(info.facing);
            Camera.Parameters p = c.getParameters();
            info.sizes = p.getSupportedPreviewSizes();
            info.fpsRanges = p.getSupportedPreviewFpsRange();
            info.zoomSupported = p.isZoomSupported();
            info.maxZoom = p.getMaxZoom();
        } catch (RuntimeException e) {
            info.sizes = new ArrayList<Camera.Size>();
        } finally {
            if (c != null) {
                try {
                    c.release();
                } catch (RuntimeException ignored) {
                }
            }
        }
        return info;
    }

    /** Picks the best preview size: exact match if possible, else closest to 640x480 honoring the aspect filter. */
    public static Camera.Size pickSize(List<Camera.Size> sizes, String prefRes, String aspect) {
        if (sizes == null || sizes.isEmpty()) return null;
        int pw = 0, ph = 0;
        try {
            String[] xy = prefRes.split("x");
            pw = Integer.parseInt(xy[0]);
            ph = Integer.parseInt(xy[1]);
        } catch (Exception ignored) {
        }
        if (pw > 0 && ph > 0) {
            for (Camera.Size s : sizes) {
                if (s.width == pw && s.height == ph) return s;
            }
        }
        double targetRatio = 0;
        if ("43".equals(aspect)) targetRatio = 4.0 / 3.0;
        else if ("169".equals(aspect)) targetRatio = 16.0 / 9.0;
        Camera.Size best = null;
        long bestScore = Long.MAX_VALUE;
        for (Camera.Size s : sizes) {
            if (targetRatio > 0) {
                double r = (double) s.width / s.height;
                if (Math.abs(r - targetRatio) > 0.08) continue;
            }
            long score = Math.abs((long) s.width * s.height - 640L * 480L);
            if (score < bestScore) {
                bestScore = score;
                best = s;
            }
        }
        if (best == null) {
            for (Camera.Size s : sizes) {
                long score = Math.abs((long) s.width * s.height - 640L * 480L);
                if (score < bestScore) {
                    bestScore = score;
                    best = s;
                }
            }
        }
        return best;
    }

    public void open(String facing) {
        camera = Camera.open(facingId(facing));
    }

    public CamInfo info() {
        CamInfo info = new CamInfo();
        Camera.Parameters p = camera.getParameters();
        info.sizes = p.getSupportedPreviewSizes();
        info.fpsRanges = p.getSupportedPreviewFpsRange();
        info.zoomSupported = p.isZoomSupported();
        info.maxZoom = p.getMaxZoom();
        return info;
    }

    public void configure(Camera.Size size, int fps, int zoom) throws IOException {
        Camera.Parameters p = camera.getParameters();
        p.setPreviewSize(size.width, size.height);
        p.setPreviewFormat(ImageFormat.NV21);
        List<int[]> ranges = p.getSupportedPreviewFpsRange();
        if (ranges != null && !ranges.isEmpty()) {
            int[] best = ranges.get(0);
            long bestDiff = Long.MAX_VALUE;
            for (int[] r : ranges) {
                long mid = (r[0] + r[1]) / 2;
                long diff = Math.abs(mid - fps * 1000L);
                if (diff < bestDiff) {
                    bestDiff = diff;
                    best = r;
                }
            }
            p.setPreviewFpsRange(best[0], best[1]);
        }
        if (p.isZoomSupported()) {
            p.setZoom(Math.max(0, Math.min(zoom, p.getMaxZoom())));
        }
        camera.setParameters(p);
        camera.setDisplayOrientation(90);
        width = size.width;
        height = size.height;
        dummyTexture = new SurfaceTexture(0);
        camera.setPreviewTexture(dummyTexture);
    }

    public void setZoom(int zoom) {
        if (camera == null) return;
        try {
            Camera.Parameters p = camera.getParameters();
            if (p.isZoomSupported()) {
                p.setZoom(Math.max(0, Math.min(zoom, p.getMaxZoom())));
                camera.setParameters(p);
            }
        } catch (RuntimeException ignored) {
        }
    }

    public int getZoom() {
        if (camera == null) return 0;
        try {
            return camera.getParameters().getZoom();
        } catch (RuntimeException e) {
            return 0;
        }
    }

    public void setFrameListener(FrameListener l) {
        this.listener = l;
    }

    public void start() {
        int bufSize = width * height * 3 / 2;
        camera.addCallbackBuffer(new byte[bufSize]);
        camera.addCallbackBuffer(new byte[bufSize]);
        camera.setPreviewCallbackWithBuffer(new Camera.PreviewCallback() {
            public void onPreviewFrame(byte[] data, Camera cam) {
                FrameListener l = listener;
                if (l != null && data != null) {
                    l.onFrame(data, System.nanoTime());
                }
                if (cam != null) {
                    cam.addCallbackBuffer(data);
                }
            }
        });
        camera.startPreview();
    }

    public void stop() {
        if (camera != null) {
            try {
                camera.setPreviewCallbackWithBuffer(null);
                camera.stopPreview();
                camera.release();
            } catch (RuntimeException ignored) {
            }
            camera = null;
        }
        if (dummyTexture != null) {
            try {
                dummyTexture.release();
            } catch (RuntimeException ignored) {
            }
            dummyTexture = null;
        }
    }

    public int getWidth() {
        return width;
    }

    public int getHeight() {
        return height;
    }
}
