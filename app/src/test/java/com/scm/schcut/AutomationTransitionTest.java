package com.scm.schcut;
import org.junit.Test;
import static org.junit.Assert.*;
public class AutomationTransitionTest {
    @Test public void initialWifiAndDuplicateEvents(){
        assertTrue(AutomationTransition.shouldRun(true,true,0,false,true,true));
        assertFalse(AutomationTransition.shouldRun(false,false,0,true,true,true));
        assertTrue(AutomationTransition.shouldRun(false,false,1,false,true,true));
        assertFalse(AutomationTransition.shouldRun(false,false,1,true,true,true));
    }
    @Test public void initialOtherEventsDoNotRun(){
        for(int trigger=2;trigger<8;trigger++){
            assertFalse(AutomationTransition.shouldRun(true,true,trigger,false,true,true));
            assertTrue(AutomationTransition.shouldRun(false,false,trigger,false,true,true));
            assertFalse(AutomationTransition.shouldRun(false,true,trigger,true,true,true));
        }
    }
    @Test public void editedWifiAndConditions(){
        assertTrue(AutomationTransition.shouldRun(false,true,1,true,true,true));
        assertFalse(AutomationTransition.shouldRun(false,true,1,true,true,false));
        assertFalse(AutomationTransition.shouldRun(false,true,1,true,false,true));
    }
}
