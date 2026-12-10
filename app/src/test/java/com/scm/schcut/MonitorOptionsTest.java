package com.scm.schcut;

import org.junit.Test;
import static org.junit.Assert.*;

public class MonitorOptionsTest {
    @Test public void batteryLevelIsIndependentAndSelectable(){
        assertEquals(9, MonitorOptions.LABELS.length);
        assertEquals("Заряд батареи", MonitorOptions.LABELS[8]);
        assertEquals(1 << 8, MonitorOptions.BAT_LEVEL);
        assertEquals(MonitorOptions.BAT_LEVEL, MonitorOptions.normalize(MonitorOptions.BAT_LEVEL));
        assertEquals(0, MonitorOptions.REMOTE & MonitorOptions.BAT_LEVEL);
        assertEquals(0, MonitorOptions.DEFAULT & MonitorOptions.BAT_LEVEL);
        assertEquals(255, MonitorOptions.normalize(255));
        assertEquals(511, MonitorOptions.normalize(511));
    }
    @Test public void batteryPercentageSupportsScaleAndBoundaries(){
        assertEquals(0, MonitorOptions.batteryPercent(0,100));
        assertEquals(100, MonitorOptions.batteryPercent(100,100));
        assertEquals(75, MonitorOptions.batteryPercent(3,4));
        assertEquals(33, MonitorOptions.batteryPercent(1,3));
        assertEquals(-1, MonitorOptions.batteryPercent(-1,100));
        assertEquals(-1, MonitorOptions.batteryPercent(101,100));
        assertEquals(-1, MonitorOptions.batteryPercent(0,0));
    }
}
