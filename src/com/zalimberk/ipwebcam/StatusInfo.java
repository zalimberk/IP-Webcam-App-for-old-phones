package com.zalimberk.ipwebcam;

/** Plain status bean shared between the service, the web GUI and the Android UI. Pure Java. */
public final class StatusInfo {
    public boolean running;
    public String error = "";
    public String ip = "";
    public int port;
    public String codec = "mjpeg";
    public int width;
    public int height;
    public int sensorWidth;
    public int sensorHeight;
    public int fps;
    public double fpsActual;
    public int jpegQuality;
    public int bitrate;
    public int rotation;
    public boolean mirror;
    public int zoom;
    public int maxZoom;
    public String facing = "back";
    public String aspect = "any";
    public int streamClients;
    public int httpClients;

    public String baseUrl() {
        return "http://" + ip + ":" + port;
    }

    public String toJson() {
        StringBuilder sb = new StringBuilder(512);
        sb.append('{');
        field(sb, "running", running); sb.append(',');
        field(sb, "error", error); sb.append(',');
        field(sb, "ip", ip); sb.append(',');
        field(sb, "port", port); sb.append(',');
        field(sb, "codec", codec); sb.append(',');
        field(sb, "resolution", width + "x" + height); sb.append(',');
        field(sb, "sensorResolution", sensorWidth + "x" + sensorHeight); sb.append(',');
        field(sb, "fps", fps); sb.append(',');
        field(sb, "fpsActual", Math.round(fpsActual * 10) / 10.0); sb.append(',');
        field(sb, "jpegQuality", jpegQuality); sb.append(',');
        field(sb, "bitrate", bitrate); sb.append(',');
        field(sb, "rotation", rotation); sb.append(',');
        field(sb, "mirror", mirror); sb.append(',');
        field(sb, "zoom", zoom); sb.append(',');
        field(sb, "maxZoom", maxZoom); sb.append(',');
        field(sb, "facing", facing); sb.append(',');
        field(sb, "aspect", aspect); sb.append(',');
        field(sb, "streamClients", streamClients); sb.append(',');
        field(sb, "httpClients", httpClients); sb.append(',');
        sb.append("\"urls\":{");
        field(sb, "index", baseUrl() + "/"); sb.append(',');
        field(sb, "mjpeg", baseUrl() + "/video"); sb.append(',');
        field(sb, "mpegts", baseUrl() + "/stream.ts"); sb.append(',');
        field(sb, "snapshot", baseUrl() + "/shot.jpg"); sb.append(',');
        field(sb, "status", baseUrl() + "/status.json");
        sb.append("}}");
        return sb.toString();
    }

    private static void field(StringBuilder sb, String k, String v) {
        sb.append('"').append(k).append("\":\"").append(esc(v)).append('"');
    }

    private static void field(StringBuilder sb, String k, boolean v) {
        sb.append('"').append(k).append("\":").append(v);
    }

    private static void field(StringBuilder sb, String k, int v) {
        sb.append('"').append(k).append("\":").append(v);
    }

    private static void field(StringBuilder sb, String k, double v) {
        sb.append('"').append(k).append("\":").append(v);
    }

    private static String esc(String s) {
        StringBuilder sb = new StringBuilder(s.length() + 8);
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"': sb.append("\\\""); break;
                case '\\': sb.append("\\\\"); break;
                case '\n': sb.append("\\n"); break;
                case '\r': sb.append("\\r"); break;
                default:
                    if (c < 0x20) sb.append(String.format("\\u%04x", (int) c));
                    else sb.append(c);
            }
        }
        return sb.toString();
    }
}
