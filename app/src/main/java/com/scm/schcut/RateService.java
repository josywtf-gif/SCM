package com.scm.schcut;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.concurrent.TimeUnit;

// Shizuku user service: only the two display settings are exposed.
public final class RateService extends IRateService.Stub {
    private static String key(int k) {
        if (k == 0) return "min_refresh_rate";
        if (k == 1) return "peak_refresh_rate";
        throw new IllegalArgumentException("Invalid rate key");
    }
    private static String command(int user, String op, String k, String value) {
        if (user < 0) throw new IllegalArgumentException("Invalid user");
        ArrayList<String> cmd = new ArrayList<>();
        Collections.addAll(cmd, "/system/bin/settings", "--user", String.valueOf(user), op, "system", k);
        if (value != null) cmd.add(value);
        try {
            java.lang.Process p = new ProcessBuilder(cmd).redirectErrorStream(true).start();
            try {
                if (!p.waitFor(5, TimeUnit.SECONDS)) throw new IllegalStateException("Settings timeout");
                try (InputStream in = p.getInputStream()) {
                    ByteArrayOutputStream out = new ByteArrayOutputStream();
                    byte[] buf = new byte[1024]; int n;
                    while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
                    String result = new String(out.toByteArray(), StandardCharsets.UTF_8).trim();
                    if (p.exitValue() != 0 || result.startsWith("Error") || result.contains("Exception")) {
                        throw new IllegalStateException(result);
                    }
                    return result;
                }
            } finally { p.destroy(); }
        } catch (Exception e) { throw new IllegalStateException("Settings: " + e.getMessage()); }
    }
    @Override public String readRate(int user, int k) {
        return command(user, "get", key(k), null);
    }
    @Override public void writeRate(int user, int k, String value) {
        if ("null".equals(value)) { command(user, "delete", key(k), null); return; }
        if (value == null || !value.matches("[0-9]+(\\.[0-9]+)?")) throw new IllegalArgumentException("Invalid rate");
        float hz = Float.parseFloat(value);
        if (!Float.isFinite(hz) || hz < 0 || hz > 1000) throw new IllegalArgumentException("Invalid rate");
        command(user, "put", key(k), value);
    }
    @Override public void destroy() { System.exit(0); }
}
