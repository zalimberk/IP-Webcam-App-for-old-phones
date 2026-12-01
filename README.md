# IP Webcam App for old phones

Turns an old Android phone (built for a **Galaxy S4 on Android 5.0.1 Lollipop**, works on any
Android 4.4+) into a LAN webcam. The phone runs a tiny HTTP server; any PC on the same Wi-Fi
can watch the stream. No internet, no accounts, no cloud — everything stays on your local
network.

**Download:** [`releases/IP-Webcam.apk`](releases/IP-Webcam.apk) (signed, ready to install).

## Install on the phone

1. Copy `releases/IP-Webcam.apk` to the phone (USB / Bluetooth / cloud drive).
2. Enable *Settings → Security → Unknown sources* (Android 5.0.1) and install the APK.
   Or from a PC: `adb install releases/IP-Webcam.apk`
3. Open **IP Webcam**, tap **Start streaming**. The app shows its address, e.g.
   `http://192.168.1.50:8080` (phone and PC must be on the same Wi-Fi).

## Use from a Linux desktop PC

Any of these work; pick what you like:

| Tool | Command / setting |
|---|---|
| Any web browser (Chrome, Firefox, …) | open `http://<phone-ip>:8080/` — built-in GUI with live preview, snapshot and stream links |
| VLC | Media → Open Network Stream → `http://<phone-ip>:8080/video` (or `/stream.ts`) |
| mpv | `mpv http://<phone-ip>:8080/video` |
| ffplay | `ffplay http://<phone-ip>:8080/stream.ts` |
| ffmpeg (record to file) | `ffmpeg -i http://<phone-ip>:8080/stream.ts -c copy out.mp4` |
| **OBS Studio** | add a **Browser** source with URL `http://<phone-ip>:8080/` (full GUI), or a media/VLC source with the raw feed `http://<phone-ip>:8080/video` / `http://<phone-ip>:8080/stream.ts` |

### HTTP endpoints served by the phone

| URL | Content |
|---|---|
| `http://<ip>:8080/` | Browser GUI (works on Linux/Windows/macOS, any browser) |
| `http://<ip>:8080/video` | Raw **MJPEG** stream (`multipart/x-mixed-replace`) — works in OBS, VLC, browsers |
| `http://<ip>:8080/stream.ts` | Raw **H.264 in MPEG-TS** — low bandwidth, great for OBS/ffmpeg |
| `http://<ip>:8080/shot.jpg` | Single JPEG snapshot |
| `http://<ip>:8080/status.json` | Live status (codec, resolution, fps, clients, URLs) as JSON |

## Settings in the app

- **Codec** — *MJPEG* (maximum compatibility, a JPEG per frame) or *H.264 / MPEG-TS* (hardware
  encoder on the S4, much lower bandwidth; falls back to MJPEG automatically if the encoder
  is unavailable).
- **Resolution** — picked from the camera's real supported sizes (e.g. 320x240, 640x480, …).
- **Frame rate** — 5–30 fps (camera preview range + frame dropping keep the S4 cool).
- **Aspect ratio** — Any / 4:3 / 16:9, selects matching camera resolutions.
- **Zoom** — slider using the camera's hardware zoom (0 … max).
- **Mirror** — horizontal flip (handy for the front camera / selfie view).
- **Rotation** — 0/90/180/270° so the stream is upright however you mount the phone.
- **Camera** — back or front.
- **JPEG quality** (MJPEG) / **bitrate** (H.264) — the main size-vs-quality knobs.
- **Port**, **wake lock** (keeps streaming with the screen off), **keep screen on**.

### Performance tips for the Galaxy S4

- Good default: **640x480 @ 15 fps, MJPEG q60** — light for a Snapdragon 600.
- Battery/heat saver: **320x240 @ 10 fps, MJPEG q40**.
- Low bandwidth / many viewers: **H.264 @ 512 kbps–1 Mbps** (hardware encoded, off the CPU).
- Zoom, mirror and JPEG quality apply live; other changes restart the stream (~1 s).
- The stream works with the phone's screen off (wake lock on; preview runs on a dummy
  `SurfaceTexture`, not the display).

## How it works

- Camera1 API (`android.hardware.Camera`) with `setPreviewCallbackWithBuffer` → NV21 frames.
- MJPEG mode: `YuvImage.compressToJpeg` → `multipart/x-mixed-replace` over HTTP.
- H.264 mode: `MediaCodec` (`video/avc`, hardware) → Annex B access units → per-client
  MPEG-TS muxer (PAT/PMT/PES/PCR written by the app, no native libraries).
- An embedded pure-Java HTTP server (no dependencies) serves the GUI and the raw feeds.
- Everything is one small APK (~40 KB), minSdk 19, targetSdk 21 (install-time permissions,
  no runtime-permission dialogs on Lollipop).

## Rebuild from source

```bash
# needs: a JRE 11+, ANDROID_SDK with platforms/android-21 + build-tools, and ecj.jar
export JAVA_HOME=/path/to/jre ANDROID_SDK=/path/to/sdk ECJ_JAR=/path/to/ecj.jar
./tools/build.sh        # produces releases/IP-Webcam.apk (signed with a generated debug key)
python3 tools/hosttest/run_tests.py   # host-side tests: NV21 ops, TS muxer vs ffmpeg, HTTP server
```

`tools/make_icons.py` regenerates the launcher icons.

## Source layout

```
AndroidManifest.xml
res/mipmap-*/ic_launcher.png
src/com/zalimberk/ipwebcam/
  MainActivity.java        settings UI + start/stop
  StreamService.java       foreground service: camera + encoder + HTTP server + wake lock
  CameraController.java    Camera1 wrapper (sizes, fps range, zoom, NV21 callback buffers)
  FramePreprocessor.java   rotate / mirror NV21 frames (buffers reused)
  MjpegPipeline.java       NV21 -> JPEG -> MJPEG parts
  H264Pipeline.java        NV21 -> MediaCodec H.264 -> access units
  MiniHttpServer.java      tiny dependency-free HTTP/1.1 server (streaming responses)
  TsMuxer.java             MPEG-TS muxer (PAT/PMT/PES/PCR/CRC32-MPEG)
  FrameHub.java            fan-out to stream clients with drop-oldest queues
  WebGui.java              browser GUI page
  StatusInfo.java          /status.json bean
  NetUtils.java            LAN IPv4 lookup
  Nv21Ops.java             pure NV21 rotate/flip/color-convert
tools/                   build.sh, make_icons.py, hosttest/
releases/IP-Webcam.apk   signed build
```
