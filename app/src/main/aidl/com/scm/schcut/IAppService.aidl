package com.scm.schcut;
interface IAppService {
    void change(int user, String pkg, int action) = 1;
    void destroy() = 16777114;
}
