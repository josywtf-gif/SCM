package com.scm.schcut;
import org.junit.Test;
import static org.junit.Assert.*;
public class BatteryWeekTest {
    @Test public void totalsAcrossChargeCyclesAndScreenStates(){
        BatteryWeek w=new BatteryWeek();long a=200*BatteryWeek.HOUR,h=BatteryWeek.HOUR;
        w.interval(a,a+h,true,false,90,70);
        w.interval(a+h,a+2*h,false,true,70,100);
        w.interval(a+2*h,a+3*h,false,false,100,80);
        BatteryWeek.Summary s=w.summary(a+3*h);
        assertEquals(40,s.used,.001);assertEquals(30,s.charged,.001);
        assertEquals(h,s.on);assertEquals(2*h,s.off);
        assertEquals(2*h,s.discharge);assertEquals(20,s.hourly(),.001);
    }
    @Test public void rateExcludesChargingAndLegacyConsumption(){
        BatteryWeek w=new BatteryWeek();long a=200*BatteryWeek.HOUR,h=BatteryWeek.HOUR;
        BatteryWeek.Bucket legacy=w.at(a);legacy.on=h;legacy.used=40;
        w.interval(a+h,a+2*h,true,true,40,90);
        assertTrue(Double.isNaN(w.summary(a+2*h).hourly()));
        w.interval(a+2*h,a+3*h,false,false,90,80);
        BatteryWeek.Summary s=w.summary(a+3*h);
        assertEquals(50,s.used,.001);assertEquals(10,s.hourly(),.001);
        assertEquals(h,s.discharge);
    }
    @Test public void ignoreRecoveryWhileUnpluggedAndLossWhilePlugged(){
        BatteryWeek w=new BatteryWeek();long a=200*BatteryWeek.HOUR;
        w.interval(a,a+1000,true,false,50,51);
        w.interval(a+1000,a+2000,true,true,51,50);
        BatteryWeek.Summary s=w.summary(a+2000);
        assertEquals(0,s.used,.001);assertEquals(0,s.charged,.001);
    }
    @Test public void oldHoursExpireAndLongIntervalsAreBounded(){
        BatteryWeek w=new BatteryWeek();long h=BatteryWeek.HOUR,a=200*h;
        w.interval(a,a+h,true,false,90,80);
        w.interval(a+200*h,a+201*h,false,true,80,100);
        BatteryWeek.Summary s=w.summary(a+201*h);
        assertEquals(0,s.used,.001);assertEquals(20,s.charged,.001);assertEquals(h,s.off);
        w.interval(a+201*h,a+1000*h,false,false,100,90);
        assertTrue(w.buckets().size()<=169);
        assertTrue(w.summary(a+1000*h).observed()<=BatteryWeek.WINDOW);
    }
}
