package com.zalimberk.ipwebcam;

import java.io.IOException;
import java.io.OutputStream;

/**
 * Minimal MPEG-TS muxer for a single H.264 elementary stream (Annex B).
 * Writes PAT/PMT, PES with PTS, PCR on the first packet of every access unit.
 * Pure Java (no Android imports) so it can be validated on a host JVM with ffprobe/ffmpeg.
 */
public final class TsMuxer {

    public static final int PAT_PID = 0x0000;
    public static final int PMT_PID = 0x1000;
    public static final int VIDEO_PID = 0x0100;
    private static final int STREAM_TYPE_H264 = 0x1B;
    private static final long PTS_WRAP = 1L << 33;

    private final OutputStream out;
    private final byte[] pkt = new byte[188];
    private int ccPat;
    private int ccPmt;
    private int ccVid;
    private long auCount;

    public TsMuxer(OutputStream out) throws IOException {
        this.out = out;
        writePatPmt();
    }

    /** Muxes one access unit (all Annex B NALs of a frame, including start codes). ptsUs in microseconds. */
    public synchronized void writeAccessUnit(long ptsUs, byte[] es, int off, int len) throws IOException {
        boolean key = containsIdr(es, off, len);
        if (key || auCount % 100 == 0) {
            writePatPmt();
        }
        writePes(ptsUs, es, off, len);
        auCount++;
        out.flush();
    }

    public synchronized void flush() throws IOException {
        out.flush();
    }

    private void writePatPmt() throws IOException {
        writeSection(PAT_PID, buildPat(), 0x40, 0); // PUSI=1 for PSI
        writeSection(PMT_PID, buildPmt(), 0x40, 1);
    }

    private byte[] buildPat() {
        byte[] s = new byte[8 + 4 + 4];
        int i = 0;
        s[i++] = 0x00;                 // table_id
        s[i++] = (byte) 0xB0;          // section_syntax_indicator=1, reserved=11
        s[i++] = 13;                   // section_length
        s[i++] = 0x00; s[i++] = 0x01;  // transport_stream_id
        s[i++] = (byte) 0xC1;          // reserved, version 0, current_next=1
        s[i++] = 0x00;                 // section_number
        s[i++] = 0x00;                 // last_section_number
        s[i++] = 0x00; s[i++] = 0x01;  // program_number 1
        s[i++] = (byte) (0xE0 | (PMT_PID >> 8));
        s[i++] = (byte) (PMT_PID & 0xFF);
        int crc = crc32Mpeg(s, 0, i);
        s[i++] = (byte) (crc >>> 24);
        s[i++] = (byte) (crc >>> 16);
        s[i++] = (byte) (crc >>> 8);
        s[i++] = (byte) crc;
        return s;
    }

    private byte[] buildPmt() {
        byte[] s = new byte[3 + 18]; // 3-byte header + section_length(18)
        int i = 0;
        s[i++] = 0x02;                 // table_id
        s[i++] = (byte) 0xB0;
        s[i++] = 18;                   // section_length
        s[i++] = 0x00; s[i++] = 0x01;  // program_number
        s[i++] = (byte) 0xC1;
        s[i++] = 0x00;
        s[i++] = 0x00;
        s[i++] = (byte) (0xE0 | (VIDEO_PID >> 8));
        s[i++] = (byte) (VIDEO_PID & 0xFF); // PCR_PID
        s[i++] = (byte) 0xF0; s[i++] = 0x00; // program_info_length = 0
        s[i++] = (byte) STREAM_TYPE_H264;
        s[i++] = (byte) (0xE0 | (VIDEO_PID >> 8));
        s[i++] = (byte) (VIDEO_PID & 0xFF);
        s[i++] = (byte) 0xF0; s[i++] = 0x00; // ES_info_length = 0
        int crc = crc32Mpeg(s, 0, i);
        s[i++] = (byte) (crc >>> 24);
        s[i++] = (byte) (crc >>> 16);
        s[i++] = (byte) (crc >>> 8);
        s[i++] = (byte) crc;
        return s;
    }

    /** Writes one 188-byte TS packet carrying a PSI section (payload only, stuffed with 0xFF). */
    private void writeSection(int pid, byte[] section, int headerByte1, int which) throws IOException {
        pkt[0] = 0x47;
        pkt[1] = (byte) (headerByte1 | ((pid >> 8) & 0x1F));
        pkt[2] = (byte) (pid & 0xFF);
        int cc = which == 0 ? ccPat++ & 0x0F : ccPmt++ & 0x0F;
        pkt[3] = (byte) (0x10 | cc); // payload only
        int pos = 4;
        System.arraycopy(section, 0, pkt, pos, section.length);
        pos += section.length;
        while (pos < 188) {
            pkt[pos++] = (byte) 0xFF;
        }
        out.write(pkt);
    }

