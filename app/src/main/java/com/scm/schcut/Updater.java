package com.scm.schcut;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import org.json.*;

final class Updater {
    static final String REPO = "josywtf-gif/SCM";
    static final String API = "https://api.github.com/repos/" + REPO + "/releases/latest";
    interface Progress { void report(int percent, String text); }
    static final class Release {
        final int code; final String name, url, notes; final long size;
        Release(int code, String name, String url, String notes, long size) {
            this.code=code; this.name=name; this.url=url; this.notes=notes; this.size=size;
        }
    }
    private static HttpURLConnection connect(String url) throws Exception {
        URL u = new URL(url);
        for (int i=0; i<6; i++) {
            String host = u.getHost();
            if (!"https".equals(u.getProtocol()) || !("api.github.com".equals(host) || "github.com".equals(host)
                || host.endsWith(".githubusercontent.com"))) throw new IOException("Недоверенный адрес");
            HttpURLConnection c = (HttpURLConnection)u.openConnection();
            c.setInstanceFollowRedirects(false);
            c.setConnectTimeout(15000); c.setReadTimeout(30000);
            c.setRequestProperty("User-Agent","SCM-Android");
            int status = c.getResponseCode();
            if (status >= 300 && status < 400) {
                String location = c.getHeaderField("Location"); c.disconnect();
                if (location == null) throw new IOException("Переадресация без адреса");
                u = new URL(u, location); continue;
            }
            if (status == 404) { c.disconnect(); return null; }
            if (status != 200) { c.disconnect(); throw new IOException("GitHub HTTP " + status); }
            return c;
        }
        throw new IOException("Слишком много переадресаций");
    }
    static Release check() throws Exception {
        HttpURLConnection c = connect(API);
        if (c == null) return null;
        try (InputStream in = c.getInputStream()) {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            byte[] buf = new byte[4096]; int n;
            while ((n = in.read(buf)) != -1) {
                bytes.write(buf,0,n);
                if (bytes.size()>2_000_000) throw new IOException("Слишком большой ответ");
            }
            JSONObject release = new JSONObject(new String(bytes.toByteArray(), StandardCharsets.UTF_8));
            JSONArray assets = release.getJSONArray("assets");
            Release best = null;
            for (int i=0;i<assets.length();i++) {
                JSONObject a=assets.getJSONObject(i);
                int code=ReleaseVersion.fromAsset(a.getString("name"));
                String url=a.getString("browser_download_url");
                if(code<=BuildConfig.VERSION_CODE || !url.startsWith("https://github.com/"+REPO+"/releases/download/")) continue;
                if(best==null || code>best.code) best=new Release(code,release.getString("tag_name"),url,release.optString("body"),a.optLong("size",-1));
            }
            return best;
        } finally { c.disconnect(); }
    }
    static File download(Context context, Release release, Progress progress) throws Exception {
        File dir = new File(context.getCacheDir(),"updates");
        if (!dir.exists() && !dir.mkdirs()) throw new IOException("Нет каталога загрузки");
        File target = new File(dir,"SCM-"+release.code+".apk");
        File partial = new File(dir,"download.part");
        HttpURLConnection c = connect(release.url);
        if (c == null) throw new IOException("APK не найден");
        try {
            long expected = release.size>0 ? release.size : c.getContentLengthLong();
            long count=0; int last=-2;
            if (expected > 100_000_000L) throw new IOException("APK слишком большой");
            try(InputStream in=c.getInputStream(); FileOutputStream out=new FileOutputStream(partial)) {
                byte[] buf=new byte[32768]; int n;
                while((n=in.read(buf))!=-1) {
                    out.write(buf,0,n); count+=n;
                    if(count>100_000_000L || (expected>0 && count>expected)) throw new IOException("Неверный размер APK");
                    int percent=expected>0?(int)(count*100/expected):-1;
                    if(percent!=last) { last=percent; progress.report(percent,"Загрузка • "+(count/1024)+" КБ"); }
                }
            }
            if(expected>0 && count!=expected) throw new IOException("Загрузка прервана");
            if(target.exists() && !target.delete()) throw new IOException("Не удалось заменить APK");
            if(!partial.renameTo(target)) throw new IOException("Не удалось сохранить APK");
            try { verify(context,target,release.code); }
            catch(Exception e) { target.delete(); throw e; }
            return target;
        } finally { c.disconnect(); partial.delete(); }
    }
    static void verify(Context c, File apk, int code) throws Exception {
        PackageManager pm=c.getPackageManager();
        PackageInfo candidate=pm.getPackageArchiveInfo(apk.getAbsolutePath(),PackageManager.GET_SIGNING_CERTIFICATES);
        PackageInfo installed=pm.getPackageInfo(c.getPackageName(),PackageManager.GET_SIGNING_CERTIFICATES);
        if(candidate==null || !c.getPackageName().equals(candidate.packageName) ||
            candidate.getLongVersionCode()!=code || candidate.getLongVersionCode()<=installed.getLongVersionCode()
            || candidate.signingInfo==null || installed.signingInfo==null)
            throw new IOException("Несовместимый APK");
        Signature[] a=candidate.signingInfo.getApkContentsSigners();
        Signature[] b=installed.signingInfo.getApkContentsSigners();
        if(a.length!=1 || b.length!=1 || !Arrays.equals(a,b)) throw new IOException("Подпись APK не совпадает");
    }
}
