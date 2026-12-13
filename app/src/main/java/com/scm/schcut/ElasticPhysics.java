package com.scm.schcut;

/** Bounded displacement with a smooth peak and a gentle, non-oscillating return. */
final class ElasticPhysics {
    private ElasticPhysics(){}
    static float peakDp(float speedDp){
        return Math.max(12f,Math.min(64f,speedDp*.022f));
    }
    static float position(float initial,float peak,float fraction){
        if(fraction<=0)return initial;
        if(fraction>=1)return 0;
        if(fraction<.30f){
            float x=fraction/.30f;
            float ease=x*x*(3-2*x);
            return initial+(peak-initial)*ease;
        }
        float x=(fraction-.30f)/.70f;
        return peak*(1-x*x*(3-2*x));
    }
}
