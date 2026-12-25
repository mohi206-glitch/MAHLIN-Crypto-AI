package com.mahlin.crypto;

import android.Manifest;
import android.app.*;
import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.os.*;
import android.text.*;
import android.view.*;
import android.widget.*;
import java.util.*;
import java.util.concurrent.*;
import java.math.BigDecimal;

public class MainActivity extends androidx.fragment.app.FragmentActivity {
    int BG=0xfff3f7f6,PANEL=0xffffffff,GOLD=0xff087e76,INK=0xff172c33,
        MUTED=0xff63777d,GREEN=0xff087f5b,RED=0xffc33e51,LINE=0xffe2eae9,SOFT=0xffe2f1ef,ACTIVE=0xff087e76;
    boolean dark=false,boll=false,emaOverlay=true,levelOverlay=true,planOverlay=true,chartFull=false,detailFuture=false;String chartSub="Volume",detailTab="chart";
    CandleChart.State chartState=new CandleChart.State();
    LinearLayout brand; CandleChart chartView;
    String demoMarket=PaperSignal.SPOT,demoTab="opportunities",demoSymbol="BTC";
    int robotHours=8;
    double demoMargin=10,demoRisk=.5;
    boolean demoManaged=false,robotManaged=false,robotConfirm=false;
    PaperBacktest.Result backFixed,backManaged;String backKey="",backError="";boolean backRunning=false;TextView candleCountdown;String displayedPosition="";
    boolean demoBusy=false,demoScanning=false,demoCycling=false;
    final LinkedHashMap<String,PaperSignal.Plan> demoPlans=new LinkedHashMap<>();
    final HashMap<String,PaperMarket.Price> demoPrices=new HashMap<>();
    String demoError="";long demoScanRequest=0;
    boolean demoQuoteLoading=false;
    final HashMap<String,TextView> demoPriceViews=new HashMap<>();
    int tabPage=0;long tabBatchToken=0;
    final HashMap<String,Long> tabFetched=new HashMap<>();
    final HashMap<String,TextView> tabPriceViews=new HashMap<>();
    List<Market.TabMarket> tabVisible=new ArrayList<>();
    Future<?> tabBatch;
    final Runnable demoTick=new Runnable(){public void run(){
        if(foreground&&!isDestroyed()&&!isFinishing()){
            try{PaperLedger.Account a=PaperStore.load(MainActivity.this);if(!a.open.isEmpty()||a.auto)runDemoCycle();}catch(Exception ignored){}
            if(page.equals("demo")&&demoTab.equals("opportunities"))refreshDemoQuotes();
        }
        handler.postDelayed(this,30000);
    }};
    final LiveFeed stream=new LiveFeed();
    interface PaintTick{void update(LiveFeed.Tick t,boolean fresh);}
    static final class Binding{
        final View view;final PaintTick paint;
        Binding(View view,PaintTick paint){this.view=view;this.paint=paint;}
    }
    final Map<String,Binding> bindings=new LinkedHashMap<>();
    void bind(String id,View v,PaintTick paint){bindings.put(id,new Binding(v,paint));}
    void liveLine(LinearLayout parent,String id){
        TextView line=text(auto?"در انتظار قیمت زنده":"دریافت خودکار خاموش",13,MUTED);put(parent,line);
        bind(id,line,(t,fresh)->{
            line.setTextColor(fresh?GREEN:MUTED);
            line.setText(fresh?"● زنده  "+val(t.price)+"  • "+clock(t.time):"قیمت زنده در دسترس نیست");
        });
    }
    void paintStream(){
        if(!foreground||!auto||bindings.isEmpty()){stream.stop();return;}
        Set<String> visible=new LinkedHashSet<>();
        Rect rect=new Rect();
        for(Map.Entry<String,Binding> e:bindings.entrySet())
            if(e.getValue().view.getGlobalVisibleRect(rect))visible.add(e.getKey());
        stream.sync(visible);
        long now=System.currentTimeMillis();
        for(String id:visible){
            LiveFeed.Tick t=stream.get(id);
            bindings.get(id).paint.update(t,t!=null&&t.fresh(now));
        }
    }
    final Runnable chartClock=new Runnable(){public void run(){
        paintStream();
        if(foreground&&page.equals("detail")&&candleCountdown!=null&&detail!=null)candleCountdown.setText(candleTimer(detail));
        handler.postDelayed(this,1000);
    }};
    String candleTimer(Indicators.Result r){
        long ms=r.time+PaperSignal.period(frame)-System.currentTimeMillis();
        if(ms<=0)return "کندل بعدی احتمالاً بسته شده؛ تازه‌سازی";
        if(ms>PaperSignal.period(frame))return "زمان دستگاه و کندل هماهنگ نیست";
        long sec=(ms+999)/1000;
        return String.format(Locale.US,"تا بسته‌شدن کندل بعدی (تخمینی): %02d:%02d:%02d",sec/3600,(sec/60)%60,sec%60);
    }
    final LinkedHashMap<String,Indicators.Result> frameResults=new LinkedHashMap<>();
    final HashMap<String,String> frameErrors=new HashMap<>();
    Future<?> compareTask;boolean comparing;long compareRequest;
    void palette(){dark=WatchSettings.prefs(this).getBoolean("dark",false);
        if(dark){BG=0xff101b20;PANEL=0xff19282d;GOLD=0xff54d3c4;INK=0xffedf5f5;MUTED=0xffa4babc;GREEN=0xff54d9a1;RED=0xffff8494;LINE=0xff304247;SOFT=0xff253b40;ACTIVE=0xff087e76;}
    }
    LinearLayout root, body, nav; TextView title,status; ScrollView scroll;
    final Handler handler=new Handler(Looper.getMainLooper());
    final ExecutorService exec=Executors.newFixedThreadPool(3);
    Market.Snapshot snapshot; List<Market.TabMarket> localMarkets;
    final Map<String,Market.Trade> localQuotes=new HashMap<>();
    final Map<String,String> localErrors=new HashMap<>();
    String page="watch", sort="volume", query="", tabQuery="", selected="BTC", selectedSymbol="BTCUSDT", frame="1h", detailBack="watch";
    int marketLimit=40,tabLimit=40;boolean liquidOnly=false;
    EditText marketSearch; Runnable marketUpdate; Button marketRefresh; TextView marketError;
    Future<?> detailTask;
    String toobitError="",tabError="",detailError="";
    boolean toobitLoading,tabLoading,detailLoading,localLoading;
    Indicators.Result detail; long detailRequest;
    boolean foreground, auto=true;
    int tabQuoteMode=0;
    static final long REFRESH_MS=15000L;
    final ExecutorService prices=Executors.newSingleThreadExecutor();
    long lastTabTick;
    final Runnable tick=new Runnable(){public void run(){
        if(foreground&&!isDestroyed()){
            updateStatus();
            if(auto&&("watch".equals(page)||"market".equals(page)))refreshToobit();
            else if(auto&&page.equals("detail")&&detail!=null&&!detailLoading&&
                    System.currentTimeMillis()>detail.time+PaperSignal.period(frame)+1500)loadDetail();
            else if(SystemClock.elapsedRealtime()-lastTabTick>=60000L){
                lastTabTick=SystemClock.elapsedRealtime();
                if(page.equals("alerts"))render();
                else if(page.equals("tab")&&auto&&!tabVisible.isEmpty())fetchTabPage(false);
            }
        }
        handler.postDelayed(this,REFRESH_MS);
    }};
    static String clock(long t){return new java.text.SimpleDateFormat("HH:mm:ss",Locale.US).format(new Date(t));}
    boolean needsPrices(){
        return snapshot==null||!toobitError.isEmpty()||!snapshot.fresh(System.currentTimeMillis())||
            System.currentTimeMillis()-snapshot.received>=REFRESH_MS;
    }
    @Override public void onCreate(Bundle b){
        palette();setTheme(dark?android.R.style.Theme_Material_NoActionBar:android.R.style.Theme_Material_Light_NoActionBar);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        super.onCreate(b);
        restored = b;
        lock = new EntryLock(this, new PinStore(this, pinKeys()));
        lock.show(false);
    }

    private Bundle restored;
    EntryLock lock;
    private AlertDialog dialog;
    private boolean active;
    PinStore.Keys pinKeys() { return PinStore::deviceKey; }

    @Override protected void onResume() {
        super.onResume();
        active = true;
        lock.resume();
    }

    @Override protected void onPause() {
        active = false;
        foreground = false;
        if (dialog != null) { dialog.dismiss(); dialog = null; }
        lock.show(false);
        super.onPause();
    }

    void openMarket() {
        if (!active || isFinishing() || isDestroyed()) return;
        lock.clear();
        if (root == null) {
            initializeMarket(restored);
            restored = null;
        } else setContentView(root);
        startMarket();
    }

