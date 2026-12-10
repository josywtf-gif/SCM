package com.scm.schcut;
import org.junit.Test;
import static org.junit.Assert.*;
public class SystemCatalogTest {
    @Test public void restrictWrites(){
        assertFalse(SystemCatalog.valid("secure","adb_enabled","1",false));
        assertFalse(SystemCatalog.valid("system","peak_refresh_rate","120",false));
        assertTrue(SystemCatalog.valid("global","window_animation_scale","0.5",false));
        assertFalse(SystemCatalog.valid("global","window_animation_scale","11",false));
        assertFalse(SystemCatalog.valid("system","pointer_speed","1.5",false));
        assertTrue(SystemCatalog.valid("system","screen_off_timeout","2147483647",true));
        assertFalse(SystemCatalog.valid("system","font_scale","NaN",false));
    }
    @Test public void categoriesAndValues(){
        assertEquals(SystemCatalog.NETWORK,SystemCatalog.category("global","wifi_scan_always_enabled"));
        assertEquals(SystemCatalog.DISPLAY,SystemCatalog.category("system","vendor_refresh_rate"));
        assertTrue(SystemCatalog.equal("1","1.0"));
        assertFalse(SystemCatalog.equal("1","1.1"));
    }
}
