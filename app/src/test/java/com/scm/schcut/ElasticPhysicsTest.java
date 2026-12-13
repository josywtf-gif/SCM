package com.scm.schcut;
import org.junit.Test;
import static org.junit.Assert.*;
public class ElasticPhysicsTest {
    @Test public void displacementScalesAndIsBounded(){
        assertEquals(12,ElasticPhysics.peakDp(100),.01);
        assertTrue(ElasticPhysics.peakDp(2000)>ElasticPhysics.peakDp(600));
        assertEquals(64,ElasticPhysics.peakDp(100000),.01);
    }
    @Test public void flingReachesPeakAndReturnsInBothDirections(){
        for(float peak:new float[]{-60,60}){
            assertEquals(0,ElasticPhysics.position(0,peak,0),.01);
            assertEquals(peak,ElasticPhysics.position(0,peak,.30f),.01);
            assertEquals(0,ElasticPhysics.position(0,peak,1),.01);
            assertTrue(Math.abs(ElasticPhysics.position(0,peak,.65f))<Math.abs(peak));
        }
    }
}
