package com.scm.schcut;

import java.util.Locale;

final class AppSearch {
    private AppSearch(){}
    static String normalize(String value){
        return value==null?"":value.trim().toLowerCase(Locale.ROOT);
    }
    static boolean matchesNormalized(String query,String label,String pkg){
        if(query.isEmpty())return true;
        return normalize(label).contains(query)||normalize(pkg).contains(query);
    }
}
