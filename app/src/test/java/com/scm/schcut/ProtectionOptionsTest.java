package com.scm.schcut;

import org.junit.Test;
import static org.junit.Assert.*;

public class ProtectionOptionsTest {
    @Test public void strictTemperatureThresholdAndHysteresis(){
        assertFalse(ProtectionOptions.hot(false,400));
        assertTrue(ProtectionOptions.hot(false,401));
        assertTrue(ProtectionOptions.hot(true,399));
        assertFalse(ProtectionOptions.hot(true,380));
        assertFalse(ProtectionOptions.hot(false,390));
        assertTrue(ProtectionOptions.hot(true,Integer.MIN_VALUE));
        assertFalse(ProtectionOptions.hot(false,Integer.MIN_VALUE));
    }
    @Test public void strictTwentyPercentThresholdAndHysteresis(){
        assertFalse(ProtectionOptions.low(false,20));
        assertTrue(ProtectionOptions.low(false,19));
        assertTrue(ProtectionOptions.low(true,20));
        assertTrue(ProtectionOptions.low(true,21));
        assertFalse(ProtectionOptions.low(true,22));
        assertFalse(ProtectionOptions.low(false,-1));
        assertTrue(ProtectionOptions.low(true,-1));
        assertFalse(ProtectionOptions.low(false,101));
    }
    @Test public void independentConditions(){
        assertEquals(ProtectionOptions.HOT,ProtectionOptions.normalize(1));
        assertEquals(ProtectionOptions.LOW,ProtectionOptions.normalize(2));
        assertEquals(ProtectionOptions.ALL,ProtectionOptions.normalize(0));
    }
}
