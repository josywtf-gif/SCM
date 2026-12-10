package com.scm.schcut;
interface IRateService {
    String readRate(int user, int key) = 1;
    void writeRate(int user, int key, String value) = 2;
    void destroy() = 16777114;
}
