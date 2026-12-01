package com.zalimberk.ipwebcam;

import android.graphics.ImageFormat;
import android.graphics.Rect;
import android.graphics.YuvImage;
import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaFormat;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.concurrent.atomic.AtomicLong;

/**
 * H.264 pipeline: NV21 -> (rotate/mirror) -> hardware MediaCodec (video/avc) -> Annex B access
 * units published on the hub; each /stream.ts client muxes them into MPEG-TS with its own TsMuxer.
 */
public final class H264Pipeline {

    /** One encoded access unit (Annex B, may include SPS/PPS before an IDR). */
    public static final class Au {
        public final long ptsUs;
        public final byte[] data;

        public Au(long ptsUs, byte[] data) {
            this.ptsUs = ptsUs;
            this.data = data;
        }
    }

    private final MediaCodec codec;
    private final FrameHub<Au> hub;
    private final FramePreprocessor pre;
    private final int colorFormat;
    private final byte[] encBuf;
    private final long minIntervalNs;
    private final AtomicLong encodedFrames = new AtomicLong();
    private volatile double fpsActual;
    private long lastFrameNs;
    private long winStartNs;
    private int winCount;
    private byte[] configNals;

    public H264Pipeline(int sensorW, int sensorH, int rotation, boolean mirror, int fps, int bitrate, FrameHub<Au> hub) throws IOException {
        this.hub = hub;
        this.pre = new FramePreprocessor(sensorW, sensorH, rotation, mirror);
        this.minIntervalNs = 1000000000L / Math.max(1, fps);
        int w = pre.getOutW();
        int h = pre.getOutH();
        codec = MediaCodec.createEncoderByType("video/avc");
        colorFormat = pickColorFormat(codec);
        MediaFormat fmt = MediaFormat.createVideoFormat("video/avc", w, h);
        fmt.setInteger(MediaFormat.KEY_COLOR_FORMAT, colorFormat);
        fmt.setInteger(MediaFormat.KEY_BIT_RATE, bitrate);
        fmt.setInteger(MediaFormat.KEY_FRAME_RATE, fps);
        fmt.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 2);
        try {
            fmt.setInteger(MediaFormat.KEY_PROFILE, MediaCodecInfo.CodecProfileLevel.AVCProfileBaseline);
        } catch (Exception ignored) {
        }
        codec.configure(fmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
        codec.start();
        encBuf = new byte[w * h * 3 / 2];
    }

    private static int pickColorFormat(MediaCodec codec) {
        MediaCodecInfo.CodecCapabilities caps = codec.getCodecInfo().getCapabilitiesForType("video/avc");
        boolean nv12 = false;
        boolean i420 = false;
        for (int c : caps.colorFormats) {
            if (c == MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420SemiPlanar) nv12 = true;
            if (c == MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Planar) i420 = true;
        }
        if (nv12) return MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420SemiPlanar;
        if (i420) return MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Planar;
        throw new IllegalStateException("encoder has no YUV420 planar/semi-planar input");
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
        int w = pre.getOutW();
        int h = pre.getOutH();
        if (colorFormat == MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420SemiPlanar) {
            Nv21Ops.nv21ToNv12(frame, encBuf, w, h);
        } else {
            Nv21Ops.nv21ToI420(frame, encBuf, w, h);
        }
        int in = codec.dequeueInputBuffer(0);
        if (in >= 0) {
            ByteBuffer buf = codec.getInputBuffers()[in];
            buf.clear();
            buf.put(encBuf);
            codec.queueInputBuffer(in, 0, encBuf.length, tsNs / 1000, 0);
        }
        drain();
        encodedFrames.incrementAndGet();
        if (tsNs - winStartNs >= 1000000000L) {
            fpsActual = winCount * 1e9 / (tsNs - winStartNs);
            winStartNs = tsNs;
            winCount = 0;
        }
        winCount++;
    }

    private void drain() {
        MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
        while (true) {
            int out = codec.dequeueOutputBuffer(info, 0);
            if (out == MediaCodec.INFO_TRY_AGAIN_LATER) {
                break;
            } else if (out == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                continue;
            } else if (out >= 0) {
                ByteBuffer buf = codec.getOutputBuffers()[out];
                byte[] data = new byte[info.size];
                buf.position(info.offset);
                buf.get(data);
                if ((info.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0) {
                    configNals = data;
                } else {
                    byte[] au = data;
                    if ((info.flags & MediaCodec.BUFFER_FLAG_KEY_FRAME) != 0 && configNals != null && configNals.length > 0) {
                        byte[] merged = new byte[configNals.length + data.length];
                        System.arraycopy(configNals, 0, merged, 0, configNals.length);
                        System.arraycopy(data, 0, merged, configNals.length, data.length);
                        au = merged;
                    }
                    hub.publish(new Au(info.presentationTimeUs, au));
                }
                codec.releaseOutputBuffer(out, false);
                if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                    break;
                }
            }
        }
    }

    /** Encodes the last processed frame to JPEG (used by /shot.jpg while in H.264 mode). */
    public byte[] snapshotJpeg(int quality) {
        byte[] frame = pre.snapshotCopy();
        if (frame == null) return null;
        ByteArrayOutputStream out = new ByteArrayOutputStream(64 * 1024);
        YuvImage img = new YuvImage(frame, ImageFormat.NV21, pre.getOutW(), pre.getOutH(), null);
        if (!img.compressToJpeg(new Rect(0, 0, pre.getOutW(), pre.getOutH()), quality, out)) {
            return null;
        }
        return out.toByteArray();
    }

    public void stop() {
        try {
            codec.stop();
            codec.release();
        } catch (RuntimeException ignored) {
        }
    }
}
