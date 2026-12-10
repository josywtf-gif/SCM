package com.scm.schcut;
import org.junit.Test;
import static org.junit.Assert.*;
public class ReleaseVersionTest {
    @Test public void acceptsOnlyVersionedApk() {
        assertEquals(1, ReleaseVersion.fromAsset("SCM-1.apk"));
        assertEquals(123, ReleaseVersion.fromAsset("SCM-123.apk"));
        assertEquals(-1, ReleaseVersion.fromAsset("SCM-0.apk"));
        assertEquals(-1, ReleaseVersion.fromAsset("SCM-01.apk"));
        assertEquals(-1, ReleaseVersion.fromAsset("SCM-2.zip"));
        assertEquals(-1, ReleaseVersion.fromAsset("SCM-999999999999.apk"));
        assertEquals(-1, ReleaseVersion.fromAsset("../SCM-1.apk"));
    }
}
