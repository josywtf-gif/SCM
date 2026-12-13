package com.scm.schcut;
import org.junit.Test;
import static org.junit.Assert.*;
public class ElasticPhysicsTest {
    @Test public void initialDerivativeMatchesIncomingVelocity(){
        for(float velocity:new float[]{-800,800}){
            float damping=ElasticPhysics.damping(0,velocity);
            float dt=.00001f;
            assertEquals(velocity,ElasticPhysics.position(0,velocity,damping,dt)/dt,1);
            assertEquals(velocity,ElasticPhysics.velocity(0,velocity,damping,0),.001);
        }
    }
    @Test public void springTurnsSmoothlyAndReturnsWithoutCrossing(){
        for(float raw:new float[]{-100000,-2000,-400,400,2000,100000}){
            float v=ElasticPhysics.softVelocity(raw),w=ElasticPhysics.damping(0,v);
            float peak=ElasticPhysics.position(0,v,w,1/w);
            assertTrue(Math.abs(peak)<=64.01);
            assertEquals(0,ElasticPhysics.velocity(0,v,w,1/w),.01);
            assertTrue(Math.abs(ElasticPhysics.position(0,v,w,.85f))<.1);
            for(float t=.01f;t<.85f;t+=.01f)assertTrue(ElasticPhysics.position(0,v,w,t)*v>=0);
        }
    }
    @Test public void manualReleaseKeepsCurrentPosition(){
        assertEquals(40,ElasticPhysics.position(40,200,12,0),.001);
        assertEquals(200,ElasticPhysics.velocity(40,200,12,0),.001);
    }
}
