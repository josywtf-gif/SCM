package com.scm.schcut;
interface IAutomationShell {
    String runAction(int user, int type, String value) = 1;
    void destroy() = 16777114;
}
