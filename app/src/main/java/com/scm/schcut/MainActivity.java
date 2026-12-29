package com.scm.schcut;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.ClipDrawable;
import android.graphics.drawable.LayerDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.animation.AnimatorSet;
import android.animation.ObjectAnimator;
import android.animation.StateListAnimator;
import android.view.animation.DecelerateInterpolator;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.widget.*;
import androidx.core.content.FileProvider;
import java.io.File;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import rikka.shizuku.Shizuku;

public final class MainActivity extends Activity {
    private static final int SHIZUKU_REQUEST=301, PROTECTION_NOTIFICATION_REQUEST=302;
    private static final String APP_PREFS="scm";
    private SharedPreferences prefs;
    private boolean dark, updateBusy, promptInFlight, shizukuAsked, installAsked, permissionDialog, externalPermission, resumed, tileChanging;
    private boolean monitorChanging, monitorSyncing, monitorPermissionPending, monitorPermissionOnly;
    private boolean protectionDndPending;
    private static final int PAGE_SHORTCUTS=0, PAGE_SETTINGS=1, PAGE_APPS=2, PAGE_STATS=3, PAGE_AUTOMATIONS=4;
    private int page=PAGE_SHORTCUTS, settingsReturnPage=PAGE_SHORTCUTS, percent=-1, renderedPage=-1;
    private UpdatePhase displayedUpdatePhase;
    private android.app.Dialog aboutDialog;
    private LinearLayout batteryPageItems;
    private TextView batteryPageStatus;
    private ElasticScrollView batteryPageScroll;
    private final Runnable batteryPageRefresh=()->updateBatteryPage();
    private Switch batteryPageSwitch;
    private final java.util.Set<String> batteryExpanded=new java.util.HashSet<>();
    private long batteryPageGeneration=-1;
    private enum UpdatePhase { IDLE, CHECKING, AVAILABLE, DOWNLOADING, READY }
    private UpdatePhase updatePhase=UpdatePhase.IDLE;
    private Updater.Release release;
    private File downloaded;
    private LinearLayout root, header, body, navigationPanel;
    private FrameLayout navigationHost;
    private View navigationScrim, navigationBackdrop;
    private android.animation.ValueAnimator navigationAnimator;
    private boolean navigationOpen,navigationAnimating,drawerTracking,drawerDragging;
    private float navigationProgress,drawerDownX,drawerDownY,drawerOrigin;
    private android.view.VelocityTracker drawerVelocity;
    private int navigationWidth;
    private WaveBackground waves;
    private int insetLeft,insetTop,insetRight,insetBottom,keyboardBottom;
    private AppsListView appsList;
    private String appsQuery="";
    private java.util.List<AppAccess.Entry> apps=java.util.Collections.emptyList();
    private java.util.List<AppAccess.Entry> visibleApps=java.util.Collections.emptyList();
    private int inactiveAppsCount=0;
    private boolean appsLoading, appActionBusy;
    private String appsError;
    private int appsGeneration, appsPosition, appsOffset;
    private TextView updateText;
    private FrameLayout updateCapsule;
    private ProgressBar progress;
    private final ExecutorService updates=Executors.newSingleThreadExecutor();
    private final android.content.BroadcastReceiver protectionState=new android.content.BroadcastReceiver(){
        @Override public void onReceive(android.content.Context context,Intent intent){
            if(!resumed||isDestroyed())return;
            if(AutomationService.STATE_CHANGED.equals(intent.getAction())){
                if(page==PAGE_AUTOMATIONS)render();
            }else if(BatteryMonitorService.STATE_CHANGED.equals(intent.getAction())){
                if(page==PAGE_STATS)requestBatteryPageUpdate();
            }else if(page==PAGE_SHORTCUTS)render();
        }
    };
    private final Shizuku.OnRequestPermissionResultListener permissionListener=(request,result)->{
        if(request!=SHIZUKU_REQUEST) return;
        promptInFlight=false;
        if(!isFinishing() && !isDestroyed()) {
            render();
            if(result!=PackageManager.PERMISSION_GRANTED) toast("Доступ Shizuku не предоставлен");
            if(RateController.ready()){syncTile();syncMonitor();}
            maybePromptPermissions();
        }
    };
    private final Shizuku.OnBinderReceivedListener binderReceived=()->{
        if(isFinishing()||isDestroyed()) return;
        render();
        if(resumed) { if(!RateController.ready()) shizukuAsked=false; maybePromptPermissions(); syncTile(); syncMonitor(); }
    };
    private final Shizuku.OnBinderDeadListener binderDead=()->{
        promptInFlight=false;
        if(!isFinishing()&&!isDestroyed()) render();
    };
    @Override public void onCreate(Bundle b) {
        prefs=getSharedPreferences(APP_PREFS,MODE_PRIVATE);
        if(!prefs.getBoolean("diagnosticsRemoved",false)){
            deleteSharedPreferences("rate_compare");
            deleteSharedPreferences("rate_diagnostics");
            prefs.edit().putBoolean("diagnosticsRemoved",true).apply();
        }
        dark=prefs.getBoolean("dark",false);
        if(dark) setTheme(R.style.AppThemeDark);
        super.onCreate(b);
        configureWindow();
        android.content.IntentFilter protectionFilter=new android.content.IntentFilter(ProtectionService.STATE_CHANGED);
        protectionFilter.addAction(BatteryMonitorService.STATE_CHANGED);
        protectionFilter.addAction(AutomationService.STATE_CHANGED);
        if(Build.VERSION.SDK_INT>=33)registerReceiver(protectionState,protectionFilter,android.content.Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(protectionState,protectionFilter);
        if(b!=null){
            int savedPage=b.getInt("page",PAGE_SHORTCUTS);
            page=savedPage==PAGE_APPS||savedPage==PAGE_SETTINGS||savedPage==PAGE_STATS||savedPage==PAGE_AUTOMATIONS?savedPage:PAGE_SHORTCUTS;
            int previous=b.getInt("settingsReturnPage",PAGE_SHORTCUTS);
            settingsReturnPage=previous==PAGE_APPS||previous==PAGE_STATS||previous==PAGE_AUTOMATIONS?previous:PAGE_SHORTCUTS;
            appsQuery=b.getString("appsQuery","");
            appsPosition=Math.max(0,b.getInt("appsPosition",0));
            appsOffset=b.getInt("appsOffset",0);
            monitorPermissionPending=b.getBoolean("monitorPending",false);
            monitorPermissionOnly=b.getBoolean("monitorPermissionOnly",false);
            protectionDndPending=b.getBoolean("protectionDndPending",false);
        }
        if(getIntent().getBooleanExtra("monitor_permission",false)){monitorPermissionOnly=true;getIntent().removeExtra("monitor_permission");}
        if(getIntent().getBooleanExtra("open_automations",false)){page=PAGE_AUTOMATIONS;getIntent().removeExtra("open_automations");}
        render();
        Shizuku.addRequestPermissionResultListener(permissionListener);
        Shizuku.addBinderDeadListener(binderDead);
        Shizuku.addBinderReceivedListenerSticky(binderReceived);
    }
    @Override protected void onResume() {
        super.onResume();
        resumed=true;
        BatteryMonitorService.resumeIfEnabled(this);
        AutomationService.sync(this);
        if(waves!=null) waves.setRunning(true);
        externalPermission=false;
        if(protectionDndPending){
            protectionDndPending=false;
            if(ProtectionService.configureDnd(this))toast("Исключение для предупреждений включено");
            else toast("Исключение не включено. Проверьте настройки предупреждений защиты.");
        }
        if(page==PAGE_STATS&&batteryPageItems!=null){requestBatteryPageUpdate();BatteryMonitorService.onStatisticsVisible();}
        else if(root!=null&&page!=PAGE_APPS) render();
        if(page==PAGE_APPS&&!appsLoading)refreshApps();
        root.post(()->{if(resumed){
            maybePromptPermissions();syncTile();syncMonitor();
            if(monitorPermissionPending&&Settings.canDrawOverlays(this)&&RateController.ready()){
                monitorPermissionPending=false;changeMonitor(true);
            }
        }});
    }
    @Override protected void onPause() { if(batteryPageScroll!=null)batteryPageScroll.removeCallbacks(batteryPageRefresh);resumed=false; if(waves!=null) waves.setRunning(false); super.onPause(); }
    @Override protected void onStop() {
        if(!externalPermission && !promptInFlight && !permissionDialog) {
            shizukuAsked=false; installAsked=false;
        }
        super.onStop();
    }
    @Override public void onBackPressed() {
        if(navigationOpen||navigationAnimating||drawerDragging){resetDrawerGesture();closeNavigation(null);return;}
        if(aboutDialog!=null&&aboutDialog.isShowing())aboutDialog.dismiss();
        else if(page==PAGE_SETTINGS) navigate(settingsReturnPage);
        else if(page==PAGE_APPS||page==PAGE_STATS||page==PAGE_AUTOMATIONS) navigate(PAGE_SHORTCUTS);
        else super.onBackPressed();
    }
    @Override protected void onSaveInstanceState(Bundle out) { rememberAppsPosition();out.putString("appsQuery",appsQuery);out.putInt("appsPosition",appsPosition);out.putInt("appsOffset",appsOffset);out.putInt("page",page);out.putInt("settingsReturnPage",settingsReturnPage);out.putBoolean("monitorPending",monitorPermissionPending);out.putBoolean("monitorPermissionOnly",monitorPermissionOnly);out.putBoolean("protectionDndPending",protectionDndPending);super.onSaveInstanceState(out); }
    @Override protected void onNewIntent(Intent intent){
        super.onNewIntent(intent);setIntent(intent);
        if(intent.getBooleanExtra("open_automations",false)){intent.removeExtra("open_automations");navigate(PAGE_AUTOMATIONS);}
        if(intent.getBooleanExtra("monitor_permission",false)){
            intent.removeExtra("monitor_permission");monitorPermissionOnly=true;
            if(resumed)root.post(this::maybePromptPermissions);
        }
    }
    @Override protected void onDestroy() {
        cancelNavigationAnimation();resetDrawerGesture();
        if(waves!=null)waves.setRunning(false);
        unregisterReceiver(protectionState);
        if(aboutDialog!=null)aboutDialog.dismiss();
        Shizuku.removeRequestPermissionResultListener(permissionListener);
        Shizuku.removeBinderReceivedListener(binderReceived);
        Shizuku.removeBinderDeadListener(binderDead);
        updates.shutdown();
        super.onDestroy();
    }
    int dp(float d){return (int)(d*getResources().getDisplayMetrics().density+.5f);}
    private int color(String s){return Color.parseColor(s);}
    private int bg(){return color(dark?"#17141D":"#FAF8FC");}
    private int surface(){return color(dark?"#773B3048":"#80FFFFFF");}
    int fg(){return color(dark?"#F8F1FA":"#241D2C");}
    int muted(){return color(dark?"#C4B9CA":"#51485D");}
    int accent(){return color(dark?"#F5AAD0":"#73305D");}
    private int selectedText(){return color(dark?"#FFFFFF":"#311E40");}
    private GradientDrawable rounded(int fill,float radius){
        GradientDrawable d=new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,new int[]{fill,fill});
        d.setCornerRadius(dp(radius));
        if(Color.alpha(fill)>0&&Color.alpha(fill)<255)d.setStroke(dp(1),color(dark?"#38E7C7FF":"#72FFFFFF"));return d;
    }
    private GradientDrawable gradient(String a,String b,int radius){
        GradientDrawable d=new GradientDrawable(GradientDrawable.Orientation.TL_BR,new int[]{color(a),color(b)});
        d.setCornerRadius(dp(radius));
        if(radius>0)d.setStroke(dp(1),color(dark?"#35E9CDFF":"#88FFFFFF"));return d;
    }
    GradientDrawable glass(boolean selected,int radius){
        if(selected)return gradient(dark?"#A9C45A9B":"#D9E5A8D0",dark?"#A77B54C0":"#D9C2A9EB",radius);
        return gradient(dark?"#745E4C6B":"#A6FFFFFF",dark?"#55372E43":"#78E6DDF1",radius);
    }
    // Keep the edge-to-edge content visible at the edges, but attenuate it behind text.
    // The short fade avoids a hard rectangular toolbar boundary.
    private GradientDrawable overlayShade(boolean top){
        int rgb=bg()&0x00FFFFFF;
        int[] alpha=top?new int[]{138,160,184,184,184,184,174,0}
            :new int[]{0,128,160,160,138};
        int[] colors=new int[alpha.length];
        for(int i=0;i<alpha.length;i++)colors[i]=(alpha[i]<<24)|rgb;
        return new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,colors);
    }
    GradientDrawable controlGlass(boolean selected,int radius){
        if(selected)return gradient(dark?"#E8AC548D":"#F1E5A8D0",dark?"#E86A49A6":"#F1C2A9EB",radius);
        return gradient(dark?"#E33F3349":"#F3FFFFFF",dark?"#E32C2436":"#EDE6DDF1",radius);
    }
    LinearLayout vertical(){LinearLayout v=new LinearLayout(this);v.setOrientation(LinearLayout.VERTICAL);return v;}
    LinearLayout horizontal(){LinearLayout v=new LinearLayout(this);v.setOrientation(LinearLayout.HORIZONTAL);v.setGravity(Gravity.CENTER_VERTICAL);return v;}
    TextView text(String value,int sp,int c,boolean bold){
        TextView t=new TextView(this);t.setText(value);t.setTextSize(sp);t.setTextColor(c);
        t.setFontFeatureSettings("kern");
        if(bold)t.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        return t;
    }
    void pressMotion(View v){
        StateListAnimator states=new StateListAnimator();
        for(int i=0;i<2;i++){
            float scale=i==0?.97f:1f;
            AnimatorSet set=new AnimatorSet();
            set.playTogether(ObjectAnimator.ofFloat(v,View.SCALE_X,scale),ObjectAnimator.ofFloat(v,View.SCALE_Y,scale));
            set.setDuration(i==0?95:170);set.setInterpolator(new DecelerateInterpolator());
            states.addState(i==0?new int[]{android.R.attr.state_enabled,android.R.attr.state_pressed}:new int[]{},set);
        }
        v.setStateListAnimator(states);
    }
    private void enterMotion(View v,float offset,long duration){
        v.setAlpha(0f);v.setTranslationY(dp(offset));
        v.animate().alpha(1f).translationY(0f).setDuration(duration).setInterpolator(new DecelerateInterpolator(1.6f)).start();
    }
    void pad(View v,int p){v.setPadding(dp(p),dp(p),dp(p),dp(p));}
    void gap(LinearLayout parent,int h){View v=new View(this);parent.addView(v,new LinearLayout.LayoutParams(1,dp(h)));}
    private LinearLayout card(LinearLayout parent){
        LinearLayout c=vertical();c.setBackground(glass(false,27));pad(c,19);
        parent.addView(c,new LinearLayout.LayoutParams(-1,-2));gap(parent,14);return c;
    }
    TextView button(String title,boolean primary,Runnable action){
        TextView b=text(title,15,primary?selectedText():fg(),true);
        b.setGravity(Gravity.CENTER);b.setMinHeight(dp(50));pad(b,12);
        b.setBackground(glass(primary,25));
        b.setClickable(true);b.setFocusable(true);pressMotion(b);b.setOnClickListener(v->action.run());return b;
    }
    void addButton(LinearLayout parent,String title,boolean primary,Runnable action){
        gap(parent,12);parent.addView(button(title,primary,action),new LinearLayout.LayoutParams(-1,-2));
    }
    private void navigate(int next){
        if(page==next)return;
        if(next==PAGE_SETTINGS)settingsReturnPage=page;
        if(page==PAGE_APPS){
            View focused=getCurrentFocus();
            if(focused instanceof EditText){
                android.view.inputmethod.InputMethodManager ime=getSystemService(android.view.inputmethod.InputMethodManager.class);
                if(ime!=null)ime.hideSoftInputFromWindow(focused.getWindowToken(),0);
                focused.clearFocus();
            }
        }
        page=next;render();
        if(page==PAGE_STATS)BatteryMonitorService.onStatisticsVisible();
    }
    private void heading(LinearLayout parent,String title,String subtitle){
        LinearLayout row=horizontal();
        TextView menu=text("☰",25,fg(),false);
        menu.setGravity(Gravity.CENTER);menu.setBackground(controlGlass(false,24));
        menu.setContentDescription("Меню");menu.setFocusable(true);pressMotion(menu);
        menu.setOnClickListener(v->showNavigation());
        LinearLayout.LayoutParams mp=new LinearLayout.LayoutParams(dp(48),dp(48));
        mp.setMargins(0,0,dp(12),0);row.addView(menu,mp);
        TextView label=text(title,28,fg(),true);
        label.setSingleLine(true);label.setAutoSizeTextTypeUniformWithConfiguration(12,28,1,android.util.TypedValue.COMPLEX_UNIT_SP);
        row.addView(label,new LinearLayout.LayoutParams(0,-2,1));
        header.addView(row,new LinearLayout.LayoutParams(-1,-2));gap(header,5);
        if(!subtitle.isEmpty())header.addView(text(subtitle,15,muted(),false));
        gap(header,page==PAGE_APPS?12:22);
    }
    private void hideNavigationKeyboard(){
        View focused=getCurrentFocus();
        if(focused instanceof EditText){
            android.view.inputmethod.InputMethodManager ime=getSystemService(android.view.inputmethod.InputMethodManager.class);
            if(ime!=null)ime.hideSoftInputFromWindow(focused.getWindowToken(),0);
            focused.clearFocus();
        }
    }
    private void cancelNavigationAnimation(){
        if(navigationAnimator!=null){
            navigationAnimator.removeAllListeners();navigationAnimator.removeAllUpdateListeners();
            navigationAnimator.cancel();navigationAnimator=null;
        }
        navigationAnimating=false;
    }
    private void prepareNavigation(){
        hideNavigationKeyboard();
        navigationPanel.setVisibility(View.VISIBLE);navigationScrim.setVisibility(View.VISIBLE);
        root.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        // Only soften the shared decorative backdrop, never the interactive content.
        if(Build.VERSION.SDK_INT>=31)
            navigationBackdrop.setRenderEffect(android.graphics.RenderEffect.createBlurEffect(dp(3),dp(3),android.graphics.Shader.TileMode.CLAMP));
    }
    private void setNavigationProgress(float value){
        navigationProgress=Math.max(0f,Math.min(1f,value));
        float shift=navigationWidth*navigationProgress;
        root.setTranslationX(shift);
        navigationPanel.setTranslationX(shift-navigationWidth-dp(24)*(1f-navigationProgress));
        navigationScrim.setTranslationX(shift);
        navigationScrim.setAlpha(.13f*navigationProgress);
        navigationPanel.setAlpha(Math.min(1f,navigationProgress*5f));
    }
    private void settleNavigation(boolean open,Runnable after){
        cancelNavigationAnimation();
        navigationOpen=open;navigationAnimating=true;
        if(open)prepareNavigation();
        float target=open?1f:0f;
        android.animation.ValueAnimator animator=android.animation.ValueAnimator.ofFloat(navigationProgress,target);
        navigationAnimator=animator;
        animator.setDuration(Math.max(100L,Math.round(300f*Math.abs(target-navigationProgress))));
        animator.setInterpolator(new DecelerateInterpolator(1.7f));
        animator.addUpdateListener(a->setNavigationProgress((Float)a.getAnimatedValue()));
        animator.addListener(new android.animation.AnimatorListenerAdapter(){
            @Override public void onAnimationEnd(android.animation.Animator a){
                if(navigationAnimator!=a)return;
                navigationAnimator=null;navigationAnimating=false;setNavigationProgress(target);
                if(!open){
                    navigationPanel.setVisibility(View.GONE);navigationScrim.setVisibility(View.GONE);
                    root.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_AUTO);
                    if(Build.VERSION.SDK_INT>=31)navigationBackdrop.setRenderEffect(null);
                }
                if(after!=null)after.run();
            }
        });
        animator.start();
    }
    private void showNavigation(){
        if(navigationHost==null||navigationOpen||navigationAnimating||drawerDragging)return;
        settleNavigation(true,null);
    }
    private void closeNavigation(Runnable after){
        if(!navigationOpen&&!navigationAnimating&&navigationProgress==0f){if(after!=null)after.run();return;}
        settleNavigation(false,after);
    }
    // Observe the activity's entire touch stream, including scrolling children. Only
    // claim a horizontal swipe after direction lock; cancel the original target once.
    private boolean horizontalControlAt(View view,float x,float y){
        if(view.getVisibility()!=View.VISIBLE)return false;
        android.graphics.Rect bounds=new android.graphics.Rect();
        if(!view.getGlobalVisibleRect(bounds)||!bounds.contains((int)x,(int)y))return false;
        if(view instanceof SeekBar||view instanceof Switch||view instanceof HorizontalScrollView||view instanceof EditText)return true;
        if(view instanceof android.view.ViewGroup){
            android.view.ViewGroup group=(android.view.ViewGroup)view;
            for(int i=group.getChildCount()-1;i>=0;i--)
                if(horizontalControlAt(group.getChildAt(i),x,y))return true;
        }
        return false;
    }
    private void resetDrawerGesture(){
        drawerTracking=false;drawerDragging=false;
        if(drawerVelocity!=null){drawerVelocity.recycle();drawerVelocity=null;}
    }
    @Override public boolean dispatchTouchEvent(android.view.MotionEvent event){
        final int action=event.getActionMasked();
        if(action==android.view.MotionEvent.ACTION_DOWN){
            resetDrawerGesture();
            if(navigationHost!=null&&!navigationAnimating&&!horizontalControlAt(navigationHost,event.getRawX(),event.getRawY())){
                drawerTracking=true;drawerDownX=event.getX();drawerDownY=event.getY();
                drawerOrigin=navigationProgress;
                drawerVelocity=android.view.VelocityTracker.obtain();drawerVelocity.addMovement(event);
            }
            return super.dispatchTouchEvent(event);
        }
        if(!drawerTracking&&!drawerDragging)return super.dispatchTouchEvent(event);
        if(drawerVelocity!=null)drawerVelocity.addMovement(event);
        if(action==android.view.MotionEvent.ACTION_POINTER_DOWN||action==android.view.MotionEvent.ACTION_CANCEL){
            boolean consumed=drawerDragging;
            boolean originalOpen=drawerOrigin>.5f;
            resetDrawerGesture();
            if(consumed){settleNavigation(originalOpen,null);return true;}
            return super.dispatchTouchEvent(event);
        }
        if(action==android.view.MotionEvent.ACTION_MOVE){
            float dx=event.getX()-drawerDownX,dy=event.getY()-drawerDownY;
            if(!drawerDragging){
                int slop=android.view.ViewConfiguration.get(this).getScaledTouchSlop();
                if(Math.abs(dy)>slop&&Math.abs(dy)>=Math.abs(dx)){resetDrawerGesture();return super.dispatchTouchEvent(event);}
                if(Math.abs(dx)>slop&&Math.abs(dx)>1.35f*Math.abs(dy)){
                    boolean correctDirection=drawerOrigin>.5f?dx<0:dx>0;
                    if(!correctDirection){resetDrawerGesture();return super.dispatchTouchEvent(event);}
                    android.view.MotionEvent cancel=android.view.MotionEvent.obtain(event);
                    cancel.setAction(android.view.MotionEvent.ACTION_CANCEL);
                    super.dispatchTouchEvent(cancel);cancel.recycle();
                    drawerDragging=true;prepareNavigation();
                    drawerDownX+=Math.signum(dx)*slop;
                }
            }
            if(drawerDragging){
                setNavigationProgress(drawerOrigin+(event.getX()-drawerDownX)/Math.max(1,navigationWidth));
                return true;
            }
        }
        if(action==android.view.MotionEvent.ACTION_UP){
            if(drawerDragging){
                float velocity=0f;
                if(drawerVelocity!=null){drawerVelocity.computeCurrentVelocity(1000);velocity=drawerVelocity.getXVelocity();}
                boolean open=Math.abs(velocity)>dp(550)?velocity>0:navigationProgress>=.5f;
                resetDrawerGesture();settleNavigation(open,null);return true;
            }
            resetDrawerGesture();
        }
        return super.dispatchTouchEvent(event);
    }
    private TextView navigationItem(String name,int destination){
        boolean selected=page==destination;
        TextView item=text(name,16,selected?accent():fg(),selected);
        item.setGravity(Gravity.CENTER_VERTICAL|Gravity.START);
        item.setPadding(dp(13),0,dp(8),0);
        item.setMinHeight(dp(48));item.setSingleLine(true);
        item.setAutoSizeTextTypeUniformWithConfiguration(11,16,1,android.util.TypedValue.COMPLEX_UNIT_SP);
        item.setSelected(selected);item.setFocusable(true);
        // Elliptical glow fades to zero on all sides, with no rectangular fill.
        android.graphics.drawable.Drawable highlight=selected?new android.graphics.drawable.Drawable(){
            final android.graphics.Paint paint=new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
            @Override public void draw(android.graphics.Canvas canvas){
                android.graphics.Rect b=getBounds();if(b.isEmpty())return;
                float rx=b.width()*.5f,ry=b.height()*.5f;
                paint.setShader(new android.graphics.RadialGradient(0,0,1f,
                    new int[]{color(dark?"#50C96C9D":"#44B76B9C"),color(dark?"#28A75BB5":"#24B76B9C"),Color.TRANSPARENT},
                    new float[]{0f,.55f,1f},android.graphics.Shader.TileMode.CLAMP));
                canvas.save();canvas.translate(b.exactCenterX(),b.exactCenterY());canvas.scale(rx,ry);
                canvas.drawCircle(0,0,1f,paint);canvas.restore();
            }
            @Override public void setAlpha(int a){paint.setAlpha(a);}
            @Override public void setColorFilter(android.graphics.ColorFilter f){paint.setColorFilter(f);}
            @Override public int getOpacity(){return android.graphics.PixelFormat.TRANSLUCENT;}
        }:new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT);
        item.setBackground(new android.graphics.drawable.RippleDrawable(
            ColorStateList.valueOf(color(dark?"#15FFFFFF":"#12000000")),highlight,null));
        item.setOnClickListener(v->{if(!navigationAnimating&&!drawerDragging)closeNavigation(()->navigate(destination));});
        return item;
    }
    private void attachNavigation(){
        navigationOpen=false;navigationAnimating=false;navigationProgress=0f;
        navigationHost=new FrameLayout(this);navigationHost.setBackgroundColor(bg());navigationHost.setClipChildren(true);
        int width=getResources().getDisplayMetrics().widthPixels;
        navigationWidth=Math.min(dp(220),Math.max(dp(148),Math.round(width*.59f)));
        navigationWidth=Math.min(navigationWidth,Math.max(1,width-dp(56)));
        // A single stationary background is shared by the drawer and shifted page.
        navigationBackdrop=new View(this);navigationBackdrop.setBackground(waves);
        navigationHost.addView(navigationBackdrop,new FrameLayout.LayoutParams(-1,-1));
        waves.setRunning(resumed);
        navigationHost.addView(root,new FrameLayout.LayoutParams(-1,-1));
        navigationScrim=new View(this);
        navigationScrim.setBackground(new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
            new int[]{Color.TRANSPARENT,Color.BLACK,Color.BLACK,Color.BLACK}));
        navigationHost.addView(navigationScrim,new FrameLayout.LayoutParams(-1,-1));
        navigationScrim.setVisibility(View.GONE);navigationScrim.setOnClickListener(v->closeNavigation(null));
        navigationPanel=vertical();
        // Both regions use the same uninterrupted stationary background.
        navigationPanel.setBackgroundColor(Color.TRANSPARENT);
        navigationPanel.setPadding(dp(12)+insetLeft,dp(14)+insetTop,dp(30),dp(12)+insetBottom);
        ScrollView navScroll=new ScrollView(this);navScroll.setFillViewport(true);navScroll.setVerticalScrollBarEnabled(false);
        LinearLayout items=vertical();navScroll.addView(items,new ScrollView.LayoutParams(-1,-2));
        navigationPanel.addView(navScroll,new LinearLayout.LayoutParams(-1,-1));
        TextView title=text("SCM",26,fg(),true);title.setPadding(dp(12),0,0,0);
        items.addView(title,new LinearLayout.LayoutParams(-1,-2));gap(items,15);
        String[] names={"Ярлыки","Батарея","Приложения","Автоматизации"};
        int[] pages={PAGE_SHORTCUTS,PAGE_STATS,PAGE_APPS,PAGE_AUTOMATIONS};
        for(int i=0;i<pages.length;i++)
            items.addView(navigationItem(names[i],pages[i]),new LinearLayout.LayoutParams(-1,dp(48)));
        // The weighted spacer keeps Settings against the safe bottom edge; compact
        // landscape windows can scroll the complete menu instead of clipping it.
        items.addView(new View(this),new LinearLayout.LayoutParams(1,0,1f));
        gap(items,12);
        items.addView(navigationItem("Настройки",PAGE_SETTINGS),new LinearLayout.LayoutParams(-1,dp(48)));
        navigationHost.addView(navigationPanel,new FrameLayout.LayoutParams(navigationWidth+dp(24),-1,Gravity.LEFT));
        navigationPanel.setVisibility(View.GONE);setNavigationProgress(0f);
        navigationHost.setOnApplyWindowInsetsListener((v,insets)->{
            applyDrawerInsets(insets);return insets;
        });
        setContentView(navigationHost);
    }
    private void applyDrawerInsets(WindowInsets insets){
        if(navigationPanel==null)return;
        int left,top,bottom;
        if(Build.VERSION.SDK_INT>=30){
            android.graphics.Insets safe=insets.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());
            left=safe.left;top=safe.top;bottom=safe.bottom;
        }else{left=insets.getSystemWindowInsetLeft();top=insets.getSystemWindowInsetTop();bottom=insets.getSystemWindowInsetBottom();}
        navigationPanel.setPadding(dp(12)+left,dp(14)+top,dp(30),dp(12)+bottom);
    }
    private void automationPage(){
        heading(body,"Автоматизации","");
        addButton(body,"+ Добавить действие",true,()->editAutomation(null));gap(body,16);
        java.util.List<AutomationRules.Rule> rules=AutomationRules.load(this);
        for(AutomationRules.Rule rule:rules){
            LinearLayout c=card(body),row=horizontal(),labels=vertical();
            int h=Math.round(132*Math.max(1f,getResources().getConfiguration().fontScale));
            c.setLayoutParams(new LinearLayout.LayoutParams(-1,dp(h)));c.setGravity(Gravity.CENTER_VERTICAL);pad(c,14);
            TextView title=automationLine(rule.name.isEmpty()?AutomationRules.TRIGGERS[rule.trigger]:rule.name,18,fg(),true);
            labels.addView(title);gap(labels,3);
            labels.addView(automationLine("При: "+AutomationRules.TRIGGERS[rule.trigger],14,muted(),false));
            AutomationRules.Step first=rule.steps.get(0);
            String summary=first.label()+(rule.steps.size()>1?"  +"+(rule.steps.size()-1):"");
            if(rule.condition!=0)summary+=" · "+AutomationRules.CONDITIONS[rule.condition];
            gap(labels,3);labels.addView(automationLine("› "+summary,14,fg(),false));
            String status=AutomationRules.status(this,rule.id);
            gap(labels,3);labels.addView(automationLine(!rule.enabled?"Выключено":status.isEmpty()?"Ожидание события":status,12,muted(),false));
            row.addView(labels,new LinearLayout.LayoutParams(0,-2,1));
            Switch enabled=new Switch(this);enabled.setChecked(rule.enabled);
            enabled.setContentDescription("Включить "+rule.name);enabled.setThumbTintList(ColorStateList.valueOf(Color.WHITE));
            enabled.setTrackTintList(ColorStateList.valueOf(rule.enabled?accent():muted()));
            enabled.setOnCheckedChangeListener((v,on)->{AutomationRules.put(this,rule.enabled(on));AutomationService.sync(this);render();});
            row.addView(enabled);c.addView(row);c.setClickable(true);c.setFocusable(true);pressMotion(c);
            c.setOnClickListener(v->editAutomation(rule));
        }
        if(rules.isEmpty()){
            LinearLayout empty=card(body);empty.addView(text("Нет автоматизаций",19,fg(),true));
            addButton(empty,"VPN при отключении Wi-Fi",false,()->chooseVpnStep(0,null,on->chooseVpnStep(1,null,off->{
                AutomationRules.put(this,new AutomationRules.Rule(java.util.UUID.randomUUID().toString(),"VPN вне Wi-Fi",1,0,true,java.util.Collections.singletonList(on)));
                AutomationRules.put(this,new AutomationRules.Rule(java.util.UUID.randomUUID().toString(),"VPN при Wi-Fi",0,0,true,java.util.Collections.singletonList(off)));
                AutomationService.sync(this);render();
            })));
        }
        if(AutomationRules.active(this)&&!RateController.ready()){
            LinearLayout access=card(body);access.addView(text("Для системных действий нужен Shizuku",16,fg(),true));
            addButton(access,"Подключить",false,this::requestShizuku);
        }
    }
    private TextView automationLine(String label,int size,int color,boolean bold){
        TextView t=text(label,size,color,bold);t.setSingleLine(true);t.setEllipsize(android.text.TextUtils.TruncateAt.END);return t;
    }
    private final class AutomationChoice extends TextView{
        final String[] entries;int selected;
        AutomationChoice(String[] values,int index){
            super(MainActivity.this);entries=values;selected=index;
            setTextSize(15);setTextColor(fg());setGravity(Gravity.CENTER_VERTICAL);
            setPadding(dp(14),0,dp(14),0);setBackground(controlGlass(false,18));setSingleLine(true);
            setEllipsize(android.text.TextUtils.TruncateAt.END);refresh();setFocusable(true);pressMotion(this);
            setOnClickListener(v->chooseGlass("Выберите вариант",entries,selected,i->{selected=i;refresh();}));
        }
        void refresh(){setText(entries[selected]+"  ▾");}
        int getSelectedItemPosition(){return selected;}
    }
    private void showAutomationDialog(android.app.Dialog dialog,LinearLayout panel){
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        ScrollView scroll=new ScrollView(this);scroll.setVerticalScrollBarEnabled(false);
        panel.setBackground(controlGlass(false,26));pad(panel,18);scroll.addView(panel);
        dialog.setContentView(scroll);
        Window w=dialog.getWindow();
        if(w!=null){w.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
            w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);w.setDimAmount(.28f);
            w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
            if(Build.VERSION.SDK_INT>=31){w.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND);
                WindowManager.LayoutParams lp=w.getAttributes();lp.setBlurBehindRadius(dp(18));w.setAttributes(lp);}
        }
        showAnimatedDialog(dialog);
        if(w!=null){int width=Math.min(dp(420),getResources().getDisplayMetrics().widthPixels-dp(24));
            panel.measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(0,View.MeasureSpec.UNSPECIFIED));
            w.setLayout(width,Math.min(panel.getMeasuredHeight(),dp(Math.max(180,getResources().getConfiguration().screenHeightDp-48))));}
    }
    private void chooseGlass(String title,String[] entries,int selected,java.util.function.IntConsumer done){
        android.app.Dialog dialog=new android.app.Dialog(this);LinearLayout panel=vertical();
        panel.addView(text(title,21,fg(),true));gap(panel,8);
        for(int i=0;i<entries.length;i++){
            int index=i;TextView option=text(entries[i],15,i==selected?accent():fg(),i==selected);
            option.setGravity(Gravity.CENTER_VERTICAL);option.setMinHeight(dp(48));pad(option,10);
            if(i==selected)option.setBackground(glass(true,18));
            else option.setBackground(new android.graphics.drawable.RippleDrawable(ColorStateList.valueOf(color(dark?"#20FFFFFF":"#19000000")),null,rounded(Color.WHITE,18)));
            option.setFocusable(true);option.setOnClickListener(v->{dialog.dismiss();done.accept(index);});panel.addView(option,new LinearLayout.LayoutParams(-1,-2));
        }
        addButton(panel,"Отмена",false,dialog::dismiss);showAutomationDialog(dialog,panel);
    }
    private void chooseVpnStep(int type,AutomationRules.Step previous,java.util.function.Consumer<AutomationRules.Step> done){
        PackageManager pm=getPackageManager();
        java.util.TreeMap<String,String> clients=new java.util.TreeMap<>();
        for(android.content.pm.ResolveInfo info:pm.queryIntentServices(new Intent(android.net.VpnService.SERVICE_INTERFACE),0)){
            if(info.serviceInfo!=null){String pkg=info.serviceInfo.packageName;
                clients.put(pkg,info.serviceInfo.applicationInfo.loadLabel(pm).toString());}
        }
        if(clients.isEmpty()){toast("Установленные VPN-клиенты не найдены");return;}
        java.util.ArrayList<String> pkgs=new java.util.ArrayList<>(clients.keySet());
        pkgs.sort((a,b)->clients.get(a).compareToIgnoreCase(clients.get(b)));
        String[] names=new String[pkgs.size()];for(int i=0;i<names.length;i++)names[i]=clients.get(pkgs.get(i));
        chooseGlass("VPN-клиент",names,-1,index->{
            String pkg=pkgs.get(index);
            if(pkg.equals("com.happproxy")){
                chooseGlass("Способ управления",new String[]{"Встроенная команда Happ","Выбрать Activity"},-1,mode->{
                    if(mode==0)done.accept(new AutomationRules.Step(type,""));
                    else chooseVpnActivity(type,pkg,previous,done);
                });
            }else chooseVpnActivity(type,pkg,previous,done);
        });
    }
    private void chooseVpnActivity(int type,String pkg,AutomationRules.Step previous,java.util.function.Consumer<AutomationRules.Step> done){
        java.util.ArrayList<String> components=new java.util.ArrayList<>();
        try{
            android.content.pm.PackageInfo info=getPackageManager().getPackageInfo(pkg,PackageManager.GET_ACTIVITIES);
            if(info.activities!=null)for(android.content.pm.ActivityInfo a:info.activities)
                if(a.exported&&a.enabled)components.add(new android.content.ComponentName(pkg,a.name).flattenToString());
        }catch(PackageManager.NameNotFoundException e){toast("VPN-клиент недоступен");return;}
        java.util.Collections.sort(components);
        if(components.isEmpty()){toast("Нет доступных Activity для управления VPN");return;}
        String[] names=new String[components.size()];
        for(int i=0;i<names.length;i++)names[i]=components.get(i).substring(pkg.length()+1);
        chooseGlass(type==0?"Activity для включения":"Activity для выключения",names,-1,index->{
            String component=components.get(index);android.app.Dialog dialog=new android.app.Dialog(this);LinearLayout panel=vertical();
            panel.addView(text("Параметры Activity",21,fg(),true));gap(panel,8);
            panel.addView(text("Выберите команду клиента. Обычная Activity может только открыть приложение.",13,muted(),false));
            EditText action=new EditText(this),uri=new EditText(this);
            for(EditText field:new EditText[]{action,uri}){field.setSingleLine(true);field.setTextColor(fg());field.setHintTextColor(muted());field.setBackground(controlGlass(false,16));pad(field,12);gap(panel,8);panel.addView(field,new LinearLayout.LayoutParams(-1,-2));}
            action.setHint("Intent action");action.setText(Intent.ACTION_VIEW);uri.setHint("URI (необязательно)");
            if(previous!=null&&previous.type==type){String[] old=previous.value.split("\\|",3);if(old.length==3&&old[0].equals(component)){action.setText(old[1]);uri.setText(old[2]);}}
            addButton(panel,"Сохранить",true,()->{
                String a=action.getText().toString().trim(),u=uri.getText().toString().trim();
                if(!a.matches("[A-Za-z0-9_.$-]+")||!u.isEmpty()&&(!u.matches("[A-Za-z][A-Za-z0-9+.-]*:.*")||u.startsWith("file:")||u.startsWith("intent:"))||u.length()>4096){toast("Некорректная команда");return;}
                done.accept(new AutomationRules.Step(type,component+"|"+a+"|"+u));dialog.dismiss();
            });addButton(panel,"Отмена",false,dialog::dismiss);showAutomationDialog(dialog,panel);
        });
    }
    private void editAutomation(AutomationRules.Rule original){
        android.app.Dialog dialog=new android.app.Dialog(this);LinearLayout panel=vertical();
        panel.addView(text(original==null?"Новое правило":"Изменить правило",23,fg(),true));gap(panel,12);
        EditText name=new EditText(this);name.setSingleLine(true);name.setHint("Название");name.setTextColor(fg());name.setHintTextColor(muted());
        if(original!=null)name.setText(original.name);panel.addView(name,new LinearLayout.LayoutParams(-1,-2));gap(panel,14);
        panel.addView(text("Когда",16,accent(),true));
        AutomationChoice trigger=new AutomationChoice(AutomationRules.TRIGGERS,original==null?1:original.trigger);
        panel.addView(trigger,new LinearLayout.LayoutParams(-1,dp(52)));gap(panel,12);
        panel.addView(text("Выполнить",16,accent(),true));gap(panel,8);
        java.util.ArrayList<AutomationRules.Step> steps=new java.util.ArrayList<>();
        if(original!=null)steps.addAll(original.steps);
        LinearLayout items=vertical();panel.addView(items);
        rebuildAutomationSteps(items,steps);
        addButton(panel,"+ Действие",false,()->chooseAutomationStep(null,s->{steps.add(s);rebuildAutomationSteps(items,steps);}));
        gap(panel,16);panel.addView(text("Только если",16,accent(),true));
        AutomationChoice condition=new AutomationChoice(AutomationRules.CONDITIONS,original==null?0:original.condition);
        panel.addView(condition,new LinearLayout.LayoutParams(-1,dp(52)));
        addButton(panel,"Сохранить",true,()->{
            if(steps.isEmpty()){toast("Добавьте хотя бы одно действие");return;}
            int event=trigger.getSelectedItemPosition();
            for(AutomationRules.Step s:steps)if((event==0&&s.type==3)||(event==1&&s.type==2)){
                toast("Это действие может создать цикл Wi-Fi. Выберите другое событие.");return;
            }
            String title=name.getText().toString().trim();if(title.isEmpty())title=AutomationRules.TRIGGERS[event];
            AutomationRules.put(this,new AutomationRules.Rule(original==null?java.util.UUID.randomUUID().toString():original.id,title,event,
                condition.getSelectedItemPosition(),original==null||original.enabled,steps));
            dialog.dismiss();AutomationService.sync(this);render();
        });
        if(original!=null)addButton(panel,"Удалить правило",false,()->{AutomationRules.remove(this,original.id);dialog.dismiss();AutomationService.sync(this);render();});
        addButton(panel,"Отмена",false,dialog::dismiss);
        showAutomationDialog(dialog,panel);
    }
    private void rebuildAutomationSteps(LinearLayout items,java.util.ArrayList<AutomationRules.Step> steps){
        items.removeAllViews();
        for(int i=0;i<steps.size();i++){
            int index=i;LinearLayout row=horizontal();row.setBackground(glass(false,18));pad(row,8);
            TextView label=text((i+1)+". "+steps.get(i).label(),14,fg(),false);
            row.addView(label,new LinearLayout.LayoutParams(0,-2,1));
            label.setOnClickListener(v->chooseAutomationStep(steps.get(index),s->{steps.set(index,s);rebuildAutomationSteps(items,steps);}));
            if(i>0){TextView up=text("↑",20,fg(),true);up.setGravity(Gravity.CENTER);up.setContentDescription("Переместить выше");row.addView(up,new LinearLayout.LayoutParams(dp(40),dp(42)));up.setOnClickListener(v->{java.util.Collections.swap(steps,index,index-1);rebuildAutomationSteps(items,steps);});}
            TextView remove=text("×",24,fg(),true);remove.setGravity(Gravity.CENTER);remove.setContentDescription("Удалить действие");
            row.addView(remove,new LinearLayout.LayoutParams(dp(42),dp(42)));remove.setOnClickListener(v->{steps.remove(index);rebuildAutomationSteps(items,steps);});
            items.addView(row,new LinearLayout.LayoutParams(-1,-2));gap(items,6);
        }
    }
    private void chooseAutomationStep(AutomationRules.Step previous,java.util.function.Consumer<AutomationRules.Step> done){
        chooseGlass("Выберите действие",AutomationRules.ACTIONS,previous==null?-1:previous.type,type->{
            if(type<=1){chooseVpnStep(type,previous,done);return;}
            String prior=previous!=null&&previous.type==type?previous.value:"";
            if(type==6){
                Intent launcher=new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
                java.util.List<android.content.pm.ResolveInfo> apps=getPackageManager().queryIntentActivities(launcher,0);
                apps.sort((a,b)->a.loadLabel(getPackageManager()).toString().compareToIgnoreCase(b.loadLabel(getPackageManager()).toString()));
                String[] labels=new String[apps.size()];for(int i=0;i<labels.length;i++)labels[i]=apps.get(i).loadLabel(getPackageManager()).toString();
                chooseGlass("Приложение",labels,-1,index->{
                    android.content.pm.ActivityInfo a=apps.get(index).activityInfo;
                    done.accept(new AutomationRules.Step(type,new android.content.ComponentName(a.packageName,a.name).flattenToString()));
                });return;
            }
            if(type==4||type==5||type==7||type==8){
                EditText value=new EditText(this);value.setSingleLine(true);value.setText(prior);
                value.setHint(type==4||type==5?"0–100":type==7?"https://… или app://…":"Текст уведомления");
                if(type==4||type==5)value.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
                android.app.Dialog input=new android.app.Dialog(this);LinearLayout panel=vertical();
                panel.addView(text(AutomationRules.ACTIONS[type],21,fg(),true));gap(panel,8);
                value.setTextColor(fg());value.setHintTextColor(muted());value.setBackground(controlGlass(false,16));pad(value,12);panel.addView(value);
                addButton(panel,"Добавить",true,()->{
                    String val=value.getText().toString().trim();
                    if(type==4||type==5){try{int n=Integer.parseInt(val);if(n<0||n>100)throw new NumberFormatException();}catch(NumberFormatException e){value.setError("От 0 до 100");return;}}
                    else if(val.isEmpty()||type==7&&(!val.matches("[A-Za-z][A-Za-z0-9+.-]*:.*")||val.startsWith("intent:")||val.startsWith("file:"))){value.setError("Укажите допустимое значение");return;}
                    done.accept(new AutomationRules.Step(type,val));input.dismiss();
                });addButton(panel,"Отмена",false,input::dismiss);showAutomationDialog(input,panel);return;
            }
            done.accept(new AutomationRules.Step(type,""));
        });
    }
    private void configureWindow(){
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE|WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
        WindowManager.LayoutParams attributes=getWindow().getAttributes();
        attributes.layoutInDisplayCutoutMode=WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        getWindow().setAttributes(attributes);
        if(Build.VERSION.SDK_INT>=30){
            getWindow().setDecorFitsSystemWindows(false);
        }else{
            int flags=View.SYSTEM_UI_FLAG_LAYOUT_STABLE|View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN|View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION;
            if(!dark)flags|=View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR|View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
            getWindow().getDecorView().setSystemUiVisibility(flags);
        }
    }
    private void applySafeInsets(WindowInsets insets,LinearLayout title,LinearLayout footer){
        if(Build.VERSION.SDK_INT>=30){
            android.graphics.Insets safe=insets.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());
            insetLeft=safe.left;insetTop=safe.top;insetRight=safe.right;insetBottom=safe.bottom;
            keyboardBottom=insets.getInsets(WindowInsets.Type.ime()).bottom;
        }else{
            insetLeft=insets.getSystemWindowInsetLeft();insetTop=insets.getSystemWindowInsetTop();
            insetRight=insets.getSystemWindowInsetRight();insetBottom=insets.getSystemWindowInsetBottom();
            keyboardBottom=0;
            android.view.DisplayCutout cutout=insets.getDisplayCutout();
            if(cutout!=null){
                insetLeft=Math.max(insetLeft,cutout.getSafeInsetLeft());
                insetTop=Math.max(insetTop,cutout.getSafeInsetTop());
                insetRight=Math.max(insetRight,cutout.getSafeInsetRight());
                insetBottom=Math.max(insetBottom,cutout.getSafeInsetBottom());
            }
        }
        applyOverlayPadding(title,footer);
    }
    private void applyOverlayPadding(LinearLayout title,LinearLayout footer){
        title.setPadding(dp(20)+insetLeft,dp(23)+insetTop,dp(20)+insetRight,0);
        footer.setPadding(0,0,0,Math.max(insetBottom,keyboardBottom));
    }
    private void render(){
        if(isFinishing()||isDestroyed()) return;
        final boolean pageChanged=renderedPage!=page;
        rememberAppsPosition();
        if(batteryPageScroll!=null)batteryPageScroll.removeCallbacks(batteryPageRefresh);
        appsList=null;batteryPageItems=null;batteryPageStatus=null;batteryPageSwitch=null;batteryPageScroll=null;
        renderedPage=page;
        cancelNavigationAnimation();resetDrawerGesture();
        if(navigationBackdrop!=null)navigationBackdrop.setBackground(null);
        if(root!=null){root.animate().cancel();root.setBackground(null);}
        root=vertical();if(waves==null) waves=new WaveBackground(dark,getResources().getDisplayMetrics().density);
        getWindow().setStatusBarColor(Color.TRANSPARENT);getWindow().setNavigationBarColor(Color.TRANSPARENT);
        if(Build.VERSION.SDK_INT>=29){getWindow().setStatusBarContrastEnforced(false);getWindow().setNavigationBarContrastEnforced(false);}

        // The entire window is the scroll viewport. Only interactive overlays receive safe insets.
        root.setClipToPadding(false);
        root.setClipChildren(false);
        if(page==PAGE_APPS)root.setFocusableInTouchMode(true);
        header=vertical();
        header.setBackground(overlayShade(true));
        final LinearLayout overlayHeader=header;
        final LinearLayout overlayFooter=vertical();
        overlayFooter.setBackground(null);
        overlayFooter.setClipChildren(false);
        overlayFooter.setClipToPadding(false);
        applyOverlayPadding(overlayHeader,overlayFooter);
        root.setOnApplyWindowInsetsListener((v,insets)->{
            applySafeInsets(insets,overlayHeader,overlayFooter);
            return insets;
        });
        final android.view.ViewGroup scroll;
        body=vertical();body.setPadding(dp(20),0,dp(20),dp(20));
        final LinearLayout scrollBody=body;
        if(page==PAGE_APPS){
            appsList=new AppsListView();
            appsList.setDivider(null);appsList.setDividerHeight(0);
            appsList.setCacheColorHint(Color.TRANSPARENT);
            appsList.setSelector(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
            appsList.setVerticalScrollBarEnabled(false);
            scroll=appsList;
        }else{
            ElasticScrollView content=new ElasticScrollView(this);content.addView(body);scroll=content;
            if(page==PAGE_STATS)batteryPageScroll=content;
        }
        scroll.setClipToPadding(false);scroll.setClipChildren(true);
        FrameLayout stage=new FrameLayout(this){
            @Override protected void onMeasure(int widthSpec,int heightSpec){
                // The ScrollView's entire height is the visible viewport. Reserve the
                // overlays INSIDE its scrolling child so the real scroll range includes
                // the trailing space, even with clipToPadding disabled. Keep ListView's
                // native padding for its recycled rows and position restoration.
                int exactWidth=View.MeasureSpec.makeMeasureSpec(View.MeasureSpec.getSize(widthSpec),View.MeasureSpec.EXACTLY);
                int freeHeight=View.MeasureSpec.makeMeasureSpec(0,View.MeasureSpec.UNSPECIFIED);
                overlayHeader.measure(exactWidth,freeHeight);
                overlayFooter.measure(exactWidth,freeHeight);
                int top=overlayHeader.getMeasuredHeight();
                boolean list=scroll instanceof ListView;
                int left=(list?dp(20):0)+insetLeft,right=(list?dp(20):0)+insetRight;
                int bottom=overlayFooter.getMeasuredHeight();
                int scrollTop=list?top:0,scrollBottom=list?bottom+dp(8):0;
                if(scroll.getPaddingTop()!=scrollTop||scroll.getPaddingBottom()!=scrollBottom||
                    scroll.getPaddingLeft()!=left||scroll.getPaddingRight()!=right)
                    scroll.setPadding(left,scrollTop,right,scrollBottom);
                if(!list){
                    int contentBottom=bottom+dp(20);
                    if(scrollBody.getPaddingTop()!=top||scrollBody.getPaddingBottom()!=contentBottom)
                        scrollBody.setPadding(dp(20),top,dp(20),contentBottom);
                }
                super.onMeasure(widthSpec,heightSpec);
            }
        };
        stage.setClipChildren(false);
        stage.setClipToPadding(false);
        stage.addView(scroll,new FrameLayout.LayoutParams(-1,-1));
        stage.addView(overlayHeader,new FrameLayout.LayoutParams(-1,-2,Gravity.TOP));
        stage.addView(overlayFooter,new FrameLayout.LayoutParams(-1,-2,Gravity.BOTTOM));
        root.addView(stage,new LinearLayout.LayoutParams(-1,0,1));
        if(page==PAGE_SETTINGS){settings();settingsFooter(body);}
        else if(page==PAGE_SHORTCUTS)home();
        else if(page==PAGE_STATS)batteryPage();
        else if(page==PAGE_APPS)applications();
        else if(page==PAGE_AUTOMATIONS)automationPage();
        attachNavigation();
        if(page==PAGE_APPS)root.requestFocus();
        if(pageChanged){enterMotion(scroll,6,300);enterMotion(header,3,260);}
        if(pageChanged&&page==PAGE_APPS)refreshApps();
        final LinearLayout attachedRoot=root;
        attachedRoot.post(()->{
            if(isDestroyed()||isFinishing()||root!=attachedRoot||!attachedRoot.isAttachedToWindow())return;
            WindowInsets initial=attachedRoot.getRootWindowInsets();
            if(initial!=null){applySafeInsets(initial,overlayHeader,overlayFooter);applyDrawerInsets(initial);}
            if(Build.VERSION.SDK_INT>=30){
                WindowInsetsController controller=attachedRoot.getWindowInsetsController();
                if(controller!=null){
                    int mask=WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS|WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
                    controller.setSystemBarsAppearance(dark?0:mask,mask);
                }
            }
            attachedRoot.requestApplyInsets();
        });
    }
    // ListView's selection offset is relative to its measured list padding, not the
    // raw window origin. Defer restoration until the header/footer have been measured.
    private final class AppsListView extends ListView {
        private boolean restorePending;
        private final ElasticMotion elastic;
        private android.view.VelocityTracker velocityTracker;
        private int releasedVelocity;
        private float drawOffset;
        private boolean touchScrolling;
        AppsListView(){
            super(MainActivity.this);
            elastic=new ElasticMotion(this,value->{drawOffset=value;invalidate();},this::moveInertia);
            setOverScrollMode(View.OVER_SCROLL_NEVER);
            setOnScrollListener(new AbsListView.OnScrollListener(){
                @Override public void onScrollStateChanged(AbsListView view,int state){touchScrolling=state==SCROLL_STATE_TOUCH_SCROLL;}
                @Override public void onScroll(AbsListView view,int first,int visible,int total){}
            });
        }
        // scrollListBy retains ListView recycling. Compare a common child to get
        // the actual movement in the last frame, including a partially consumed step.
        private int moveInertia(int pixels){
            int count=getChildCount();if(count==0)return 0;
            int first=getFirstVisiblePosition();
            int[] tops=new int[count];
            for(int i=0;i<count;i++)tops[i]=getChildAt(i).getTop();
            scrollListBy(pixels);
            int after=getFirstVisiblePosition(),common=Math.max(first,after);
            if(common<first+count&&common<after+getChildCount())
                return tops[common-first]-getChildAt(common-after).getTop();
            return canScrollVertically(pixels>0?1:-1)?pixels:0;
        }
        @Override public boolean dispatchTouchEvent(android.view.MotionEvent event){
            int action=event.getActionMasked();
            if(action==android.view.MotionEvent.ACTION_DOWN){
                recycleVelocity();velocityTracker=android.view.VelocityTracker.obtain();
                releasedVelocity=0;touchScrolling=false;
            }
            if(velocityTracker!=null){
                velocityTracker.addMovement(event);
                if(action==android.view.MotionEvent.ACTION_UP){
                    velocityTracker.computeCurrentVelocity(1000,
                        android.view.ViewConfiguration.get(getContext()).getScaledMaximumFlingVelocity());
                    releasedVelocity=(int)-velocityTracker.getYVelocity();
                }else if(action==android.view.MotionEvent.ACTION_POINTER_DOWN||action==android.view.MotionEvent.ACTION_POINTER_UP){
                    recycleVelocity();releasedVelocity=0;
                }
            }
            boolean handled=elastic.dispatch(event,this::dispatchNative);
            if(action==android.view.MotionEvent.ACTION_UP||action==android.view.MotionEvent.ACTION_CANCEL)recycleVelocity();
            return handled;
        }
        private boolean dispatchNative(android.view.MotionEvent event){
            if(event.getActionMasked()==android.view.MotionEvent.ACTION_UP&&touchScrolling&&velocityTracker!=null&&
                Math.abs((long)releasedVelocity)>=android.view.ViewConfiguration.get(getContext()).getScaledMinimumFlingVelocity()){
                // End the native drag without launching a second native fling.
                android.view.MotionEvent cancel=android.view.MotionEvent.obtain(event);
                cancel.setAction(android.view.MotionEvent.ACTION_CANCEL);
                super.dispatchTouchEvent(cancel);cancel.recycle();touchScrolling=false;
                elastic.fling(releasedVelocity);return true;
            }
            return super.dispatchTouchEvent(event);
        }
        private void recycleVelocity(){
            if(velocityTracker!=null){velocityTracker.recycle();velocityTracker=null;}
        }
        @Override public void fling(int velocityY){
            if(elastic==null){super.fling(velocityY);return;}
            elastic.fling(velocityY);
        }
        @Override protected void dispatchDraw(android.graphics.Canvas canvas){
            if(drawOffset==0){super.dispatchDraw(canvas);return;}
            int save=canvas.save();canvas.translate(0,drawOffset);
            super.dispatchDraw(canvas);canvas.restoreToCount(save);
        }
        @Override protected void onDetachedFromWindow(){
            recycleVelocity();if(elastic!=null)elastic.reset();super.onDetachedFromWindow();
        }
        void restorePosition(){restorePending=true;requestLayout();}
        @Override protected void onMeasure(int widthSpec,int heightSpec){
            super.onMeasure(widthSpec,heightSpec);
            if(restorePending&&getAdapter()!=null&&!visibleApps.isEmpty()){
                setSelectionFromTop(Math.min(appsPosition,getCount()-1),appsOffset);
            }
        }
        @Override protected void onLayout(boolean changed,int left,int top,int right,int bottom){
            super.onLayout(changed,left,top,right,bottom);
            if(!visibleApps.isEmpty())restorePending=false;
        }
    }
    private void rememberAppsPosition(){
        if(appsList!=null&&!appsList.restorePending&&!appsList.isLayoutRequested()&&
            !visibleApps.isEmpty()&&appsList.getChildCount()>0){
            appsPosition=appsList.getFirstVisiblePosition();
            appsOffset=appsList.getChildAt(0).getTop()-appsList.getListPaddingTop();
        }
    }
    private void filterApps(){
        java.util.ArrayList<AppAccess.Entry> filtered=new java.util.ArrayList<>();
        inactiveAppsCount=0;
        String query=AppSearch.normalize(appsQuery);
        for(AppAccess.Entry app:apps){
            if(!AppSearch.matchesNormalized(query,app.label,app.pkg))continue;
            if(app.inactive())inactiveAppsCount++;
            filtered.add(app);
        }
        visibleApps=filtered;
    }
    private void applications(){
        heading(body,"SCM","Приложения");
        addAppsSearch();
        appsList.setAdapter(new AppsAdapter());
        appsList.setOnItemClickListener((parent,view,position,id)->{
            Object item=parent.getItemAtPosition(position);
            if(item instanceof AppAccess.Entry&&!appsLoading&&!appActionBusy)showAppActions((AppAccess.Entry)item);
        });
        restoreAppsPosition();
    }
    private void addAppsSearch(){
        LinearLayout search=horizontal();
        search.setBackground(controlGlass(false,24));
        search.setPadding(dp(14),0,dp(5),0);
        TextView icon=text("⌕",24,muted(),false);
        icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        search.addView(icon,new LinearLayout.LayoutParams(dp(28),-2));
        EditText field=new EditText(this);
        field.setTextSize(15);field.setTextColor(fg());field.setHintTextColor(muted());
        field.setHint("Поиск приложений");field.setSingleLine(true);field.setBackground(null);
        field.setPadding(dp(4),dp(10),dp(4),dp(10));field.setMinHeight(dp(48));
        field.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        field.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH|android.view.inputmethod.EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        field.setText(appsQuery);field.setSelection(field.length());
        search.addView(field,new LinearLayout.LayoutParams(0,-2,1));
        TextView clear=text("×",24,muted(),false);clear.setGravity(Gravity.CENTER);
        clear.setContentDescription("Очистить поиск");clear.setVisibility(appsQuery.isEmpty()?View.INVISIBLE:View.VISIBLE);
        clear.setFocusable(true);pressMotion(clear);clear.setOnClickListener(v->field.setText(""));
        search.addView(clear,new LinearLayout.LayoutParams(dp(48),dp(48)));
        field.addTextChangedListener(new android.text.TextWatcher(){
            @Override public void beforeTextChanged(CharSequence value,int start,int count,int after){}
            @Override public void onTextChanged(CharSequence value,int start,int before,int count){
                appsQuery=value.toString();clear.setVisibility(appsQuery.isEmpty()?View.INVISIBLE:View.VISIBLE);
                appsPosition=0;appsOffset=0;filterApps();
                if(appsList!=null&&appsList.getAdapter()!=null){
                    ((BaseAdapter)appsList.getAdapter()).notifyDataSetChanged();
                    restoreAppsPosition();
                }
            }
            @Override public void afterTextChanged(android.text.Editable value){}
        });
        field.setOnEditorActionListener((view,action,event)->{
            if(action!=android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH)return false;
            android.view.inputmethod.InputMethodManager ime=getSystemService(android.view.inputmethod.InputMethodManager.class);
            if(ime!=null)ime.hideSoftInputFromWindow(field.getWindowToken(),0);
            field.clearFocus();return true;
        });
        // Leave the bottom fade outside the search field so its text stays legible.
        header.addView(search,new LinearLayout.LayoutParams(-1,-2));gap(header,22);
    }
    private void restoreAppsPosition(){
        if(appsList!=null)appsList.restorePosition();
    }
    private void refreshApps(){
        if(isDestroyed()||isFinishing())return;
        int generation=++appsGeneration;
        boolean showSystem=prefs.getBoolean("showSystemApps",false);
        appsLoading=true;appsError=null;
        if(appsList!=null&&visibleApps.isEmpty())((BaseAdapter)appsList.getAdapter()).notifyDataSetChanged();
        AppAccess.load(this,showSystem,(result,error)->{
            if(isDestroyed()||isFinishing()||generation!=appsGeneration)return;
            rememberAppsPosition();appsLoading=false;appsError=error;
            apps=result;filterApps();
            if(appsList!=null){
                ((BaseAdapter)appsList.getAdapter()).notifyDataSetChanged();restoreAppsPosition();
            }
        });
    }
    private final class AppsAdapter extends BaseAdapter {
        private boolean hasInactive(){return inactiveAppsCount>0;}
        private boolean hasActiveHeader(){return hasInactive()&&inactiveAppsCount<visibleApps.size();}
        @Override public int getCount(){return Math.max(1,visibleApps.size()+(hasInactive()?1:0)+(hasActiveHeader()?1:0));}
        @Override public Object getItem(int i){
            if(visibleApps.isEmpty()||hasInactive()&&i==0||hasActiveHeader()&&i==inactiveAppsCount+1)return null;
            int index=i-(hasInactive()?1:0)-(hasActiveHeader()&&i>inactiveAppsCount+1?1:0);
            return index>=0&&index<visibleApps.size()?visibleApps.get(index):null;
        }
        @Override public long getItemId(int i){return i;}
        @Override public boolean areAllItemsEnabled(){return false;}
        @Override public boolean isEnabled(int i){return getItem(i)!=null&&!appsLoading&&!appActionBusy;}
        @Override public View getView(int i,View recycled,android.view.ViewGroup parent){
            LinearLayout outer=vertical();outer.setPadding(0,0,0,dp(10));
            Object item=getItem(i);
            if(item==null&&!visibleApps.isEmpty()){
                if(i==0){
                    outer.addView(text("Отключённые и замороженные  •  "+inactiveAppsCount,16,muted(),true));
                }else{
                    View line=new View(MainActivity.this);line.setBackgroundColor(color(dark?"#44BFB7C8":"#44746B80"));
                    LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,dp(1));lp.setMargins(0,dp(14),0,dp(14));outer.addView(line,lp);
                    outer.addView(text("Остальные приложения  •  "+(visibleApps.size()-inactiveAppsCount),16,muted(),true));
                }
                gap(outer,8);return outer;
            }
            LinearLayout row=horizontal();row.setBackground(glass(false,23));pad(row,13);
            outer.addView(row,new LinearLayout.LayoutParams(-1,-2));
            if(item==null){
                TextView empty=text(appsLoading?"Загрузка приложений…":appsError!=null?appsError:appsQuery.trim().isEmpty()?"Нет приложений":"Ничего не найдено",15,muted(),false);
                row.addView(empty,new LinearLayout.LayoutParams(-1,-2));return outer;
            }
            AppAccess.Entry app=(AppAccess.Entry)item;
            ImageView image=new ImageView(MainActivity.this);
            image.setImageDrawable(app.icon(getPackageManager()));
            if(app.inactive()){
                android.graphics.ColorMatrix gray=new android.graphics.ColorMatrix();gray.setSaturation(0f);
                image.setColorFilter(new android.graphics.ColorMatrixColorFilter(gray));image.setAlpha(.60f);
                row.setBackground(rounded(color(dark?"#554B4852":"#70D8D6DB"),23));
            }
            row.addView(image,new LinearLayout.LayoutParams(dp(42),dp(42)));
            LinearLayout labels=vertical();labels.setPadding(dp(12),0,dp(8),0);
            TextView name=text(app.label,17,app.inactive()?muted():fg(),true);name.setMaxLines(2);labels.addView(name);
            TextView pkg=text(app.pkg,12,muted(),false);pkg.setMaxLines(2);
            pkg.setEllipsize(android.text.TextUtils.TruncateAt.END);labels.addView(pkg);
            labels.addView(text((app.system?"Системное • ":"")+app.stateLabel(),13,muted(),false));
            row.addView(labels,new LinearLayout.LayoutParams(0,-2,1));
            row.addView(text("›",24,muted(),false));
            return outer;
        }
    }
    private void showAppActions(AppAccess.Entry app){
        android.app.Dialog dialog=new android.app.Dialog(this);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout panel=glassDialogPanel();
        panel.addView(text(app.label,21,fg(),true));gap(panel,5);
        panel.addView(text(app.pkg,13,muted(),false));gap(panel,6);
        panel.addView(text((app.system?"Системное приложение • ":"")+app.stateLabel(),14,accent(),false));
        if(AppAccess.protectedPackage(app.pkg)){
            gap(panel,12);panel.addView(text("Защищено: изменение может лишить доступа к SCM или Android.",14,muted(),false));
        }else if(!app.inactive()){
            if(app.system){gap(panel,12);panel.addView(text("Изменение системного приложения может нарушить работу телефона. Данные не удаляются.",14,muted(),false));}
            addButton(panel,"Остановить",false,()->{dialog.dismiss();confirmAppAction(app,AppAccess.STOP);});
            addButton(panel,"Отключить",false,()->{dialog.dismiss();confirmAppAction(app,AppAccess.DISABLE);});
            addButton(panel,"Заморозить",false,()->{dialog.dismiss();confirmAppAction(app,AppAccess.FREEZE);});
        }
        if(!app.enabled)addButton(panel,"Включить",true,()->{dialog.dismiss();runAppAction(app,AppAccess.ENABLE);});
        if(app.frozen)addButton(panel,"Разморозить",true,()->{dialog.dismiss();runAppAction(app,AppAccess.UNFREEZE);});
        showGlassDialog(dialog,panel);
    }
    private void confirmAppAction(AppAccess.Entry app,int action){
        if(!app.system&&action==AppAccess.STOP){runAppAction(app,action);return;}
        android.app.Dialog dialog=new android.app.Dialog(this);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout panel=glassDialogPanel();
        String verb=action==AppAccess.STOP?"Остановить":action==AppAccess.FREEZE?"Заморозить":"Отключить";
        panel.addView(text(verb+" приложение?",21,fg(),true));gap(panel,10);
        boolean updater="com.android.updater".equals(app.pkg)||"com.xiaomi.discover".equals(app.pkg);
        String risk=app.system?"Системные функции могут перестать работать. ":"";
        if(updater)risk+="Не рекомендуется блокировать системные обновления: возможны сбои системы и пропуск исправлений безопасности. ";
        String effect=action==AppAccess.STOP?"Остановка завершит процессы приложения.":
            action==AppAccess.FREEZE?"Android ограничит запуск и уведомления. Фоновые службы могут продолжать работу. Заморозку можно снять в SCM.":
            "Приложение можно снова включить в SCM.";
        panel.addView(text(app.label+"\n"+risk+effect+" Данные сохранятся.",14,muted(),false));
        addButton(panel,verb,true,()->{dialog.dismiss();runAppAction(app,action);});
        addButton(panel,"Отмена",false,dialog::dismiss);
        showGlassDialog(dialog,panel);
    }
    private void runAppAction(AppAccess.Entry app,int action){
        if(appActionBusy)return;
        if(!RateController.ready()){requestShizuku();return;}
        appActionBusy=true;
        if(appsList!=null)((BaseAdapter)appsList.getAdapter()).notifyDataSetChanged();
        AppAccess.change(this,app.pkg,action,error->{
            if(isDestroyed()||isFinishing())return;
            appActionBusy=false;
            if(error==null){
                toast(action==AppAccess.STOP?"Приложение остановлено":action==AppAccess.DISABLE?"Приложение отключено":
                    action==AppAccess.FREEZE?"Приложение заморожено":action==AppAccess.UNFREEZE?"Приложение разморожено":"Приложение включено");
            }else if(resumed&&page==PAGE_APPS)showAppError(app,action,error);
            else toast("Не удалось изменить состояние приложения");
            refreshApps();
        });
    }
    private void showAppError(AppAccess.Entry app,int action,String error){
        String lower=error.toLowerCase(java.util.Locale.ROOT);
        String explanation=lower.contains("securityexception")||lower.contains("permission denial")||lower.contains("cannot disable")?
            "Прошивка Android не разрешила это действие с правами Shizuku.": "Android не подтвердил выполнение действия.";
        if(action==AppAccess.DISABLE)explanation+=" Можно отдельно попробовать заморозку, если прошивка её разрешает.";
        TextView details=text(app.label+"\n"+app.pkg+"\n\n"+explanation+"\n\n"+error,14,fg(),false);
        details.setTextIsSelectable(true);pad(details,20);
        ScrollView scroll=new ElasticScrollView(this,false);scroll.addView(details);
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle("Не удалось изменить приложение")
            .setView(scroll).setPositiveButton("Закрыть",null)
            .setNeutralButton("Копировать",(d,which)->{
                android.content.ClipboardManager clipboard=getSystemService(android.content.ClipboardManager.class);
                if(clipboard!=null)clipboard.setPrimaryClip(android.content.ClipData.newPlainText("SCM",app.pkg+"\n"+error));
            }).create();
        if(action==AppAccess.DISABLE&&!AppAccess.protectedPackage(app.pkg))
            dialog.setButton(AlertDialog.BUTTON_NEGATIVE,"Заморозить",(d,which)->confirmAppAction(app,AppAccess.FREEZE));
        showAnimatedDialog(dialog);
    }
    private void home(){
        heading(body,"SCM","Быстрые ярлыки");
        boolean active=RateController.tilePresent(this);
        LinearLayout c=card(body);
        c.setBackground(gradient(dark?"#8D62405B":"#B6FCE2ED",dark?"#77503F70":"#A6ECE4FF",27));
        LinearLayout row=horizontal();
        ImageView icon=new ImageView(this);icon.setImageResource(R.drawable.ic_rate);
        icon.setBackground(gradient(dark?"#C9C96C9D":"#E99F477F",dark?"#C99C77C9":"#E97750AF",19));pad(icon,12);
        row.addView(icon,new LinearLayout.LayoutParams(dp(54),dp(54)));
        LinearLayout labels=vertical();labels.setPadding(dp(13),0,dp(8),0);
        labels.addView(text("Частота экрана  ›",19,fg(),true));gap(labels,5);
        labels.addView(text(tileChanging?"Подождите…":(active?"В шторке • ":"")+RateController.selectedHz(this)+" Гц / Авто",14,muted(),false));
        row.addView(labels,new LinearLayout.LayoutParams(0,-2,1));
        Switch sw=new Switch(this);sw.setChecked(active);sw.setEnabled(!tileChanging);
        sw.setThumbTintList(ColorStateList.valueOf(Color.WHITE));
        sw.setTrackTintList(ColorStateList.valueOf(active?color(dark?"#B45B95":"#874077"):color(dark?"#A49AAA":"#746B80")));
        sw.setContentDescription("Ярлык частоты экрана в шторке");
        sw.setOnClickListener(v->{
            boolean desired=sw.isChecked();
            sw.setChecked(RateController.tilePresent(this));
            if(!RateController.ready()){requestShizuku();return;}
            tileChanging=true;render();
            RateController.setTile(this,desired,msg->{tileChanging=false;if(!isDestroyed()){toast(msg);render();}});
        });
        row.addView(sw);c.addView(row);
        c.setFocusable(true);c.setClickable(true);pressMotion(c);c.setOnClickListener(v->showRateOptions());
        c.setContentDescription("Настройки частоты экрана");
        monitorCard();
        protectionCard();
    }
    private void showRateOptions(){
        final android.app.Dialog dialog=new android.app.Dialog(this);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout panel=glassDialogPanel();
        panel.addView(text("Частота экрана",21,fg(),true));
        gap(panel,5);
        panel.addView(text("Выберите частоту для следующего включения плитки",13,muted(),false));
        gap(panel,14);
        LinearLayout items=vertical();
        for(int hz:new int[]{30,60}){
            boolean selected=RateController.selectedHz(this)==hz;
            LinearLayout row=horizontal();
            row.setMinimumHeight(dp(48));row.setPadding(dp(12),dp(6),dp(10),dp(6));
            row.setBackground(glass(selected,20));
            TextView label=text(hz+" Гц",16,selected?selectedText():fg(),true);
            row.addView(label,new LinearLayout.LayoutParams(0,-2,1));
            android.widget.RadioButton radio=new android.widget.RadioButton(this);
            radio.setChecked(selected);
            radio.setClickable(false);radio.setFocusable(false);
            radio.setButtonTintList(new ColorStateList(
                new int[][]{new int[]{android.R.attr.state_checked},new int[]{}},
                new int[]{accent(),muted()}));
            row.addView(radio,new LinearLayout.LayoutParams(-2,-2));
            row.setContentDescription(hz+" Гц"+(selected?", выбрано":""));
            row.setOnClickListener(v->{
                if(!RateController.selectHz(this,hz)){toast("Не удалось сохранить частоту");return;}
                dialog.dismiss();render();
            });
            row.setFocusable(true);pressMotion(row);
            items.addView(row,new LinearLayout.LayoutParams(-1,-2));
            if(hz==30)gap(items,6);
        }
        panel.addView(items,new LinearLayout.LayoutParams(-1,-2));
        if(RateController.active(this)){
            gap(panel,10);
            panel.addView(text("Сначала выключите активный режим в шторке, затем включите снова.",13,muted(),false));
        }
        showGlassDialog(dialog,panel);
    }
    private void monitorCard(){
        boolean present=MonitorAccess.present(this);
        LinearLayout c=card(body);
        c.setBackground(gradient(dark?"#8D62405B":"#B6FCE2ED",dark?"#77503F70":"#A6ECE4FF",27));
        LinearLayout row=horizontal();
        ImageView icon=new ImageView(this);icon.setImageResource(R.drawable.ic_monitor);
        icon.setBackground(gradient(dark?"#C9C96C9D":"#E99F477F",dark?"#C99C77C9":"#E97750AF",19));pad(icon,12);
        row.addView(icon,new LinearLayout.LayoutParams(dp(54),dp(54)));
        LinearLayout labels=vertical();labels.setPadding(dp(13),0,dp(8),0);
        labels.addView(text("Мониторинг  ›",19,fg(),true));gap(labels,5);
        labels.addView(text(monitorChanging?"Подождите…":(present?"В шторке • ":"")+monitorCountLabel(Integer.bitCount(MonitorOptions.selected(this))),14,muted(),false));
        row.addView(labels,new LinearLayout.LayoutParams(0,-2,1));
        Switch sw=new Switch(this);sw.setChecked(present);sw.setEnabled(!monitorChanging);
        sw.setThumbTintList(ColorStateList.valueOf(Color.WHITE));
        sw.setTrackTintList(ColorStateList.valueOf(present?color(dark?"#B45B95":"#874077"):color(dark?"#A49AAA":"#746B80")));
        sw.setContentDescription("Ярлык мониторинга в шторке");
        sw.setOnClickListener(v->{
            boolean desired=sw.isChecked();sw.setChecked(MonitorAccess.present(this));
            if(!RateController.ready()){requestShizuku();return;}
            if(desired&&!Settings.canDrawOverlays(this)){requestMonitorPermission(true);return;}
            changeMonitor(desired);
        });
        row.addView(sw);c.addView(row);
        // Clicks on the switch are consumed by the switch; the rest opens options.
        c.setFocusable(true);c.setClickable(true);pressMotion(c);c.setOnClickListener(v->showMonitorOptions());
        c.setContentDescription("Настройки показателей мониторинга");
    }
    private void protectionCard(){
        boolean enabled=ProtectionService.active()||ProtectionService.starting();
        LinearLayout c=card(body);
        c.setBackground(gradient(dark?"#8D62405B":"#B6FCE2ED",dark?"#77503F70":"#A6ECE4FF",27));
        LinearLayout row=horizontal();
        ImageView icon=new ImageView(this);icon.setImageResource(R.drawable.ic_protection);
        icon.setBackground(gradient(dark?"#C9C96C9D":"#E99F477F",dark?"#C99C77C9":"#E97750AF",19));pad(icon,12);
        row.addView(icon,new LinearLayout.LayoutParams(dp(54),dp(54)));
        LinearLayout labels=vertical();labels.setPadding(dp(13),0,dp(8),0);
        labels.addView(text("Защита устройства  ›",19,fg(),true));gap(labels,5);
        int count=Integer.bitCount(ProtectionOptions.selected(this));
        String state=ProtectionService.starting()?"Запуск…":ProtectionService.active()?"Включена":"Выключена";
        labels.addView(text(state+" • "+count+(count==1?" условие":" условия"),14,muted(),false));
        row.addView(labels,new LinearLayout.LayoutParams(0,-2,1));
        Switch sw=new Switch(this);sw.setChecked(enabled);
        sw.setThumbTintList(ColorStateList.valueOf(Color.WHITE));
        sw.setTrackTintList(ColorStateList.valueOf(enabled?color(dark?"#B45B95":"#874077"):color(dark?"#A49AAA":"#746B80")));
        sw.setContentDescription("Включить защиту устройства");
        sw.setOnClickListener(v->{
            if(sw.isChecked())enableProtection();else ProtectionService.stop(this);
            render();
        });
        row.addView(sw);c.addView(row);
        c.setFocusable(true);c.setClickable(true);pressMotion(c);
        c.setOnClickListener(v->showProtectionOptions());
        c.setContentDescription("Настройки защиты устройства");
    }
    private void batteryPage(){
        heading(body,"Батарея","Статистика энергопотребления");
        LinearLayout control=card(body);LinearLayout row=horizontal();LinearLayout labels=vertical();
        labels.addView(text("Сбор статистики",18,fg(),true));gap(labels,4);
        batteryPageStatus=text("",13,muted(),false);labels.addView(batteryPageStatus);
        row.addView(labels,new LinearLayout.LayoutParams(0,-2,1));
        batteryPageSwitch=new Switch(this);batteryPageSwitch.setThumbTintList(ColorStateList.valueOf(Color.WHITE));
        batteryPageSwitch.setContentDescription("Включить сбор статистики батареи");
        batteryPageSwitch.setOnClickListener(v->{
            if(batteryPageSwitch.isChecked()){
                try{BatteryMonitorService.start(this);}catch(RuntimeException e){toast("Не удалось включить сбор");}
            }else BatteryMonitorService.stop(this);
            updateBatteryPage();
        });
        row.addView(batteryPageSwitch);control.addView(row);
        batteryPageItems=vertical();body.addView(batteryPageItems,new LinearLayout.LayoutParams(-1,-2));
        updateBatteryPage();
    }
    private void requestBatteryPageUpdate(){
        if(page!=PAGE_STATS||batteryPageScroll==null)return;
        batteryPageScroll.removeCallbacks(batteryPageRefresh);
        updateBatteryPage();
    }
    private void updateBatteryPage(){
        if(page!=PAGE_STATS||batteryPageItems==null||batteryPageSwitch==null)return;
        boolean active=BatteryMonitorService.active(),paused=BatteryMonitorService.paused();
        batteryPageSwitch.setChecked(active);
        batteryPageSwitch.setTrackTintList(ColorStateList.valueOf(active?accent():muted()));
        batteryPageStatus.setText(active?(paused?"Зарядка • сбор приостановлен":"Сбор включён"):"Сбор статистики отключён");
        long generation=BatteryHistory.generation(this);
        boolean newCycle=batteryPageGeneration!=generation;
        if(!newCycle&&batteryPageScroll!=null&&batteryPageScroll.isMoving()){
            batteryPageScroll.removeCallbacks(batteryPageRefresh);
            batteryPageScroll.postDelayed(batteryPageRefresh,200);
            return;
        }
        if(newCycle){batteryExpanded.clear();batteryPageGeneration=generation;}
        // Update the contents in the existing scroll container, preserving the
        // expanded section keys and normal scroll position. No full screen render.
        renderBatteryPage(batteryPageItems);
    }
    private String batterySmallAmount(double v){return v>0&&v<.1?"<0,1":batteryNumber(v);}
    private String batteryNumber(double v){return String.format(java.util.Locale.getDefault(),"%.1f",v);}
    private String[] batteryPackages(String id){
        int uid=BatteryUsage.uid(id);
        if(uid<0)return new String[0];
        String[] packages=getPackageManager().getPackagesForUid(uid);
        return packages==null?new String[0]:packages;
    }
    private String batteryPackageLabel(String pkg){
        PackageManager pm=getPackageManager();
        try{return pm.getApplicationLabel(pm.getApplicationInfo(pkg,0)).toString();}
        catch(PackageManager.NameNotFoundException e){return pkg;}
    }
    private String batteryUidLabel(String id,String[] packages){
        if(packages.length==0)return "UID "+id;
        if(packages.length==1)return batteryPackageLabel(packages[0]);
        return BatteryUsage.uid(id)%100000==1000?"Системные приложения":"Группа приложений";
    }
    private void batteryExpandable(LinearLayout parent,String name,String detail,java.util.function.Consumer<LinearLayout> populate){
        batteryExpandable(parent,name,detail,false,populate);
    }
    private void batteryExpandable(LinearLayout parent,String name,String detail,boolean inline,java.util.function.Consumer<LinearLayout> populate){
        LinearLayout group=vertical();
        if(!inline){group.setBackground(glass(false,20));group.setPadding(dp(12),dp(8),dp(12),dp(8));}
        LinearLayout header=horizontal();header.setMinimumHeight(dp(inline?40:44));
        LinearLayout labels=vertical();labels.addView(text(name,inline?13:16,inline?muted():fg(),!inline));
        if(!detail.isEmpty())labels.addView(text(detail,12,muted(),false));
        header.addView(labels,new LinearLayout.LayoutParams(0,-2,1));
        TextView arrow=text("›",24,accent(),true);header.addView(arrow);
        group.addView(header);
        LinearLayout content=vertical();boolean initiallyOpen=batteryExpanded.contains(name);content.setVisibility(initiallyOpen?View.VISIBLE:View.GONE);
        if(initiallyOpen){gap(content,8);populate.accept(content);arrow.setRotation(90);}
        group.addView(content,new LinearLayout.LayoutParams(-1,-2));
        header.setOnClickListener(v->{
            boolean open=content.getVisibility()!=View.VISIBLE;
            if(open&&content.getChildCount()==0){gap(content,8);populate.accept(content);}
            content.setVisibility(open?View.VISIBLE:View.GONE);arrow.setRotation(open?90:0);
            if(open)batteryExpanded.add(name);else batteryExpanded.remove(name);
        });
        header.setFocusable(true);pressMotion(header);parent.addView(group,new LinearLayout.LayoutParams(-1,-2));if(!inline)gap(parent,8);
    }
    private String batteryComponent(String id){
        switch(id.toLowerCase(java.util.Locale.ROOT)){
            case "screen":case "display":return "Дисплей";
            case "cpu":return "Процессор";
            case "gpu":return "Графический процессор";
            case "wifi":case "wi-fi":return "Wi-Fi";
            case "mobile_radio":case "mobile radio":case "cell":return "Мобильная сеть";
            case "bluetooth":return "Bluetooth";
            case "gps":return "Геолокация";
            case "camera":return "Камера";
            case "audio":return "Звук";
            case "video":return "Видео";
            case "sensor":case "sensors":return "Датчики";
            case "idle":return "Ожидание";
            case "wakelock":return "Удержание активного режима";
            case "flashlight":return "Фонарик";
            case "phone":return "Телефония";
            case "ambient_display":return "Always-on Display";
            case "system_services":return "Системные службы";
            default:return id;
        }
    }
    private void batteryBar(LinearLayout parent,double share,int height){
        android.widget.FrameLayout track=new android.widget.FrameLayout(this);
        GradientDrawable background=new GradientDrawable();background.setColor((muted()&0x00ffffff)|0x33000000);
        background.setCornerRadius(dp(height)/2f);track.setBackground(background);
        track.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        if(Double.isFinite(share)&&share>0){
            View fill=new View(this);
            GradientDrawable paint=new GradientDrawable();paint.setColor(accent());paint.setCornerRadius(dp(height)/2f);
            fill.setBackground(paint);track.addView(fill,new android.widget.FrameLayout.LayoutParams(0,-1));
            track.addOnLayoutChangeListener((v,l,top,r,b,ol,ot,or,ob)->{
                int width=(int)Math.round((r-l)*Math.min(100d,share)/100d);
                android.view.ViewGroup.LayoutParams lp=fill.getLayoutParams();
                if(lp.width!=width){lp.width=width;fill.setLayoutParams(lp);}
            });
        }
        parent.addView(track,new LinearLayout.LayoutParams(-1,dp(height)));
    }
    private View batteryComponentIcon(String id){
        final String key=id.toLowerCase(java.util.Locale.ROOT);
        return new View(this){
            final android.graphics.Paint p=new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
            @Override protected void onDraw(android.graphics.Canvas c){
                super.onDraw(c);c.save();c.scale(getWidth()/24f,getHeight()/24f);
                p.setColor(muted());p.setStyle(android.graphics.Paint.Style.STROKE);
                p.setStrokeWidth(1.7f);p.setStrokeCap(android.graphics.Paint.Cap.ROUND);p.setStrokeJoin(android.graphics.Paint.Join.ROUND);
                switch(key){
                    case "screen":case "display":
                        c.drawRoundRect(5,2,19,22,3,3,p);c.drawLine(10,18,14,18,p);break;
                    case "cpu":case "gpu":
                        c.drawRoundRect(5,5,19,19,2,2,p);c.drawRect(9,9,15,15,p);
                        for(int x=8;x<=16;x+=4){c.drawLine(x,2,x,5,p);c.drawLine(x,19,x,22,p);c.drawLine(2,x,5,x,p);c.drawLine(19,x,22,x,p);}break;
                    case "wifi":case "wi-fi":
                        c.drawArc(1,3,23,25,225,90,false,p);c.drawArc(5,8,19,22,225,90,false,p);
                        c.drawArc(9,13,15,19,225,90,false,p);c.drawCircle(12,19,0.6f,p);break;
                    case "mobile_radio":case "mobile radio":case "cell":
                        for(int n=0;n<4;n++)c.drawLine(4+n*5,20,4+n*5,17-n*4,p);break;
                    default:
                        android.graphics.Path path=new android.graphics.Path();path.moveTo(12,3);path.lineTo(22,9);path.lineTo(12,15);path.lineTo(2,9);path.close();c.drawPath(path,p);
                        path.reset();path.moveTo(2,14);path.lineTo(12,20);path.lineTo(22,14);c.drawPath(path,p);
                }
                c.restore();
            }
        };
    }
    private View batteryRowIcon(String key,String[] packages,boolean appRows){
        if(appRows&&packages.length>0){
            try{
                ImageView icon=new ImageView(this);
                icon.setImageDrawable(getPackageManager().getApplicationIcon(packages[0]));
                if(packages.length==1)return icon;
            }catch(PackageManager.NameNotFoundException ignored){}
        }
        return batteryComponentIcon(appRows?"other":key);
    }
    private void batteryRows(LinearLayout items,java.util.Map<String,Double> data,String prefix,double total,double hours){
        java.util.ArrayList<java.util.Map.Entry<String,Double>> rows=new java.util.ArrayList<>();
        boolean appRows=prefix.equals("uid:");
        for(java.util.Map.Entry<String,Double> e:data.entrySet()){
            if(e.getKey().startsWith(prefix)&&(appRows?BatteryUsage.visibleApp(e.getValue()):e.getValue()>0))rows.add(e);
        }
        rows.sort((a,b)->Double.compare(b.getValue(),a.getValue()));
        if(rows.isEmpty()){items.addView(text("Пока нет данных",13,muted(),false));return;}
        boolean showAll=!appRows||batteryExpanded.contains("allBatteryApps");
        int limit=showAll?rows.size():Math.min(5,rows.size());
        for(int index=0;index<limit;index++){
            java.util.Map.Entry<String,Double> e=rows.get(index);
            String key=e.getKey().substring(prefix.length());
            double amount=e.getValue(),share=total>0?100*amount/total:0;
            LinearLayout entry=horizontal();entry.setGravity(Gravity.TOP);
            String[] packages=appRows?batteryPackages(key):new String[0];
            View icon=batteryRowIcon(key,packages,appRows);
            LinearLayout.LayoutParams iconLp=new LinearLayout.LayoutParams(dp(appRows?26:22),dp(appRows?26:22));iconLp.setMargins(0,dp(2),dp(9),0);
            icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);entry.addView(icon,iconLp);
            LinearLayout item=vertical();entry.addView(item,new LinearLayout.LayoutParams(0,-2,1));
            LinearLayout row=horizontal();
            LinearLayout names=vertical();
            TextView name=text(prefix.equals("uid:")?batteryUidLabel(key,packages):batteryComponent(key),15,fg(),true);
            name.setMaxLines(2);name.setEllipsize(android.text.TextUtils.TruncateAt.END);names.addView(name);
            row.addView(names,new LinearLayout.LayoutParams(0,-2,1));
            TextView percentage=text(total>0?(share>0&&share<.1?"<0,1%":"≈"+batteryNumber(share)+"%"):"—",15,fg(),true);
            percentage.setPadding(dp(8),0,0,0);row.addView(percentage);
            TextView arrow=text("›",17,muted(),false);arrow.setPadding(dp(5),0,0,0);row.addView(arrow);
            item.addView(row);gap(item,3);batteryBar(item,total>0?share:Double.NaN,5);
            LinearLayout details=vertical();
            String expandedKey="battery:"+prefix+key;
            boolean expanded=batteryExpanded.contains(expandedKey);
            details.setVisibility(expanded?View.VISIBLE:View.GONE);arrow.setRotation(expanded?90:0);
            item.addView(details,new LinearLayout.LayoutParams(-1,-2));
            Runnable populate=()->{
                gap(details,6);
                details.addView(text("≈"+batterySmallAmount(amount)+" мА·ч"+(hours>=1d/6?" • "+batterySmallAmount(amount/hours)+" мА·ч/ч":""),12,muted(),false));
                if(appRows){
                    String[] states={"fg","bg","fgs","cached"};String[] stateLabels={"Активно","Фон","Фоновая служба","Кэш"};
                    java.util.ArrayList<String> stateValues=new java.util.ArrayList<>();
                    for(int n=0;n<states.length;n++){
                        Double value=data.get("state:"+key+":"+states[n]);
                        if(value!=null&&BatteryUsage.visibleApp(value))stateValues.add(stateLabels[n]+": "+batterySmallAmount(value)+" мА·ч");
                    }
                    if(!stateValues.isEmpty())details.addView(text(android.text.TextUtils.join(" • ",stateValues),12,muted(),false));
                    if(packages.length>1){
                        gap(details,5);details.addView(text("Приложения группы",12,muted(),false));
                        java.util.ArrayList<String> labels=new java.util.ArrayList<>();
                        for(String pkg:packages)labels.add(batteryPackageLabel(pkg));
                        labels.sort(java.text.Collator.getInstance());
                        for(String label:labels)details.addView(text(label,12,fg(),false));
                    }
                }
            };
            if(expanded)populate.run();
            entry.setFocusable(true);entry.setOnClickListener(v->{
                boolean open=details.getVisibility()!=View.VISIBLE;
                if(open&&details.getChildCount()==0)populate.run();
                details.setVisibility(open?View.VISIBLE:View.GONE);arrow.setRotation(open?90:0);
                if(open)batteryExpanded.add(expandedKey);else batteryExpanded.remove(expandedKey);
            });pressMotion(entry);
            items.addView(entry,new LinearLayout.LayoutParams(-1,-2));if(index+1<limit)gap(items,9);
        }
        if(appRows&&rows.size()>5){
            gap(items,8);
            TextView more=text(showAll?"Свернуть":"Все приложения ("+rows.size()+") ›",13,accent(),true);
            more.setGravity(Gravity.CENTER);more.setMinHeight(dp(40));more.setFocusable(true);
            more.setOnClickListener(v->{
                if(showAll)batteryExpanded.remove("allBatteryApps");else batteryExpanded.add("allBatteryApps");
                items.removeAllViews();batteryRows(items,data,prefix,total,hours);
            });pressMotion(more);
            items.addView(more,new LinearLayout.LayoutParams(-1,-2));
        }
    }
    private String batteryDuration(long millis){
        long minutes=millis/60000;
        if(minutes==0)return millis>0?"менее 1 мин":"0 мин";
        long hours=minutes/60,rest=minutes%60;
        return hours>0?hours+" ч"+(rest>0?" "+rest+" мин":""):minutes+" мин";
    }
    private void batteryMetric(LinearLayout row,String caption,String value,boolean primary){
        LinearLayout cell=vertical();cell.addView(text(caption,13,muted(),false));gap(cell,4);
        cell.addView(text(value,primary?22:17,primary?accent():fg(),true));
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-2,1);lp.setMargins(0,0,dp(6),0);row.addView(cell,lp);
    }
    private String batteryRate(double v){return Double.isFinite(v)?batteryNumber(v)+"%/ч":"—";}
    private double screenRate(SharedPreferences p,String mode){
        return BatteryUsage.hourly(p.getInt(mode+"Loss",0),p.getLong(mode+"Time",0));
    }
    private void batteryDetailLine(LinearLayout parent,String label,String value){
        LinearLayout row=horizontal();row.setPadding(0,dp(3),0,dp(3));
        row.addView(text(label,12,muted(),false),new LinearLayout.LayoutParams(0,-2,1));
        TextView result=text(value,13,fg(),true);result.setGravity(Gravity.END);result.setMaxWidth(dp(156));result.setPadding(dp(8),0,0,0);
        row.addView(result);parent.addView(row,new LinearLayout.LayoutParams(-1,-2));
    }
    private void screenLine(LinearLayout parent,SharedPreferences p,String mode,String name){
        LinearLayout row=horizontal();
        View dot=new View(this);GradientDrawable dotBg=new GradientDrawable();
        dotBg.setColor("on".equals(mode)?accent():(muted()&0x00ffffff)|0xAA000000);dotBg.setCornerRadius(dp(5));
        dot.setBackground(dotBg);dot.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        LinearLayout.LayoutParams dotLp=new LinearLayout.LayoutParams(dp(9),dp(9));dotLp.setMargins(0,0,dp(8),0);row.addView(dot,dotLp);
        LinearLayout labels=vertical();labels.addView(text(name,14,fg(),true));
        long time=p.getLong(mode+"Time",0);int loss=p.getInt(mode+"Loss",0);
        double rate=screenRate(p,mode);
        labels.addView(text(batteryDuration(time)+(Double.isFinite(rate)?" • "+batteryRate(rate):""),12,muted(),false));
        row.addView(labels,new LinearLayout.LayoutParams(0,-2,1));
        TextView amount=text(time>0?(loss>0?"−"+loss+"%":loss==0?"0%":"+"+(-(long)loss)+"%"):"—",19,fg(),true);
        amount.setPadding(dp(6),0,0,0);row.addView(amount);parent.addView(row);
    }
    private String previousBatteryPeriod(SharedPreferences p,SharedPreferences telemetry){
        long start=p.getLong("previousStartWall",p.getLong("cycleStartWall",0));
        long end=p.getLong("previousEndWall",0);
        // Older versions saved the final telemetry timestamp, but not the explicit end.
        if(end<=0)end=telemetry.getLong("updatedWall",0);
        if(start<=0||end<start)return "";
        java.util.Date from=new java.util.Date(start),to=new java.util.Date(end);
        java.text.DateFormat time=android.text.format.DateFormat.getTimeFormat(this);
        java.text.DateFormat date=android.text.format.DateFormat.getDateFormat(this);
        java.util.Calendar a=java.util.Calendar.getInstance(),b=java.util.Calendar.getInstance();
        a.setTime(from);b.setTime(to);
        boolean same=a.get(java.util.Calendar.YEAR)==b.get(java.util.Calendar.YEAR)&&
            a.get(java.util.Calendar.DAY_OF_YEAR)==b.get(java.util.Calendar.DAY_OF_YEAR);
        return same?date.format(from)+" • "+time.format(from)+" – "+time.format(to):
            date.format(from)+" "+time.format(from)+" – "+date.format(to)+" "+time.format(to);
    }
    private void weeklyBatteryDetails(LinearLayout panel,BatteryWeek.Summary week){
        boolean has=week.observed()>0||week.used>0||week.charged>0;
        if(!has){panel.addView(text("Пока нет данных",13,muted(),false));return;}
        LinearLayout energy=horizontal();
        batteryMetric(energy,"Израсходовано",has?Math.round(week.used)+"%":"—",true);
        batteryMetric(energy,"Заряжено",has?Math.round(week.charged)+"%":"—",true);
        panel.addView(energy);gap(panel,12);
        LinearLayout average=horizontal();
        batteryMetric(average,"Средний расход",batteryRate(week.hourly()),true);
        batteryMetric(average,"От батареи",week.discharge>0?batteryDuration(week.discharge):"—",false);
        panel.addView(average);gap(panel,12);
        LinearLayout screen=horizontal();
        batteryMetric(screen,"Экран включён",has?batteryDuration(week.on):"—",false);
        batteryMetric(screen,"Экран выключен",has?batteryDuration(week.off):"—",false);
        panel.addView(screen);
    }
    private void renderBatteryPage(LinearLayout items){
        items.removeAllViews();
        SharedPreferences p=BatteryHistory.snapshot(this),tele=BatteryTelemetry.prefs(this);
        java.util.Map<String,Double> data=BatteryUsage.uniqueRows(BatteryHistory.decode(p.getString("sum","{}")));
        double total=data.getOrDefault(BatteryUsage.TOTAL,0d),hours=p.getLong("duration",0)/3600000d;
        boolean active=BatteryMonitorService.active();
        boolean frozen=!active||BatteryMonitorService.paused()||BatteryHistory.awaitingUnplug(this)||p.getBoolean("stopped",false);
        boolean hasPrevious=frozen&&p.getLong("previousDuration",0)>0;
        int start=hasPrevious?p.getInt("previousStart",-1):tele.getInt("startLevel",-1);
        int end=hasPrevious?p.getInt("previousEnd",-1):tele.getInt("level",-1);
        long observed=tele.getLong("onTime",0)+tele.getLong("offTime",0);
        long duration=hasPrevious?p.getLong("previousDuration",0):observed;
        int loss=hasPrevious?start-end:tele.getInt("onLoss",0)+tele.getInt("offLoss",0);
        boolean valid=start>=0&&end>=0;
        double rate=valid?BatteryUsage.hourly(loss,duration):Double.NaN;
        LinearLayout overview=card(items);
        long updated=Math.max(p.getLong("updated",0),tele.getLong("updatedWall",0));
        String stampText=frozen?previousBatteryPeriod(p,tele):updated>0?
            android.text.format.DateFormat.getTimeFormat(this).format(new java.util.Date(updated)):"";
        LinearLayout summary=horizontal();
        TextView range=text(valid?start+"% → "+end+"%":"Нет данных",26,accent(),true);
        summary.addView(range,new LinearLayout.LayoutParams(0,-2,1));
        TextView average=text(batteryRate(rate),19,fg(),true);average.setPadding(dp(6),0,0,0);summary.addView(average);
        overview.addView(summary);gap(overview,2);
        LinearLayout captions=horizontal();
        captions.addView(text((frozen&&valid?"Прошлый цикл • ":"")+batteryDuration(duration),12,muted(),false),new LinearLayout.LayoutParams(0,-2,1));
        captions.addView(text("Средний расход",11,muted(),false));overview.addView(captions);
        gap(overview,8);
        long remaining=Double.isFinite(rate)&&rate>0&&end>=0?(long)(end/rate*3600000d):0;
        long powerTime=tele.getLong("powerTime",0);
        double averagePower=powerTime>0?tele.getFloat("wattMillis",0)/powerTime:Double.NaN;
        BatteryGraph graph=new BatteryGraph(this,BatteryTelemetry.graphPoints(tele),accent(),muted(),tele.getLong("updatedWall",0),tele.getLong("time",-1));
        overview.addView(graph,new LinearLayout.LayoutParams(-1,dp(148)));
        TextView graphInfo=text("",12,muted(),false);
        graphInfo.setVisibility(View.GONE);overview.addView(graphInfo);
        graph.setSelectionListener(value->{graphInfo.setText(value);graphInfo.setVisibility(View.VISIBLE);});
        gap(overview,10);
        screenLine(overview,tele,"on","Экран включён");gap(overview,8);
        screenLine(overview,tele,"off","Экран выключен");
        if(!frozen&&remaining>0){
            gap(overview,9);batteryDetailLine(overview,"Осталось примерно",batteryDuration(remaining));
        }
        if(tele.getLong("offTime",0)>=1800000&&screenRate(tele,"off")>=3){
            gap(overview,6);overview.addView(text("Повышенный расход при выключенном экране.",12,accent(),false));
        }
        long count=tele.getLong("tempCount",0);
        double avgTemp=count>0?tele.getLong("tempSum",0)/10d/count:Double.NaN;
        gap(overview,4);
        batteryExpandable(overview,"Подробнее","",true,content->{
            if(valid&&loss>=0)batteryDetailLine(content,"Израсходовано",loss+"%");
            if(total>0)batteryDetailLine(content,"Расход заряда (оценка)",batteryNumber(total)+" мА·ч");
            if(Double.isFinite(averagePower))batteryDetailLine(content,"Средняя мощность",batteryNumber(averagePower)+" Вт");
            if(tele.contains("peakPower"))batteryDetailLine(content,"Пиковая мощность",batteryNumber(tele.getFloat("peakPower",0))+" Вт");
            if(count>0){
                batteryDetailLine(content,"Средняя температура",batteryNumber(avgTemp)+" °C");
                batteryDetailLine(content,"Макс. температура",batteryNumber(tele.getInt("tempMax",0)/10d)+" °C");
                batteryDetailLine(content,"Мин. температура",batteryNumber(tele.getInt("tempMin",0)/10d)+" °C");
            }
            int current=tele.getInt("current",Integer.MIN_VALUE),voltage=tele.getInt("voltage",-1),charge=tele.getInt("charge",Integer.MIN_VALUE);
            if(current!=Integer.MIN_VALUE)batteryDetailLine(content,"Последний ток",batteryNumber(current/1000d)+" мА");
            if(voltage>0)batteryDetailLine(content,"Напряжение",batteryNumber(voltage/1000d)+" В");
            if(charge>0)batteryDetailLine(content,"Остаток заряда",batteryNumber(charge/1000d)+" мА·ч");
            double mahRate=BatteryUsage.hourly((tele.getLong("onCharge",0)+tele.getLong("offCharge",0))/1000d,tele.getLong("onChargeTime",0)+tele.getLong("offChargeTime",0));
            if(Double.isFinite(mahRate))batteryDetailLine(content,"Средний разряд",batteryNumber(mahRate)+" мА·ч/ч");
            if(!stampText.isEmpty())batteryDetailLine(content,frozen?"Период":"Обновлено",stampText);
        });
        batteryExpandable(items,"Приложения","",content->{
            LinearLayout appList=vertical();content.addView(appList,new LinearLayout.LayoutParams(-1,-2));
            batteryRows(appList,data,"uid:",total,hours);
        });
        batteryExpandable(items,"Компоненты смартфона","",content->{
            batteryRows(content,data,"component:",total,hours);
        });
        BatteryWeek.Summary week=BatteryWeekHistory.summary(this);
        batteryExpandable(items,"Последние 7 дней","",content->weeklyBatteryDetails(content,week));
    }
    private void enableProtection(){
        if(Build.VERSION.SDK_INT>=33&&checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED){
            requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS},PROTECTION_NOTIFICATION_REQUEST);
            return;
        }
        if(!ProtectionService.alertsAvailable(this)){
            toast("Разрешите уведомления защиты SCM");
            try{startActivity(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE,getPackageName()));}
            catch(RuntimeException ignored){}
            return;
        }
        try{
            boolean bypass=ProtectionService.configureDnd(this);
            ProtectionService.start(this);
            if(!bypass)offerProtectionDnd();
        }catch(RuntimeException e){toast("Не удалось включить защиту");}
    }
    private void offerProtectionDnd(){
        if(permissionDialog||isFinishing()||isDestroyed())return;
        permissionDialog=true;
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle("Предупреждения в режиме «Не беспокоить»")
            .setMessage("Разрешите SCM исключение только для предупреждений о батарее. Сам режим «Не беспокоить» и остальные уведомления не изменятся.")
            .setPositiveButton("Настроить",(d,w)->openProtectionDndSettings())
            .setNegativeButton("Позже",null).create();
        dialog.setOnDismissListener(d->permissionDialog=false);
        showAnimatedDialog(dialog);
    }
    private void openProtectionDndSettings(){
        if(ProtectionService.configureDnd(this)){
            toast("Исключение для предупреждений включено");render();return;
        }
        boolean access=ProtectionService.policyAccess(this);
        Intent settings=access?new Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE,getPackageName())
            .putExtra(Settings.EXTRA_CHANNEL_ID,ProtectionService.ALERT_CHANNEL):
            new Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS);
        try{
            externalPermission=true;protectionDndPending=true;startActivity(settings);
        }catch(RuntimeException e){
            externalPermission=false;protectionDndPending=false;
            toast("Откройте настройки Android: Не беспокоить → исключения для SCM");
        }
    }
    @Override public void onRequestPermissionsResult(int request,String[] permissions,int[] results){
        super.onRequestPermissionsResult(request,permissions,results);
        if(request==PROTECTION_NOTIFICATION_REQUEST){
            if(results.length>0&&results[0]==PackageManager.PERMISSION_GRANTED)enableProtection();
            else toast("Без уведомлений защита не будет предупреждать об опасности");
            if(!isDestroyed())render();
        }
    }
    private void showProtectionOptions(){
        final int[] selected={ProtectionOptions.selected(this)};
        final android.app.Dialog dialog=new android.app.Dialog(this);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout panel=glassDialogPanel();
        panel.addView(text("Защита устройства",21,fg(),true));gap(panel,5);
        panel.addView(text("Выберите условия для предупреждений",13,muted(),false));gap(panel,14);
        ScrollView scroll=new ElasticScrollView(this,false);scroll.setVerticalScrollBarEnabled(false);
        LinearLayout items=vertical();scroll.addView(items,new ScrollView.LayoutParams(-1,-2));
        panel.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));gap(panel,14);
        LinearLayout actions=horizontal();
        TextView cancel=button("Отмена",false,dialog::dismiss);
        TextView apply=button("Применить",true,()->{
            if(selected[0]==0)return;
            ProtectionOptions.save(this,selected[0]);dialog.dismiss();render();
        });
        actions.addView(cancel,new LinearLayout.LayoutParams(0,-2,1));
        actions.addView(new View(this),new LinearLayout.LayoutParams(dp(10),1));
        actions.addView(apply,new LinearLayout.LayoutParams(0,-2,1));
        panel.addView(actions,new LinearLayout.LayoutParams(-1,-2));
        String[] names={"Перегрев батареи","Разряжен"};
        String[] descriptions={"Температура выше 40 °C","Заряд ниже 20%"};
        for(int i=0;i<names.length;i++){
            int bit=1<<i;
            boolean checked=(selected[0]&bit)!=0;
            LinearLayout row=horizontal();row.setMinimumHeight(dp(56));row.setPadding(dp(12),dp(6),dp(10),dp(6));
            row.setBackground(glass(checked,20));
            LinearLayout labels=vertical();
            TextView label=text(names[i],15,checked?selectedText():fg(),true);
            TextView detail=text(descriptions[i],13,checked?selectedText():muted(),false);
            labels.addView(label);gap(labels,3);labels.addView(detail);
            row.addView(labels,new LinearLayout.LayoutParams(0,-2,1));
            CheckBox check=new CheckBox(this);check.setChecked(checked);
            check.setButtonTintList(new ColorStateList(new int[][]{new int[]{android.R.attr.state_checked},new int[]{}},new int[]{accent(),muted()}));
            check.setContentDescription(names[i]+". "+descriptions[i]);
            row.addView(check,new LinearLayout.LayoutParams(-2,-2));
            check.setOnCheckedChangeListener((v,on)->{
                if(on)selected[0]|=bit;else selected[0]&=~bit;
                row.setBackground(glass(on,20));label.setTextColor(on?selectedText():fg());detail.setTextColor(on?selectedText():muted());
                apply.setEnabled(selected[0]!=0);apply.setAlpha(selected[0]!=0?1f:.45f);
            });
            row.setOnClickListener(v->check.toggle());row.setFocusable(true);pressMotion(row);
            items.addView(row,new LinearLayout.LayoutParams(-1,-2));gap(items,6);
        }
        gap(items,5);
        items.addView(text("Звуковое предупреждение и вибрация по настройкам Android. Работает независимо от мониторинга.",13,muted(),false));
        gap(items,10);
        boolean bypass=ProtectionService.dndBypass(this);
        items.addView(text(bypass?"Не беспокоить • исключение разрешено":"Не беспокоить • исключение не настроено",13,bypass?accent():muted(),true));
        if(!bypass)addButton(items,"Разрешить предупреждения",false,()->{dialog.dismiss();openProtectionDndSettings();});
        else addButton(items,"Настройки предупреждений",false,()->{
            dialog.dismiss();
            try{startActivity(new Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE,getPackageName())
                .putExtra(Settings.EXTRA_CHANNEL_ID,ProtectionService.ALERT_CHANNEL));}
            catch(RuntimeException e){toast("Откройте настройки уведомлений SCM");}
        });
        showGlassDialog(dialog,panel);
    }
    private String monitorCountLabel(int count){return count+" "+(count==1?"показатель":count<=4?"показателя":"показателей");}
    private void showMonitorOptions(){
        final int[] selected={MonitorOptions.selected(this)};
        final int[] size={MonitorOptions.size(this)};
        final android.app.Dialog dialog=new android.app.Dialog(this);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout panel=glassDialogPanel();
        panel.addView(text("Показатели мониторинга",21,fg(),true));
        gap(panel,5);
        panel.addView(text("Выберите данные для плавающего окна",13,muted(),false));
        gap(panel,14);

        ScrollView scroll=new ElasticScrollView(this,false);
        scroll.setVerticalScrollBarEnabled(false);
        LinearLayout items=vertical();
        scroll.addView(items,new ScrollView.LayoutParams(-1,-2));
        panel.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        gap(panel,14);
        LinearLayout actions=horizontal();
        TextView cancel=button("Отмена",false,dialog::dismiss);
        TextView apply=button("Применить",true,()->{
            if(selected[0]==0)return;
            MonitorOptions.save(this,selected[0],size[0]);
            dialog.dismiss();
            render();
        });
        actions.addView(cancel,new LinearLayout.LayoutParams(0,-2,1));
        View space=new View(this);actions.addView(space,new LinearLayout.LayoutParams(dp(10),1));
        actions.addView(apply,new LinearLayout.LayoutParams(0,-2,1));
        panel.addView(actions,new LinearLayout.LayoutParams(-1,-2));

        // Keep the size control first in the same scrollable list so landscape remains usable.
        LinearLayout sizeCard=vertical();
        sizeCard.setBackground(glass(false,20));
        sizeCard.setPadding(dp(12),dp(8),dp(12),dp(4));
        LinearLayout sizeHeader=horizontal();
        sizeHeader.addView(text("Размер плавающего окна",15,fg(),false),new LinearLayout.LayoutParams(0,-2,1));
        TextView sizeValue=text(size[0]+"%",14,accent(),true);
        sizeHeader.addView(sizeValue,new LinearLayout.LayoutParams(-2,-2));
        sizeCard.addView(sizeHeader,new LinearLayout.LayoutParams(-1,-2));
        SeekBar scale=new SeekBar(this);
        scale.setMax((MonitorOptions.MAX_SIZE-MonitorOptions.MIN_SIZE)/MonitorOptions.SIZE_STEP);
        scale.setProgress((size[0]-MonitorOptions.MIN_SIZE)/MonitorOptions.SIZE_STEP);
        scale.setProgressTintList(ColorStateList.valueOf(accent()));
        scale.setThumbTintList(ColorStateList.valueOf(accent()));
        scale.setProgressBackgroundTintList(ColorStateList.valueOf(muted()));
        scale.setContentDescription("Размер плавающего окна");
        scale.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            @Override public void onProgressChanged(SeekBar bar,int progress,boolean fromUser){
                size[0]=MonitorOptions.MIN_SIZE+progress*MonitorOptions.SIZE_STEP;
                sizeValue.setText(size[0]+"%");
                if(Build.VERSION.SDK_INT>=30)bar.setStateDescription(size[0]+"%");
            }
            @Override public void onStartTrackingTouch(SeekBar bar){}
            @Override public void onStopTrackingTouch(SeekBar bar){}
        });
        if(Build.VERSION.SDK_INT>=30)scale.setStateDescription(size[0]+"%");
        sizeCard.addView(scale,new LinearLayout.LayoutParams(-1,dp(40)));
        items.addView(sizeCard,new LinearLayout.LayoutParams(-1,-2));
        gap(items,8);

        for(int i=0;i<MonitorOptions.LABELS.length;i++){
            final int bit=1<<i;
            LinearLayout row=horizontal();
            row.setMinimumHeight(dp(48));row.setPadding(dp(12),dp(6),dp(10),dp(6));
            row.setBackground(glass(false,20));
            TextView label=text(MonitorOptions.LABELS[i],15,fg(),false);
            row.addView(label,new LinearLayout.LayoutParams(0,-2,1));
            CheckBox check=new CheckBox(this);
            check.setChecked(MonitorOptions.has(selected[0],bit));
            check.setButtonTintList(new ColorStateList(
                new int[][]{new int[]{android.R.attr.state_checked},new int[]{}},
                new int[]{accent(),muted()}));
            check.setContentDescription(MonitorOptions.LABELS[i]);
            row.addView(check,new LinearLayout.LayoutParams(-2,-2));
            row.setBackground(glass(check.isChecked(),20));
            label.setTextColor(check.isChecked()?selectedText():fg());
            check.setOnCheckedChangeListener((v,on)->{
                if(on)selected[0]|=bit;else selected[0]&=~bit;
                row.setBackground(glass(on,20));label.setTextColor(on?selectedText():fg());
                apply.setEnabled(selected[0]!=0);apply.setAlpha(selected[0]!=0?1f:.45f);
                label.animate().cancel();label.setAlpha(.65f);label.animate().alpha(1f).setDuration(150).start();
            });
            row.setOnClickListener(v->check.toggle());row.setFocusable(true);pressMotion(row);
            items.addView(row,new LinearLayout.LayoutParams(-1,-2));
            if(i+1<MonitorOptions.LABELS.length)gap(items,6);
        }
        showGlassDialog(dialog,panel);
    }
    LinearLayout glassDialogPanel(){
        LinearLayout panel=vertical();
        panel.setPadding(dp(18),dp(20),dp(18),dp(16));
        panel.setBackground(gradient(dark?"#D02D2538":"#DEFDF8FC",dark?"#C8221B2E":"#DCEAE2F5",27));
        return panel;
    }
    void showGlassDialog(android.app.Dialog dialog,LinearLayout panel){
        dialog.setContentView(panel);
        Window window=dialog.getWindow();
        if(window!=null){
            window.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
            window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            window.setDimAmount(.22f);
            window.setWindowAnimations(R.style.ScmDialogAnimation);
            if(Build.VERSION.SDK_INT>=31){
                // System compositor blur; devices may disable it (e.g. power saving).
                window.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND);
                WindowManager.LayoutParams lp=window.getAttributes();
                lp.setBlurBehindRadius(dp(22));window.setAttributes(lp);
            }
        }
        dialog.setCanceledOnTouchOutside(true);
        showAnimatedDialog(dialog);
        if(window!=null){
            android.content.res.Configuration config=getResources().getConfiguration();
            int width=dp(Math.min(440,Math.max(240,config.screenWidthDp-32)));
            int maxHeight=dp(Math.max(180,config.screenHeightDp-24));
            panel.measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0,View.MeasureSpec.UNSPECIFIED));
            // Limit height to the available display; the list scrolls in landscape and at large font sizes.
            int height=Math.min(maxHeight,panel.getMeasuredHeight());
            window.setLayout(width,height);
        }
    }
    private void changeMonitor(boolean desired){
        if(monitorChanging)return;
        if(!desired)MonitorOverlay.stop(this);
        monitorChanging=true;render();
        MonitorAccess.placement(this,desired,msg->{
            monitorChanging=false;
            if(!isDestroyed()){if(!msg.isEmpty())toast(msg);render();}
        });
    }
    private void syncMonitor(){
        if(!RateController.ready()||monitorChanging||monitorSyncing||isDestroyed())return;
        monitorSyncing=true;
        boolean before=MonitorAccess.present(this);
        MonitorAccess.placement(this,null,msg->{
            monitorSyncing=false;
            if(!isDestroyed()&&page==PAGE_SHORTCUTS&&before!=MonitorAccess.present(this))render();
        });
    }
    private void requestMonitorPermission(boolean addTile){
        if(permissionDialog)return;
        permissionDialog=true;
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle("Плавающее окно")
            .setMessage("Разрешите SCM отображать показатели поверх других приложений. Окно не перехватывает нажатия.")
            .setPositiveButton("Разрешить",(d,w)->{
                monitorPermissionPending=addTile;
                try{externalPermission=true;startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,Uri.parse("package:"+getPackageName())));}
                catch(Exception e){externalPermission=false;monitorPermissionPending=false;toast("Откройте разрешение поверх других приложений в настройках Android");}
            }).setNegativeButton("Позже",(d,w)->{monitorPermissionPending=false;}).create();
        dialog.setOnDismissListener(d->permissionDialog=false);showAnimatedDialog(dialog);
    }
    private void syncTile(){
        if(!RateController.ready()||RateController.busy()||isDestroyed())return;
        RateController.syncTile(this,msg->{if(!isDestroyed()){if(!msg.isEmpty())toast(msg);if(page==PAGE_SHORTCUTS)render();}});
    }
    private void settings(){
        heading(body,"Настройки","Внешний вид и приложение");
        LinearLayout theme=card(body);theme.addView(text("Тема",19,fg(),true));gap(theme,12);
        LinearLayout options=horizontal();
        TextView light=button("☀  Светлая",!dark,()->changeTheme(false));
        TextView night=button("☾  Тёмная",dark,()->changeTheme(true));
        options.addView(light,new LinearLayout.LayoutParams(0,-2,1));
        View spacer=new View(this);options.addView(spacer,new LinearLayout.LayoutParams(dp(8),1));
        options.addView(night,new LinearLayout.LayoutParams(0,-2,1));theme.addView(options);
        LinearLayout appsSettings=card(body);
        appsSettings.addView(text("Приложения",19,fg(),true));gap(appsSettings,12);
        LinearLayout row=horizontal();
        TextView label=text("Показать системные приложения",16,fg(),false);
        row.addView(label,new LinearLayout.LayoutParams(0,-2,1));
        Switch showSystem=new Switch(this);
        showSystem.setChecked(prefs.getBoolean("showSystemApps",false));
        showSystem.setContentDescription("Показать системные приложения");
        showSystem.setThumbTintList(ColorStateList.valueOf(Color.WHITE));
        showSystem.setTrackTintList(ColorStateList.valueOf(showSystem.isChecked()?accent():muted()));
        showSystem.setOnCheckedChangeListener((b,checked)->{
            prefs.edit().putBoolean("showSystemApps",checked).apply();
            apps=java.util.Collections.emptyList();filterApps();appsPosition=0;appsOffset=0;++appsGeneration;appsLoading=false;
            showSystem.setTrackTintList(ColorStateList.valueOf(checked?accent():muted()));
        });
        row.addView(showSystem);appsSettings.addView(row);
    }
    private void settingsFooter(LinearLayout parent){
        LinearLayout foot=vertical();
        foot.addView(button("О программе   •   "+BuildConfig.VERSION_NAME+"   ›",false,this::showAboutDialog),new LinearLayout.LayoutParams(-1,-2));
        parent.addView(foot,new LinearLayout.LayoutParams(-1,-2));
    }
    private void addUpdateCapsule(LinearLayout parent){
        gap(parent,12);
        updateCapsule=new FrameLayout(this);
        updateCapsule.setBackground(glass(true,25));
        updateCapsule.setClipToOutline(true);
        updateCapsule.setClickable(true);updateCapsule.setFocusable(true);pressMotion(updateCapsule);
        // Full-width progress is drawn inside the same fixed-size capsule.
        progress=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);
        progress.setMax(100);
        GradientDrawable fill=gradient(dark?"#D6BD519B":"#DBBE78B4",dark?"#D68F6BD1":"#D9A48BDB",25);
        ClipDrawable clip=new ClipDrawable(fill,Gravity.LEFT,ClipDrawable.HORIZONTAL);
        LayerDrawable layers=new LayerDrawable(new android.graphics.drawable.Drawable[]{
            new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT),clip});
        layers.setId(0,android.R.id.background);layers.setId(1,android.R.id.progress);
        progress.setProgressDrawable(layers);
        progress.setIndeterminateTintList(ColorStateList.valueOf(accent()));
        progress.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        progress.setVisibility(View.INVISIBLE);
        updateCapsule.addView(progress,new FrameLayout.LayoutParams(-1,-1));
        updateText=text("Обновления",15,selectedText(),true);
        updateText.setGravity(Gravity.CENTER);
        updateText.setSingleLine(true);
        updateText.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        updateCapsule.addView(updateText,new FrameLayout.LayoutParams(-1,-1));
        updateCapsule.setOnClickListener(v->{
            switch(updatePhase){
                case IDLE:check();break;
                case AVAILABLE:download();break;
                case READY:install();break;
                default:break;
            }
        });
        parent.addView(updateCapsule,new LinearLayout.LayoutParams(-1,dp(50)));
        refreshUpdateCapsule();
    }
    private void refreshUpdateCapsule(){
        if(updateCapsule==null||updateText==null||progress==null)return;
        String label;
        switch(updatePhase){
            case CHECKING:label="Проверка";break;
            case AVAILABLE:label=release==null?"Скачать":"Скачать "+release.name.replaceFirst("^v(?=[0-9])","");break;
            case DOWNLOADING:label=percent>=100?"Проверка APK":percent<0?"Загрузка…":"Загрузка  "+percent+"%";break;
            case READY:label="Установить";break;
            default:label="Обновления";break;
        }
        boolean loading=updatePhase==UpdatePhase.DOWNLOADING;
        progress.setVisibility(loading?View.VISIBLE:View.INVISIBLE);
        if(loading){
            progress.setIndeterminate(percent<0);
            if(percent>=0)progress.setProgress(Math.min(100,percent),true);
        }else{progress.setIndeterminate(false);progress.setProgress(0);}
        if(displayedUpdatePhase!=null&&displayedUpdatePhase!=updatePhase){
            updateText.animate().cancel();updateText.setAlpha(.35f);
            updateText.animate().alpha(1f).setDuration(170).setInterpolator(new DecelerateInterpolator()).start();
        }
        displayedUpdatePhase=updatePhase;updateText.setText(label);
        updateCapsule.setContentDescription(label);
        updateCapsule.setEnabled(updatePhase!=UpdatePhase.CHECKING&&!loading);
    }
    private void showAboutDialog(){
        if(isFinishing()||isDestroyed()||(aboutDialog!=null&&aboutDialog.isShowing()))return;
        android.app.Dialog dialog=new android.app.Dialog(this);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        aboutDialog=dialog;
        LinearLayout panel=glassDialogPanel();
        panel.addView(text("О программе",21,fg(),true));
        gap(panel,14);
        ScrollView scroll=new ElasticScrollView(this,false);
        scroll.setVerticalScrollBarEnabled(false);
        LinearLayout c=vertical();c.setGravity(Gravity.CENTER_HORIZONTAL);
        scroll.addView(c,new ScrollView.LayoutParams(-1,-2));
        panel.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        ImageView image=new ImageView(this);image.setImageResource(R.drawable.ic_scm);
        c.addView(image,new LinearLayout.LayoutParams(dp(88),dp(88)));
        gap(c,8);c.addView(text("SCM",30,fg(),true));gap(c,7);
        TextView version=text("Версия "+BuildConfig.VERSION_NAME,15,accent(),true);
        pad(version,10);version.setBackground(glass(false,20));c.addView(version);
        gap(c,14);c.addView(text("Создатель: josywtf",17,fg(),true));gap(c,6);
        TextView description=text("Ярлыки быстрых настроек Android",14,muted(),false);
        description.setGravity(Gravity.CENTER);c.addView(description);
        addUpdateCapsule(c);
        addButton(c,"GitHub",false,()->startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse("https://github.com/"+Updater.REPO))));
        gap(panel,14);
        panel.addView(button("Закрыть",false,dialog::dismiss),new LinearLayout.LayoutParams(-1,-2));
        dialog.setOnDismissListener(d->{
            if(aboutDialog==dialog){
                aboutDialog=null;
                updateText=null;updateCapsule=null;progress=null;displayedUpdatePhase=null;
            }
        });
        showGlassDialog(dialog,panel);
    }
    private void changeTheme(boolean value){
        if(updateBusy){toast("Сначала завершите загрузку");return;}
        if(dark==value)return;
        prefs.edit().putBoolean("dark",value).apply();recreate();
    }
    private void maybePromptPermissions(){
        if(!resumed||isFinishing()||isDestroyed()||permissionDialog||promptInFlight||(aboutDialog!=null&&aboutDialog.isShowing()))return;
        if(!RateController.ready()&&!shizukuAsked){requestShizuku();return;}
        if(monitorPermissionOnly&&RateController.ready()){
            monitorPermissionOnly=false;
            if(!Settings.canDrawOverlays(this)){requestMonitorPermission(false);return;}
        }
        offerInstallPermission();
    }
    void requestShizuku(){
        if(permissionDialog||promptInFlight)return;
        shizukuAsked=true;
        try{
            if(RateController.ready()){syncTile();syncMonitor();maybePromptPermissions();return;}
            if(Shizuku.pingBinder()&&!Shizuku.shouldShowRequestPermissionRationale()){
                promptInFlight=true;Shizuku.requestPermission(SHIZUKU_REQUEST);return;
            }
        }catch(Exception e){promptInFlight=false;}
        permissionDialog=true;
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle("Подключите Shizuku")
            .setMessage("Для управления ярлыками запустите Shizuku и предоставьте SCM доступ. Если доступ ранее отклонён, разрешите SCM в списке приложений Shizuku.")
            .setPositiveButton("Открыть Shizuku",(d,w)->openShizuku())
            .setNegativeButton("Позже",null).create();
        dialog.setOnDismissListener(d->{permissionDialog=false;if(!externalPermission)maybePromptPermissions();});
        showAnimatedDialog(dialog);
    }
    private void openShizuku(){
        Intent i=getPackageManager().getLaunchIntentForPackage("moe.shizuku.privileged.api");
        if(i==null)i=new Intent(Intent.ACTION_VIEW,Uri.parse("https://shizuku.rikka.app/download/"));
        try{externalPermission=true;startActivity(i);}catch(Exception e){externalPermission=false;toast("Установите Shizuku вручную");}
    }
    private void offerInstallPermission(){
        if(!resumed||permissionDialog||promptInFlight||externalPermission||installAsked||getPackageManager().canRequestPackageInstalls()||isFinishing()||isDestroyed())return;
        installAsked=true;permissionDialog=true;
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle("Обновления SCM").setMessage("Разрешите установку из SCM, чтобы обновлять приложение напрямую из GitHub.")
            .setPositiveButton("Разрешить",(d,w)->openInstallSettings()).setNegativeButton("Позже",null).create();
        dialog.setOnDismissListener(d->permissionDialog=false);showAnimatedDialog(dialog);
    }
    private void openInstallSettings(){
        try{externalPermission=true;startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,Uri.parse("package:"+getPackageName())));}
        catch(Exception e){externalPermission=false;toast("Откройте разрешение установки неизвестных приложений в настройках Android");}
    }
    private void check(){
        if(updateBusy||updatePhase!=UpdatePhase.IDLE)return;
        updateBusy=true;release=null;downloaded=null;percent=-1;
        updatePhase=UpdatePhase.CHECKING;refreshUpdateCapsule();
        updates.execute(()->{
            try{Updater.Release r=Updater.check();runOnUiThread(()->{
                if(isDestroyed()||isFinishing())return;
                release=r;updateBusy=false;
                updatePhase=r==null?UpdatePhase.IDLE:UpdatePhase.AVAILABLE;
                refreshUpdateCapsule();
                toast(r==null?"Обновлений нет":"Доступно обновление "+r.name);
            });}catch(Exception e){updateError(e,false);}
        });
    }
    private void download(){
        if(updateBusy||release==null||updatePhase!=UpdatePhase.AVAILABLE)return;
        Updater.Release selected=release;updateBusy=true;percent=0;
        updatePhase=UpdatePhase.DOWNLOADING;refreshUpdateCapsule();
        updates.execute(()->{
            try{
                File f=Updater.download(getApplicationContext(),selected,(p,s)->runOnUiThread(()->{
                    if(isDestroyed()||isFinishing())return;
                    percent=p;refreshUpdateCapsule();
                }));
                runOnUiThread(()->{
                    if(isDestroyed()||isFinishing())return;
                    downloaded=f;percent=100;updateBusy=false;
                    updatePhase=UpdatePhase.READY;refreshUpdateCapsule();
                });
            }catch(Exception e){updateError(e,true);}
        });
    }
    private void updateError(Exception e,boolean wasDownload){
        runOnUiThread(()->{
            if(isDestroyed()||isFinishing())return;
            updateBusy=false;percent=-1;downloaded=null;
            updatePhase=wasDownload&&release!=null?UpdatePhase.AVAILABLE:UpdatePhase.IDLE;
            refreshUpdateCapsule();
            toast("Ошибка: "+(e.getMessage()==null?"не удалось выполнить операцию":e.getMessage()));
        });
    }
    private void install(){
        if(downloaded==null||release==null||updatePhase!=UpdatePhase.READY)return;
        if(!downloaded.isFile()){downloaded=null;updatePhase=UpdatePhase.AVAILABLE;refreshUpdateCapsule();toast("Файл удалён. Скачайте обновление повторно");return;}
        if(!getPackageManager().canRequestPackageInstalls()){openInstallSettings();return;}
        try{
            Updater.verify(this,downloaded,release.code);
            Uri uri=FileProvider.getUriForFile(this,getPackageName()+".updates",downloaded);
            Intent i=new Intent(Intent.ACTION_VIEW).setDataAndType(uri,"application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(i);
        }catch(Exception e){toast("Не удалось установить: "+e.getMessage());}
    }
    private void showAnimatedDialog(android.app.Dialog dialog){
        Window window=dialog.getWindow();if(window!=null)window.setWindowAnimations(R.style.ScmDialogAnimation);
        dialog.show();
        if(dialog instanceof AlertDialog){
            AlertDialog alert=(AlertDialog)dialog;
            if(window!=null){window.setBackgroundDrawable(controlGlass(false,26));window.setDimAmount(.28f);}
            for(int id:new int[]{AlertDialog.BUTTON_POSITIVE,AlertDialog.BUTTON_NEGATIVE,AlertDialog.BUTTON_NEUTRAL}){
                Button b=alert.getButton(id);if(b!=null)b.setTextColor(accent());
            }
            TextView message=alert.findViewById(android.R.id.message);if(message!=null)message.setTextColor(fg());
            int titleId=getResources().getIdentifier("alertTitle","id","android");
            if(titleId!=0){View title=alert.findViewById(titleId);if(title instanceof TextView)((TextView)title).setTextColor(fg());}
        }
    }
    void toast(String msg){Toast.makeText(this,msg,Toast.LENGTH_SHORT).show();}
}
