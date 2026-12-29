package com.scm.schcut;

// A change of Wi-Fi state or enabled action is the only reason to execute.
final class AutomationTransition {
    private int trigger=-1,action;
    boolean observe(int nextTrigger,int nextAction){
        boolean changed=trigger!=nextTrigger||action!=nextAction;
        trigger=nextTrigger;action=nextAction;
        return changed&&nextAction>0;
    }
    void reset(){trigger=-1;action=0;}
}
