package com.zalimberk.ipwebcam;

/**
 * Pure-Java operations on NV21 (YUV420SP, Y plane followed by interleaved VU) frames.
 * No Android imports so the class can be unit-tested on a host JVM.
 */
public final class Nv21Ops {

    private Nv21Ops() {
    }

    /** Rotates src clockwise by deg (0/90/180/270). dst must hold w*h*3/2 bytes; dst dims are h x w for 90/270. */
    public static void rotate(byte[] src, byte[] dst, int w, int h, int deg) {
        int n = w * h;
        if (deg == 0) {
            System.arraycopy(src, 0, dst, 0, n * 3 / 2);
            return;
        }
        if (deg == 180) {
            for (int y = 0; y < h; y++) {
                for (int x = 0; x < w; x++) {
                    dst[(h - 1 - y) * w + (w - 1 - x)] = src[y * w + x];
                }
            }
            int cw = w / 2, ch = h / 2;
            for (int y = 0; y < ch; y++) {
                for (int x = 0; x < cw; x++) {
                    int si = n + (y * cw + x) * 2;
                    int di = n + ((ch - 1 - y) * cw + (cw - 1 - x)) * 2;
                    dst[di] = src[si];
                    dst[di + 1] = src[si + 1];
                }
            }
            return;
        }
        // 90 or 270 clockwise. Output dims: W2 = h, H2 = w.
        int w2 = h;
        if (deg == 90) {
            for (int y = 0; y < h; y++) {
                for (int x = 0; x < w; x++) {
                    dst[x * w2 + (h - 1 - y)] = src[y * w + x];
                }
            }
            int cw = w / 2, ch = h / 2;
            for (int y = 0; y < ch; y++) {
                for (int x = 0; x < cw; x++) {
                    int si = n + (y * cw + x) * 2;
                    int di = n + (x * (ch) + (ch - 1 - y)) * 2;
                    dst[di] = src[si];
                    dst[di + 1] = src[si + 1];
                }
            }
        } else { // 270
            for (int y = 0; y < h; y++) {
                for (int x = 0; x < w; x++) {
                    dst[(w - 1 - x) * w2 + y] = src[y * w + x];
                }
            }
            int cw = w / 2, ch = h / 2;
            for (int y = 0; y < ch; y++) {
                for (int x = 0; x < cw; x++) {
                    int si = n + (y * cw + x) * 2;
                    int di = n + ((cw - 1 - x) * ch + y) * 2;
                    dst[di] = src[si];
                    dst[di + 1] = src[si + 1];
                }
            }
        }
    }

    /** Horizontal mirror. dst may be src (in-place safe). */
    public static void flipHorizontal(byte[] src, byte[] dst, int w, int h) {
        int n = w * h;
        for (int y = 0; y < h; y++) {
            int row = y * w;
            for (int x = 0; x < w / 2; x++) {
                byte a = src[row + x];
                byte b = src[row + w - 1 - x];
                dst[row + x] = b;
                dst[row + w - 1 - x] = a;
            }
        }
        int cw = w / 2, ch = h / 2;
        for (int y = 0; y < ch; y++) {
            int row = n + y * w;
            for (int x = 0; x < cw / 2; x++) {
                int left = row + x * 2;
                int right = row + (cw - 1 - x) * 2;
                byte v0 = src[left], u0 = src[left + 1];
                dst[left] = src[right];
                dst[left + 1] = src[right + 1];
                dst[right] = v0;
                dst[right + 1] = u0;
            }
            if ((cw & 1) == 1) {
                int mid = row + (cw / 2) * 2;
                dst[mid] = src[mid];
                dst[mid + 1] = src[mid + 1];
            }
        }
    }

    /** NV21 (VU interleaved) -> NV12 (UV interleaved): swaps every chroma pair. */
    public static void nv21ToNv12(byte[] src, byte[] dst, int w, int h) {
        int n = w * h;
        System.arraycopy(src, 0, dst, 0, n);
        int cs = n / 4;
        for (int i = 0; i < cs; i++) {
            dst[n + i * 2] = src[n + i * 2 + 1];
            dst[n + i * 2 + 1] = src[n + i * 2];
        }
    }

    /** NV21 -> I420 (Y, then U plane, then V plane). */
    public static void nv21ToI420(byte[] src, byte[] dst, int w, int h) {
        int n = w * h;
        System.arraycopy(src, 0, dst, 0, n);
        int cs = n / 4;
        for (int i = 0; i < cs; i++) {
            dst[n + i] = src[n + i * 2 + 1];       // U
            dst[n + cs + i] = src[n + i * 2];      // V
        }
    }

    /** Returns output width/height after rotation. */
    public static int[] rotatedDims(int w, int h, int deg) {
        if (deg == 90 || deg == 270) return new int[]{h, w};
        return new int[]{w, h};
    }
}
