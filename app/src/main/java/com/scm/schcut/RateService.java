package com.scm.schcut;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.concurrent.TimeUnit;

// Only SCM's own tile and allowlisted display settings are exposed.
public final class RateService extends IRateService.Stub {
    private static String key(int k) {
        if (k == 0) return "min_refresh_rate";
        if (k == 1) return "peak_refresh_rate";
        if (k == 2) return "user_refresh_rate";
        if (k == 3) return "miui_refresh_rate";
        throw new IllegalArgumentException("Invalid rate key");
    }
    private static String command(int user, String op, int k, String value) {
        if (user < 0) throw new IllegalArgumentException("Invalid user");
        ArrayList<String> cmd = new ArrayList<>();
        Collections.addAll(cmd, "/system/bin/settings", "--user", String.valueOf(user), op, k == 3 ? "secure" : "system", key(k));
        if (value != null) cmd.add(value);
        return execute(cmd);
    }
    private static String execute(java.util.List<String> cmd) {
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
            } finally { p.destroyForcibly(); }
        } catch (Exception e) { throw new IllegalStateException("Settings: " + e.getMessage()); }
    }
    @Override public String readRate(int user, int k) {
        return command(user, "get", k, null);
    }
    @Override public void writeRate(int user, int k, String value) {
        if ("null".equals(value)) { command(user, "delete", k, null); return; }
        if (value == null || !value.matches("[0-9]+(\\.[0-9]+)?")) throw new IllegalArgumentException("Invalid rate");
        float hz = Float.parseFloat(value);
        if (!Float.isFinite(hz) || hz < 0 || hz > 1000) throw new IllegalArgumentException("Invalid rate");
        command(user, "put", k, value);
    }
    private static final String COMPONENT = "com.scm.schcut/com.scm.schcut.RefreshTile";
    @Override public boolean hasTile(int user) {
        if (user < 0) throw new IllegalArgumentException("Invalid user");
        String raw = execute(java.util.Arrays.asList("/system/bin/settings", "--user", String.valueOf(user), "get", "secure", "sysui_qs_tiles"));
        for (String item : raw.split(",")) {
            String spec = item.trim();
            if (spec.equals("custom(" + COMPONENT + ")") || spec.equals("custom(com.scm.schcut/.RefreshTile)")) return true;
        }
        return false;
    }
    @Override public void setTile(int user, boolean enabled) {
        String current = execute(java.util.Arrays.asList("/system/bin/am", "get-current-user"));
        if (!String.valueOf(user).equals(current)) throw new IllegalStateException("Неверный активный пользователь");
        execute(java.util.Arrays.asList("/system/bin/cmd", "statusbar", enabled ? "add-tile" : "remove-tile", COMPONENT));
    }
    @Override public void destroy() { System.exit(0); }
}
