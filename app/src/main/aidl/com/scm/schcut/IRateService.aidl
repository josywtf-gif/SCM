package com.scm.schcut;
interface IRateService {
    String readRate(int user, int key) = 1;
    void writeRate(int user, int key, String value) = 2;
    boolean hasTile(int user) = 3;
    void setTile(int user, boolean enabled) = 4;
    String preferredMode() = 5;
    void setPreferredMode(String mode) = 6;
    String rateSnapshot(int user) = 7;
    void destroy() = 16777114;
}
