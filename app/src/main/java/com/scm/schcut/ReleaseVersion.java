package com.scm.schcut;
final class ReleaseVersion {
    static int fromAsset(String name) {
        if (name == null || !name.matches("SCM-[1-9][0-9]*\\.apk")) return -1;
        try { return Integer.parseInt(name.substring(4, name.length() - 4)); }
        catch (NumberFormatException e) { return -1; }
    }
}
