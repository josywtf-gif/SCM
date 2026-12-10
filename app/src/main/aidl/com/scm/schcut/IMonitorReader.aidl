package com.scm.schcut;
interface IMonitorReader {
    boolean hasTile(int user) = 1;
    void setTile(int user, boolean enabled) = 2;
    String sample(int mask) = 3;
    void destroy() = 16777114;
}
