package com.scm.schcut;

import org.junit.Test;
import static org.junit.Assert.*;

public class AppSearchTest {
    @Test public void matchesLabelIgnoringCaseAndSpace(){
        assertTrue(AppSearch.matchesNormalized(AppSearch.normalize("  чАт  "),"Чат SCM","com.example"));
    }
    @Test public void matchesPackageWithoutLauncherLabel(){
        assertTrue(AppSearch.matchesNormalized(AppSearch.normalize("ANDROID.SYSTEM"),"System","com.android.systemui"));
    }
    @Test public void emptyAndMissingQueries(){
        assertTrue(AppSearch.matchesNormalized(AppSearch.normalize("  "),"Example","com.example"));
        assertFalse(AppSearch.matchesNormalized(AppSearch.normalize("other"),"Example","com.example"));
    }
}
