package com.scm.schcut;
interface ISystemService {
    String list(int user, String table) = 1;
    String displayInfo(String key) = 2;
    String read(int user, String table, String key) = 3;
    void write(int user, String table, String key, String expected, String value, boolean restoring) = 4;
    void destroy() = 16777114;
}
