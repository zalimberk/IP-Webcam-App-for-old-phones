#!/usr/bin/env python3
"""Host-side validation of the pure-Java parts (no Android runtime needed):
  1. Nv21Ops rotate/flip/convert vs a Python reference implementation
  2. TsMuxer: mux a real x264 stream into MPEG-TS, decode it back with ffmpeg
  3. MiniHttpServer + FrameHub: serve routes and an MJPEG stream on 127.0.0.1, check with urllib

Usage: python3 tools/hosttest/run_tests.py
Env: JAVA_HOME, ECJ_JAR, FFMPEG (optional; imageio-ffmpeg binary is used by default)
"""
import os
import random
import socket
import struct
import subprocess
import sys
import time
import urllib.request

ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), "..", ".."))
SRC = os.path.join(ROOT, "src", "com", "zalimberk", "ipwebcam")
OUT = os.path.join(ROOT, "tools", "hosttest", "out")
JAVA_HOME = os.environ.get("JAVA_HOME", "")
ECJ = os.environ.get("ECJ_JAR", "/tmp/android-sdk/dl/ecj.jar")
JAVA = os.path.join(JAVA_HOME, "bin", "java") if JAVA_HOME else "java"

PURE = ["Nv21Ops.java", "TsMuxer.java", "MiniHttpServer.java", "FrameHub.java",
        "WebGui.java", "StatusInfo.java", "NetUtils.java"]


def sh(cmd, **kw):
    print("  $", " ".join(cmd))
    return subprocess.run(cmd, check=True, capture_output=True, text=True, **kw)


def compile_host():
    os.makedirs(OUT, exist_ok=True)
    files = [os.path.join(SRC, f) for f in PURE]
    files += [os.path.join(ROOT, "tools", "hosttest", f)
              for f in ("Nv21Driver.java", "TsDriver.java", "HttpDriver.java")]
    sh([JAVA, "-jar", ECJ, "-source", "8", "-target", "8", "-nowarn", "-proc:none",
        "-encoding", "UTF-8", "-d", OUT] + files)


# ---------- NV21 reference ----------

