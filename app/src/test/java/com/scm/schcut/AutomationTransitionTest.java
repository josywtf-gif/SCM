package com.scm.schcut;
import org.junit.Test;
import static org.junit.Assert.*;
public class AutomationTransitionTest {
    @Test public void initialAndRepeatedWifiEvents(){
        AutomationTransition t=new AutomationTransition();
        assertTrue(t.observe(0,2));
        assertFalse(t.observe(0,2));
        assertTrue(t.observe(1,1));
        assertFalse(t.observe(1,1));
        assertTrue(t.observe(0,2));
    }
    @Test public void disabledAndEditedRules(){
        AutomationTransition t=new AutomationTransition();
        assertFalse(t.observe(1,0));
        assertFalse(t.observe(1,-1));
        assertTrue(t.observe(1,1));
        assertFalse(t.observe(1,1));
        assertTrue(t.observe(1,2));
        assertFalse(t.observe(1,-2));
        assertTrue(t.observe(1,2));
    }
    @Test public void retryAfterShizukuRecovery(){
        AutomationTransition t=new AutomationTransition();
        assertTrue(t.observe(1,1));
        assertFalse(t.observe(1,1));
        t.reset();
        assertTrue(t.observe(1,1));
    }
}
