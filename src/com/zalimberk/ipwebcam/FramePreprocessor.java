package com.zalimberk.ipwebcam;

/**
 * Rotates and (optionally) mirrors NV21 frames. Pure Java; buffers are reused across frames.
 */
public final class FramePreprocessor {

    private final int sensorW;
    private final int sensorH;
    private volatile int rotation;
    private volatile boolean mirror;
    private final int outW;
    private final int outH;
    private final byte[] rotBuf;
    private final byte[] outBuf;

    public FramePreprocessor(int sensorW, int sensorH, int rotation, boolean mirror) {
        this.sensorW = sensorW;
        this.sensorH = sensorH;
        this.rotation = rotation;
        this.mirror = mirror;
        int[] d = Nv21Ops.rotatedDims(sensorW, sensorH, rotation);
        this.outW = d[0];
        this.outH = d[1];
        this.rotBuf = new byte[sensorW * sensorH * 3 / 2];
        this.outBuf = new byte[sensorW * sensorH * 3 / 2];
    }

    public void setRotation(int deg) {
        this.rotation = deg;
    }

    public void setMirror(boolean m) {
        this.mirror = m;
    }

    public int getOutW() {
        return outW;
    }

    public int getOutH() {
        return outH;
    }

    /** Writes the processed frame into outBuf (valid for outW x outH). Returns outBuf. */
    public synchronized byte[] process(byte[] nv21) {
        Nv21Ops.rotate(nv21, rotBuf, sensorW, sensorH, rotation);
        if (mirror) {
            Nv21Ops.flipHorizontal(rotBuf, outBuf, outW, outH);
        } else {
            System.arraycopy(rotBuf, 0, outBuf, 0, outW * outH * 3 / 2);
        }
        return outBuf;
    }

    /** Thread-safe copy of the last processed frame, for on-demand snapshots. */
    public synchronized byte[] snapshotCopy() {
        byte[] copy = new byte[outW * outH * 3 / 2];
        System.arraycopy(outBuf, 0, copy, 0, copy.length);
        return copy;
    }
}
