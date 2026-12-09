package com.cleanvpn;

import java.util.Locale;

/** Small helpers on WireGuard config text and numbers shown on screen. No Android types, so unit-testable. */
final class ConfigText {
    private ConfigText() {}

    /** The {@code Endpoint = host:port} of the first peer, or null if the config has none. */
    static String endpoint(String config) {
        for (String raw : config.split("\\r?\\n")) {
            String line = raw.trim();
            int eq = line.indexOf('=');
            if (eq > 0 && line.substring(0, eq).trim().equalsIgnoreCase("Endpoint")) {
                String value = line.substring(eq + 1).trim();
                return value.isEmpty() ? null : value;
            }
        }
        return null;
    }

    /** "vpn.example.com:51820" -> "vpn.example.com"; "[2001:db8::1]:51820" -> "2001:db8::1". */
    static String host(String endpoint) {
        if (endpoint == null) return null;
        if (endpoint.startsWith("[")) {
            int close = endpoint.indexOf(']');
            return close > 0 ? endpoint.substring(1, close) : endpoint;
        }
        int colon = endpoint.lastIndexOf(':');
        return colon > 0 ? endpoint.substring(0, colon) : endpoint;
    }

    /** A default name for an imported server: the file name without ".conf", else the endpoint's host. */
    static String suggestName(String fileName, String config) {
        if (fileName != null) {
            String name = fileName.replaceFirst("(?i)\\.conf$", "").trim();
            if (!name.isEmpty()) return name;
        }
        String host = host(endpoint(config));
        return host != null ? host : "My VPN";
    }

    static String bytes(long n) {
        if (n < 1024) return n + " B";
        String[] units = {"KB", "MB", "GB", "TB"};
        double v = n;
        int u = -1;
        while (v >= 1024 && u < units.length - 1) {
            v /= 1024;
            u++;
        }
        return String.format(Locale.US, v < 10 ? "%.1f %s" : "%.0f %s", v, units[u]);
    }

    static String duration(long millis) {
        long s = Math.max(0, millis / 1000);
        long h = s / 3600, m = (s / 60) % 60, sec = s % 60;
        return h > 0
                ? String.format(Locale.US, "%d:%02d:%02d", h, m, sec)
                : String.format(Locale.US, "%02d:%02d", m, sec);
    }
}
