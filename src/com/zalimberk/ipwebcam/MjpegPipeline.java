package com.zalimberk.ipwebcam;

import android.graphics.ImageFormat;
import android.graphics.Rect;
import android.graphics.YuvImage;

import java.io.ByteArrayOutputStream;
import java.util.concurrent.atomic.AtomicLong;

/**
 * MJPEG pipeline: NV21 -> (rotate/mirror) -> JPEG -> multipart/x-mixed-replace parts on the hub.
 */
public final class MjpegPipeline {

    public static final String BOUNDARY = "ipwebcamframe";

    private final FrameHub<byte[]> hub;
    private final FramePreprocessor pre;
    private final int fps;
    private final long minIntervalNs;
    private final ByteArrayOutputStream jpegOut = new ByteArrayOutputStream(64 * 1024);
    private final Rect rect = new Rect();
    private final AtomicLong encodedFrames = new AtomicLong();
    private volatile int quality;
    private volatile byte[] lastJpeg;
    private long lastFrameNs;
    private long winStartNs;
    private int winCount;
    private volatile double fpsActual;

    public MjpegPipeline(int sensorW, int sensorH, int rotation, boolean mirror, int fps, int quality, FrameHub<byte[]> hub) {
        this.hub = hub;
        this.pre = new FramePreprocessor(sensorW, sensorH, rotation, mirror);
        this.fps = fps;
        this.minIntervalNs = 1000000000L / Math.max(1, fps);
        this.quality = quality;
        this.rect.set(0, 0, pre.getOutW(), pre.getOutH());
    }

    public void setQuality(int q) {
        this.quality = Math.max(5, Math.min(100, q));
    }

    public void setMirror(boolean m) {
        pre.setMirror(m);
    }

    public double getFpsActual() {
        return fpsActual;
    }

    public long getEncodedFrames() {
        return encodedFrames.get();
    }

    public byte[] getLastJpeg() {
        return lastJpeg;
    }

    public int getOutW() {
        return pre.getOutW();
    }

    public int getOutH() {
        return pre.getOutH();
    }

    public void onFrame(byte[] nv21, long tsNs) {
        if (tsNs - lastFrameNs < minIntervalNs) {
            return;
        }
        lastFrameNs = tsNs;
        byte[] frame = pre.process(nv21);
        jpegOut.reset();
        YuvImage img = new YuvImage(frame, ImageFormat.NV21, pre.getOutW(), pre.getOutH(), null);
        if (!img.compressToJpeg(rect, quality, jpegOut)) {
            return;
        }
        byte[] jpeg = jpegOut.toByteArray();
        lastJpeg = jpeg;
        hub.publish(buildPart(jpeg));
        encodedFrames.incrementAndGet();
        if (tsNs - winStartNs >= 1000000000L) {
            fpsActual = winCount * 1e9 / (tsNs - winStartNs);
            winStartNs = tsNs;
            winCount = 0;
        }
        winCount++;
    }

    public static byte[] buildPart(byte[] jpeg) {
        byte[] head = ("--" + BOUNDARY + "\r\nContent-Type: image/jpeg\r\nContent-Length: " + jpeg.length + "\r\n\r\n")
            .getBytes(java.nio.charset.StandardCharsets.ISO_8859_1);
        byte[] part = new byte[head.length + jpeg.length + 2];
        System.arraycopy(head, 0, part, 0, head.length);
        System.arraycopy(jpeg, 0, part, head.length, jpeg.length);
        part[part.length - 2] = '\r';
        part[part.length - 1] = '\n';
        return part;
    }
}
