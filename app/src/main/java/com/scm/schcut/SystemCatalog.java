package com.scm.schcut;
import java.util.*;
final class SystemCatalog {
    static final int HOME=0, DISPLAY=1, PERFORMANCE=2, BATTERY=3, NETWORK=4, RAW=5, MENUS=6;
    static final String[] TITLES={"Системные настройки","Экран","Производительность","Батарея","Сеть","Скрытые настройки","Скрытые меню"};
    static final String[] DESCRIPTIONS={"","Касания, поворот и отображение","Анимации и поведение интерфейса","Зарядка и экономия энергии","Поиск сетей и мобильное подключение","Все доступные переключатели","Доступные системные экраны"};
    static final String[] ICONS={"","▣","◉","▰","⌁","☷","▤"};
    static final class Spec {
        final String title,description,kind; final int category; final double min,max;
        Spec(String t,String d,int c,String k,double lo,double hi){title=t;description=d;category=c;kind=k;min=lo;max=hi;}
    }
    private static final Map<String,Spec> SPECS=new LinkedHashMap<>();
    private static void add(String id,String t,String d,int c,String k,double lo,double hi){SPECS.put(id,new Spec(t,d,c,k,lo,hi));}
    static {
        add("global/window_animation_scale","Анимация окон","Плавное открытие и закрытие окон",PERFORMANCE,"decimal",0,10);
        add("global/transition_animation_scale","Анимация переходов","Плавное переключение экранов",PERFORMANCE,"decimal",0,10);
        add("global/animator_duration_scale","Анимация элементов","Плавное движение элементов интерфейса",PERFORMANCE,"decimal",0,10);
        add("system/font_scale","Размер шрифта","Масштаб текста",DISPLAY,"decimal",0.85,1.5);
        add("system/screen_off_timeout","Тайм-аут экрана","Время до выключения, миллисекунды",DISPLAY,"int",15000,600000);
        add("system/accelerometer_rotation","Автоповорот","Поворачивать экран вместе с телефоном",DISPLAY,"int",0,1);
        add("system/show_touches","Показывать касания","Отмечать места нажатий на экран",DISPLAY,"int",0,1);
        add("system/pointer_location","Положение указателя","Показывать траекторию касаний",DISPLAY,"int",0,1);
        add("system/pointer_speed","Скорость указателя","От -7 до 7",PERFORMANCE,"int",-7,7);
        add("system/haptic_feedback_enabled","Виброотклик","Вибрация при взаимодействии с интерфейсом",PERFORMANCE,"int",0,1);
        add("system/sound_effects_enabled","Звуки интерфейса","Звуки системных действий",PERFORMANCE,"int",0,1);
        add("system/min_refresh_rate","Минимальная частота","Управление через вкладку Ярлыки",DISPLAY,"",0,0);
        add("system/peak_refresh_rate","Максимальная частота","Управление через вкладку Ярлыки",DISPLAY,"",0,0);
        add("system/user_refresh_rate","Частота пользователя","Зависит от оболочки",DISPLAY,"",0,0);
        add("secure/user_refresh_rate","Частота пользователя (Secure)","Зависит от оболочки",DISPLAY,"",0,0);
        add("system/screen_brightness","Яркость экрана","Текущее значение прошивки",DISPLAY,"",0,0);
        add("global/low_power","Энергосбережение","Текущее состояние",BATTERY,"",0,0);
        add("secure/charging_sounds_enabled","Звук зарядки","Звуковой сигнал при подключении зарядного устройства",BATTERY,"int",0,1);
        add("secure/charging_vibration_enabled","Вибрация при зарядке","Виброотклик при подключении зарядного устройства",BATTERY,"int",0,1);
        add("global/wifi_scan_always_enabled","Фоновый поиск Wi-Fi","Разрешить поиск сетей даже при выключенном Wi-Fi",NETWORK,"int",0,1);
        add("global/ble_scan_always_enabled","Фоновый поиск Bluetooth","Разрешить поиск BLE даже при выключенном Bluetooth",NETWORK,"int",0,1);
        add("global/mobile_data_always_on","Мобильная сеть в фоне","Поддерживать мобильное соединение при подключении к Wi-Fi; может увеличивать расход батареи",NETWORK,"int",0,1);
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
    static boolean animation(String t,String k){
        return "global".equals(t)&&("window_animation_scale".equals(k)||"transition_animation_scale".equals(k)||"animator_duration_scale".equals(k));
    }
    static boolean toggle(String t,String k,String v){
        Spec spec=spec(t,k);
        if(spec==null||!numeric(v))return false;
        if(animation(t,k))return valid(t,k,v,false);
        return "int".equals(spec.kind)&&spec.min==0&&spec.max==1&&("0".equals(v)||"1".equals(v));
    }
    static boolean checked(String t,String k,String v){
        return toggle(t,k,v)&&Double.parseDouble(v)>0;
    }
    static String target(String t,String k,boolean on,String previous){
        if(!on)return "0";
        if(animation(t,k)&&toggle(t,k,previous)&&checked(t,k,previous))return previous;
        return "1";
    }
    static boolean equal(String a,String b){
        return a.equals(b)||numeric(a)&&numeric(b)&&new java.math.BigDecimal(a).compareTo(new java.math.BigDecimal(b))==0;
    }
}
