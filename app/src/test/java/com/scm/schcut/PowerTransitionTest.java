package com.scm.schcut;
import org.junit.Test;
import static org.junit.Assert.*;
public class PowerTransitionTest {
    @Test public void briefPlugCannotResetDischarge(){
        PowerTransition p=new PowerTransition(false);
        assertFalse(p.observe(true,100));
        assertTrue(p.pending());assertEquals(5000,p.remaining(100));
        assertFalse(p.observe(false,4900));assertFalse(p.pending());
        assertFalse(p.confirmed());assertFalse(p.observe(false,6000));
    }
    @Test public void bothEdgesRequireFiveSeconds(){
        PowerTransition p=new PowerTransition(false);
        assertFalse(p.observe(true,100));assertFalse(p.observe(true,5099));
        assertTrue(p.observe(true,5100));assertTrue(p.confirmed());
        assertFalse(p.observe(true,5200));
        assertFalse(p.observe(false,6000));assertFalse(p.observe(false,10999));
        assertTrue(p.observe(false,11000));assertFalse(p.confirmed());
        assertFalse(p.observe(false,12000));
    }
    @Test public void briefUnplugCannotEndCharging(){
        PowerTransition p=new PowerTransition(true);
        assertFalse(p.observe(false,100));assertFalse(p.observe(true,4000));
        assertTrue(p.confirmed());assertFalse(p.pending());
        assertFalse(p.observe(false,5000));assertFalse(p.observe(false,9999));
        assertTrue(p.observe(false,10000));
    }
    @Test public void missingSnapshotAndClockDiscontinuityRestartConfirmation(){
        PowerTransition p=new PowerTransition(false);
        assertFalse(p.observe(true,100));p.clearPending();
        assertFalse(p.observe(true,6000));assertFalse(p.observe(true,50));
        assertFalse(p.observe(true,5049));assertTrue(p.observe(true,5050));
    }
}