    private void writePes(long ptsUs, byte[] es, int off, int len) throws IOException {
        long pts90 = (ptsUs * 90 / 1000) % PTS_WRAP;
        if (pts90 < 0) pts90 += PTS_WRAP;

        int pesLen = 14 + len;
        byte[] pes = new byte[pesLen];
        int p = 0;
        pes[p++] = 0x00; pes[p++] = 0x00; pes[p++] = 0x01;
        pes[p++] = (byte) 0xE0; // video stream id
        int fieldLen = 3 + 5 + len;
        int pesPacketLength = fieldLen > 0xFFFF ? 0 : fieldLen;
        pes[p++] = (byte) (pesPacketLength >>> 8);
        pes[p++] = (byte) pesPacketLength;
        pes[p++] = (byte) 0x80; // '10', no scrambling/priority/align/copyright/original
        pes[p++] = (byte) 0x80; // PTS only
        pes[p++] = 0x05;        // header_data_length
        pes[p++] = (byte) (0x20 | (((pts90 >>> 30) & 0x07) << 1) | 1);
        pes[p++] = (byte) ((pts90 >>> 22) & 0xFF);
        pes[p++] = (byte) ((((pts90 >>> 15) & 0x7F) << 1) | 1);
        pes[p++] = (byte) ((pts90 >>> 7) & 0xFF);
        pes[p++] = (byte) (((pts90 & 0x7F) << 1) | 1);
        System.arraycopy(es, off, pes, p, len);

        int sent = 0;
        boolean first = true;
        while (sent < pesLen) {
            int chunk = Math.min(first ? 176 : 184, pesLen - sent);
            if (first) {
                // adaptation field with PCR: 1 afl + 1 flags + 6 pcr, stuffed if needed
                int afl = 183 - chunk; // bytes after the afl byte
                pkt[0] = 0x47;
                pkt[1] = (byte) (0x40 | ((VIDEO_PID >> 8) & 0x1F)); // PUSI=1
                pkt[2] = (byte) (VIDEO_PID & 0xFF);
                pkt[3] = (byte) (0x30 | (ccVid++ & 0x0F)); // adaptation + payload
                pkt[4] = (byte) afl;
                int af = 5;
                if (afl >= 8) {
                    pkt[af++] = 0x10; // PCR flag
                    long base = pts90;
                    pkt[af++] = (byte) (base >>> 25);
                    pkt[af++] = (byte) (base >>> 17);
                    pkt[af++] = (byte) (base >>> 9);
                    pkt[af++] = (byte) (base >>> 1);
                    pkt[af++] = (byte) (((base & 1) << 7) | 0x7E);
                    pkt[af++] = 0x00; // pcr_ext = 0
                } else if (afl >= 1) {
                    pkt[af++] = 0x00; // flags, stuffing only
                }
                while (af < 5 + afl) {
                    pkt[af++] = (byte) 0xFF;
                }
                System.arraycopy(pes, sent, pkt, af, chunk);
                out.write(pkt);
                sent += chunk;
                first = false;
            } else if (chunk == 184) {
                pkt[0] = 0x47;
                pkt[1] = (byte) ((VIDEO_PID >> 8) & 0x1F);
                pkt[2] = (byte) (VIDEO_PID & 0xFF);
                pkt[3] = (byte) (0x10 | (ccVid++ & 0x0F)); // payload only
                System.arraycopy(pes, sent, pkt, 4, chunk);
                out.write(pkt);
                sent += chunk;
            } else {
                // final partial packet: adaptation with stuffing, no PCR
                int afl = 183 - chunk;
                pkt[0] = 0x47;
                pkt[1] = (byte) ((VIDEO_PID >> 8) & 0x1F);
                pkt[2] = (byte) (VIDEO_PID & 0xFF);
                pkt[3] = (byte) (0x30 | (ccVid++ & 0x0F));
                pkt[4] = (byte) afl;
                int af = 5;
                if (afl >= 1) {
                    pkt[af++] = 0x00;
                }
                while (af < 5 + afl) {
                    pkt[af++] = (byte) 0xFF;
                }
                System.arraycopy(pes, sent, pkt, af, chunk);
                out.write(pkt);
                sent += chunk;
            }
        }
    }

    private static boolean containsIdr(byte[] es, int off, int len) {
        int end = off + len;
        for (int i = off + 3; i < end; i++) {
            if (es[i - 3] == 0 && es[i - 2] == 0 && es[i - 1] == 1) {
                int nalType = es[i] & 0x1F;
                if (nalType == 5) return true;
                i += 3;
            }
        }
        // also handle 4-byte start codes at buffer start
        if (len >= 5 && es[off] == 0 && es[off + 1] == 0 && es[off + 2] == 0 && es[off + 3] == 1) {
            if ((es[off + 4] & 0x1F) == 5) return true;
        }
        return false;
    }

    /** CRC-32/MPEG-2: poly 0x04C11DB7, init 0xFFFFFFFF, MSB first, no reflection, no final xor. */
    public static int crc32Mpeg(byte[] b, int off, int len) {
        int crc = 0xFFFFFFFF;
        for (int i = off; i < off + len; i++) {
            crc ^= (b[i] & 0xFF) << 24;
            for (int k = 0; k < 8; k++) {
                crc = (crc & 0x80000000) != 0 ? (crc << 1) ^ 0x04C11DB7 : crc << 1;
            }
        }
        return crc;
    }
}