def ref_rotate(data, w, h, deg):
    n = w * h
    y = data[:n]
    c = data[n:]
    cw, ch = w // 2, h // 2
    if deg == 0:
        return data
    out = bytearray(n * 3 // 2)
    if deg == 180:
        for yy in range(h):
            for x in range(w):
                out[(h - 1 - yy) * w + (w - 1 - x)] = y[yy * w + x]
        for yy in range(ch):
            for x in range(cw):
                si = (yy * cw + x) * 2
                di = ((ch - 1 - yy) * cw + (cw - 1 - x)) * 2
                out[n + di] = c[si]
                out[n + di + 1] = c[si + 1]
        return bytes(out)
    w2 = h
    for yy in range(h):
        for x in range(w):
            if deg == 90:
                di = x * w2 + (h - 1 - yy)
            else:
                di = (w - 1 - x) * w2 + yy
            out[di] = y[yy * w + x]
    for yy in range(ch):
        for x in range(cw):
            si = (yy * cw + x) * 2
            if deg == 90:
                di = (x * ch + (ch - 1 - yy)) * 2
            else:
                di = ((cw - 1 - x) * ch + yy) * 2
            out[n + di] = c[si]
            out[n + di + 1] = c[si + 1]
    return bytes(out)


def ref_flip(data, w, h):
    n = w * h
    out = bytearray(data)
    for yy in range(h):
        row = yy * w
        for x in range(w // 2):
            out[row + x], out[row + w - 1 - x] = data[row + w - 1 - x], data[row + x]
    cw, ch = w // 2, h // 2
    for yy in range(ch):
        row = n + yy * w
        for x in range(cw // 2):
            l, r = row + x * 2, row + (cw - 1 - x) * 2
            out[l], out[l + 1], out[r], out[r + 1] = data[r], data[r + 1], data[l], data[l + 1]
    return bytes(out)


def ref_nv12(data, w, h):
    n = w * h
    out = bytearray(data)
    cs = n // 4
    for i in range(cs):
        out[n + i * 2] = data[n + i * 2 + 1]
        out[n + i * 2 + 1] = data[n + i * 2]
    return bytes(out)


def ref_i420(data, w, h):
    n = w * h
    out = bytearray(n * 3 // 2)
    out[:n] = data[:n]
    cs = n // 4
    for i in range(cs):
        out[n + i] = data[n + i * 2 + 1]
        out[n + cs + i] = data[n + i * 2]
    return bytes(out)


def test_nv21():
    print("== Nv21Ops vs python reference ==")
    random.seed(42)
    w, h = 64, 48
    data = bytes(random.randrange(256) for _ in range(w * h * 3 // 2))
    inp = os.path.join(OUT, "in.bin")
    with open(inp, "wb") as f:
        f.write(data)
    cases = [("rotate", 0, ref_rotate(data, w, h, 0)),
             ("rotate", 90, ref_rotate(data, w, h, 90)),
             ("rotate", 180, ref_rotate(data, w, h, 180)),
             ("rotate", 270, ref_rotate(data, w, h, 270)),
             ("flip", None, ref_flip(data, w, h)),
             ("nv12", None, ref_nv12(data, w, h)),
             ("i420", None, ref_i420(data, w, h))]
    for op, deg, expect in cases:
        outp = os.path.join(OUT, "out.bin")
        cmd = [JAVA, "-cp", OUT, "Nv21Driver", op, inp, str(w), str(h)]
        if deg is not None:
            cmd.append(str(deg))
        cmd.append(outp)
        sh(cmd)
        got = open(outp, "rb").read()
        assert got == expect, f"MISMATCH {op} {deg}: got {len(got)} bytes, expected {len(expect)}"
        print(f"  ok {op} {deg if deg is not None else ''} ({len(got)} bytes)")


# ---------- TS muxer ----------

def find_ffmpeg():
    if os.environ.get("FFMPEG"):
        return os.environ["FFMPEG"]
    try:
        import imageio_ffmpeg
        return imageio_ffmpeg.get_ffmpeg_exe()
    except ImportError:
        return "ffmpeg"


def split_nals(h264):
    # returns list of (nal_bytes_with_startcode)
    nals = []
    i = 0
    starts = []
    while i < len(h264) - 3:
        if h264[i] == 0 and h264[i + 1] == 0 and h264[i + 2] == 1:
            starts.append((i, 3))
            i += 3
        elif i < len(h264) - 4 and h264[i] == 0 and h264[i + 1] == 0 and h264[i + 2] == 0 and h264[i + 3] == 1:
            starts.append((i, 4))
            i += 4
        else:
            i += 1
    for idx, (pos, slen) in enumerate(starts):
        end = starts[idx + 1][0] if idx + 1 < len(starts) else len(h264)
        nals.append(h264[pos:end])
    return nals


def test_ts(ffmpeg):
    print("== TsMuxer: x264 -> TS -> ffmpeg decode ==")
    raw = os.path.join(OUT, "raw.h264")
    ts = os.path.join(OUT, "out.ts")
    au = os.path.join(OUT, "aus.bin")
    sh([ffmpeg, "-y", "-v", "error", "-f", "lavfi", "-i", "testsrc=size=320x240:rate=10:duration=3",
        "-c:v", "libx264", "-profile:v", "baseline", "-pix_fmt", "yuv420p",
        "-x264-params", "aud=1", "-f", "h264", raw])
    h264 = open(raw, "rb").read()
    nals = split_nals(h264)
    # group NALs into access units at each AUD (type 9) or VCL (types 1-5)
    aus = []
    cur = b""
    for nal in nals:
        hdr_off = 4 if nal[:4] == b"\x00\x00\x00\x01" else 3
        ntype = nal[hdr_off] & 0x1F
        if ntype == 9 or (1 <= ntype <= 5 and cur):
            aus.append(cur)
            cur = b""
        cur += nal
    if cur:
        aus.append(cur)
    with open(au, "wb") as f:
        for i, a in enumerate(aus):
            f.write(struct.pack(">qI", i * 100000, len(a)))
            f.write(a)
    sh([JAVA, "-cp", OUT, "TsDriver", au, ts])
    size = os.path.getsize(ts)
    assert size % 188 == 0, f"TS size {size} not multiple of 188"
    print(f"  ts size {size} ({size // 188} packets)")
    r = subprocess.run([ffmpeg, "-v", "info", "-i", ts, "-f", "null", "-"],
                       capture_output=True, text=True)
    err = [l for l in r.stderr.splitlines() if "error" in l.lower() or "invalid" in l.lower()]
    info = [l for l in r.stderr.splitlines() if "Video:" in l or "frame=" in l]
    print("  " + "\n  ".join(info[-3:]))
    assert not err, f"ffmpeg reported errors: {err}"
    frames = [l for l in r.stderr.splitlines() if "frame=" in l]
    decoded = 0
    if frames:
        decoded = int(frames[-1].split("frame=")[1].split()[0])
    expect = len([a for a in aus if any((n[4 if n[:4] == b'\x00\x00\x00\x01' else 3] & 0x1F) in (1, 5) for n in split_nals(a))])
    print(f"  ffmpeg decoded {decoded} frames, expected ~{expect}")
    assert decoded >= expect - 2, "too few frames decoded"
    assert "h264" in r.stderr, "stream not detected as h264"
    print("  ok TS muxer")


# ---------- HTTP server ----------

def test_http():
    print("== MiniHttpServer + FrameHub on 127.0.0.1 ==")
    port = 18099
    proc = subprocess.Popen([JAVA, "-cp", OUT, "HttpDriver", str(port)],
                            stdout=subprocess.PIPE, text=True)
    try:
        for _ in range(50):
            line = proc.stdout.readline()
            if line.startswith("READY"):
                break
            time.sleep(0.1)
        else:
            raise AssertionError("server did not start")
        with urllib.request.urlopen(f"http://127.0.0.1:{port}/", timeout=5) as r:
            body = r.read().decode()
            assert r.status == 200 and "hi" in body and "text/html" in r.headers["Content-Type"]
            print("  ok GET / ->", body.strip())
        with urllib.request.urlopen(f"http://127.0.0.1:{port}/status.json", timeout=5) as r:
            import json
            s = json.loads(r.read().decode())
            assert s["running"] is True and "urls" in s
            print("  ok GET /status.json -> codec =", s["codec"])
        try:
            urllib.request.urlopen(f"http://127.0.0.1:{port}/nope", timeout=5)
            raise AssertionError("404 expected")
        except urllib.error.HTTPError as e:
            assert e.code == 404
            print("  ok 404 handling")
        req = urllib.request.urlopen(f"http://127.0.0.1:{port}/video", timeout=15)
        ct = req.headers["Content-Type"]
        assert "multipart/x-mixed-replace" in ct, ct
        data = req.read(400)
        parts = data.split(b"--ipwebcamframe\r\n")
        assert len(parts) >= 3, f"expected multiple parts, got {len(parts) - 1}"
        for p in parts[1:]:
            head, _, payload = p.partition(b"\r\n\r\n")
            assert b"Content-Type: image/jpeg" in head, head
            clen = int([l for l in head.split(b"\r\n") if l.startswith(b"Content-Length")][0].split(b":")[1])
            assert len(payload) >= clen, (len(payload), clen)
            assert payload[:clen].startswith(b"FAKEJPEG-"), payload[:20]
        print(f"  ok GET /video -> multipart stream with {len(parts) - 1} well-formed parts")
    finally:
        proc.kill()


def main():
    os.makedirs(OUT, exist_ok=True)
    compile_host()
    test_nv21()
    test_ts(find_ffmpeg())
    test_http()
    print("\nALL HOST TESTS PASSED")


if __name__ == "__main__":
    main()
