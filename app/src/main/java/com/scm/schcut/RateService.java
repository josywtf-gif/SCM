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
        if (k == 4) return "user_refresh_rate";
        throw new IllegalArgumentException("Invalid rate key");
    }
    private static String command(int user, String op, int k, String value) {
        if (user < 0) throw new IllegalArgumentException("Invalid user");
        ArrayList<String> cmd = new ArrayList<>();
        Collections.addAll(cmd, "/system/bin/settings", "--user", String.valueOf(user), op, k >= 3 ? "secure" : "system", key(k));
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
    @Override public String preferredMode() {
        String result=execute(java.util.Arrays.asList("/system/bin/cmd","display","get-user-preferred-display-mode","0"));
        String prefix="User preferred display mode: ";
        if(!result.startsWith(prefix))throw new IllegalStateException("Неизвестный ответ DisplayManager");
        String mode=result.substring(prefix.length()).trim();
        if(!"null".equals(mode)&&!validMode(mode))throw new IllegalStateException("Неизвестный исходный режим дисплея");
        return mode;
    }
    private static boolean validMode(String mode){
        return mode!=null&&mode.matches("[1-9][0-9]{0,4} [1-9][0-9]{0,4} [0-9]+(\\.[0-9]+)?")
            && Float.parseFloat(mode.split(" ")[2])>0&&Float.parseFloat(mode.split(" ")[2])<=1000;
    }
    @Override public void setPreferredMode(String mode){
        if("null".equals(mode)){
            execute(java.util.Arrays.asList("/system/bin/cmd","display","clear-user-preferred-display-mode","0"));
        }else{
            if(!validMode(mode))throw new IllegalArgumentException("Invalid display mode");
            String[] parts=mode.split(" ");
            execute(java.util.Arrays.asList("/system/bin/cmd","display","set-user-preferred-display-mode",parts[0],parts[1],parts[2],"0"));
        }
        String actual=preferredMode();
        if(mode.equals(actual))return;
        if(!"null".equals(mode)&&!"null".equals(actual)){
            String[] a=mode.split(" "),b=actual.split(" ");
            if(a[0].equals(b[0])&&a[1].equals(b[1])&&Math.abs(Float.parseFloat(a[2])-Float.parseFloat(b[2]))<.01f)return;
        }
        throw new IllegalStateException("DisplayManager не подтвердил предпочтительный режим");
    }
    @Override public String rateSnapshot(int user){
        if(user<0)throw new IllegalArgumentException("Invalid user");
        StringBuilder out=new StringBuilder();
        // Read-only, fixed display-related keys; no arbitrary commands or personal settings.
        String[] keys={"min_refresh_rate","peak_refresh_rate","user_refresh_rate","miui_refresh_rate",
            "display_refresh_mode","refresh_rate_mode","refresh_rate","screen_refresh_rate"};
        for(String table:new String[]{"system","secure","global"}){
            for(String key:keys){
                try{
                    String value=execute(java.util.Arrays.asList("/system/bin/settings","--user",String.valueOf(user),"get",table,key));
                    if(!"null".equals(value))out.append(table).append('.').append(key).append('=').append(value).append('\n');
                }catch(Exception e){out.append(table).append('.').append(key).append("=ERROR\n");}
            }
        }
        try{out.append("preferred=").append(execute(java.util.Arrays.asList("/system/bin/cmd","display","get-user-preferred-display-mode","0"))).append('\n');}
        catch(Exception e){out.append("preferred=ERROR\n");}
        return out.toString();
    }
    @Override public void destroy() { System.exit(0); }
}
