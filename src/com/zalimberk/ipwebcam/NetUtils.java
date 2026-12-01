package com.zalimberk.ipwebcam;

import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.util.Enumeration;

/** Finds the phone's LAN IPv4 address. Pure Java (NetworkInterface exists on host JVMs too). */
public final class NetUtils {

    private NetUtils() {
    }

    public static String getLocalIpv4() {
        String fallback = null;
        try {
            Enumeration<NetworkInterface> nis = NetworkInterface.getNetworkInterfaces();
            while (nis != null && nis.hasMoreElements()) {
                NetworkInterface ni = nis.nextElement();
                String name = ni.getName();
                if (ni.isLoopback() || !ni.isUp()) continue;
                boolean wifi = name.startsWith("wlan") || name.startsWith("eth");
                Enumeration<InetAddress> addrs = ni.getInetAddresses();
                while (addrs.hasMoreElements()) {
                    InetAddress a = addrs.nextElement();
                    if (a instanceof Inet4Address && !a.isLoopbackAddress()) {
                        String host = a.getHostAddress();
                        if (wifi) return host;
                        if (fallback == null) fallback = host;
                    }
                }
            }
        } catch (Exception ignored) {
        }
        return fallback != null ? fallback : "0.0.0.0";
    }
}
