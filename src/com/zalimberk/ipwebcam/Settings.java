package com.zalimberk.ipwebcam;

import android.content.Context;
import android.content.SharedPreferences;

/** Persisted user settings. */
public final class Settings {

    private static final String PREFS = "ipwebcam";

    public String codec = "mjpeg";       // "mjpeg" | "h264"
    public String resolution = "640x480";
    public int fps = 15;
    public int jpegQuality = 60;
    public int bitrate = 1000000;        // bits/s for h264
    public String aspect = "any";        // "43" | "169" | "any"
    public int zoom = 0;
    public boolean mirror = false;
    public int rotation = 0;             // 0/90/180/270
    public String facing = "back";       // "back" | "front"
    public int port = 8080;
    public boolean wakeLock = true;
    public boolean keepScreenOn = false;

    public static Settings load(Context ctx) {
        Settings s = new Settings();
        SharedPreferences p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        s.codec = p.getString("codec", s.codec);
        s.resolution = p.getString("resolution", s.resolution);
        s.fps = p.getInt("fps", s.fps);
        s.jpegQuality = p.getInt("jpegQuality", s.jpegQuality);
        s.bitrate = p.getInt("bitrate", s.bitrate);
        s.aspect = p.getString("aspect", s.aspect);
        s.zoom = p.getInt("zoom", s.zoom);
        s.mirror = p.getBoolean("mirror", s.mirror);
        s.rotation = p.getInt("rotation", s.rotation);
        s.facing = p.getString("facing", s.facing);
        s.port = p.getInt("port", s.port);
        s.wakeLock = p.getBoolean("wakeLock", s.wakeLock);
        s.keepScreenOn = p.getBoolean("keepScreenOn", s.keepScreenOn);
        return s;
    }

    public void save(Context ctx) {
        SharedPreferences.Editor e = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit();
        e.putString("codec", codec);
        e.putString("resolution", resolution);
        e.putInt("fps", fps);
        e.putInt("jpegQuality", jpegQuality);
        e.putInt("bitrate", bitrate);
        e.putString("aspect", aspect);
        e.putInt("zoom", zoom);
        e.putBoolean("mirror", mirror);
        e.putInt("rotation", rotation);
        e.putString("facing", facing);
        e.putInt("port", port);
        e.putBoolean("wakeLock", wakeLock);
        e.putBoolean("keepScreenOn", keepScreenOn);
        e.apply();
    }
}
