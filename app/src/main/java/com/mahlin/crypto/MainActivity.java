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

public class MainActivity extends Activity {
    int BG=0xfff3f7f6,PANEL=0xffffffff,GOLD=0xff087e76,INK=0xff172c33,
        MUTED=0xff63777d,GREEN=0xff087f5b,RED=0xffc33e51,LINE=0xffe2eae9,SOFT=0xffe2f1ef,ACTIVE=0xff087e76;
    boolean dark=false,boll=false,emaOverlay=true,levelOverlay=true,chartFull=false;String chartSub="Volume",detailTab="chart";
    CandleChart.State chartState=new CandleChart.State();
    LinearLayout brand; CandleChart chartView;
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
    String binanceError="",tabError="",detailError="";
    boolean binanceLoading,tabLoading,detailLoading,localLoading;
    Indicators.Result detail; long detailRequest;
    boolean foreground, auto=true;
    int tabQuoteMode=0;
    final Runnable tick=new Runnable(){public void run(){
        if(foreground){updateStatus();if(auto && ("watch".equals(page)||"market".equals(page))) refreshBinance();else if(page.equals("alerts"))render();}
        handler.postDelayed(this,60000);
    }};
    @Override public void onCreate(Bundle b){
        palette();setTheme(dark?android.R.style.Theme_Material_NoActionBar:android.R.style.Theme_Material_Light_NoActionBar);
        super.onCreate(b);if(b!=null){
            page=b.getString("page","watch");selected=b.getString("selected","BTC");selectedSymbol=b.getString("symbol","BTCUSDT");frame=b.getString("frame","1h");detailBack=b.getString("back","watch");
            detailTab=b.getString("detailTab","chart");chartFull=b.getBoolean("chartFull");chartSub=b.getString("chartSub","Volume");boll=b.getBoolean("boll");emaOverlay=b.getBoolean("ema",true);levelOverlay=b.getBoolean("levels",true);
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
        TextView version=text("پایش بازار  •  ۲.۳",12,GOLD);brand.addView(version);root.addView(brand);
        status=text("در حال اتصال...",12,MUTED);status.setPadding(dp(10),dp(8),dp(10),dp(8));status.setBackground(bg(SOFT,10));root.addView(status);
        nav=horizontal();nav.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);nav.setBackground(bg(PANEL,14));nav.setPadding(dp(2),dp(3),dp(2),dp(3));makeNav();
        scroll=new ScrollView(this);scroll.setFillViewport(false);scroll.setClipToPadding(false);scroll.setVerticalScrollBarEnabled(false);
        body=vertical();body.setPadding(0,dp(8),0,dp(18));scroll.addView(body);
        root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));root.addView(nav,new LinearLayout.LayoutParams(-1,-2));
        render();root.requestFocus();if(page.equals("detail"))loadDetail();else if(page.equals("tab"))refreshTab();else if(page.equals("watch")||page.equals("market"))refreshBinance();handler.postDelayed(tick,60000);
    }
    @Override protected void onStart(){super.onStart();foreground=true;updateStatus();if(page.equals("alerts"))render();
        if(snapshot!=null&&!snapshot.fresh(System.currentTimeMillis())&&auto&&!binanceLoading&&("watch".equals(page)||"market".equals(page)))refreshBinance();
    }
    @Override public void onBackPressed(){if(page.equals("detail")&&chartFull){chartFull=false;render();return;}if(page.equals("detail"))go(detailBack);else if(!page.equals("watch"))go("watch");else super.onBackPressed();}
    @Override protected void onSaveInstanceState(Bundle b){
        super.onSaveInstanceState(b);b.putString("page",page);b.putString("selected",selected);b.putString("symbol",selectedSymbol);b.putString("frame",frame);b.putString("back",detailBack);b.putString("detailTab",detailTab);b.putBoolean("chartFull",chartFull);b.putString("chartSub",chartSub);b.putBoolean("boll",boll);b.putBoolean("ema",emaOverlay);b.putBoolean("levels",levelOverlay);b.putString("query",query);b.putString("sort",sort);b.putString("tabQuery",tabQuery);b.putInt("tabQuoteMode",tabQuoteMode);b.putInt("visible",chartState.visible);b.putInt("end",chartState.end);b.putInt("chosen",chartState.chosen);
    }
    @Override protected void onStop(){foreground=false;super.onStop();}
    @Override protected void onDestroy(){handler.removeCallbacksAndMessages(null);exec.shutdownNow();super.onDestroy();}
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
        navItem("tab","تبدیل",page.equals("tab"),()->go("tab"));navItem("alerts","هشدارها",page.equals("alerts"),()->go("alerts"));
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
    void go(String p){chartFull=false;if(page.equals("detail")&&!p.equals("detail")){detailRequest++;compareRequest++;comparing=false;if(compareTask!=null)compareTask.cancel(true);if(detailTask!=null)detailTask.cancel(true);}page=p;scroll.scrollTo(0,0);makeNav();render();if(p.equals("tab")&&localMarkets==null&&!tabLoading)refreshTab();else if((p.equals("market")||p.equals("watch"))&&(snapshot==null||!snapshot.fresh(System.currentTimeMillis()))&&!binanceLoading)refreshBinance();}
    void render(){
        if(isFinishing()||isDestroyed())return;
        int y=scroll.getScrollY();boolean full=page.equals("detail")&&chartFull;
        boolean detailPage=page.equals("detail");brand.setVisibility(detailPage?View.GONE:View.VISIBLE);status.setVisibility(detailPage?View.GONE:View.VISIBLE);nav.setVisibility(full?View.GONE:View.VISIBLE);
        root.setPadding(full?dp(3):dp(12),full?dp(2):dp(8),full?dp(3):dp(12),dp(4));body.setPadding(0,dp(4),0,dp(14));chartView=null;
        makeNav();body.removeAllViews();marketSearch=null;marketUpdate=null;marketRefresh=null;marketError=null;
        updateStatus();
        switch(page){case "market": showMarket();break;case "tab":showTab();break;case "detail":showDetail();break;case "alerts":showAlerts();break;default:showWatch();}
        if(y>0&&!full)scroll.post(()->scroll.scrollTo(0,y));
    }
    void updateStatus(){
        if(status==null)return;
        long now=System.currentTimeMillis();
        boolean stale=snapshot!=null&&(!snapshot.fresh(now)||!binanceError.isEmpty());
        String label=snapshot==null?"بدون داده":snapshot.rows.size()+" بازار • "+time(snapshot.received)+" • "+(stale?"داده قبلی":"دریافت اخیر");
        if(snapshot!=null&&snapshot.expected>snapshot.rows.size())label+=" • پوشش ناقص";
        status.setText("Binance | "+label+(binanceLoading?" • در حال دریافت":""));
        status.setTextColor(stale||(!binanceError.isEmpty())?GOLD:MUTED);
    }
    void updateMarketUI(){
        updateStatus();
        if(page.equals("market")&&marketUpdate!=null){
            marketRefresh.setText(binanceLoading?"در حال دریافت...":"به‌روزرسانی بازار");marketRefresh.setEnabled(!binanceLoading);
            marketError.setText(binanceError.isEmpty()?"":"خطای بایننس: "+binanceError+" • داده قبلی در صورت وجود");
            marketError.setVisibility(binanceError.isEmpty()?View.GONE:View.VISIBLE);
            marketUpdate.run();
        }else if(page.equals("watch"))render();
    }
    static String time(long t){return new java.text.SimpleDateFormat("MM/dd  HH:mm",Locale.US).format(new Date(t));}
    static String price(String p){try{return new BigDecimal(p).stripTrailingZeros().toPlainString();}catch(Exception e){return p;}}
    static String n(double a){return Double.isFinite(a)?String.format(Locale.US,"%.2f",a):"—";}
    static String p(double a){if(!Double.isFinite(a))return "—";return String.format(Locale.US,"%+.2f%%",a);}
    static String val(double a){return Double.isFinite(a)?BigDecimal.valueOf(a).round(new java.math.MathContext(8)).stripTrailingZeros().toPlainString():"—";}
    static String volume(double v){return v>=1000000?n(v/1000000)+"M":v>=1000?n(v/1000)+"K":n(v);}
    void refreshBinance(){
        if(binanceLoading)return;binanceLoading=true;updateMarketUI();
        exec.execute(()->{try{Market.Snapshot s=Market.binance();SnapshotCache.save(this,s);handler.post(()->{if(isDestroyed())return;snapshot=s;binanceError="";binanceLoading=false;updateMarketUI();});}
        catch(Exception e){handler.post(()->{if(isDestroyed())return;binanceError=message(e);binanceLoading=false;updateMarketUI();});}});
    }
    static String message(Exception e){
        for(Throwable t=e;t!=null;t=t.getCause()){
            if(t instanceof Market.HttpError){int code=((Market.HttpError)t).status;return code==429||code==418?"محدودیت درخواست؛ کمی بعد تلاش کن":"پاسخ سرور HTTP "+code;}
            if(t instanceof java.net.SocketTimeoutException)return "پایان مهلت اتصال";
            if(t instanceof java.net.UnknownHostException)return "دسترسی به آدرس سرور برقرار نیست";
            if(t instanceof javax.net.ssl.SSLException)return "خطای امنیت ارتباط TLS";
        }
        String m=e.getMessage();if(m!=null&&(m.contains("Stale")||m.contains("irregular")||m.contains("Need 55")))return "تاریخچه کافی، تازه یا پیوسته نیست";
        return "دریافت یا اعتبارسنجی داده ناموفق";
    }
    void refreshButton(){Button b=btn(binanceLoading?"در حال دریافت...":"به‌روزرسانی بازار",this::refreshBinance);b.setEnabled(!binanceLoading);put(body,b);
        if(!binanceError.isEmpty())note("خطای بایننس: "+binanceError+(snapshot!=null?"؛ آخرین داده موفق نمایش داده می‌شود":""));}
    void showWatch(){
        heading("فهرست پایش | Binance / USDT");refreshButton();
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
        if(!q.fresh(System.currentTimeMillis()))put(c,text("بازه آماری قدیمی یا تأییدنشده"+(q.closeTime>0?" | "+time(q.closeTime):""),12,GOLD));
        if(watch&&q.fresh(System.currentTimeMillis())&&q.change<=-WatchSettings.drop(this))put(c,text("هشدار: افت ۲۴ ساعته از آستانه انتخابی",12,RED));
        c.setOnClickListener(v->openDetail(q));c.setContentDescription(q.base+" "+q.price+" USDT "+p(q.change)+" تحلیل");
    }
    void showMarket(){
        heading("اسکن بازار اسپات | USDT");
        marketRefresh=btn(binanceLoading?"در حال دریافت...":"به‌روزرسانی بازار",this::refreshBinance);marketRefresh.setEnabled(!binanceLoading);put(body,marketRefresh);
        marketError=text(binanceError.isEmpty()?"":"خطای بایننس: "+binanceError,13,GOLD);marketError.setVisibility(binanceError.isEmpty()?View.GONE:View.VISIBLE);put(body,marketError);
        note("تغییر و حجم معاملات در ۲۴ ساعت گذشته (نه پیش‌بینی)");
        Switch liquidity=new Switch(this);liquidity.setText("فقط حجم ۲۴ساعته ≥ ۱ میلیون تتر");liquidity.setTextColor(INK);liquidity.setChecked(liquidOnly);put(body,liquidity);
        liquidity.setOnCheckedChangeListener((b,x)->{liquidOnly=x;marketLimit=40;if(marketUpdate!=null)marketUpdate.run();});
        LinearLayout controls=horizontal();option(controls,"حجم",sort.equals("volume"),()->{sort="volume";marketLimit=40;render();});option(controls,"رشد",sort.equals("gain"),()->{sort="gain";marketLimit=40;render();});option(controls,"افت",sort.equals("loss"),()->{sort="loss";marketLimit=40;render();});put(body,controls);
        EditText search=new EditText(this);search.setSingleLine(true);search.setTextColor(INK);search.setHintTextColor(MUTED);search.setHint("جستجوی ارز، مثلاً SOL");search.setBackground(bg(PANEL,12));search.setPadding(dp(13),dp(10),dp(13),dp(10));search.setText(query);put(body,search);marketSearch=search;
        LinearLayout results=vertical();put(body,results); Runnable update=()->{
            results.removeAllViews();if(snapshot==null)return;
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
    void openDetail(Market.Quote q){detailBack=page;selected=q.base;selectedSymbol=q.symbol;frame="1h";frameResults.clear();frameErrors.clear();chartSub="Volume";detailTab="chart";chartFull=false;chartState=new CandleChart.State();page="detail";detail=null;detailError="";scroll.scrollTo(0,0);loadDetail();}
    void loadDetail(){
        long request=++detailRequest;String symbol=selectedSymbol,interval=frame;if(detailTask!=null)detailTask.cancel(true);detail=null;detailLoading=true;detailError="";render();
        detailTask=exec.submit(()->{try{Indicators.Result r=Market.technical(symbol,interval);handler.post(()->{if(request!=detailRequest||isDestroyed())return;detail=r;frameResults.put(interval,r);detailLoading=false;if(page.equals("detail"))render();});}
        catch(Exception e){handler.post(()->{if(request!=detailRequest||isDestroyed())return;detailError=message(e);detailLoading=false;if(page.equals("detail"))render();});}});
    }
    void showDetail(){
        LinearLayout head=horizontal();head.setGravity(Gravity.CENTER_VERTICAL);
        TextView name=text(selected+" / USDT",20,INK);name.setTypeface(null,Typeface.BOLD);head.addView(name,new LinearLayout.LayoutParams(0,-2,1));
        if(!chartFull&&detailTab.equals("chart")&&detail!=null){
            Button expand=btn("تمام‌صفحه",()->{chartFull=true;scroll.scrollTo(0,0);render();});expand.setTextSize(12);LinearLayout.LayoutParams ex=new LinearLayout.LayoutParams(-2,-2);ex.rightMargin=dp(4);head.addView(expand,ex);
        }
        Button back=btn(chartFull?"خروج از تمام‌صفحه":"بازگشت",()->{if(chartFull){chartFull=false;scroll.scrollTo(0,0);render();}else go(detailBack);});head.addView(back,new LinearLayout.LayoutParams(-2,-2));put(body,head);
        if(!chartFull){
            note("بایننس • کندل‌های بسته‌شده");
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
            showRiskCard(r);
            LinearLayout actions=horizontal();
            option(actions,WatchSettings.watch(this).contains(selected)?"★ حذف از منتخب":"☆ افزودن به منتخب",false,()->{if(!WatchSettings.toggle(this,selected))Toast.makeText(this,"حداکثر ۱۵ ارز",Toast.LENGTH_SHORT).show();render();});
            option(actions,"تحلیل کامل",true,()->{detailTab="analysis";scroll.scrollTo(0,0);render();});put(body,actions);
            put(body,btn("تازه‌سازی نمودار",this::loadDetail));
            return;
        }
        showRiskCard(r);
        heading("اندیکاتورها");
        LinearLayout a=card(body);
        metric(a,"RSI 14",n(r.rsi),r.rsi>=70||r.rsi<=30?GOLD:INK);
        metric(a,"EMA 20",val(r.ema20),CandleChart.EMA20);metric(a,"EMA 50",val(r.ema50),CandleChart.EMA50);
        metric(a,"MACD",val(r.macd),INK);metric(a,"Signal",val(r.signal),CandleChart.EMA50);metric(a,"Histogram",val(r.macdHistogram),r.macdHistogram>=0?GREEN:RED);
        metric(a,"باند بالایی BB20",val(r.bollUpper),INK);metric(a,"باند پایینی BB20",val(r.bollLower),INK);
        metric(a,"ATR 14",val(r.atr)+" USDT",INK);metric(a,"نوسان ATR / قیمت",n(100*r.atr/r.close)+"%",INK);
        metric(a,"حجم نسبی ۲۰ کندل",n(r.volumeRatio)+"x",INK);metric(a,"فاصله از سقف ۲۰ کندل",p(r.drawdown),RED);
        heading("سطوح تاریخی • ۲۰ کندل قبلی");
        LinearLayout z=card(body);metric(z,"حمایت",val(r.support),GREEN);metric(z,"مقاومت",val(r.resistance),RED);
        if(r.breakDown)put(z,text("شکست کف ۲۰ کندل قبلی در آخرین کندل بسته‌شده",14,RED));
        note("این سطوح تضمین بازگشت قیمت نیستند.");
        put(body,btn("تازه‌سازی تحلیل",this::loadDetail));
        heading("مقایسه چهار تایم‌فریم");
        Button compare=btn(comparing?"در حال دریافت...":"بررسی 15m / 1h / 4h / 1d",this::compareFrames);compare.setEnabled(!comparing);put(body,compare);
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
    void showRiskCard(Indicators.Result r){
        LinearLayout c=card(body);String risk=r.risk>=5?"نشانه‌های متعدد":r.risk>=3?"چند نشانه":"نشانه‌های محدود";
        put(c,text("ضعف روند  "+r.risk+" از ۷  •  "+risk,17,r.risk>=5?RED:r.risk>=3?GOLD:INK));
        LinearLayout bar=horizontal();for(int i=0;i<7;i++){View segment=new View(this);segment.setBackground(bg(i<r.risk?(r.risk>=5?RED:GOLD):LINE,3));LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,dp(6),1);lp.setMargins(dp(2),dp(4),dp(2),dp(4));bar.addView(segment,lp);}put(c,bar);
        if(!r.reasons.isEmpty())put(c,text(r.reasons,13,INK));
        put(c,text("امتیاز قواعد تکنیکال؛ احتمال ریزش نیست.",12,MUTED));
    }
    void showChartPanel(Indicators.Result r){
        LinearLayout panel=vertical();panel.setBackground(bg(PANEL,12));panel.setPadding(dp(6),dp(5),dp(6),dp(5));put(body,panel);
        LinearLayout summary=horizontal();summary.setGravity(Gravity.CENTER_VERTICAL);
        TextView value=text(val(r.close),chartFull?18:22,INK);value.setTypeface(null,Typeface.BOLD);summary.addView(value,new LinearLayout.LayoutParams(0,-2,1));
        TextView move=text(p(r.change),13,r.change>=0?GREEN:RED);summary.addView(move,new LinearLayout.LayoutParams(-2,-2));if(!chartFull)put(panel,summary);
        TextView selectedTime=text("آخرین کندل بسته: "+time(r.time)+"  |  USDT",11,MUTED);put(panel,selectedTime);
        final TextView[] ohlc=new TextView[4];String[] keys={"O","H","L","C"};
        for(int j=0;j<2;j++){LinearLayout row=horizontal();
            for(int i=j*2;i<j*2+2;i++){TextView t=text("",12,INK);t.setPadding(dp(3),dp(2),dp(3),dp(2));row.addView(t,new LinearLayout.LayoutParams(0,-2,1));ohlc[i]=t;}put(panel,row);}
        chartControls(panel,new String[]{"EMA 20/50","BB 20","حمایت / مقاومت"},new boolean[]{emaOverlay,boll,levelOverlay},i->{
            if(i==0)emaOverlay=!emaOverlay;else if(i==1)boll=!boll;else levelOverlay=!levelOverlay;render();
        });
        String[] subs={"Volume","RSI","MACD"};chartControls(panel,new String[]{"حجم","RSI","MACD"},new boolean[]{chartSub.equals("Volume"),chartSub.equals("RSI"),chartSub.equals("MACD")},i->{chartSub=subs[i];render();});
        String legends=(emaOverlay?"EMA20   EMA50   ":"")+(boll?"BB20   ":"")+(levelOverlay?"S / R":"");
        TextView legend=text(legends,11,MUTED);if(!legends.trim().isEmpty()){
            android.text.SpannableString colors=new android.text.SpannableString(legends);
            String[] tags={"EMA20","EMA50","BB20","S / R"};int[] hues={CandleChart.EMA20,CandleChart.EMA50,CandleChart.BB,GOLD};
            for(int j=0;j<tags.length;j++){int at=legends.indexOf(tags[j]);if(at>=0)colors.setSpan(new android.text.style.ForegroundColorSpan(hues[j]),at,at+tags[j].length(),android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);}
            legend.setText(colors);put(panel,legend);
        }
        int heightDp=getResources().getConfiguration().screenHeightDp,widthDp=getResources().getConfiguration().screenWidthDp;
        int rootDp=root.getHeight()>0?Math.round(root.getHeight()/getResources().getDisplayMetrics().density):heightDp;
        int target=chartFull?Math.max(190,rootDp-322):Math.max(300,Math.min(350,Math.round(heightDp*.47f)));
        chartView=new CandleChart(this,r,INK,MUTED,LINE,GREEN,RED,GOLD,PANEL,emaOverlay,boll,levelOverlay,chartSub,chartState,target,index->{
            int i=ChartMath.clamp(index,0,r.candles.length-1);Indicators.Candle k=r.candles[i];double[] v={k.open,k.high,k.low,k.close};
            for(int j=0;j<4;j++){ohlc[j].setText(keys[j]+"  "+ChartMath.shortPrice(v[j]));ohlc[j].setTextColor(j==3?(k.close>=k.open?GREEN:RED):INK);}
            selectedTime.setText((i==r.candles.length-1?"آخرین کندل بسته: ":"کندل انتخابی: ")+time(k.time)+" | USDT");
        });put(panel,chartView);
        int index=chartState.chosen>=0&&chartState.chosen<r.candles.length?chartState.chosen:r.candles.length-1;
        Indicators.Candle k=r.candles[index];double[] v={k.open,k.high,k.low,k.close};for(int j=0;j<4;j++){ohlc[j].setText(keys[j]+"  "+ChartMath.shortPrice(v[j]));ohlc[j].setTextColor(j==3?(k.close>=k.open?GREEN:RED):INK);}
        selectedTime.setText((index==r.candles.length-1?"آخرین کندل بسته: ":"کندل انتخابی: ")+time(k.time)+" | USDT");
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
        if(comparing)return;comparing=true;frameErrors.clear();final long request=++compareRequest;final String symbol=selectedSymbol;render();
        compareTask=exec.submit(()->{
            for(String tf:Market.FRAMES){
                if(Thread.currentThread().isInterrupted())return;
                try{Indicators.Result x=Market.technical(symbol,tf);handler.post(()->{if(compareRequest!=request||!page.equals("detail")||isDestroyed())return;frameResults.put(tf,x);render();});}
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
    void localQuote(Market.TabMarket m){
        if(localLoading)return;localLoading=true;localErrors.remove(m.symbol);render();
        exec.execute(()->{try{Market.Trade t=Market.trade(m);handler.post(()->{if(isDestroyed())return;localQuotes.put(m.symbol,t);localLoading=false;if(page.equals("tab"))render();});}
        catch(Exception e){handler.post(()->{if(isDestroyed())return;localLoading=false;localErrors.put(m.symbol,message(e));if(page.equals("tab"))render();});}});
    }
    void showTab(){
        heading("بازارهای اسپات تبدیل");note("قیمت تبدیل: آخرین معامله واقعی در بازار انتخابی. قیمت بایننس جایگزین تحلیل جهانی است، نه قیمت تبدیل.");
        Button b=btn(tabLoading?"در حال اتصال...":"دریافت بازارهای تبدیل",this::refreshTab);b.setEnabled(!tabLoading);put(body,b);
        if(!tabError.isEmpty())note("خطای تبدیل: "+tabError+" • همچنان می‌توانی از بخش بایننس استفاده کنی.");
        if(localMarkets==null)return;
        LinearLayout r=horizontal();option(r,"تتر",tabQuoteMode==0,()->{tabQuoteMode=0;render();});option(r,"تومان",tabQuoteMode==1,()->{tabQuoteMode=1;render();});put(body,r);
        String quote=tabQuoteMode==0?"USDT":"IRT";
        int count=0;for(Market.TabMarket m:localMarkets)if(m.quote.equals(quote))count++;
        note(count+" بازار فعال • لمس هر بازار برای دریافت آخرین معامله");
        EditText search=new EditText(this);search.setSingleLine(true);search.setTextColor(INK);search.setHintTextColor(MUTED);search.setHint("جستجوی بازار تبدیل");search.setText(tabQuery);put(body,search);
        LinearLayout list=vertical();put(body,list);
        Runnable fill=()->{list.removeAllViews();String s=search.getText().toString().trim().toUpperCase(Locale.ROOT);
            ArrayList<Market.TabMarket> markets=new ArrayList<>();for(Market.TabMarket m:localMarkets)if(m.quote.equals(quote)&&m.symbol.contains(s))markets.add(m);
            markets.sort((a,z)->{int ar=Arrays.asList(Market.WATCH).indexOf(a.base),br=Arrays.asList(Market.WATCH).indexOf(z.base);if(ar<0)ar=99;if(br<0)br=99;return ar==br?a.base.compareTo(z.base):Integer.compare(ar,br);});
            for(int i=0;i<Math.min(tabLimit,markets.size());i++){Market.TabMarket m=markets.get(i);LinearLayout c=card(list);put(c,text(m.base+" / "+m.quote,16,INK));
                Market.Trade t=localQuotes.get(m.symbol);
                if(t!=null)put(c,text(price(t.price)+" "+m.quote+" • "+time(t.time)+" (زمان معامله)"+(System.currentTimeMillis()-t.time>180000?" • قدیمی":""),14,System.currentTimeMillis()-t.time>180000?GOLD:INK));
                if(localErrors.containsKey(m.symbol))put(c,text("خطا: "+localErrors.get(m.symbol),13,RED));
                Button get=btn(localLoading?"در حال دریافت...":"آخرین معامله",()->localQuote(m));get.setEnabled(!localLoading);put(c,get);}
            put(list,text("نمایش "+Math.min(tabLimit,markets.size())+" از "+markets.size(),12,MUTED));
            if(markets.size()>tabLimit)put(list,btn("نمایش ۴۰ بازار دیگر",()->{tabLimit+=40;render();}));};
        search.addTextChangedListener(new TextWatcher(){public void beforeTextChanged(CharSequence s,int a,int c,int f){}public void onTextChanged(CharSequence s,int st,int before,int count){tabQuery=s.toString();tabLimit=40;fill.run();}public void afterTextChanged(Editable e){}});fill.run();
    }
    void showAlerts(){
        heading("پایش ریسک و تنظیمات");LinearLayout c=card(body);
        Switch theme=new Switch(this);theme.setText("حالت تیره");theme.setTextColor(INK);theme.setChecked(dark);put(c,theme);theme.setOnCheckedChangeListener((b,x)->{WatchSettings.prefs(this).edit().putBoolean("dark",x).apply();recreate();});
        Switch sw=new Switch(this);sw.setText("به‌روزرسانی خودکار در صفحه بازار • ۱ دقیقه");sw.setTextColor(INK);sw.setChecked(auto);put(c,sw);sw.setOnCheckedChangeListener((b,x)->{auto=x;WatchSettings.prefs(this).edit().putBoolean("auto",x).apply();});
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
        note("این ابزار پایش داده و قواعد تکنیکال است، نه مدل پیش‌بینی AI؛ بدون تضمین سود و بدون معامله خودکار.");
    }
    void setAlerts(boolean x){WatchSettings.prefs(this).edit().putBoolean("risk",x).apply();boolean enabled=x&&RiskJob.schedule(this);WatchSettings.prefs(this).edit().putBoolean("risk",enabled).apply();if(!enabled)RiskJob.cancel(this);if(x&&!enabled)Toast.makeText(this,"زمان‌بندی هشدار فعال نشد",Toast.LENGTH_LONG).show();if(page.equals("alerts"))render();}
    @Override public void onRequestPermissionsResult(int code,String[] p,int[] result){super.onRequestPermissionsResult(code,p,result);if(code==72){setAlerts(result.length>0&&result[0]==PackageManager.PERMISSION_GRANTED);if(page.equals("alerts"))render();}}
}

