package com.scm.schcut;
import java.util.*;
final class SystemCatalog {
    static final int HOME=0, DISPLAY=1, PERFORMANCE=2, BATTERY=3, NETWORK=4, RAW=5, MENUS=6;
    static final String[] TITLES={"Системные настройки","Экран","Производительность","Батарея","Сеть","Скрытые настройки","Скрытые меню"};
    static final String[] DESCRIPTIONS={"","Частота, разрешение, плотность DPI","Анимации, фоновые процессы и ограничения","Энергосбережение и оптимизация","Wi-Fi, мобильная сеть, DNS","System, Secure, Global","Доступные системные экраны"};
    static final String[] ICONS={"","▣","◉","▰","⌁","☷","▤"};
    static final class Spec {
        final String title,description,kind; final int category; final double min,max;
        Spec(String t,String d,int c,String k,double lo,double hi){title=t;description=d;category=c;kind=k;min=lo;max=hi;}
    }
    private static final Map<String,Spec> SPECS=new LinkedHashMap<>();
    private static void add(String id,String t,String d,int c,String k,double lo,double hi){SPECS.put(id,new Spec(t,d,c,k,lo,hi));}
    static {
        add("global/window_animation_scale","Анимация окон","Множитель скорости анимации",PERFORMANCE,"decimal",0,10);
        add("global/transition_animation_scale","Анимация переходов","Множитель анимации переходов",PERFORMANCE,"decimal",0,10);
        add("global/animator_duration_scale","Длительность анимаций","Множитель длительности аниматоров",PERFORMANCE,"decimal",0,10);
        add("system/font_scale","Размер шрифта","Масштаб текста",DISPLAY,"decimal",0.85,1.5);
        add("system/screen_off_timeout","Тайм-аут экрана","Время до выключения, миллисекунды",DISPLAY,"int",15000,600000);
        add("system/accelerometer_rotation","Автоповорот","0 — выключен, 1 — включён",DISPLAY,"int",0,1);
        add("system/show_touches","Показывать касания","0 — выключено, 1 — включено",DISPLAY,"int",0,1);
        add("system/pointer_location","Положение указателя","0 — выключено, 1 — включено",DISPLAY,"int",0,1);
        add("system/pointer_speed","Скорость указателя","От -7 до 7",PERFORMANCE,"int",-7,7);
        add("system/haptic_feedback_enabled","Виброотклик","0 — выключен, 1 — включён",PERFORMANCE,"int",0,1);
        add("system/sound_effects_enabled","Звуки интерфейса","0 — выключены, 1 — включены",PERFORMANCE,"int",0,1);
        add("system/min_refresh_rate","Минимальная частота","Управление через вкладку Ярлыки",DISPLAY,"",0,0);
        add("system/peak_refresh_rate","Максимальная частота","Управление через вкладку Ярлыки",DISPLAY,"",0,0);
        add("system/user_refresh_rate","Частота пользователя","Зависит от оболочки",DISPLAY,"",0,0);
        add("secure/user_refresh_rate","Частота пользователя (Secure)","Зависит от оболочки",DISPLAY,"",0,0);
        add("system/screen_brightness","Яркость экрана","Текущее значение прошивки",DISPLAY,"",0,0);
        add("global/low_power","Энергосбережение","Текущее состояние",BATTERY,"",0,0);
        add("global/private_dns_mode","Частный DNS","Текущий режим",NETWORK,"",0,0);
        add("global/private_dns_specifier","Сервер частного DNS","Текущее имя сервера",NETWORK,"",0,0);
        add("device/size","Разрешение экрана","Физическое и переопределённое разрешение",DISPLAY,"",0,0);
        add("device/density","Плотность экрана","Физическая и переопределённая плотность DPI",DISPLAY,"",0,0);
    }
    static Spec spec(String table,String key){return SPECS.get(table+"/"+key);}
    static int category(String table,String key){
        Spec s=spec(table,key);if(s!=null)return s.category;
        String k=key.toLowerCase(Locale.ROOT);
        if(k.matches(".*(battery|power_save|low_power|charging|adaptive_battery|doze).*"))return BATTERY;
        if(k.matches(".*(wifi|wlan|mobile_data|network|dns|bluetooth|hotspot|tether|cellular).*"))return NETWORK;
        if(k.matches(".*(display|screen|brightness|refresh_rate|rotation|color_mode|resolution|density|night_display).*"))return DISPLAY;
        if(k.matches(".*(animation|animator|performance|background|process|cpu|gpu|cached_apps).*"))return PERFORMANCE;
        return RAW;
    }
    static boolean numeric(String v){return v!=null&&v.length()<=32&&v.matches("-?[0-9]+(\\.[0-9]+)?");}
    static boolean editable(String t,String k,String v){Spec s=spec(t,k);return s!=null&&!s.kind.isEmpty()&&numeric(v);}
    static boolean valid(String t,String k,String v,boolean restore){
        Spec s=spec(t,k);if(s==null||s.kind.isEmpty()||!numeric(v))return false;
        double n=Double.parseDouble(v);if(!Double.isFinite(n))return false;
        return restore||n>=s.min&&n<=s.max&&(!"int".equals(s.kind)||v.matches("-?[0-9]+"));
    }
    static boolean equal(String a,String b){
        return a.equals(b)||numeric(a)&&numeric(b)&&new java.math.BigDecimal(a).compareTo(new java.math.BigDecimal(b))==0;
    }
}
