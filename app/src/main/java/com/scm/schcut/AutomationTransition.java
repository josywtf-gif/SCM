package com.scm.schcut;
final class AutomationTransition {
    private AutomationTransition(){}
    static boolean shouldRun(boolean initial,boolean fresh,int trigger,boolean before,boolean after,boolean condition){
        if(!after||!condition)return false;
        return (!initial&&!before)||(fresh&&trigger<2);
    }
}
