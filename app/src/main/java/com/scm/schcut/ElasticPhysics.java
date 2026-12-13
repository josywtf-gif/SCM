package com.scm.schcut;

/** Critically damped spring: its initial derivative is the incoming velocity. */
final class ElasticPhysics {
    private ElasticPhysics(){}
    static float softVelocity(float velocityDp){
        return (float)(4000d*Math.tanh(velocityDp/4000d));
    }
    static float damping(float offsetDp,float velocityDp){
        // A faster impact gets a firmer spring, so the displacement remains compact.
        return Math.max(12f,Math.abs(velocityDp)/(2.71828f*Math.max(12f,64f-Math.abs(offsetDp))));
    }
    static float position(float initial,float velocity,float damping,float seconds){
        if(seconds<=0)return initial;
        return (float)((initial+(velocity+damping*initial)*seconds)*Math.exp(-damping*seconds));
    }
    static float velocity(float initial,float velocity,float damping,float seconds){
        if(seconds<=0)return velocity;
        return (float)((velocity-damping*(velocity+damping*initial)*seconds)*Math.exp(-damping*seconds));
    }
}
