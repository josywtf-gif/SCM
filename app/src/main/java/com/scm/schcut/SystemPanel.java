package com.scm.schcut;
import android.app.AlertDialog;
import android.content.Intent;
import android.os.Bundle;
import android.provider.Settings;
import android.view.*;
import android.widget.*;
import java.util.*;
final class SystemPanel {
    private final MainActivity a;
    private int category=SystemCatalog.HOME;
    private String query="",error;
    private boolean loading,loaded,busy;
    private List<SystemAccess.Entry> entries=Collections.emptyList();
    private final List<Object> rows=new ArrayList<>();
    private ListView list;private EditText search;private TextView section;
    private final String[] menuTitles={"Для разработчиков","Настройки экрана","Оптимизация батареи","Энергосбережение","Wi-Fi","Мобильная сеть","Частный DNS / сеть","Информация о телефоне"};
    private final String[] menuActions={Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS,Settings.ACTION_DISPLAY_SETTINGS,
        Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS,Settings.ACTION_BATTERY_SAVER_SETTINGS,Settings.ACTION_WIFI_SETTINGS,
        Settings.ACTION_DATA_ROAMING_SETTINGS,Settings.ACTION_WIRELESS_SETTINGS,Settings.ACTION_DEVICE_INFO_SETTINGS};
    SystemPanel(MainActivity a,Bundle state){
        this.a=a;if(state!=null){category=Math.max(0,Math.min(SystemCatalog.MENUS,state.getInt("systemCategory",0)));query=state.getString("systemQuery","");}
    }
    void save(Bundle b){b.putInt("systemCategory",category);b.putString("systemQuery",query);}
    void detach(){list=null;search=null;section=null;}
    void attach(LinearLayout header,ListView list){
        this.list=list;
        LinearLayout searchRow=a.horizontal();searchRow.setBackground(a.controlGlass(false,24));searchRow.setPadding(a.dp(12),0,a.dp(4),0);
        searchRow.addView(a.text("⌕",24,a.muted(),false),new LinearLayout.LayoutParams(a.dp(28),-2));
        search=new EditText(a);search.setSingleLine(true);search.setTextSize(15);search.setTextColor(a.fg());search.setHintTextColor(a.muted());
        search.setHint("Поиск параметров");search.setBackground(null);search.setPadding(a.dp(4),a.dp(10),a.dp(4),a.dp(10));search.setMinHeight(a.dp(48));
        search.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        search.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH|android.view.inputmethod.EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        search.setText(query);search.setSelection(search.length());searchRow.addView(search,new LinearLayout.LayoutParams(0,-2,1));
        TextView clear=a.text("×",24,a.muted(),false);clear.setGravity(Gravity.CENTER);clear.setContentDescription("Очистить поиск");clear.setVisibility(query.isEmpty()?View.INVISIBLE:View.VISIBLE);
        clear.setOnClickListener(v->search.setText(""));searchRow.addView(clear,new LinearLayout.LayoutParams(a.dp(48),a.dp(48)));
        header.addView(searchRow,new LinearLayout.LayoutParams(-1,-2));a.gap(header,8);
        section=a.text("",14,a.muted(),true);section.setMinHeight(a.dp(40));section.setGravity(Gravity.CENTER_VERTICAL);
        header.addView(section,new LinearLayout.LayoutParams(-1,-2));a.gap(header,12);
        list.setAdapter(new Adapter());
        list.setOnItemClickListener((parent,view,position,id)->{
            if(position<0||position>=rows.size()||busy)return;Object item=rows.get(position);
            if(item instanceof Integer){category=(Integer)item;setQuery("");}
            else if(item instanceof SystemAccess.Entry){
                SystemAccess.Entry e=(SystemAccess.Entry)item;
                if(e.toggle())changeToggle(e,!e.checked());else restoreOriginal(e);
            }
            else if(item instanceof Menu)openMenu(((Menu)item).index);
            else if("refresh".equals(item))refresh();
        });
        list.setOnItemLongClickListener((parent,view,position,id)->{
            if(position<0||position>=rows.size()||busy||loading)return false;
            Object item=rows.get(position);
            if(item instanceof SystemAccess.Entry&&SystemAccess.original(a,(SystemAccess.Entry)item)!=null){
                restoreOriginal((SystemAccess.Entry)item);return true;
            }
            return false;
        });
        search.addTextChangedListener(new android.text.TextWatcher(){
            @Override public void beforeTextChanged(CharSequence v,int start,int count,int after){}
            @Override public void onTextChanged(CharSequence v,int start,int before,int count){query=v.toString();clear.setVisibility(query.isEmpty()?View.INVISIBLE:View.VISIBLE);rebuild(true);}
            @Override public void afterTextChanged(android.text.Editable v){}
        });
        search.setOnEditorActionListener((v,action,event)->{
            if(action!=android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH)return false;
            android.view.inputmethod.InputMethodManager ime=a.getSystemService(android.view.inputmethod.InputMethodManager.class);
            if(ime!=null)ime.hideSoftInputFromWindow(v.getWindowToken(),0);v.clearFocus();return true;
        });rebuild(true);
    }
    private void setQuery(String v){query=v;if(search!=null&&!search.getText().toString().equals(v))search.setText(v);else rebuild(true);}
    boolean back(){
        if(!query.isEmpty()){setQuery("");return true;}
        if(category!=SystemCatalog.HOME){category=SystemCatalog.HOME;rebuild(true);return true;}return false;
    }
    void refreshOnResume(){if(!loading&&!busy&&RateController.ready())refresh();}
    void refreshIfNeeded(){if(!loading&&!busy&&(!loaded||error!=null)&&RateController.ready())refresh();}
    private void refresh(){
        if(loading||busy)return;if(!RateController.ready()){a.requestShizuku();return;}
        loading=true;error=null;rebuild(false);
        SystemAccess.load(a,(result,failure)->{if(a.isDestroyed()||a.isFinishing())return;entries=result;error=failure;loaded=true;loading=false;rebuild(false);});
    }
    private static final class Menu{final int index;Menu(int i){index=i;}}
    private void rebuild(boolean reset){
        if(list==null)return;rows.clear();String q=query.trim().toLowerCase(Locale.ROOT);
        boolean home=category==SystemCatalog.HOME&&q.isEmpty();
        section.setText(category==SystemCatalog.HOME?
            (loading?"Чтение параметров…":!RateController.ready()?"Shizuku не подключён":loaded?"Обновить список":"Обновить список"):
            "‹  "+SystemCatalog.TITLES[category]);
        section.setOnClickListener(v->{if(category!=SystemCatalog.HOME)back();else refresh();});
        if(home){for(int i=1;i<=SystemCatalog.MENUS;i++)rows.add(i);}
        else if(category==SystemCatalog.MENUS){for(int i=0;i<menuTitles.length;i++)if(q.isEmpty()||menuTitles[i].toLowerCase(Locale.ROOT).contains(q))rows.add(new Menu(i));}
        else{
            for(SystemAccess.Entry e:entries){
                if(category!=SystemCatalog.HOME&&category!=SystemCatalog.RAW&&e.category()!=category)continue;
                if(!q.isEmpty()&&!(e.title()+" "+e.description()).toLowerCase(Locale.ROOT).contains(q))continue;rows.add(e);
            }
            if(category==SystemCatalog.HOME&&!q.isEmpty())for(int i=0;i<menuTitles.length;i++)if(menuTitles[i].toLowerCase(Locale.ROOT).contains(q))rows.add(new Menu(i));
        }
        if(!RateController.ready()||error!=null)rows.add("refresh");if(rows.isEmpty())rows.add("empty");
        ((BaseAdapter)list.getAdapter()).notifyDataSetChanged();if(reset)list.setSelectionFromTop(0,0);
    }
    private final class Adapter extends BaseAdapter {
        @Override public int getCount(){return rows.size();}
        @Override public Object getItem(int i){return rows.get(i);}
        @Override public long getItemId(int i){return i;}
        @Override public View getView(int i,View recycled,ViewGroup parent){
            Object item=getItem(i);LinearLayout outer=a.vertical();outer.setPadding(0,0,0,a.dp(10));
            LinearLayout row=a.horizontal();row.setBackground(a.glass(false,23));a.pad(row,14);outer.addView(row,new LinearLayout.LayoutParams(-1,-2));
            LinearLayout labels=a.vertical();String title,desc,icon;
            if(item instanceof Integer){int c=(Integer)item;title=SystemCatalog.TITLES[c];desc=SystemCatalog.DESCRIPTIONS[c];icon=SystemCatalog.ICONS[c];}
            else if(item instanceof SystemAccess.Entry){SystemAccess.Entry e=(SystemAccess.Entry)item;title=e.title();desc=e.toggle()?e.description():"Восстановить прежнюю настройку";icon="";}
            else if(item instanceof Menu){title=menuTitles[((Menu)item).index];desc="Открыть настройки Android";icon="↗";}
            else{title="refresh".equals(item)?(!RateController.ready()?"Подключить Shizuku":"Обновить список"):loading?"Загрузка…":"Ничего не найдено";desc=error==null?"":error;icon="";}
            if(!icon.isEmpty()){
                TextView glyph=a.text(icon,24,a.accent(),true);glyph.setGravity(Gravity.CENTER);glyph.setBackground(a.controlGlass(false,16));
                row.addView(glyph,new LinearLayout.LayoutParams(a.dp(42),a.dp(42)));labels.setPadding(a.dp(12),0,0,0);
            }
            TextView label=a.text(title,17,a.fg(),true);label.setMaxLines(2);labels.addView(label);a.gap(labels,4);
            TextView detail=a.text(desc,13,a.muted(),false);detail.setMaxLines(3);detail.setEllipsize(android.text.TextUtils.TruncateAt.END);labels.addView(detail);
            row.addView(labels,new LinearLayout.LayoutParams(0,-2,1));
            if(item instanceof SystemAccess.Entry&&((SystemAccess.Entry)item).toggle()){
                SystemAccess.Entry e=(SystemAccess.Entry)item;
                Switch sw=new Switch(a);sw.setChecked(e.checked());sw.setEnabled(!busy&&!loading&&RateController.ready());
                sw.setThumbTintList(android.content.res.ColorStateList.valueOf(android.graphics.Color.WHITE));
                sw.setTrackTintList(android.content.res.ColorStateList.valueOf(e.checked()?a.accent():a.muted()));
                sw.setContentDescription(e.title());sw.setFocusable(false);
                sw.setOnClickListener(v->{boolean desired=sw.isChecked();sw.setChecked(e.checked());changeToggle(e,desired);});
                LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-2,-2);lp.setMargins(a.dp(10),0,0,0);row.addView(sw,lp);
            }else if(!(item instanceof String))row.addView(a.text("›",24,a.muted(),false));
            return outer;
        }
    }
    private void openMenu(int i){try{a.startActivity(new Intent(menuActions[i]));}catch(Exception e){a.toast("Этот экран недоступен на вашей прошивке");}}
    private void changeToggle(SystemAccess.Entry e,boolean desired){
        if(busy||loading||!e.toggle()||desired==e.checked())return;
        if(!RateController.ready()){a.requestShizuku();return;}
        String original=SystemAccess.original(a,e);
        String target=SystemCatalog.target(e.table,e.key,desired,original);
        // Returning a binary switch to its original state also clears its saved backup.
        boolean restore=original!=null&&SystemCatalog.toggle(e.table,e.key,original)&&SystemCatalog.checked(e.table,e.key,original)==desired;
        apply(e,target,restore);
    }
    private void restoreOriginal(SystemAccess.Entry e){
        if(busy||loading)return;
        String original=SystemAccess.original(a,e);if(original==null)return;
        new AlertDialog.Builder(a).setTitle("Восстановить исходную настройку?")
            .setMessage(e.title()).setNegativeButton("Отмена",null)
            .setPositiveButton("Восстановить",(d,w)->apply(e,original,true)).show();
    }
    private void apply(SystemAccess.Entry e,String target,boolean restore){
        if(busy||loading)return;
        if(!RateController.ready()){a.requestShizuku();return;}
        busy=true;rebuild(false);
        SystemAccess.change(a,e,target,restore,error->{
            if(a.isFinishing()||a.isDestroyed())return;
            busy=false;a.toast(error==null?"Настройка применена":"Не удалось применить настройку");
            refresh();
        });
    }
}
