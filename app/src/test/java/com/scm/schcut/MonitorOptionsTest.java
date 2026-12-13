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
    @Test public void overlaySizeUsesBoundedFivePercentSteps(){
        assertEquals(100,MonitorOptions.DEFAULT_SIZE);
        assertEquals(75,MonitorOptions.normalizeSize(Integer.MIN_VALUE));
        assertEquals(75,MonitorOptions.normalizeSize(75));
        assertEquals(100,MonitorOptions.normalizeSize(98));
        assertEquals(105,MonitorOptions.normalizeSize(103));
        assertEquals(150,MonitorOptions.normalizeSize(Integer.MAX_VALUE));
        for(int size=75;size<=150;size+=5)assertEquals(size,MonitorOptions.normalizeSize(size));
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