    private void initializeMarket(Bundle b) {
        lev=WatchSettings.prefs(this).getInt("lev27",1);demoRisk=WatchSettings.prefs(this).getFloat("demoRisk",.5f);demoManaged=WatchSettings.prefs(this).getBoolean("demoManaged",false);robotManaged=WatchSettings.prefs(this).getBoolean("robotManaged",false);robotConfirm=WatchSettings.prefs(this).getBoolean("robotConfirm",false);if(b!=null){
            page=b.getString("page","watch");selected=b.getString("selected","BTC");selectedSymbol=b.getString("symbol","BTCUSDT");frame=b.getString("frame","1h");detailBack=b.getString("back","watch");
            detailTab=b.getString("detailTab","chart");detailFuture=b.getBoolean("detailFuture");demoMarket=b.getString("demoMarket",PaperSignal.SPOT);demoTab=b.getString("demoTab","opportunities");demoSymbol=b.getString("demoSymbol","BTC");demoMargin=b.getDouble("demoMargin",10);robotHours=b.getInt("robotHours",8);demoRisk=b.getDouble("demoRisk",demoRisk);demoManaged=b.getBoolean("demoManaged",demoManaged);robotManaged=b.getBoolean("robotManaged",robotManaged);robotConfirm=b.getBoolean("robotConfirm",robotConfirm);chartFull=b.getBoolean("chartFull");chartSub=b.getString("chartSub","Volume");boll=b.getBoolean("boll");emaOverlay=b.getBoolean("ema",true);levelOverlay=b.getBoolean("levels",true);
            query=b.getString("query","");sort=b.getString("sort","volume");tabQuery=b.getString("tabQuery","");tabQuoteMode=b.getInt("tabQuoteMode");
            chartState.visible=b.getInt("visible");chartState.end=b.getInt("end");chartState.chosen=b.getInt("chosen",-1);
        }getWindow().setStatusBarColor(BG);getWindow().setNavigationBarColor(BG);
        getWindow().getDecorView().setSystemUiVisibility(dark?0:View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR|(Build.VERSION.SDK_INT>=26?View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR:0));
        auto=WatchSettings.prefs(this).getBoolean("auto",true);
        snapshot=SnapshotCache.load(this);
        root=vertical();root.setFocusableInTouchMode(true);root.setBackgroundColor(BG);root.setPadding(dp(12),dp(8),dp(12),dp(4));root.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);setContentView(root);
        brand=horizontal();brand.setGravity(Gravity.CENTER_VERTICAL);
        title=text("MAHLIN",25,INK);title.setTypeface(null,Typeface.BOLD);
        brand.addView(title,new LinearLayout.LayoutParams(0,-2,1));
        TextView version=text("پایش بازار  •  "+getString(R.string.mahlin_version_name),12,GOLD);brand.addView(version);root.addView(brand);
        status=text("در حال اتصال...",12,MUTED);status.setPadding(dp(10),dp(8),dp(10),dp(8));status.setBackground(bg(SOFT,10));root.addView(status);
        nav=horizontal();nav.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);nav.setBackground(bg(PANEL,14));nav.setPadding(dp(2),dp(3),dp(2),dp(3));makeNav();
        scroll=new ScrollView(this);scroll.setFillViewport(false);scroll.setClipToPadding(false);scroll.setVerticalScrollBarEnabled(false);
        body=vertical();body.setPadding(0,dp(8),0,dp(18));scroll.addView(body);
        root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));root.addView(nav,new LinearLayout.LayoutParams(-1,-2));
        render();root.requestFocus();if(page.equals("detail"))loadDetail();else if(page.equals("tab"))refreshTab();else if(page.equals("watch")||page.equals("market"))refreshToobit();handler.postDelayed(demoTick,3000);handler.postDelayed(chartClock,1000);
    }
    private void startMarket(){foreground=true;handler.removeCallbacks(tick);handler.postDelayed(tick,REFRESH_MS);updateStatus();if(page.equals("alerts")||page.equals("demo"))render();
        try{PaperLedger.Account a=PaperStore.load(this);if(a.auto||!a.open.isEmpty())PaperJob.schedule(this);if(a.auto&&System.currentTimeMillis()<a.autoUntil&&!PaperRunner.running)PaperRunner.start(this);}catch(Exception ignored){}
        if(needsPrices()&&auto&&!toobitLoading&&("watch".equals(page)||"market".equals(page)))refreshToobit();
    }
    @Override public void onBackPressed(){if(lock.visible()){finish();return;}if(page.equals("detail")&&chartFull){chartFull=false;render();return;}if(page.equals("detail"))go(detailBack);else if(!page.equals("watch"))go("watch");else super.onBackPressed();}
    @Override protected void onSaveInstanceState(Bundle b){
        if(root==null && restored!=null)b.putAll(restored);
        super.onSaveInstanceState(b);if(root==null)return;
        b.putString("page",page);b.putString("selected",selected);b.putString("symbol",selectedSymbol);b.putString("frame",frame);b.putString("back",detailBack);b.putString("detailTab",detailTab);b.putBoolean("detailFuture",detailFuture);b.putString("demoMarket",demoMarket);b.putString("demoTab",demoTab);b.putString("demoSymbol",demoSymbol);b.putDouble("demoMargin",demoMargin);b.putInt("robotHours",robotHours);b.putDouble("demoRisk",demoRisk);b.putBoolean("demoManaged",demoManaged);b.putBoolean("robotManaged",robotManaged);b.putBoolean("robotConfirm",robotConfirm);b.putBoolean("chartFull",chartFull);b.putString("chartSub",chartSub);b.putBoolean("boll",boll);b.putBoolean("ema",emaOverlay);b.putBoolean("levels",levelOverlay);b.putString("query",query);b.putString("sort",sort);b.putString("tabQuery",tabQuery);b.putInt("tabQuoteMode",tabQuoteMode);b.putInt("visible",chartState.visible);b.putInt("end",chartState.end);b.putInt("chosen",chartState.chosen);
    }
    @Override protected void onStop(){foreground=false;stream.stop();handler.removeCallbacks(tick);super.onStop();}
    @Override protected void onDestroy(){handler.removeCallbacksAndMessages(null);prices.shutdownNow();exec.shutdownNow();super.onDestroy();}
    int dp(float x){return (int)(getResources().getDisplayMetrics().density*x+.5f);}
    LinearLayout vertical(){LinearLayout l=new LinearLayout(this);l.setOrientation(LinearLayout.VERTICAL);return l;}
    LinearLayout horizontal(){LinearLayout l=new LinearLayout(this);l.setOrientation(LinearLayout.HORIZONTAL);return l;}
    TextView text(String s,int size,int color){TextView v=new TextView(this);v.setText(s);v.setTextDirection(View.TEXT_DIRECTION_FIRST_STRONG);v.setTextSize(size);v.setTextColor(color);v.setPadding(0,dp(2),0,dp(2));return v;}
    GradientDrawable bg(int color,int corner){GradientDrawable g=new GradientDrawable();g.setColor(color);g.setCornerRadius(dp(corner));return g;}
    void put(LinearLayout parent,View v){parent.addView(v,new LinearLayout.LayoutParams(-1,-2));}
    void heading(String s){TextView t=text(s,19,INK);t.setGravity(Gravity.RIGHT);t.setTypeface(null,Typeface.BOLD);t.setPadding(0,dp(13),0,dp(6));put(body,t);}
    void note(String s){TextView t=text(s,12,MUTED);t.setGravity(Gravity.RIGHT);t.setLineSpacing(dp(2),1);put(body,t);}
    LinearLayout card(LinearLayout parent){LinearLayout c=vertical();GradientDrawable surface=bg(PANEL,13);surface.setStroke(dp(1),LINE);c.setBackground(surface);c.setPadding(dp(12),dp(10),dp(12),dp(10));
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.bottomMargin=dp(7);parent.addView(c,lp);return c;}
    Button btn(String label,Runnable action){Button b=new Button(this);b.setText(label);b.setAllCaps(false);b.setTextSize(13);b.setTextColor(INK);b.setBackgroundTintList(null);b.setBackground(bg(SOFT,10));b.setMinimumWidth(0);b.setMinWidth(0);b.setMinimumHeight(dp(44));b.setMinHeight(dp(44));b.setGravity(Gravity.CENTER);b.setPadding(dp(8),dp(7),dp(8),dp(7));b.setOnClickListener(v->action.run());return b;}
    void option(LinearLayout row,String label,boolean active,Runnable click){Button b=btn(label,click);if(active){b.setBackground(bg(ACTIVE,9));b.setTextColor(0xffffffff);}
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(0,-2,1);p.setMargins(dp(2),dp(4),dp(2),dp(4));row.addView(b,p);}
    void navItem(String kind,String label,boolean active,Runnable action){
        LinearLayout tile=vertical();tile.setGravity(Gravity.CENTER);tile.setBackground(bg(active?SOFT:PANEL,11));tile.setPadding(dp(3),dp(7),dp(3),dp(6));tile.setMinimumHeight(dp(57));
        NavGlyph icon=new NavGlyph(this,kind,active?GOLD:MUTED);
        tile.addView(icon,new LinearLayout.LayoutParams(dp(23),dp(23)));
        TextView name=text(label,12,active?GOLD:MUTED);name.setGravity(Gravity.CENTER);name.setTypeface(null,active?Typeface.BOLD:Typeface.NORMAL);name.setPadding(0,dp(4),0,0);put(tile,name);
        tile.setContentDescription(label);tile.setFocusable(true);tile.setClickable(true);tile.setOnClickListener(v->action.run());
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-2,1);lp.setMargins(dp(2),0,dp(2),0);nav.addView(tile,lp);
    }
    void makeNav(){
        nav.removeAllViews();navItem("watch","منتخب",page.equals("watch")||(page.equals("detail")&&detailBack.equals("watch")),()->go("watch"));
        navItem("market","بازار",page.equals("market")||(page.equals("detail")&&detailBack.equals("market")),()->go("market"));
        navItem("tab","تبدیل",page.equals("tab"),()->go("tab"));navItem("demo","دمو",page.equals("demo")||(page.equals("detail")&&detailBack.equals("demo")),()->go("demo"));navItem("alerts","هشدار",page.equals("alerts"),()->go("alerts"));
    }
    void chartControls(LinearLayout parent,String[] labels,boolean[] active,java.util.function.IntConsumer click){
        LinearLayout row=horizontal();row.setGravity(Gravity.CENTER_VERTICAL);
        for(int i=0;i<labels.length;i++){
            final int k=i;Button b=btn(labels[i],()->click.accept(k));b.setTextSize(12);b.setMinimumHeight(dp(38));b.setMinHeight(dp(38));b.setPadding(dp(4),dp(5),dp(4),dp(5));
            if(active!=null&&i<active.length&&active[i]){b.setBackground(bg(ACTIVE,9));b.setTextColor(0xffffffff);}
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-2,1);lp.setMargins(dp(2),dp(2),dp(2),dp(2));row.addView(b,lp);
        }
        put(parent,row);
    }
    void go(String p){if(!p.equals("tab")){tabBatchToken++;if(tabBatch!=null)tabBatch.cancel(true);}chartFull=false;if(page.equals("detail")&&!p.equals("detail")){detailRequest++;compareRequest++;comparing=false;if(compareTask!=null)compareTask.cancel(true);if(detailTask!=null)detailTask.cancel(true);}page=p;scroll.scrollTo(0,0);makeNav();render();if(p.equals("tab")&&localMarkets==null&&!tabLoading)refreshTab();else if((p.equals("market")||p.equals("watch"))&&needsPrices()&&!toobitLoading)refreshToobit();else if(p.equals("demo")){try{PaperLedger.Account a=PaperStore.load(this);if(a.auto||!a.open.isEmpty())runDemoCycle();}catch(Exception ignored){}}}
    void render(){
        if(isFinishing()||isDestroyed())return;
        int y=scroll.getScrollY();boolean full=page.equals("detail")&&chartFull;
        boolean detailPage=page.equals("detail");brand.setVisibility(detailPage?View.GONE:View.VISIBLE);status.setVisibility(detailPage||page.equals("demo")||page.equals("tab")?View.GONE:View.VISIBLE);nav.setVisibility(full?View.GONE:View.VISIBLE);
        root.setPadding(full?dp(3):dp(12),full?dp(2):dp(8),full?dp(3):dp(12),dp(4));body.setPadding(0,dp(4),0,dp(14));chartView=null;candleCountdown=null;
        bindings.clear();makeNav();body.removeAllViews();marketSearch=null;marketUpdate=null;marketRefresh=null;marketError=null;
        updateStatus();
        switch(page){case "market": showMarket();break;case "tab":showTab();break;case "demo":showDemo();break;case "detail":showDetail();break;case "alerts":showAlerts();break;default:showWatch();}
        if(y>0&&!full)scroll.post(()->scroll.scrollTo(0,y));
    }
    void updateStatus(){
        if(status==null)return;
        long now=System.currentTimeMillis();
        boolean stale=snapshot!=null&&(!snapshot.fresh(now)||!toobitError.isEmpty());
        String label=snapshot==null?"بدون داده":snapshot.rows.size()+" از "+snapshot.expected+" بازار • "+(stale?"داده قبلی ":"دریافت ")+clock(snapshot.received);
        if(snapshot!=null&&snapshot.cachedCatalog)label+=" • فهرست ذخیره‌شده";
        if(!auto)label+=" • خودکار خاموش";
        status.setText("Toobit | "+label+(toobitLoading?" • در حال دریافت":""));
        status.setTextColor(stale||(!toobitError.isEmpty())?GOLD:MUTED);
    }
    void updateMarketUI(){
        updateStatus();
        if(page.equals("market")&&marketUpdate!=null){
            marketRefresh.setText(toobitLoading?"در حال دریافت...":"به‌روزرسانی بازار");marketRefresh.setEnabled(!toobitLoading);
            marketError.setText(toobitError.isEmpty()?"":"خطای توبیت: "+toobitError+" • داده قبلی در صورت وجود");
            marketError.setVisibility(toobitError.isEmpty()?View.GONE:View.VISIBLE);
            if(!toobitLoading)marketUpdate.run();
        }else if(page.equals("watch"))render();
    }
    static String time(long t){return new java.text.SimpleDateFormat("MM/dd  HH:mm",Locale.US).format(new Date(t));}
    static String price(String p){try{return new BigDecimal(p).stripTrailingZeros().toPlainString();}catch(Exception e){return p;}}
    static String n(double a){return Double.isFinite(a)?String.format(Locale.US,"%.2f",a):"—";}
    static String p(double a){if(!Double.isFinite(a))return "—";return String.format(Locale.US,"%+.2f%%",a);}
    static String val(double a){return Double.isFinite(a)?BigDecimal.valueOf(a).round(new java.math.MathContext(8)).stripTrailingZeros().toPlainString():"—";}
    static String volume(double v){return v>=1000000?n(v/1000000)+"M":v>=1000?n(v/1000)+"K":n(v);}
    void refreshToobit(){
        if(toobitLoading)return;toobitLoading=true;updateMarketUI();
        prices.execute(()->{try{
            Market.Snapshot s=Market.toobit(true);
            handler.post(()->{if(isDestroyed())return;
                if(snapshot!=null&&snapshot.latestTrade>s.latestTrade&&snapshot.fresh(System.currentTimeMillis()))
                    toobitError="پاسخ قدیمی‌تر از آخرین قیمت‌ها بود";
                else{snapshot=s;toobitError="";exec.execute(()->SnapshotCache.save(this,s));}
                toobitLoading=false;updateMarketUI();
            });}
        catch(Exception e){handler.post(()->{if(isDestroyed())return;toobitError=message(e);toobitLoading=false;updateMarketUI();});}});
    }
    static String message(Exception e){
        for(Throwable t=e;t!=null;t=t.getCause()){
            if("Stale ticker".equals(t.getMessage()))return "قیمت‌ها قدیمی‌اند؛ ساعت خودکار گوشی و اتصال را بررسی کن";
            if(t instanceof java.net.ConnectException)return "اتصال به سرور برقرار نشد";
            if(t instanceof Market.HttpError){int code=((Market.HttpError)t).status;return code==429||code==418?"محدودیت درخواست؛ کمی بعد تلاش کن":"پاسخ سرور HTTP "+code;}
            if(t instanceof java.net.SocketTimeoutException)return "پایان مهلت اتصال";
            if(t instanceof java.net.UnknownHostException)return "دسترسی به آدرس سرور برقرار نیست";
            if(t instanceof javax.net.ssl.SSLException)return "خطای امنیت ارتباط TLS";
        }
        String m=e.getMessage();if(m!=null&&(m.contains("Stale")||m.contains("irregular")||m.contains("Need 55")))return "تاریخچه کافی، تازه یا پیوسته نیست";
        return "دریافت یا اعتبارسنجی داده ناموفق";
    }
    void refreshButton(){Button b=btn(toobitLoading?"در حال دریافت...":"به‌روزرسانی بازار",this::refreshToobit);b.setEnabled(!toobitLoading);put(body,b);
        if(!toobitError.isEmpty())note("خطای توبیت: "+toobitError+(snapshot!=null?"؛ آخرین داده موفق نمایش داده می‌شود":""));}
    void showWatch(){
        heading("فهرست پایش | Toobit / USDT");refreshButton();
        put(body,btn("مدیریت ارزهای منتخب",()->go("market")));
        note("برای افزودن یا حذف ارز، وارد تحلیل آن شو. این فهرست موجودی حساب نیست.");
        if(WatchSettings.watch(this).isEmpty())note("فهرست خالی است؛ از کل بازار ارز انتخاب کن.");
        if(snapshot==null){note("داده بازار پس از اتصال نمایش داده می‌شود.");return;}
        heading("نمای کلی بازار");
        int up=0,down=0;for(Market.Quote q:snapshot.rows){if(!q.fresh(System.currentTimeMillis()))continue;if(q.change>0)up++;else if(q.change<0)down++;}
        LinearLayout c=card(body);put(c,text("رشد: "+up+"      افت: "+down+"      کل دریافت: "+snapshot.rows.size(),15,INK));
        heading("ارزهای منتخب");
        for(String coin:WatchSettings.watch(this)){Market.Quote q=snapshot.byBase.get(coin);if(q==null){LinearLayout missing=card(body);put(missing,text(coin+" • داده موجود نیست",15,MUTED));put(missing,btn("حذف از منتخب‌ها",()->{WatchSettings.toggle(this,coin);render();}));}else quoteRow(body,q,true);}
        note("برای نمودار و تحلیل هر ارز، روی آن بزن.");
    }
    void quoteRow(LinearLayout parent,Market.Quote q,boolean watch){
        LinearLayout c=card(parent), row=horizontal();row.setGravity(Gravity.CENTER_VERTICAL);
        TextView monogram=text(q.base.substring(0,Math.min(2,q.base.length())),12,GOLD);monogram.setTypeface(null,Typeface.BOLD);monogram.setGravity(Gravity.CENTER);monogram.setBackground(bg(SOFT,24));
        row.addView(monogram,new LinearLayout.LayoutParams(dp(37),dp(37)));
        LinearLayout name=vertical();name.setPadding(dp(8),0,dp(4),0);
        TextView symbol=text(q.base,16,INK);symbol.setTypeface(null,Typeface.BOLD);put(name,symbol);put(name,text("USDT",11,MUTED));row.addView(name,new LinearLayout.LayoutParams(0,-2,1));
        TextView priceView=text(price(q.price),16,INK);priceView.setGravity(Gravity.RIGHT|Gravity.CENTER_VERTICAL);priceView.setTypeface(null,Typeface.BOLD);row.addView(priceView,new LinearLayout.LayoutParams(0,-2,1.3f));put(c,row);
        LinearLayout meta=horizontal();meta.setGravity(Gravity.CENTER_VERTICAL);
        TextView vol=text("حجم: "+volume(q.volume)+" USDT",12,MUTED);meta.addView(vol,new LinearLayout.LayoutParams(0,-2,1));
        TextView change=text(p(q.change),13,q.change>0?GREEN:q.change<0?RED:MUTED);change.setGravity(Gravity.CENTER);change.setPadding(dp(9),dp(5),dp(9),dp(5));change.setBackground(bg(q.change>0?(dark?0xff1e3d35:0xffe4f5ef):q.change<0?(dark?0xff422b33:0xfffbe9ed):SOFT,8));
        meta.addView(change,new LinearLayout.LayoutParams(-2,-2));put(c,meta);
        TextView stamp=text("آخرین معامله • "+clock(q.closeTime),11,MUTED);put(c,stamp);
        if(!q.fresh(System.currentTimeMillis())){stamp.setText("قیمت قدیمی • "+time(q.closeTime));stamp.setTextColor(GOLD);}
        long[] shown={q.closeTime};
        bind(q.symbol,c,(t,fresh)->{
            boolean live=fresh&&t.time>=shown[0];
            if(live){
                shown[0]=t.time;priceView.setText(val(t.price));
                c.setContentDescription(q.base+" "+val(t.price)+" USDT");
            }
            stamp.setTextColor(live?GREEN:MUTED);
            stamp.setText((live?"● زنده • ":System.currentTimeMillis()-shown[0]>180000?"قدیمی • ":"آخرین معامله • ")+clock(shown[0]));
        });
        if(watch&&q.fresh(System.currentTimeMillis())&&q.change<=-WatchSettings.drop(this))put(c,text("هشدار: افت ۲۴ ساعته از آستانه انتخابی",12,RED));
        c.setOnClickListener(v->openDetail(q));c.setContentDescription(q.base+" "+q.price+" USDT "+p(q.change)+" تحلیل");
    }
    void showMarket(){
        heading("اسکن بازار اسپات | USDT");
        marketRefresh=btn(toobitLoading?"در حال دریافت...":"به‌روزرسانی بازار",this::refreshToobit);marketRefresh.setEnabled(!toobitLoading);put(body,marketRefresh);
        marketError=text(toobitError.isEmpty()?"":"خطای توبیت: "+toobitError,13,GOLD);marketError.setVisibility(toobitError.isEmpty()?View.GONE:View.VISIBLE);put(body,marketError);
        Switch live=new Switch(this);live.setText("قیمت زنده • آمار بازار هر ۱۵ ثانیه");live.setTextColor(INK);live.setChecked(auto);put(body,live);
        live.setOnCheckedChangeListener((b,x)->{auto=x;WatchSettings.prefs(this).edit().putBoolean("auto",x).apply();updateStatus();if(x)refreshToobit();else{stream.stop();render();}});
        note("تغییر و حجم معاملات در ۲۴ ساعت گذشته");
        Switch liquidity=new Switch(this);liquidity.setText("فقط حجم ۲۴ساعته ≥ ۱ میلیون تتر");liquidity.setTextColor(INK);liquidity.setChecked(liquidOnly);put(body,liquidity);
        liquidity.setOnCheckedChangeListener((b,x)->{liquidOnly=x;marketLimit=40;if(marketUpdate!=null)marketUpdate.run();});
        LinearLayout controls=horizontal();option(controls,"حجم",sort.equals("volume"),()->{sort="volume";marketLimit=40;render();});option(controls,"رشد",sort.equals("gain"),()->{sort="gain";marketLimit=40;render();});option(controls,"افت",sort.equals("loss"),()->{sort="loss";marketLimit=40;render();});put(body,controls);
        EditText search=new EditText(this);search.setSingleLine(true);search.setTextColor(INK);search.setHintTextColor(MUTED);search.setHint("جستجوی ارز، مثلاً SOL");search.setBackground(bg(PANEL,12));search.setPadding(dp(13),dp(10),dp(13),dp(10));search.setText(query);put(body,search);marketSearch=search;
        LinearLayout results=vertical();put(body,results); Runnable update=()->{
            bindings.clear();results.removeAllViews();if(snapshot==null)return;
            ArrayList<Market.Quote> list=new ArrayList<>(snapshot.rows);
            if(sort.equals("gain"))list.sort((a,b)->Double.compare(b.change,a.change));
            else if(sort.equals("loss"))list.sort((a,b)->Double.compare(a.change,b.change));
            else list.sort((a,b)->Double.compare(b.volume,a.volume));
            int count=0;String q=query.trim().toUpperCase(Locale.ROOT);
            for(Market.Quote x:list){if(!x.symbol.contains(q)&&!x.base.contains(q))continue;if(liquidOnly&&x.volume<1000000)continue;if(count<marketLimit)quoteRow(results,x,false);count++;}
            put(results,text("نمایش "+Math.min(marketLimit,count)+" از "+count+" نتیجه",12,MUTED));
            if(count>marketLimit)put(results,btn("نمایش ۴۰ بازار دیگر",()->{marketLimit+=40;if(marketUpdate!=null)marketUpdate.run();}));
        };marketUpdate=update;search.addTextChangedListener(new TextWatcher(){public void beforeTextChanged(CharSequence s,int a,int c,int f){}public void onTextChanged(CharSequence s,int st,int before,int count){query=s.toString();marketLimit=40;update.run();}public void afterTextChanged(Editable e){}});update.run();
    }
    void openDetail(Market.Quote q){detailBack=page;selected=q.base;selectedSymbol=q.symbol;detailFuture=false;frame="1h";frameResults.clear();frameErrors.clear();chartSub="Volume";detailTab="chart";chartFull=false;chartState=new CandleChart.State();page="detail";detail=null;detailError="";scroll.scrollTo(0,0);loadDetail();}
    void loadDetail(){
        long request=++detailRequest;String symbol=selectedSymbol,interval=frame;final boolean futures=detailFuture;if(detailTask!=null)detailTask.cancel(true);detail=null;detailLoading=true;detailError="";render();
        detailTask=exec.submit(()->{try{Indicators.Result r=futures?PaperMarket.technical(symbol,PaperSignal.FUTURES,interval):Market.technical(symbol,interval);handler.post(()->{if(request!=detailRequest||isDestroyed())return;detail=r;frameResults.put(interval,r);detailLoading=false;if(page.equals("detail"))render();});}
        catch(Exception e){handler.post(()->{if(request!=detailRequest||isDestroyed())return;detailError=message(e);detailLoading=false;if(page.equals("detail"))render();});}});
    }
    void showDetail(){
        displayedPosition=positionFingerprint(chartPosition());
        LinearLayout head=horizontal();head.setGravity(Gravity.CENTER_VERTICAL);
        TextView name=text(selected+" / USDT"+(detailFuture?" • F":" • S"),20,INK);name.setTypeface(null,Typeface.BOLD);head.addView(name,new LinearLayout.LayoutParams(0,-2,1));
        if(!chartFull&&detailTab.equals("chart")&&detail!=null){
            Button expand=btn("تمام‌صفحه",()->{chartFull=true;scroll.scrollTo(0,0);render();});expand.setTextSize(12);LinearLayout.LayoutParams ex=new LinearLayout.LayoutParams(-2,-2);ex.rightMargin=dp(4);head.addView(expand,ex);
        }
        Button back=btn(chartFull?"خروج از تمام‌صفحه":"بازگشت",()->{if(chartFull){chartFull=false;scroll.scrollTo(0,0);render();}else go(detailBack);});head.addView(back,new LinearLayout.LayoutParams(-2,-2));put(body,head);
        if(!chartFull){
            liveLine(body,detailFuture?PaperMarket.contract(selectedSymbol):selectedSymbol);
            note(detailFuture?"توبیت فیوچرز • کندل معاملاتی بسته‌شده":"توبیت اسپات • کندل‌های بسته‌شده");
            LinearLayout tabs=horizontal();option(tabs,"نمودار",detailTab.equals("chart"),()->{detailTab="chart";scroll.scrollTo(0,0);render();});
            option(tabs,"تحلیل",detailTab.equals("analysis"),()->{detailTab="analysis";scroll.scrollTo(0,0);render();});put(body,tabs);
        }
        LinearLayout tf=horizontal();
        for(String interval:Market.FRAMES)option(tf,interval,frame.equals(interval),()->{if(!frame.equals(interval)){frame=interval;chartState=new CandleChart.State();scroll.scrollTo(0,0);loadDetail();}});put(body,tf);
        if(detailLoading){note("در حال دریافت کندل‌های بسته‌شده...");return;}
        if(detail==null){note("تحلیل موجود نیست: "+detailError);put(body,btn("تلاش مجدد",this::loadDetail));return;}
        Indicators.Result r=detail;
        if(chartFull||detailTab.equals("chart")){
            showChartPanel(r);
            if(chartFull)return;
            showPlanCard(r);showRiskCard(r);
            LinearLayout actions=horizontal();
            option(actions,WatchSettings.watch(this).contains(selected)?"★ حذف از منتخب":"☆ افزودن به منتخب",false,()->{if(!WatchSettings.toggle(this,selected))Toast.makeText(this,"حداکثر ۱۵ ارز",Toast.LENGTH_SHORT).show();render();});
            option(actions,"تحلیل کامل",true,()->{detailTab="analysis";scroll.scrollTo(0,0);render();});put(body,actions);
            put(body,btn("تازه‌سازی نمودار",this::loadDetail));
            return;
        }
        showPlanCard(r);showRiskCard(r);
        showBacktest(r);
        heading("اندیکاتورها");
        LinearLayout a=card(body);
        metric(a,"RSI 14",n(r.rsi),r.rsi>=70||r.rsi<=30?GOLD:INK);
        metric(a,"EMA 20",val(r.ema20),CandleChart.EMA20);metric(a,"EMA 50",val(r.ema50),CandleChart.EMA50);
        metric(a,"MACD",val(r.macd),INK);metric(a,"Signal",val(r.signal),CandleChart.EMA50);metric(a,"Histogram",val(r.macdHistogram),r.macdHistogram>=0?GREEN:RED);
        metric(a,"باند بالایی BB20",val(r.bollUpper),INK);metric(a,"باند پایینی BB20",val(r.bollLower),INK);
        metric(a,"ATR 14",val(r.atr)+" USDT",INK);metric(a,"نوسان ATR / قیمت",n(100*r.atr/r.close)+"%",INK);
        metric(a,"حجم نسبی ۲۰ کندل",n(r.volumeRatio)+"x",INK);metric(a,"فاصله از سقف ۲۰ کندل",p(r.drawdown),RED);
        ExtraIndicators.Values extra=ExtraIndicators.calculate(r);
        metric(a,"ADX 14",val(extra.adx),INK);
        metric(a,"VWAP 20",val(extra.vwap20),INK);
        metric(a,"OBV Δ20",val(extra.obvDelta20),INK);
        metric(a,"Stochastic RSI 14",val(extra.stochRsi),INK);
        put(a,text("شاخص‌های تکمیلی توصیفی؛ VWAP و تغییر OBV بر پایه ۲۰ کندل بسته، Stoch RSI خام ۱۴ کندلی. شرط ورود خودکار فعلاً بدون تغییر است.",12,MUTED));
        heading("سطوح تاریخی • ۲۰ کندل قبلی");
        LinearLayout z=card(body);metric(z,"حمایت",val(r.support),GREEN);metric(z,"مقاومت",val(r.resistance),RED);
        if(r.breakDown)put(z,text("شکست کف ۲۰ کندل قبلی در آخرین کندل بسته‌شده",14,RED));
        note("این سطوح تضمین بازگشت قیمت نیستند.");
        put(body,btn("تازه‌سازی تحلیل",this::loadDetail));
        heading("مقایسه چهار تایم‌فریم");
        Button compare=btn(comparing?"در حال دریافت...":"بررسی 15m / 1h / 4h / 1d / 1w",this::compareFrames);compare.setEnabled(!comparing);put(body,compare);
        for(String interval:Market.FRAMES){
            Indicators.Result x=frameResults.get(interval);LinearLayout item=card(body);
            TextView label=text(interval,16,INK);label.setTypeface(null,Typeface.BOLD);put(item,label);
            if(x!=null){metric(item,"RSI",n(x.rsi),INK);metric(item,"نشانه ضعف",x.risk+"/7",x.risk>=5?RED:INK);put(item,text(time(x.time),11,MUTED));}
            else put(item,text(frameErrors.containsKey(interval)?frameErrors.get(interval):"هنوز بررسی نشده",12,MUTED));
        }
        note("امتیاز تایم‌فریم‌ها مستقل است و احتمال آماری نیست.");
    }
    void metric(LinearLayout parent,String name,String value,int color){
        LinearLayout row=horizontal();row.setGravity(Gravity.CENTER_VERTICAL);row.setPadding(0,dp(5),0,dp(5));
        TextView label=text(name,13,MUTED);label.setGravity(Gravity.LEFT|Gravity.CENTER_VERTICAL);row.addView(label,new LinearLayout.LayoutParams(0,-2,1));
        TextView number=text(value,14,color);number.setGravity(Gravity.RIGHT|Gravity.CENTER_VERTICAL);number.setTypeface(null,Typeface.BOLD);row.addView(number,new LinearLayout.LayoutParams(0,-2,1.2f));put(parent,row);
        View divider=new View(this);divider.setBackgroundColor(LINE);parent.addView(divider,new LinearLayout.LayoutParams(-1,dp(1)));
    }
    String backtestKey(Indicators.Result r){return selectedSymbol+":"+detailFuture+":"+frame+":"+r.time;}
    void runBacktest(Indicators.Result r){
        if(backRunning)return;backRunning=true;backError="";backKey=backtestKey(r);backFixed=null;backManaged=null;
        final String key=backKey,symbol=selectedSymbol,market=detailFuture?PaperSignal.FUTURES:PaperSignal.SPOT,interval=frame;render();
        exec.execute(()->{
            try{
                PaperBacktest.Result fixed=PaperBacktest.simulate(r.candles,symbol,market,interval,false);
                PaperBacktest.Result managed=PaperBacktest.simulate(r.candles,symbol,market,interval,true);
                handler.post(()->{if(isDestroyed())return;backRunning=false;if(key.equals(backKey)){backFixed=fixed;backManaged=managed;}if(page.equals("detail"))render();});
            }catch(Exception e){handler.post(()->{if(isDestroyed())return;backRunning=false;backError="داده کافی یا منظم برای آزمون موجود نیست";if(page.equals("detail"))render();});}
        });
    }
    void backtestCard(PaperBacktest.Result r,String label){
        LinearLayout c=card(body);put(c,text(label,15,INK));
        metric(c,"ورود / فرصت ردشده",r.entries+" / "+r.rejected,INK);
        metric(c,"ارزش نهایی - ۲۰۰",n(r.net)+" USDT",r.net>=0?GREEN:RED);
        metric(c,"افت بیشینه نمونه‌ای",n(r.drawdown)+"٪",RED);
        metric(c,"تعداد خروج‌ها",String.valueOf(r.exits),MUTED);
    }
    void showBacktest(Indicators.Result r){
        heading("آزمون تاریخی مقایسه‌ای");
        Button run=btn(backRunning?"در حال آزمون…":"مقایسه حد ثابت با خروج پله‌ای",()->runBacktest(r));run.setEnabled(!backRunning);put(body,run);
        note("با کندل‌های بسته موجود ("+r.candles.length+" عدد)، بدون دیدن آینده؛ یک پوزیشن، سقف ۱۰ تتر و ریسک ۰٫۵٪. در کندل مبهم، ابتدا حد ضرر بررسی می‌شود.");
        if(backtestKey(r).equals(backKey)){
            if(!backError.isEmpty())note(backError);
            if(backFixed!=null&&backManaged!=null){
                backtestCard(backFixed,"حد ضرر و هدف ثابت");backtestCard(backManaged,"خروج ۵۰٪ + حد ضرر متحرک");
                note("آزمون کوتاه و فرضی؛ بدون فیلتر ۴ساعته، تأمین مالی و دفتر سفارش. افت فقط از نمونه‌های پایان کندل است. نتیجه اثبات برتری آینده نیست.");
            }
        }
    }
    void showRiskCard(Indicators.Result r){
        LinearLayout c=card(body);String risk=r.risk>=5?"نشانه‌های متعدد":r.risk>=3?"چند نشانه":"نشانه‌های محدود";
        put(c,text("ضعف روند  "+r.risk+" از ۷  •  "+risk,17,r.risk>=5?RED:r.risk>=3?GOLD:INK));
        LinearLayout bar=horizontal();for(int i=0;i<7;i++){View segment=new View(this);segment.setBackground(bg(i<r.risk?(r.risk>=5?RED:GOLD):LINE,3));LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,dp(6),1);lp.setMargins(dp(2),dp(4),dp(2),dp(4));bar.addView(segment,lp);}put(c,bar);
        if(!r.reasons.isEmpty())put(c,text(r.reasons,13,INK));
        put(c,text("امتیاز قواعد تکنیکال؛ احتمال ریزش نیست.",12,MUTED));
    }
    String candleShape(Indicators.Result r,int i){
        CandlePatterns.Shape shape=CandlePatterns.detect(r.candles,i);
        return shape.label+" | "+shape.context+" • بدنه "+n(shape.body*100)+"٪";
    }
    void showChartPanel(Indicators.Result r){
        LinearLayout panel=vertical();panel.setBackground(bg(PANEL,12));panel.setPadding(dp(6),dp(5),dp(6),dp(5));put(body,panel);
        LinearLayout summary=horizontal();summary.setGravity(Gravity.CENTER_VERTICAL);
        TextView value=text(val(r.close),chartFull?18:22,INK);value.setTypeface(null,Typeface.BOLD);summary.addView(value,new LinearLayout.LayoutParams(0,-2,1));
        TextView move=text(p(r.change),13,r.change>=0?GREEN:RED);summary.addView(move,new LinearLayout.LayoutParams(-2,-2));if(!chartFull)put(panel,summary);
        TextView selectedTime=text("آخرین کندل بسته: "+time(r.time)+"  |  USDT",11,MUTED);put(panel,selectedTime);
        final TextView patternText=text("",12,MUTED);put(panel,patternText);
        final TextView[] ohlc=new TextView[4];String[] keys={"O","H","L","C"};
        for(int j=0;j<2;j++){LinearLayout row=horizontal();
            for(int i=j*2;i<j*2+2;i++){TextView t=text("",12,INK);t.setPadding(dp(3),dp(2),dp(3),dp(2));row.addView(t,new LinearLayout.LayoutParams(0,-2,1));ohlc[i]=t;}put(panel,row);}
        chartControls(panel,new String[]{"EMA","BB","S/R","ورود/خروج"},new boolean[]{emaOverlay,boll,levelOverlay,planOverlay},i->{
            if(i==0)emaOverlay=!emaOverlay;else if(i==1)boll=!boll;else if(i==2)levelOverlay=!levelOverlay;else planOverlay=!planOverlay;render();
        });
        String[] subs={"Volume","RSI","MACD"};chartControls(panel,new String[]{"حجم","RSI","MACD"},new boolean[]{chartSub.equals("Volume"),chartSub.equals("RSI"),chartSub.equals("MACD")},i->{chartSub=subs[i];render();});
        PaperSignal.Plan chartPlan=displayPlan(r);
        String legends=(emaOverlay?"EMA20   EMA50   ":"")+(boll?"BB20   ":"")+(levelOverlay?"S / R   ":"")+(planOverlay&&chartPlan.drawable()?"E / SL / TP1 / TP2":"");
        TextView legend=text(legends,11,MUTED);if(!legends.trim().isEmpty()){
            android.text.SpannableString colors=new android.text.SpannableString(legends);
            String[] tags={"EMA20","EMA50","BB20","S / R"};int[] hues={CandleChart.EMA20,CandleChart.EMA50,CandleChart.BB,GOLD};
            for(int j=0;j<tags.length;j++){int at=legends.indexOf(tags[j]);if(at>=0)colors.setSpan(new android.text.style.ForegroundColorSpan(hues[j]),at,at+tags[j].length(),android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);}
            legend.setText(colors);put(panel,legend);
        }
        int heightDp=getResources().getConfiguration().screenHeightDp,widthDp=getResources().getConfiguration().screenWidthDp;
        int rootDp=root.getHeight()>0?Math.round(root.getHeight()/getResources().getDisplayMetrics().density):heightDp;
        int target=chartFull?Math.max(190,rootDp-322):Math.max(300,Math.min(350,Math.round(heightDp*.47f)));
        chartView=new CandleChart(this,r,INK,MUTED,LINE,GREEN,RED,GOLD,PANEL,emaOverlay,boll,levelOverlay,chartSub,chartState,target,planOverlay&&chartPlan.drawable()?chartPlan:null,index->{
            int i=ChartMath.clamp(index,0,r.candles.length-1);Indicators.Candle k=r.candles[i];double[] v={k.open,k.high,k.low,k.close};
            for(int j=0;j<4;j++){ohlc[j].setText(keys[j]+"  "+ChartMath.shortPrice(v[j]));ohlc[j].setTextColor(j==3?(k.close>=k.open?GREEN:RED):INK);}
            patternText.setText(candleShape(r,i));
            selectedTime.setText((i==r.candles.length-1?"آخرین کندل بسته: ":"کندل انتخابی: ")+time(k.time)+" | USDT");
        });put(panel,chartView);
        int index=chartState.chosen>=0&&chartState.chosen<r.candles.length?chartState.chosen:r.candles.length-1;
        Indicators.Candle k=r.candles[index];double[] v={k.open,k.high,k.low,k.close};for(int j=0;j<4;j++){ohlc[j].setText(keys[j]+"  "+ChartMath.shortPrice(v[j]));ohlc[j].setTextColor(j==3?(k.close>=k.open?GREEN:RED):INK);}
        patternText.setText(candleShape(r,index));
        selectedTime.setText((index==r.candles.length-1?"آخرین کندل بسته: ":"کندل انتخابی: ")+time(k.time)+" | USDT");
        candleCountdown=text(candleTimer(r),11,MUTED);put(panel,candleCountdown);
        chartControls(panel,new String[]{"＋ زوم","− زوم","بازنشانی"},null,i->{if(chartView!=null){if(i==0)chartView.zoom(1.35f);else if(i==1)chartView.zoom(.74f);else chartView.resetView();}});
        if(!chartFull)put(panel,text("لمس: قیمت‌های کندل | کشیدن افقی: تاریخچه | دو انگشت: زوم",11,MUTED));
        if(chartFull){
            final CandleChart displayed=chartView;
            displayed.getViewTreeObserver().addOnGlobalLayoutListener(new ViewTreeObserver.OnGlobalLayoutListener(){
                @Override public void onGlobalLayout(){
                    if(displayed.getViewTreeObserver().isAlive())displayed.getViewTreeObserver().removeOnGlobalLayoutListener(this);
                    if(!chartFull||chartView!=displayed||scroll.getHeight()<=0)return;
                    int overhead=body.getMeasuredHeight()-displayed.getMeasuredHeight();
                    int available=Math.max(dp(180),scroll.getHeight()-overhead-dp(2));
                    if(Math.abs(available-displayed.getMeasuredHeight())>dp(3)){
                        ViewGroup.LayoutParams lp=displayed.getLayoutParams();lp.height=available;displayed.setLayoutParams(lp);
                    }
                }
            });
        }
    }
    void compareFrames(){
        if(comparing)return;comparing=true;frameErrors.clear();final long request=++compareRequest;final String symbol=selectedSymbol;final boolean futures=detailFuture;render();
        compareTask=exec.submit(()->{
            for(String tf:Market.FRAMES){
                if(Thread.currentThread().isInterrupted())return;
                try{Indicators.Result x=futures?PaperMarket.technical(symbol,PaperSignal.FUTURES,tf):Market.technical(symbol,tf);handler.post(()->{if(compareRequest!=request||!page.equals("detail")||isDestroyed())return;frameResults.put(tf,x);render();});}
                catch(Exception e){handler.post(()->{if(compareRequest!=request||isDestroyed())return;frameErrors.put(tf,message(e));if(page.equals("detail"))render();});}
            }
            handler.post(()->{if(compareRequest!=request||isDestroyed())return;comparing=false;if(page.equals("detail"))render();});
        });
    }
    void refreshTab(){
        if(tabLoading)return;tabLoading=true;tabError="";render();exec.execute(()->{
            try{List<Market.TabMarket> m=Market.tabdeal();handler.post(()->{if(isDestroyed())return;localMarkets=m;tabLoading=false;tabError="";if(page.equals("tab"))render();});}
            catch(Exception e){handler.post(()->{if(isDestroyed())return;tabLoading=false;tabError=message(e);if(page.equals("tab"))render();});}
        });
    }
    void fetchTabPage(boolean force){
        final long token=++tabBatchToken;if(tabBatch!=null)tabBatch.cancel(true);
        final ArrayList<Market.TabMarket> queue=new ArrayList<>();long now=System.currentTimeMillis();
        for(Market.TabMarket m:tabVisible)if(force||!tabFetched.containsKey(m.symbol)||now-tabFetched.get(m.symbol)>60000L)queue.add(m);
        if(queue.isEmpty())return;
        tabBatch=exec.submit(()->{
            for(Market.TabMarket m:queue){
                if(Thread.currentThread().isInterrupted())return;
                try{
                    Market.Trade t=Market.trade(m);
                    handler.post(()->{if(token!=tabBatchToken||isDestroyed()||!page.equals("tab"))return;localQuotes.put(m.symbol,t);localErrors.remove(m.symbol);tabFetched.put(m.symbol,System.currentTimeMillis());updateTabPrice(m);});
                }catch(Exception e){
                    boolean limited=e instanceof Market.HttpError&&(((Market.HttpError)e).status==429||((Market.HttpError)e).status==418);
                    handler.post(()->{if(token!=tabBatchToken||isDestroyed()||!page.equals("tab"))return;localErrors.put(m.symbol,message(e));tabFetched.put(m.symbol,System.currentTimeMillis());updateTabPrice(m);});
                    if(limited)break;
                }
                try{Thread.sleep(500);}catch(InterruptedException e){Thread.currentThread().interrupt();return;}
            }
        });
    }
    void updateTabPrice(Market.TabMarket m){
        TextView v=tabPriceViews.get(m.symbol);if(v==null)return;Market.Trade t=localQuotes.get(m.symbol);
        if(t!=null){
            boolean old=System.currentTimeMillis()-t.time>180000L;
            v.setText(price(t.price)+" "+m.quote+"  |  "+time(t.time)+(old?" • آخرین معامله قدیمی":"")+(localErrors.containsKey(m.symbol)?" • به‌روزرسانی ناموفق":""));v.setTextColor(old?MUTED:INK);
        }else{v.setText(localErrors.containsKey(m.symbol)?"ناموجود • "+localErrors.get(m.symbol):"در انتظار دریافت قیمت…");v.setTextColor(MUTED);}
    }
    void showTab(){
        heading("بازارهای اسپات تبدیل");note("قیمت‌ها خودکار برای صفحه جاری دریافت می‌شوند؛ زمان آخرین معامله واقعی نمایش داده می‌شود.");
        Button refresh=btn(tabLoading?"در حال اتصال...":"به‌روزرسانی قیمت‌های صفحه",()->{if(localMarkets==null)refreshTab();else fetchTabPage(true);});refresh.setEnabled(!tabLoading);put(body,refresh);
        if(!tabError.isEmpty())note("خطای تبدیل: "+tabError);
        if(localMarkets==null)return;
        LinearLayout row=horizontal();option(row,"تتر",tabQuoteMode==0,()->{tabQuoteMode=0;tabPage=0;render();});option(row,"تومان",tabQuoteMode==1,()->{tabQuoteMode=1;tabPage=0;render();});put(body,row);
        String quote=tabQuoteMode==0?"USDT":"IRT";
        EditText search=new EditText(this);search.setSingleLine(true);search.setTextColor(INK);search.setHintTextColor(MUTED);search.setHint("جستجوی ارز در تبدیل");search.setText(tabQuery);put(body,search);
        LinearLayout list=vertical();put(body,list);
        Runnable fill=()->{
            list.removeAllViews();tabPriceViews.clear();tabVisible=new ArrayList<>();
            String q=search.getText().toString().trim().toUpperCase(Locale.ROOT);
            ArrayList<Market.TabMarket> markets=new ArrayList<>();for(Market.TabMarket m:localMarkets)if(m.quote.equals(quote)&&m.symbol.contains(q))markets.add(m);
            List<String> watch=WatchSettings.watch(this);
            markets.sort((a,z)->{int ar=watch.indexOf(a.base),br=watch.indexOf(z.base);if(ar<0)ar=99;if(br<0)br=99;return ar==br?a.base.compareTo(z.base):Integer.compare(ar,br);});
            int pages=Math.max(1,(markets.size()+14)/15);tabPage=ChartMath.clamp(tabPage,0,pages-1);
            LinearLayout controls=horizontal();option(controls,"قبلی",false,()->{if(tabPage>0){tabPage--;render();}});TextView count=text((tabPage+1)+" / "+pages,13,INK);count.setGravity(Gravity.CENTER);controls.addView(count,new LinearLayout.LayoutParams(0,-2,1));option(controls,"بعدی",false,()->{if(tabPage+1<pages){tabPage++;render();}});put(list,controls);
            for(int i=tabPage*15;i<Math.min((tabPage+1)*15,markets.size());i++){
                Market.TabMarket m=markets.get(i);tabVisible.add(m);LinearLayout c=card(list);
                TextView name=text(m.base+" / "+m.quote,16,INK);name.setTypeface(null,Typeface.BOLD);put(c,name);
                TextView v=text("",14,MUTED);put(c,v);tabPriceViews.put(m.symbol,v);updateTabPrice(m);
            }
            put(list,text("تعداد بازارهای منطبق: "+markets.size(),12,MUTED));
            final long generation=++tabBatchToken;if(tabBatch!=null)tabBatch.cancel(true);
            handler.postDelayed(()->{if(generation==tabBatchToken&&page.equals("tab")&&!isDestroyed())fetchTabPage(false);},380);
        };
        search.addTextChangedListener(new TextWatcher(){public void beforeTextChanged(CharSequence s,int a,int c,int f){}public void onTextChanged(CharSequence s,int st,int before,int count){tabQuery=s.toString();tabPage=0;fill.run();}public void afterTextChanged(Editable e){}});fill.run();
    }
    String demoLabel(String market){return PaperSignal.FUTURES.equals(market)?"فیوچرز USDT":"اسپات USDT";}
    void demoToast(String text){Toast.makeText(this,text,Toast.LENGTH_LONG).show();}
    String signalLabel(PaperSignal.Plan p){return !p.eligible()?"انتظار":p.side.equals("SHORT")?"سناریوی SHORT":"سناریوی LONG";}
    void levels(LinearLayout c,PaperSignal.Plan p){
        if(!p.eligible())return;
        metric(c,"محدوده ورود",val(p.low)+" تا "+val(p.high),GOLD);
        metric(c,"مرکز ورود",val(p.entry),INK);
        metric(c,"حد ضرر SL",val(p.stop),RED);
        metric(c,"هدف اول اختیاری TP1",val(p.firstTarget),GREEN);
        metric(c,"هدف نهایی TP2",val(p.target),GREEN);
        metric(c,"اهرم آزمایشی",p.leverage+"x",INK);
        put(c,text("اهداف تکنیکال • پس از ورود، هدف نهایی با سود خالص ۱ تتر محاسبه می‌شود.",12,MUTED));
        if(p.confirmation!=null&&!p.confirmation.isEmpty())put(c,text(p.confirmation,12,MUTED));
    }
    PaperLedger.Position chartPosition(){
        try{for(PaperLedger.Position p:PaperStore.load(this).open)if(p.symbol.equals(selectedSymbol)&&p.market.equals(detailFuture?PaperSignal.FUTURES:PaperSignal.SPOT))return p;}catch(Exception ignored){}
        return null;
    }
    PaperSignal.Plan positionPlan(PaperLedger.Position p){
        PaperSignal.Plan plan=new PaperSignal.Plan();plan.symbol=p.symbol;plan.market=p.market;plan.side=p.side;plan.entry=p.entry;plan.low=p.entry;plan.high=p.entry;plan.stop=p.stop;plan.target=p.target;plan.firstTarget=p.managed&&!p.firstTaken?p.firstTarget:0;plan.positionOverlay=true;plan.leverage=p.leverage;plan.frame="1h";return plan;
    }
    String positionFingerprint(PaperLedger.Position p){return p==null?"":p.id+":"+p.stop+":"+p.qty+":"+p.managed+":"+p.firstTaken;}
    PaperSignal.Plan displayPlan(Indicators.Result r){
        PaperLedger.Position p=chartPosition();
        return p==null?PaperSignal.evaluate(selectedSymbol,detailFuture?PaperSignal.FUTURES:PaperSignal.SPOT,frame,r):positionPlan(p);
    }
    void showPlanCard(Indicators.Result r){
        PaperLedger.Position opened=chartPosition();
        if(opened!=null){
            heading("پوزیشن باز دمو • "+opened.side);
            LinearLayout c=card(body);metric(c,"ورود اجراشده",val(opened.entry),GOLD);metric(c,"حد ضرر SL",val(opened.stop),RED);metric(c,"هدف اول",opened.firstTaken?"انجام شد":opened.managed?val(opened.firstTarget):"غیرفعال",GREEN);metric(c,"هدف نهایی",val(opened.target),GREEN);metric(c,"اهرم",opened.leverage+"x",INK);
            positionTools(c,opened);
            Button close=btn(demoBusy?"در حال بررسی…":"بستن پوزیشن دمو",()->closePaper(opened));close.setEnabled(!demoBusy);put(c,close);return;
        }
        String market=detailFuture?PaperSignal.FUTURES:PaperSignal.SPOT;
        PaperSignal.Plan plan=PaperSignal.evaluate(selectedSymbol,market,frame,r);
        plan.leverage=SpotScan.leverage(plan,lev);
        heading("سناریوی معامله دمو");
        LinearLayout c=card(body);put(c,text(signalLabel(plan)+"  |  "+plan.score+"/4 شرط",17,plan.eligible()?GOLD:MUTED));
        put(c,text(plan.reason,13,MUTED));levels(c,plan);
        put(c,text("بررسی مخالف و چک‌لیست کندلی",14,INK));for(String check:PaperAudit.review(r,plan,System.currentTimeMillis()))put(c,text("• "+check,12,MUTED));
        if(plan.eligible()){
            Button open=btn(demoBusy?"در حال بررسی قیمت…":"بازکردن دمو • "+riskLabel(demoRisk)+" • سقف "+n(demoMargin),()->openPaper(plan));open.setEnabled(!demoBusy);put(c,open);
            put(c,text("قیمت اجرای فرضی با قیمت لحظه‌ای بررسی می‌شود؛ اگر خارج از محدوده باشد پوزیشن باز نمی‌شود.",12,MUTED));
        }
        note("فقط برای تمرین؛ مدل قاعده‌محور است و ارزش سرمایه‌گذاری واقعی یا سود را اثبات نمی‌کند.");
    }
    void openDemoChart(PaperSignal.Plan p){
        detailBack="demo";selected=PaperMarket.base(p.symbol);selectedSymbol=p.symbol;detailFuture=PaperSignal.FUTURES.equals(p.market);
        frame=p.frame;frameResults.clear();frameErrors.clear();chartSub="Volume";detailTab="chart";chartFull=false;chartState=new CandleChart.State();page="detail";detail=null;detailError="";scroll.scrollTo(0,0);loadDetail();
    }
    void checkNow(){
        if(demoScanning)return;
        // The manual action never enables automatic entries.
        manualPositions="";
        scanDemo(true);
        runDemoCycle(false);
    }
    void runDemoCycle(){runDemoCycle(true);}
    void runDemoCycle(boolean allowNew){
        if(demoCycling||isDestroyed()||isFinishing())return;
        PaperLedger.Account a;
        try{a=PaperStore.load(this);}catch(Exception e){demoError="دفتر دمو قابل خواندن نیست";if(page.equals("demo"))render();return;}
        if(a.open.isEmpty()&&(!allowNew||!a.auto))return;
        demoCycling=true;
        exec.execute(()->{
            String result=PaperEngine.cycle(this,allowNew);
            handler.post(()->{if(isDestroyed())return;demoCycling=false;
                if(!allowNew){manualPositions=result;if(positionStatus!=null)positionStatus.setText(result);}
                PaperJob.cancelIfIdle(this);
                if(page.equals("demo")&&(getCurrentFocus()==null||!(getCurrentFocus() instanceof EditText)))render();
                else if(page.equals("detail")&&detail!=null&&!displayedPosition.equals(positionFingerprint(chartPosition())))render();
            });
        });
    }
    void openPaper(PaperSignal.Plan plan){
        if(demoBusy)return;
        final int choice=lev;
        final double margin=demoMargin,risk=demoRisk;final boolean managed=demoManaged;
        if(!Double.isFinite(margin)||margin<10||margin>1000){demoToast("مارجین دمو باید بین ۱۰ و ۱۰۰۰ تتر باشد");return;}
        demoBusy=true;demoError="";if(page.equals("demo")||page.equals("detail"))render();
        exec.execute(()->{
            try{
                PaperSignal.Plan verified=SpotScan.analyze(plan.symbol,plan.market,choice);
                if(!verified.eligible()||!verified.side.equals(plan.side)||!plan.fresh(System.currentTimeMillis()))
                    throw new IllegalArgumentException("سیگنال اسپات در بررسی مجدد تأیید نشد");
                PaperMarket.Price q=PaperMarket.quote(plan.symbol,plan.market);
                if(!q.entryFresh(System.currentTimeMillis()))throw new IllegalArgumentException("قیمت تازه نیست؛ ورود انجام نشد");
                if(!plan.inZone(q.price))throw new IllegalArgumentException("قیمت از محدوده نمایش داده شده خارج شد");
                PaperLedger.Position p=PaperStore.transact(this,a->PaperLedger.open(a,verified,q,margin,risk,"MANUAL",managed,System.currentTimeMillis()));
                boolean ok=false;try{ok=PaperJob.schedule(this);}catch(Exception ignored){}final boolean scheduled=ok;
                handler.post(()->{if(isDestroyed())return;demoPrices.put(q.key(),q);demoBusy=false;demoToast("پوزیشن دمو "+p.symbol+" باز شد • مارجین "+n(p.margin)+" USDT"+(scheduled?"":" • پایش پس‌زمینه فعال نشد"));
                    page="demo";chartFull=false;demoTab="positions";scroll.scrollTo(0,0);render();
                });
            }catch(Exception e){handler.post(()->{if(isDestroyed())return;demoBusy=false;demoError=e instanceof IllegalArgumentException?e.getMessage():message(e);demoToast(demoError);if(page.equals("demo")||page.equals("detail"))render();});}
        });
    }
    void closePaper(PaperLedger.Position p){
        if(demoBusy)return;demoBusy=true;demoError="";render();
        exec.execute(()->{
            try{
                PaperMarket.Price q=PaperMarket.quote(p.symbol,p.market);
                PaperLedger.Position closed=PaperStore.transact(this,a->PaperLedger.close(a,p.id,q,"خروج دستی",System.currentTimeMillis()));
                PaperJob.cancelIfIdle(this);
                handler.post(()->{if(isDestroyed())return;demoBusy=false;demoPrices.put(q.key(),q);demoToast("پوزیشن دمو بسته شد • "+n(closed.pnl)+" USDT");if(page.equals("demo")||page.equals("detail"))render();});
            }catch(Exception e){handler.post(()->{if(isDestroyed())return;demoBusy=false;demoError=e instanceof IllegalArgumentException?e.getMessage():message(e);demoToast(demoError);if(page.equals("demo")||page.equals("detail"))render();});}
        });
    }
    String riskLabel(double pct){return pct==0?"حجم ثابت":"ریسک "+val(pct)+"٪";}
    void riskControls(LinearLayout parent){
        put(parent,text("روش تعیین حجم پوزیشن",13,MUTED));LinearLayout row=horizontal();
        for(double pct:new double[]{0,.25,.5,1})option(row,pct==0?"ثابت":val(pct)+"٪",demoRisk==pct,()->{demoRisk=pct;WatchSettings.prefs(this).edit().putFloat("demoRisk",(float)pct).apply();render();});put(parent,row);
        put(parent,text("درصد از ارزش تخمینی حساب؛ مبلغ واردشده سقف مارجین است. حجم کمتر از سقف نیز ممکن است.",12,MUTED));
    }
    void positionTools(LinearLayout c,PaperLedger.Position p){
        metric(c,"زیان مدل در حد ضرر",n(p.risk())+" USDT",RED);
        LinearLayout controls=horizontal();option(controls,"خروج ۵۰٪",false,()->managePaper(p,"partial"));option(controls,"سربه‌سر",false,()->managePaper(p,"be"));option(controls,p.managed?"مدیریت روشن":"مدیریت خاموش",p.managed,()->managePaper(p,"toggle"));put(c,controls);
        put(c,text(p.managed?"مدیریت پله‌ای + دنبال‌کردن حد ضرر پس از هدف اول":"حد سود/ضرر ثابت • مدیریت پله‌ای خاموش",12,MUTED));
    }
    void managePaper(PaperLedger.Position p,String action){
        if(demoBusy)return;demoBusy=true;demoError="";render();
        exec.execute(()->{
            try{
                if("toggle".equals(action))PaperStore.transact(this,a->{PaperLedger.setManaged(a,p.id,!p.managed);return null;});
                else{
                    PaperMarket.Price q=PaperMarket.quote(p.symbol,p.market);
                    PaperStore.transact(this,a->{if("be".equals(action))PaperLedger.moveBreakEven(a,p.id,q,System.currentTimeMillis());else PaperLedger.closeFraction(a,p.id,q,.5,"خروج پله‌ای دستی",System.currentTimeMillis());return null;});
                }
                PaperJob.cancelIfIdle(this);
                handler.post(()->{if(isDestroyed())return;demoBusy=false;demoToast("مدیریت پوزیشن به‌روز شد");if(page.equals("demo")||page.equals("detail"))render();});
            }catch(Exception e){handler.post(()->{if(isDestroyed())return;demoBusy=false;demoError=e instanceof IllegalArgumentException?e.getMessage():message(e);demoToast(demoError);if(page.equals("demo")||page.equals("detail"))render();});}
        });
    }
    int lev=1,scanPage; boolean onlyRed;
    String progress="";
    TextView progressView;
    void leverageControls(LinearLayout parent){
        if(!PaperSignal.FUTURES.equals(demoMarket))return;
        put(parent,text("اهرم فیوچرز • خودکار بر اساس نوسان",13,MUTED));
        LinearLayout row=horizontal();
        for(int i=0;i<=5;i++){
            int value=i;
            option(row,i==0?"خودکار":i+"×",lev==i,()->{
                lev=value;
                WatchSettings.prefs(this).edit().putInt("lev27",lev).apply();
                for(PaperSignal.Plan p:demoPlans.values())p.leverage=SpotScan.leverage(p,lev);
                render();
            });
        }
        put(parent,row);
    }
    Future<?> scanTask;
    String manualPositions="";
    TextView positionStatus;
    List<String> scanSymbols()throws Exception{return SpotScan.universe();}
    PaperSignal.Plan analyzeSymbol(String sym,String market,int choice)throws Exception{
        return SpotScan.analyze(sym,market,choice);
    }
    void stopManualScan(){
        ++demoScanRequest;
        if(scanTask!=null)scanTask.cancel(true);
        demoScanning=false;
        progress="اسکن متوقف شد • "+demoPlans.size()+" نتیجه";
        render();
    }
    void scanDemo(boolean all){
        if(demoScanning)return;
        final String market=demoMarket,raw=demoSymbol;
        final int choice=lev;
        demoScanning=true;demoError="";final long request=++demoScanRequest;
        demoPlans.clear();demoPrices.clear();onlyRed=false;scanPage=0;progress="دریافت بازار اسپات توبیت…";root.requestFocus();render();
        scanTask=exec.submit(()->{
            int failed=0,done=0,total=0,signals=0;
            String error="";
            ExecutorService pool=Executors.newFixedThreadPool(3);
            try{
                List<String> symbols=all?scanSymbols():Collections.singletonList(PaperMarket.symbol(raw));
                total=symbols.size();
                if(total==0)throw new java.io.IOException("No symbols");
                String start="در حال بررسی "+total+" نماد • "+demoLabel(market);
                handler.post(()->{if(request==demoScanRequest&&!isDestroyed()){progress=start;if(progressView!=null)progressView.setText(start);}});
                CompletionService<PaperSignal.Plan> queue=new ExecutorCompletionService<>(pool);
                for(String sym:symbols)queue.submit(()->{
                    Thread.sleep(300);
                    return analyzeSymbol(sym,market,choice);
                });
                while(done<total){
                    Future<PaperSignal.Plan> task=queue.take();done++;
                    try{
                        PaperSignal.Plan plan=task.get();if(plan.eligible())signals++;
                        PaperMarket.Price q=null;
                        if(!all||plan.eligible())try{q=PaperMarket.quote(plan.symbol,market);}catch(Exception ignored){}
                        PaperMarket.Price quote=q;
                        handler.post(()->{
                            if(request!=demoScanRequest||isDestroyed())return;
                            plan.leverage=SpotScan.leverage(plan,lev);
                            demoPlans.put(market+":"+plan.symbol,plan);
                            if(quote!=null)demoPrices.put(quote.key(),quote);
                        });
                    }catch(ExecutionException e){failed++;if(!all)error=message(e);}
                    String line="بررسی "+done+" از "+total+" • سیگنال "+signals+" • ناموفق "+failed;
                    int count=done;
                    handler.post(()->{
                        if(isDestroyed()||request!=demoScanRequest)return;
                        progress=line;if(progressView!=null)progressView.setText(line);
                        if((count==5||count%50==0)&&page.equals("demo")&&demoTab.equals("opportunities")&&scroll.getScrollY()==0)render();
                    });
                }
            }catch(Exception e){error=message(e);}
            finally{pool.shutdownNow();}
            String result=clock(System.currentTimeMillis())+" • "+(error.isEmpty()?"تحلیل موفق "+(done-failed)+" از "+total+" • سیگنال "+signals+" • داده ناکافی یا خطا "+failed:"بررسی ناموفق • "+error);
            handler.post(()->{if(request!=demoScanRequest||isDestroyed())return;demoScanning=false;progress=result;if(page.equals("demo"))render();});
        });
    }
    String durationLabel(int hours){return hours==0?"تا خاموش کردن":hours+" ساعت";}
    void autoPaper(boolean enable){
        if(!enable){try{PaperStore.transact(this,a->{a.auto=false;return null;});PaperRunner.stop(this);PaperJob.cancelIfIdle(this);render();}catch(Exception e){demoToast("ذخیره تنظیمات ناموفق");}return;}
        if(!Double.isFinite(demoMargin)||demoMargin<10||demoMargin>1000){demoToast("ابتدا مارجین معتبر وارد کن");render();return;}
        final String market=demoMarket;final double margin=demoMargin,risk=demoRisk;final int hours=robotHours;final boolean managed=robotManaged,confirm=robotConfirm;
        dialog = new AlertDialog.Builder(this).setTitle("فعال‌سازی ربات دمو • "+durationLabel(hours))
            .setMessage(demoLabel(market)+"\nسقف مارجین هر پوزیشن: "+n(margin)+" USDT مجازی • "+riskLabel(risk)+"\nحداکثر ۳ پوزیشن؛ سقف ریسک کل ۳٪ و بودجه زیان روزانه ۲٪.\nفیلتر ۴ساعته: "+(confirm?"فعال":"خاموش")+" | مدیریت پله‌ای: "+(managed?"فعال":"خاموش")+"\nهیچ معامله واقعی انجام نمی‌شود. ربات بدون لمس گوشی، با اعلان پایدار و پایش دوره‌ای فعال می‌ماند. محدودیت باتری، قطع اینترنت یا توقف اجباری ممکن است مانع پایش شوند.")
            .setNegativeButton("انصراف",(d,w)->render())
            .setPositiveButton("فعال کن",(d,w)->{
                try{
                    if(!PaperJob.schedule(this)){demoToast("زمان‌بندی پس‌زمینه فعال نشد");render();return;}
                    PaperStore.transact(this,a->{a.auto=true;a.autoMarket=market;a.autoLeverage=lev;a.autoMargin=margin;a.autoRiskPercent=risk;a.autoManaged=managed;a.autoConfirm=confirm;a.autoPause="";a.autoUntil=hours==0?Long.MAX_VALUE:System.currentTimeMillis()+hours*3600000L;a.lastScan=0;return null;});
                    boolean started=PaperRunner.start(this);if(!started)demoToast("پایش سریع پس‌زمینه فعال نشد؛ بررسی دوره‌ای اندروید جایگزین است.");
                    render();runDemoCycle();
                }catch(Exception e){demoToast("فعال‌سازی ناموفق");render();}
            }).setOnCancelListener(d->render()).show();
    }
    String demoQuoteLabel(PaperSignal.Plan p,PaperMarket.Price q){
        long now=System.currentTimeMillis();
        if(q==null)return "قیمت مرجع: در انتظار داده";
        String priceLine="قیمت مرجع: "+val(q.price)+" | "+time(q.time)+(q.fresh(now)?"":" • قدیمی")+(p.eligible()?(!p.fresh(now)?" • سناریو منقضی":p.inZone(q.price)?" • داخل محدوده ورود":" • خارج محدوده ورود"):"");
        if(p.eligible()&&p.fresh(now)&&q.fresh(now)&&p.inZone(q.price))try{
            PaperLedger.Account a=PaperStore.load(this);double margin=PaperLedger.sizedMargin(a,p,q,demoMargin,demoRisk,false,now);
            priceLine+="\nحجم مارجین تخمینی: "+n(margin)+" USDT | زیان مدل: "+n(margin*PaperLedger.riskPerMargin(p,q))+" USDT | R:R خالص تا TP2: "+n(PaperLedger.netRewardRatio(p,q));
        }catch(Exception ex){priceLine+="\nحجم در محدوده مجاز نیست";}
        return priceLine;
    }
    void refreshDemoQuotes(){
        if(demoQuoteLoading||demoScanning||demoPlans.isEmpty()||demoBusy)return;
        final ArrayList<PaperSignal.Plan> plans=new ArrayList<>(demoPlans.values());
        demoQuoteLoading=true;
        exec.execute(()->{
            try{long deadline=SystemClock.elapsedRealtime()+25000L;
                for(PaperSignal.Plan p:plans){if(!p.eligible()&&plans.size()>1)continue;
                    if(Thread.currentThread().isInterrupted()||SystemClock.elapsedRealtime()>deadline)break;
                    PaperMarket.Price q=null;try{q=PaperMarket.quote(p.symbol,p.market);}catch(Exception ignored){}
                    final PaperMarket.Price price=q;
                    handler.post(()->{if(isDestroyed())return;String key=p.market+":"+p.symbol;if(price!=null)demoPrices.put(key,price);
                        if(page.equals("demo")&&demoTab.equals("opportunities")&&demoPlans.get(key)==p){
                            TextView v=demoPriceViews.get(key);if(v!=null)v.setText(demoQuoteLabel(p,demoPrices.get(key))+(price==null?" • دریافت ناموفق":""));
                        }});
                }
            }finally{handler.post(()->demoQuoteLoading=false);}
        });
    }
    String reportLine(PaperReport.Stats s){return s.count+" خروج | برد "+n(s.winRate())+"٪ | خالص "+n(s.net)+" USDT";}
    void showPaperReport(PaperLedger.Account a,long now){
        PaperReport.Report r=PaperReport.analyze(a,now);PaperReport.Stats s=r.all;
        heading("گزارش عملکرد • ۹۰ روز");
        LinearLayout c=card(body);
        if(s.count==0){put(c,text("برای تحلیل عملکرد، ابتدا خروج دمو ثبت شود.",13,MUTED));return;}
        metric(c,"تعداد خروج‌ها",s.count+"",INK);metric(c,"نرخ خروج سودده",n(s.winRate())+"٪",INK);
        metric(c,"سود/زیان خالص",n(s.net)+" USDT",s.net>=0?GREEN:RED);
        metric(c,"کارمزد فرضی",n(s.fees)+" USDT",MUTED);
        metric(c,"ضریب سود",s.grossLoss>0?n(s.grossWin/s.grossLoss):"زیان ثبت نشده",INK);
        if(s.wins>0)metric(c,"میانگین خروج سودده",n(s.grossWin/s.wins),GREEN);
        if(s.losses>0)metric(c,"میانگین خروج زیان‌ده",n(-s.grossLoss/s.losses),RED);
        if(r.longs.count>0)put(c,text("LONG: "+reportLine(r.longs),12,MUTED));
        if(r.shorts.count>0)put(c,text("SHORT: "+reportLine(r.shorts),12,MUTED));
        if(r.auto.count>0)put(c,text("ربات: "+reportLine(r.auto),12,MUTED));
        if(r.manual.count>0)put(c,text("دستی: "+reportLine(r.manual),12,MUTED));
        ArrayList<Map.Entry<String,PaperReport.Stats>> symbols=new ArrayList<>(r.symbols.entrySet());
        symbols.sort((x,y)->Integer.compare(y.getValue().count,x.getValue().count));
        for(int i=0;i<Math.min(5,symbols.size());i++){Map.Entry<String,PaperReport.Stats> e=symbols.get(i);put(c,text(e.getKey()+": "+reportLine(e.getValue()),12,MUTED));}
        put(c,text(s.count<10?"نمونه هنوز کوچک است؛ نتیجه برای تغییر استراتژی کافی نیست.":"نتایج گذشته را بررسی کن؛ پیش از تغییر قواعد، داده مستقل و آزمون بیشتری لازم است.",12,MUTED));
        note("هر خروج جزئی یک رکورد است، نه یک معامله مستقل؛ حداکثر ۲۰۰ خروج ذخیره می‌شود."+(r.truncated?" تاریخچه قدیمی‌تر ممکن است ناقص باشد.":"")+" این گزارش توصیفی و بدون پیش‌بینی است.");
    }
    void openServerDashboard(){
        EditText url=new EditText(this);
        url.setSingleLine(true);url.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_VARIATION_URI);
        url.setHint("https://pc.tailnet-name.ts.net");
        url.setText(WatchSettings.prefs(this).getString("onlineDashboard",""));
        dialog = new AlertDialog.Builder(this).setTitle("اتصال به سرور شخصی")
            .setMessage("پنل وب فقط از طریق HTTPS در شبکه Tailscale. دفتر معاملات سرور مستقل از حساب محلی گوشی است. ابتدا ورود خودکار محلی را متوقف کنید.")
            .setView(url).setNegativeButton("انصراف",null)
            .setPositiveButton("اتصال",(d,i)->{
                try{
                    java.net.URI uri=new java.net.URI(url.getText().toString().trim());
                    String host=uri.getHost(),path=uri.getRawPath();
                    if(!"https".equals(uri.getScheme())||host==null||!host.toLowerCase(Locale.ROOT).endsWith(".ts.net")||
                        uri.getUserInfo()!=null||uri.getRawQuery()!=null||uri.getRawFragment()!=null||
                        (uri.getPort()!=-1&&uri.getPort()!=443)||!(path==null||path.isEmpty()||"/".equals(path)))
                        throw new IllegalArgumentException();
                    PaperStore.transact(this,a->{if(a.auto||!a.open.isEmpty())throw new IllegalStateException();return null;});
                    PaperRunner.stop(this);PaperJob.cancelIfIdle(this);
                    WatchSettings.prefs(this).edit().putString("onlineDashboard",uri.toASCIIString()).apply();
                    startActivity(new android.content.Intent(android.content.Intent.ACTION_VIEW,android.net.Uri.parse(uri.toASCIIString())));
                }catch(IllegalStateException ex){demoToast("ابتدا ورود خودکار و پوزیشن‌های محلی را مدیریت کنید");}
                catch(Exception ex){demoToast("آدرس HTTPS شبکه Tailscale را بررسی کنید");}
            }).show();
    }
    void showDemo(){
        demoPriceViews.clear();progressView=null;positionStatus=null;
        heading("حساب دمو • Toobit");
        put(body,btn("پنل آنلاین سرور شخصی",this::openServerDashboard));
        PaperLedger.Account a;
        try{a=PaperStore.load(this);}catch(Exception e){note("دفتر دمو قابل خواندن نیست؛ جهت جلوگیری از از دست رفتن تاریخچه بازنشانی خودکار انجام نشد.");return;}
        LinearLayout wallet=card(body);
        put(wallet,text("موجودی آزاد مجازی",13,MUTED));
        TextView amount=text(n(a.cash)+" USDT",23,INK);amount.setTypeface(null,Typeface.BOLD);put(wallet,amount);
        put(wallet,text("هدف هر پوزیشن • ۱ تتر خالص پس از هزینه‌ها",13,GOLD));
        if(a.starting!=200&&a.open.isEmpty()&&!a.auto)put(wallet,btn("شروع با ۲۰۰ تتر و حفظ تاریخچه",()->dialog = new AlertDialog.Builder(this)
            .setMessage("موجودی دوره جدید به ۲۰۰ تتر تغییر کند؟ تاریخچه قبلی باقی می‌ماند.")
            .setPositiveButton("شروع دوره",(dlg,id)->{
                try{PaperStore.transact(this,x->{if(x.auto||!x.open.isEmpty())throw new IllegalStateException();x.cash=x.starting=x.dayStart=200;x.dayLoss=0;x.lossDay=System.currentTimeMillis()/PaperLedger.DAY;return null;});render();}
                catch(Exception e){demoToast("ابتدا ربات و معاملات باز را بررسی کنید");}
            }).setNegativeButton("انصراف",null).show()));
        metric(wallet,"ارزش تخمینی حساب",n(a.equity())+" USDT",INK);
        double realized=Math.abs(a.realized())<.005?0:a.realized();
        metric(wallet,"سود/زیان بسته‌شده",n(realized)+" USDT",realized>=0?GREEN:RED);
        boolean stale=false;long now=System.currentTimeMillis();for(PaperLedger.Position p:a.open)if(now-p.lastTime>120000L||p.lastTime>now+60000L)stale=true;
        if(stale)put(wallet,text("بعضی قیمت‌ها قدیمی‌اند؛ ارزش حساب برآوردی است.",12,RED));
        if(!demoError.isEmpty())note(demoError);
        LinearLayout m=horizontal();option(m,"اسپات",demoMarket.equals(PaperSignal.SPOT),()->{if(!demoScanning){progress="";scanPage=0;demoMarket=PaperSignal.SPOT;demoPlans.clear();render();}});option(m,"فیوچرز",demoMarket.equals(PaperSignal.FUTURES),()->{if(!demoScanning){progress="";scanPage=0;demoMarket=PaperSignal.FUTURES;demoPlans.clear();render();}});put(body,m);
        LinearLayout tabs=horizontal();
        option(tabs,"فرصت‌ها",demoTab.equals("opportunities"),()->{demoTab="opportunities";render();});
        option(tabs,"باز ("+a.open.size()+")",demoTab.equals("positions"),()->{demoTab="positions";render();});
        option(tabs,"تاریخچه",demoTab.equals("history"),()->{demoTab="history";render();});
        option(tabs,a.auto&&now<a.autoUntil?"ربات روشن":"ربات",demoTab.equals("robot"),()->{demoTab="robot";render();});
        put(body,tabs);
        if(demoTab.equals("robot")){
        heading("ربات معاملات مجازی");
        note("بازار ربات: "+demoLabel(demoMarket)+" • سقف مارجین");
        EditText robotMargin=new EditText(this);robotMargin.setSingleLine(true);robotMargin.setInputType(android.text.InputType.TYPE_CLASS_NUMBER|android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL);robotMargin.setTextColor(INK);robotMargin.setHint("۱۰ تا ۱۰۰۰ USDT مجازی");robotMargin.setText(Double.isFinite(demoMargin)?val(demoMargin):"");put(body,robotMargin);
        robotMargin.addTextChangedListener(new TextWatcher(){public void beforeTextChanged(CharSequence s,int a,int c,int f){}public void onTextChanged(CharSequence s,int st,int before,int count){try{demoMargin=Double.parseDouble(s.toString());}catch(Exception e){demoMargin=Double.NaN;}}public void afterTextChanged(Editable e){}});
        LinearLayout autoCard=card(body);
        boolean enabled=a.auto&&now<a.autoUntil;
        if(!enabled){
            riskControls(autoCard);leverageControls(autoCard);
            Switch mtf=new Switch(this);mtf.setText("تأیید روند ۴ساعته (آزمایشی)");mtf.setTextColor(INK);mtf.setChecked(robotConfirm);put(autoCard,mtf);
            mtf.setOnCheckedChangeListener((b,x)->{robotConfirm=x;WatchSettings.prefs(this).edit().putBoolean("robotConfirm",x).apply();});
            Switch management=new Switch(this);management.setText("خروج پله‌ای + تریلینگ (آزمایشی)");management.setTextColor(INK);management.setChecked(robotManaged);put(autoCard,management);
            management.setOnCheckedChangeListener((b,x)->{robotManaged=x;WatchSettings.prefs(this).edit().putBoolean("robotManaged",x).apply();});
            put(autoCard,text("مدت فعالیت خودکار",13,MUTED));
            LinearLayout durations=horizontal();
            for(int hours:new int[]{2,8,24,0})option(durations,hours==0?"تا توقف":hours+"h",robotHours==hours,()->{robotHours=hours;render();});
            put(autoCard,durations);
        }
        Switch autoSwitch=new Switch(this);autoSwitch.setText(enabled?"ربات دمو فعال • "+demoLabel(a.autoMarket):"ربات خودکار دمو");autoSwitch.setTextColor(INK);autoSwitch.setChecked(enabled);put(autoCard,autoSwitch);
        autoSwitch.setOnCheckedChangeListener((b,x)->autoPaper(x));
        if(enabled&&PaperSignal.FUTURES.equals(a.autoMarket))put(autoCard,text("اهرم فعال ربات • "+(a.autoLeverage==0?"خودکار":a.autoLeverage+"×"),13,GOLD));
        if(enabled)put(autoCard,text("فعال تا: "+(a.autoUntil==Long.MAX_VALUE?"خاموش کردن دستی":time(a.autoUntil))+" • "+riskLabel(a.autoRiskPercent)+" • سقف "+n(a.autoMargin)+" USDT",12,GOLD));
        if(enabled)put(autoCard,text("فیلتر ۴ساعته: "+(a.autoConfirm?"فعال":"خاموش")+" | مدیریت پله‌ای: "+(a.autoManaged?"فعال":"خاموش"),12,MUTED));
        if(enabled)put(autoCard,text(PaperRunner.running?"پایش سریع پس‌زمینه فعال":"پایش دوره‌ای اندروید؛ برای پایش سریع برنامه را باز نگه دار تا سرویس فعال شود",12,PaperRunner.running?GREEN:GOLD));
        PaperLedger.rollDay(a,now);
        metric(autoCard,"ریسک باز تخمینی",n(a.openRisk())+" / "+n(a.equity()*PaperLedger.MAX_PORTFOLIO_RISK)+" USDT",MUTED);
        metric(autoCard,"زیان بسته‌شده امروز (UTC)",n(a.dayLoss)+" / "+n(PaperLedger.dailyLimit(a))+" USDT",a.dayLoss>=PaperLedger.dailyLimit(a)?RED:INK);
        String pause=PaperLedger.autoBlock(a,now);if(!pause.isEmpty())put(autoCard,text(pause,13,RED));else if(a.auto&&a.autoPause!=null&&!a.autoPause.isEmpty())put(autoCard,text("آخرین رد ورود: "+a.autoPause,12,MUTED));
        put(autoCard,text("پایش دوره‌ای • "+(a.lastCycle>0?clock(a.lastCycle):"—")+" • "+a.lastStatus,12,MUTED));
        positionStatus=text(manualPositions,12,MUTED);put(autoCard,positionStatus);
        progressView=text(progress.isEmpty()?"اسکن دستی بازار برای "+demoLabel(demoMarket)+" • بدون ورود خودکار":progress,14,GOLD);
        put(autoCard,progressView);
        if(demoScanning)put(autoCard,btn("توقف اسکن دستی",this::stopManualScan));
        else put(autoCard,btn("بررسی اکنون",this::checkNow));
        if(demoScanning||!demoPlans.isEmpty())put(autoCard,btn("مشاهده نتیجه در فرصت‌ها",()->{
            demoTab="opportunities";scroll.scrollTo(0,0);render();
            scroll.post(()->{if(progressView!=null&&demoTab.equals("opportunities"))scroll.scrollTo(0,progressView.getTop());});
        }));
        note("ربات با اعلان پایدار تقریباً هر ۳۰ ثانیه قیمت را بررسی می‌کند؛ اسکن مرحله‌ای کل بازار در هر چرخه. در صورت توقف سرویس، بررسی جایگزین هر ۱۵ دقیقه یا بیشتر. قطع اینترنت و محدودیت باتری ممکن است باعث تأخیر شوند. خاموش کردن ربات ورود جدید را متوقف می‌کند؛ پوزیشن‌های قبلی بسته نمی‌شوند.");
        return;
        }
        note(PaperSignal.FUTURES.equals(demoMarket)?"فیوچرز دمو • Mark Price • اهرم حداکثر ۵x":"اسپات دمو • بدون اهرم");
        if(demoTab.equals("positions")){
            heading("پوزیشن‌های باز");
            if(a.open.isEmpty())note("پوزیشن بازی وجود ندارد؛ از فرصت‌ها یا نمودار شروع کن.");
            for(PaperLedger.Position p:a.open){
                LinearLayout c=card(body);put(c,text(p.symbol+"  |  "+p.side+"  "+p.leverage+"x",18,INK));put(c,text(demoLabel(p.market)+" • "+(p.source.equals("AUTO")?"ربات":"دستی")+" • "+time(p.opened),12,MUTED));
                TextView current=text("قیمت زنده",13,MUTED);put(c,current);
                bind(LiveFeed.id(p.symbol,p.market),current,(t,live)->{
                    current.setTextColor(live?GREEN:MUTED);
                    current.setText(live?"● زنده  "+val(t.price)+" • خالص تقریبی "+n(p.netAt(t.price))+" USDT":"در انتظار قیمت زنده");
                });
                double pnl=p.netAt(p.lastPrice);
                metric(c,"سود/زیان تخمینی",n(pnl)+" USDT",pnl>=0?GREEN:RED);
                metric(c,"قیمت ورود",val(p.entry),INK);metric(c,"آخرین قیمت مرجع",val(p.lastPrice),INK);metric(c,"زمان قیمت",time(p.lastTime),MUTED);
                metric(c,"اهرم / تأمین مالی",p.leverage+"× / "+n(p.funding),MUTED);metric(c,"مارجین / حجم اسمی",n(p.margin)+" / "+n(p.margin*p.leverage),INK);
                metric(c,"حد ضرر",val(p.stop),RED);metric(c,"هدف اول",p.firstTaken?"انجام شد":p.managed?val(p.firstTarget):"غیرفعال",GREEN);metric(c,"هدف نهایی",val(p.target),GREEN);
                positionTools(c,p);
                if(PaperSignal.FUTURES.equals(p.market))metric(c,"مرجع اتمام مارجین (تقریبی)",val(p.liquidationReference()),MUTED);
                LinearLayout actions=horizontal();option(actions,"نمودار پوزیشن",false,()->openDemoChart(positionPlan(p)));Button close=btn(demoBusy?"در حال بررسی…":"بستن دمو",()->closePaper(p));close.setEnabled(!demoBusy);actions.addView(close,new LinearLayout.LayoutParams(0,-2,1));put(c,actions);
            }
            return;
        }
        if(demoTab.equals("history")){
            showPaperReport(a,now);
            heading("تاریخچه خروج‌های دمو");if(a.history.isEmpty())note("هنوز معامله بسته نشده است.");
            for(PaperLedger.Position p:a.history){
                LinearLayout c=card(body);put(c,text(p.symbol+"  |  "+p.side+"  "+p.leverage+"x",16,INK));
                put(c,text(demoLabel(p.market)+" • "+(p.partial?"خروج جزئی • ":"خروج نهایی • ")+p.reason+" • "+time(p.closed),12,MUTED));
                if(p.entryReason!=null&&!p.entryReason.isEmpty())put(c,text("علت ورود: "+p.entryReason+" • "+p.frame,12,MUTED));
                metric(c,"ورود / خروج",val(p.entry)+" / "+val(p.exit),INK);if(p.riskAtEntry>0)metric(c,"ریسک اولیه تخصیصی",n(p.riskAtEntry)+" USDT",MUTED);metric(c,"کارمزد فرضی",n(p.openFee+p.exitFee)+" USDT",MUTED);metric(c,"سود/زیان خالص",n(p.pnl)+" USDT",p.pnl>=0?GREEN:RED);
            }
            return;
        }
        heading("فرصت‌های آزمایشی");
        EditText symbol=new EditText(this);symbol.setSingleLine(true);symbol.setTextColor(INK);symbol.setHintTextColor(MUTED);symbol.setHint("نماد مثل BTC یا SOL");symbol.setText(demoSymbol);put(body,symbol);
        symbol.addTextChangedListener(new TextWatcher(){public void beforeTextChanged(CharSequence s,int a,int c,int f){}public void onTextChanged(CharSequence s,int st,int before,int count){demoSymbol=s.toString();}public void afterTextChanged(Editable e){}});
        note("سقف مارجین مجازی (USDT)");EditText margin=new EditText(this);margin.setSingleLine(true);margin.setInputType(android.text.InputType.TYPE_CLASS_NUMBER|android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL);margin.setTextColor(INK);margin.setHint("مارجین مجازی USDT (۱۰ تا ۱۰۰۰)");margin.setText(Double.isFinite(demoMargin)?val(demoMargin):"");put(body,margin);
        margin.addTextChangedListener(new TextWatcher(){public void beforeTextChanged(CharSequence s,int a,int c,int f){}public void onTextChanged(CharSequence s,int st,int before,int count){try{demoMargin=Double.parseDouble(s.toString());}catch(Exception e){demoMargin=Double.NaN;}}public void afterTextChanged(Editable e){}});
        riskControls(body);leverageControls(body);
        Switch manage=new Switch(this);manage.setText("خروج پله‌ای و حد ضرر متحرک");manage.setTextColor(INK);manage.setChecked(demoManaged);put(body,manage);
        manage.setOnCheckedChangeListener((btn,x)->{demoManaged=x;WatchSettings.prefs(this).edit().putBoolean("demoManaged",x).apply();});
        note("مارجین هر پوزیشن ۱۰ تا ۱۰۰۰؛ کارمزد ۰٫۱٪ و لغزش ۰٫۰۵٪ هر سمت فرضی است.");
        LinearLayout scan=horizontal();Button one=btn(demoScanning?"در حال تحلیل…":"تحلیل نماد",()->scanDemo(false));one.setEnabled(!demoScanning);scan.addView(one,new LinearLayout.LayoutParams(0,-2,1));Button all=btn("اسکن کل اسپات",()->scanDemo(true));all.setEnabled(!demoScanning);LinearLayout.LayoutParams al=new LinearLayout.LayoutParams(0,-2,1);al.leftMargin=dp(4);scan.addView(all,al);put(body,scan);
        progressView=text(progress,13,MUTED);put(body,progressView);if(demoScanning)put(body,btn("توقف اسکن دستی",this::stopManualScan));
        ArrayList<PaperSignal.Plan> ranked=new ArrayList<>(demoPlans.values());
        if(!demoPlans.isEmpty()){
            Switch red=new Switch(this);red.setText("فقط هفته‌های قرمز");red.setTextColor(INK);red.setChecked(onlyRed);put(body,red);
            red.setOnCheckedChangeListener((button,checked)->{onlyRed=checked;scanPage=0;render();});
            if(onlyRed)ranked.removeIf(p->!p.redWeek);
        }
        ranked.sort((x,y)->Integer.compare(y.rank,x.rank));
        if(ranked.size()>12){
            LinearLayout pages=horizontal();
            option(pages,"قبلی",false,()->{scanPage=Math.max(0,scanPage-1);render();});
            option(pages,(scanPage+1)+" / "+((ranked.size()+11)/12),true,()->{scanPage=0;render();});
            option(pages,"بعدی",false,()->{scanPage=Math.min((ranked.size()-1)/12,scanPage+1);render();});
            put(body,pages);
        }
        for(PaperSignal.Plan p:ranked.subList(Math.min(ranked.size(),12*scanPage),Math.min(ranked.size(),12*(scanPage+1)))){
            if(!p.market.equals(demoMarket))continue;LinearLayout c=card(body);
            TextView title=text(p.symbol+"  •  "+signalLabel(p),17,p.eligible()?GOLD:INK);title.setTypeface(null,Typeface.BOLD);put(c,title);
            if(!p.eligible())put(c,text(p.confirmation,12,p.redWeek?RED:MUTED));
            PaperMarket.Price q=demoPrices.get(p.market+":"+p.symbol);
            liveLine(c,LiveFeed.id(p.symbol,p.market));
            TextView quoteView=text(demoQuoteLabel(p,q),13,MUTED);put(c,quoteView);demoPriceViews.put(p.market+":"+p.symbol,quoteView);
            put(c,text(p.score+"/4 شرط  |  "+p.reason,13,MUTED));if(p.candleEvidence!=null&&!p.candleEvidence.isEmpty())put(c,text("کندل: "+p.candleEvidence,12,MUTED));levels(c,p);
            LinearLayout actions=horizontal();option(actions,"نمودار",false,()->openDemoChart(p));
            if(p.eligible())option(actions,"بازکردن دمو",true,()->openPaper(p));put(c,actions);
        }
        note("سناریوها صرفاً از کندل بسته و قواعد EMA، RSI، MACD و حجم ساخته می‌شوند؛ مدل آموزشی است و بازده تضمین نمی‌شود. تأمین مالی با نرخ تسویه و قیمت زمان پایش برآورد می‌شود. لیکوییدیشن تقریبی است.");
    }
    void showAlerts(){
        heading("پایش ریسک و تنظیمات");LinearLayout c=card(body);
        put(c,btn("تغییر رمز ورود",()->{foreground=false;lock.show(true);}));
        if(lock.canUseBiometrics() || lock.store.biometric())
            put(c,btn(lock.store.biometric()?"غیرفعال کردن ورود بیومتریک":"فعال کردن اثر انگشت یا بیومتریک قوی",lock::toggleBiometric));
        Switch theme=new Switch(this);theme.setText("حالت تیره");theme.setTextColor(INK);theme.setChecked(dark);put(c,theme);theme.setOnCheckedChangeListener((b,x)->{WatchSettings.prefs(this).edit().putBoolean("dark",x).apply();recreate();});
        Switch sw=new Switch(this);sw.setText("قیمت زنده و به‌روزرسانی خودکار بازار");sw.setTextColor(INK);sw.setChecked(auto);put(c,sw);sw.setOnCheckedChangeListener((b,x)->{auto=x;WatchSettings.prefs(this).edit().putBoolean("auto",x).apply();});
        Switch alerts=new Switch(this);alerts.setText("هشدار پس‌زمینه ارزهای منتخب ("+WatchSettings.watch(this).size()+")");alerts.setTextColor(INK);alerts.setChecked(WatchSettings.prefs(this).getBoolean("risk",false));put(c,alerts);
        alerts.setOnCheckedChangeListener((b,x)->{if(x&&Build.VERSION.SDK_INT>=33&&checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED){requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS},72);return;}setAlerts(x);});
        heading("آستانه افت ۲۴ ساعته");
        LinearLayout thresholds=horizontal();for(int d:new int[]{3,5,8,10})option(thresholds,d+"٪",WatchSettings.drop(this)==d,()->{WatchSettings.prefs(this).edit().putInt("drop",d).apply();render();});put(body,thresholds);
        note("بررسی دوره‌ای اندروید: هر ۱۵ دقیقه یا بیشتر؛ افت از آستانه بالا یا ۵ از ۷ نشانه ضعف در کندل یک‌ساعته؛ تکرار حداکثر هر ۴ ساعت برای هر ارز.");
        android.content.SharedPreferences pref=WatchSettings.prefs(this);
        NotificationManager nm=(NotificationManager)getSystemService(NOTIFICATION_SERVICE);
        if(!nm.areNotificationsEnabled())note("اعلان‌های گوشی برای برنامه غیرفعال است.");
        heading("وضعیت آخرین بررسی پس‌زمینه");
        long attempt=pref.getLong("lastAttempt",0),last=pref.getLong("lastCheck",0), sent=pref.getLong("lastNotification",0);
        note("آخرین تلاش: "+(attempt==0?"—":time(attempt))+"\nآخرین بررسی: "+(last==0?"—":time(last))+"\n"+pref.getString("checkState","هنوز بررسی نشده")+"\nآخرین اعلان: "+(sent==0?"—":time(sent)));
        note(pref.getString("lastFindings",""));
        note("این ابزار پایش داده و قواعد تکنیکال است، نه مدل پیش‌بینی AI؛ بدون تضمین سود و بدون معامله واقعی.");
    }
    void setAlerts(boolean x){WatchSettings.prefs(this).edit().putBoolean("risk",x).apply();boolean enabled=x&&RiskJob.schedule(this);WatchSettings.prefs(this).edit().putBoolean("risk",enabled).apply();if(!enabled)RiskJob.cancel(this);if(x&&!enabled)Toast.makeText(this,"زمان‌بندی هشدار فعال نشد",Toast.LENGTH_LONG).show();if(page.equals("alerts"))render();}
    @Override public void onRequestPermissionsResult(int code,String[] p,int[] result){super.onRequestPermissionsResult(code,p,result);if(code==72){setAlerts(result.length>0&&result[0]==PackageManager.PERMISSION_GRANTED);if(page.equals("alerts"))render();}}
}

