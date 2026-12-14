package com.scm.schcut;

/** Confirm a power change only after two matching observations spanning five seconds. */
final class PowerTransition {
    static final long CONFIRM_MS=5000;
    private boolean confirmed;
    private long since=-1;
    PowerTransition(boolean initial){confirmed=initial;}
    boolean confirmed(){return confirmed;}
    boolean pending(){return since>=0;}
    void clearPending(){since=-1;}
    long remaining(long now){return pending()?Math.max(1,CONFIRM_MS-(now-since)):0;}
    boolean observe(boolean actual,long now){
        if(actual==confirmed){clearPending();return false;}
        if(!pending()||now<since){since=now;return false;}
        if(now-since<CONFIRM_MS)return false;
        confirmed=actual;clearPending();return true;
    }
}
