package com.scm.schcut;
import org.junit.Test;
import java.util.*;
import static org.junit.Assert.*;
public class BatteryUsageTest {
    @Test public void parsesModernAndDoesNotDoubleCountStates(){
        Map<String,Double> m=BatteryUsage.parse(" Estimated power use (mAh):\n Capacity: 5000, Computed drain: 25, actual drain: 20-30\n Global\n cpu: 8 apps: 7\n cpu(fg): 4 apps: 4\n UID u0a123: 6 ( cpu=6 )\n UID 1000: 2\n");
        assertEquals(25,m.get("total"),.001);assertEquals(8,m.get("component:cpu"),.001);
        assertFalse(m.containsKey("component:cpu(fg)"));assertEquals(6,m.get("uid:u0a123"),.001);
        assertEquals(10123,BatteryUsage.uid("u0a123"));assertEquals(1000,BatteryUsage.uid("1000"));
    }
    @Test public void onlyCountsDeltaAndIgnoresReset(){
        Map<String,Double> sum=new HashMap<>(),a=new HashMap<>(),b=new HashMap<>();
        a.put("total",20d);b.put("total",25d);a.put("uid:1000",2d);b.put("uid:1000",3d);
        BatteryUsage.accumulate(sum,a,b);assertEquals(5,sum.get("total"),.001);assertEquals(1,sum.get("uid:1000"),.001);
        BatteryUsage.accumulate(sum,b,a);assertEquals(5,sum.get("total"),.001);
    }
    @Test public void screenSharesUseObservedLossNotTime(){
        assertEquals(80d,BatteryUsage.screenShare(8,2),.001);
        assertEquals(20d,BatteryUsage.screenShare(2,8),.001);
        assertEquals(100d,BatteryUsage.screenShare(8,0),.001);
        assertEquals(0d,BatteryUsage.screenShare(0,8),.001);
        assertTrue(Double.isNaN(BatteryUsage.screenShare(0,0)));
        assertTrue(Double.isNaN(BatteryUsage.screenShare(8,-1)));
    }
    @Test public void displayAliasesAreNotAddedTogether(){
        Map<String,Double> raw=new HashMap<>();
        raw.put("component:screen",8d);raw.put("component:display",7d);
        raw.put("component:CPU",4d);raw.put("component:cpu",3d);
        raw.put("component:mobile radio",2d);raw.put("component:cell",1d);
        raw.put("uid:u0a123",5d);raw.put("uid:10123",4d);
        raw.put("state:u0a123:fg",3d);raw.put("state:10123:fg",2d);
        raw.put("uid:u1a123",6d);raw.put("total",30d);
        Map<String,Double> rows=BatteryUsage.uniqueRows(raw);
        assertEquals(7,rows.size());assertEquals(8d,rows.get("component:screen"),.001);
        assertEquals(4d,rows.get("component:cpu"),.001);assertEquals(2d,rows.get("component:mobile_radio"),.001);
        assertEquals(5d,rows.get("uid:10123"),.001);assertEquals(6d,rows.get("uid:110123"),.001);
        assertEquals(3d,rows.get("state:10123:fg"),.001);assertEquals(30d,rows.get("total"),.001);
        assertEquals(12,raw.size());
    }
    @Test public void graphScreenIntervalsNeverGuessMixedOrMissingTime(){
        assertEquals(1,BatteryUsage.screenInterval(60000,60000,0));
        assertEquals(0,BatteryUsage.screenInterval(60000,0,60000));
        assertEquals(-1,BatteryUsage.screenInterval(60000,30000,30000));
        assertEquals(-1,BatteryUsage.screenInterval(60000,10000,0));
        assertEquals(-1,BatteryUsage.screenInterval(60000,0,0));
        assertEquals(-1,BatteryUsage.screenInterval(0,0,0));
        assertEquals(-1,BatteryUsage.screenInterval(60000,-1,60001));
    }
    @Test public void graphLabelsUseStoredAnchor(){
        assertEquals(1700000000000L,BatteryUsage.graphWallTime(1700000000000L,7200000,7200000));
        assertEquals(1699996400000L,BatteryUsage.graphWallTime(1700000000000L,7200000,3600000));
        assertEquals(-1L,BatteryUsage.graphWallTime(0,7200000,3600000));
        assertEquals(-1L,BatteryUsage.graphWallTime(1700000000000L,7200000,7200001));
    }
    @Test public void actualHourlyRateNeedsTenMinutes(){
        assertTrue(Double.isNaN(BatteryUsage.hourly(1,9000)));
        assertEquals(12,BatteryUsage.hourly(2,600000),.001);
        assertTrue(Double.isNaN(BatteryUsage.hourly(-1,600000)));
    }
    @Test public void previousDischargeUsesActualEndpointsAndTime(){
        long duration=BatteryUsage.sessionDuration(50,10,1000,14401000,10000,14410000);
        assertEquals(14400000L,duration);
        assertEquals(10d,BatteryUsage.hourly(50-10,duration),.001);
        assertEquals(0L,BatteryUsage.sessionDuration(-1,10,1000,14401000,10000,14410000));
        assertEquals(0L,BatteryUsage.sessionDuration(50,10,2000,1000,10000,14410000));
        assertEquals(0L,BatteryUsage.sessionDuration(50,10,1000,14401000,10000,30000));
        assertTrue(Double.isNaN(BatteryUsage.hourly(1,60000)));
    }
    @Test public void actualPowerAndReportedProcessStates(){
        assertEquals(1.6,BatteryUsage.dischargeWatts(-400000,4000),.001);
        assertTrue(Double.isNaN(BatteryUsage.dischargeWatts(400000,4000)));
        Map<String,Double> m=BatteryUsage.parse("Estimated power use (mAh):\nCapacity: 5000, Computed drain: 25\nUID u0a123: 6 fg: 3 bg: 2 fgs: 1 ( cpu=6 )\n");
        assertEquals(3,m.get("state:u0a123:fg"),.001);
        assertEquals(2,m.get("state:u0a123:bg"),.001);
        assertEquals(1,m.get("state:u0a123:fgs"),.001);
    }
    @Test public void everyPositiveAppDrainIsVisible(){
        assertFalse(BatteryUsage.visibleApp(0));
        assertTrue(BatteryUsage.visibleApp(0.001));
        assertTrue(BatteryUsage.visibleApp(0.099));
        assertFalse(BatteryUsage.visibleApp(-0.001));
        assertFalse(BatteryUsage.visibleApp(Double.POSITIVE_INFINITY));
        assertTrue(BatteryUsage.visibleApp(0.1));
        assertTrue(BatteryUsage.visibleApp(3));
        assertFalse(BatteryUsage.visibleApp(Double.NaN));
        Map<String,Double> sum=new HashMap<>(),a=new HashMap<>(),b=new HashMap<>(),c=new HashMap<>();
        a.put("uid:1000",1d);b.put("uid:1000",1.04);c.put("uid:1000",1.11);
        BatteryUsage.accumulate(sum,a,b);assertTrue(BatteryUsage.visibleApp(sum.get("uid:1000")));
        BatteryUsage.accumulate(sum,b,c);assertTrue(BatteryUsage.visibleApp(sum.get("uid:1000")));
    }
    @Test(expected=IllegalArgumentException.class) public void rejectsUnavailableStats(){BatteryUsage.parse("Permission Denial");}
}
