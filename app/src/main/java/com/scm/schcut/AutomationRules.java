package com.scm.schcut;
import android.content.Context;
import android.content.SharedPreferences;
import org.json.*;
import java.util.*;

final class AutomationRules {
    static final String[] TRIGGERS={"Wi-Fi подключён","Wi-Fi отключён","Зарядка подключена","Зарядка отключена","Экран включён","Экран выключен","Заряд ниже 20%","Заряд 20% и выше"};
    static final String[] CONDITIONS={"Без ограничений","Только с Wi-Fi","Только без Wi-Fi","Только на зарядке","Только без зарядки","Только с включённым экраном","Только с выключенным экраном"};
    static final String[] ACTIONS={"Включить VPN","Выключить VPN","Включить Wi-Fi","Выключить Wi-Fi","Громкость мультимедиа (%)","Яркость экрана (%)","Открыть приложение","Открыть ссылку / Intent VIEW","Показать уведомление","Включить беззвучный режим","Обычный звуковой режим"};
    static final class Step {
        final int type; final String value;
        Step(int t,String v){type=t;value=v==null?"":v;}
        String label(){
            if(type<=1){String pkg=value.isEmpty()?"Happ":value.split("/",2)[0];return ACTIONS[type]+" • "+pkg;}
            return ACTIONS[type]+(value.isEmpty()?"":" • "+value);
        }
    }
    static final class Rule {
        final String id,name; final int trigger,condition; final boolean enabled;
        final List<Step> steps;
        Rule(String i,String n,int t,int c,boolean e,List<Step> s){id=i;name=n;trigger=t;condition=c;enabled=e;steps=Collections.unmodifiableList(new ArrayList<>(s));}
        Rule enabled(boolean e){return new Rule(id,name,trigger,condition,e,steps);}
        String signature(){StringBuilder b=new StringBuilder().append(trigger).append(':').append(condition);for(Step s:steps)b.append(':').append(s.type).append(':').append(s.value.length()).append(':').append(s.value);return b.toString();}
    }
    private static SharedPreferences prefs(Context c){return c.getSharedPreferences("automation_rules_v2",Context.MODE_PRIVATE);}
    static List<Rule> load(Context c){
        List<Rule> out=new ArrayList<>();
        try{
            JSONArray a=new JSONArray(prefs(c).getString("rules","[]"));
            for(int i=0;i<a.length();i++){
                JSONObject o=a.getJSONObject(i);
                int t=o.getInt("trigger"),cond=o.optInt("condition");
                if(t<0||t>=TRIGGERS.length||cond<0||cond>=CONDITIONS.length)continue;
                JSONArray ss=o.getJSONArray("steps");List<Step> steps=new ArrayList<>();
                for(int j=0;j<ss.length();j++){
                    JSONObject s=ss.getJSONObject(j);int type=s.getInt("type");
                    if(type>=0&&type<ACTIONS.length)steps.add(new Step(type,s.optString("value")));
                }
                if(!steps.isEmpty())out.add(new Rule(o.getString("id"),o.optString("name"),t,cond,o.optBoolean("enabled"),steps));
            }
        }catch(JSONException ignored){}
        return out;
    }
    static void save(Context c,List<Rule> rules){
        JSONArray a=new JSONArray();
        try{
            for(Rule r:rules){
                JSONObject o=new JSONObject();o.put("id",r.id);o.put("name",r.name);o.put("trigger",r.trigger);o.put("condition",r.condition);o.put("enabled",r.enabled);
                JSONArray steps=new JSONArray();
                for(Step s:r.steps){JSONObject v=new JSONObject();v.put("type",s.type);v.put("value",s.value);steps.put(v);}
                o.put("steps",steps);a.put(o);
            }
            prefs(c).edit().putString("rules",a.toString()).apply();
        }catch(JSONException e){throw new IllegalStateException(e);}
    }
    static void put(Context c,Rule rule){
        List<Rule> rules=load(c);boolean found=false;
        for(int i=0;i<rules.size();i++)if(rules.get(i).id.equals(rule.id)){rules.set(i,rule);found=true;break;}
        if(!found)rules.add(rule);save(c,rules);prefs(c).edit().remove("status_"+rule.id).apply();
    }
    static void remove(Context c,String id){List<Rule> rules=load(c);rules.removeIf(r->r.id.equals(id));save(c,rules);prefs(c).edit().remove("status_"+id).apply();}
    static Rule find(Context c,String id){for(Rule r:load(c))if(r.id.equals(id))return r;return null;}
    static boolean active(Context c){for(Rule r:load(c))if(r.enabled)return true;return false;}
    static String status(Context c,String id){return prefs(c).getString("status_"+id,"");}
    static void status(Context c,String id,String value){prefs(c).edit().putString("status_"+id,value).apply();}
    static void template(Context c){
        put(c,new Rule(UUID.randomUUID().toString(),"VPN вне Wi-Fi",1,0,true,Arrays.asList(new Step(0,""))));
        put(c,new Rule(UUID.randomUUID().toString(),"VPN при Wi-Fi",0,0,true,Arrays.asList(new Step(1,""))));
    }
}
