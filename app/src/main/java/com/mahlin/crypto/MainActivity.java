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
    boolean dark=false,boll=false;String chartSub="Volume";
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
        super.onCreate(b);getWindow().setStatusBarColor(BG);getWindow().setNavigationBarColor(BG);
        getWindow().getDecorView().setSystemUiVisibility(dark?0:View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR|(Build.VERSION.SDK_INT>=26?View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR:0));
        auto=WatchSettings.prefs(this).getBoolean("auto",true);
        snapshot=SnapshotCache.load(this);
        root=vertical();root.setFocusableInTouchMode(true);root.setBackgroundColor(BG);root.setPadding(dp(12),dp(10),dp(12),dp(4));setContentView(root);
        LinearLayout brand=horizontal();brand.setGravity(Gravity.CENTER_VERTICAL);
        title=text("MAHLIN",25,INK);title.setTypeface(null,Typeface.BOLD);
        brand.addView(title,new LinearLayout.LayoutParams(0,-2,1));
        TextView version=text("پایش بازار   •   ۲.۲",12,GOLD);brand.addView(version);root.addView(brand);
        status=text("در حال اتصال...",12,MUTED);status.setPadding(dp(10),dp(8),dp(10),dp(8));status.setBackground(bg(SOFT,10));root.addView(status);
        nav=horizontal();nav.setBackground(bg(PANEL,14));nav.setPadding(dp(2),dp(5),dp(2),dp(3));makeNav();
        scroll=new ScrollView(this);scroll.setFillViewport(false);
        body=vertical();body.setPadding(0,dp(8),0,dp(18));scroll.addView(body);
        root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));root.addView(nav);
        render();root.requestFocus();refreshBinance();handler.postDelayed(tick,60000);
    }
    @Override protected void onStart(){super.onStart();foreground=true;updateStatus();if(page.equals("alerts"))render();
        if(snapshot!=null&&!snapshot.fresh(System.currentTimeMillis())&&auto&&!binanceLoading&&("watch".equals(page)||"market".equals(page)))refreshBinance();
    }
    @Override public void onBackPressed(){if(page.equals("detail"))go(detailBack);else if(!page.equals("watch"))go("watch");else super.onBackPressed();}
    @Override protected void onStop(){foreground=false;super.onStop();}
    @Override protected void onDestroy(){handler.removeCallbacksAndMessages(null);exec.shutdownNow();super.onDestroy();}
    int dp(float x){return (int)(getResources().getDisplayMetrics().density*x+.5f);}
    LinearLayout vertical(){LinearLayout l=new LinearLayout(this);l.setOrientation(LinearLayout.VERTICAL);return l;}
    LinearLayout horizontal(){LinearLayout l=new LinearLayout(this);l.setOrientation(LinearLayout.HORIZONTAL);return l;}
    TextView text(String s,int size,int color){TextView v=new TextView(this);v.setText(s);v.setTextDirection(View.TEXT_DIRECTION_FIRST_STRONG);v.setTextSize(size);v.setTextColor(color);v.setPadding(0,dp(3),0,dp(3));return v;}
    GradientDrawable bg(int color,int corner){GradientDrawable g=new GradientDrawable();g.setColor(color);g.setCornerRadius(dp(corner));return g;}
    void put(LinearLayout parent,View v){parent.addView(v,new LinearLayout.LayoutParams(-1,-2));}
    void heading(String s){TextView t=text(s,19,INK);t.setGravity(Gravity.RIGHT);t.setTypeface(null,Typeface.BOLD);t.setPadding(0,dp(13),0,dp(6));put(body,t);}
    void note(String s){TextView t=text(s,12,MUTED);t.setGravity(Gravity.RIGHT);t.setLineSpacing(dp(2),1);put(body,t);}
    LinearLayout card(LinearLayout parent){LinearLayout c=vertical();GradientDrawable surface=bg(PANEL,13);surface.setStroke(dp(1),LINE);c.setBackground(surface);c.setPadding(dp(12),dp(10),dp(12),dp(10));
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.bottomMargin=dp(7);parent.addView(c,lp);return c;}
    Button btn(String label,Runnable action){Button b=new Button(this);b.setText(label);b.setAllCaps(false);b.setTextSize(13);b.setTextColor(INK);b.setBackgroundTintList(null);b.setBackground(bg(SOFT,10));b.setMinHeight(dp(44));b.setPadding(dp(8),dp(5),dp(8),dp(5));b.setOnClickListener(v->action.run());return b;}
    void option(LinearLayout row,String label,boolean active,Runnable click){Button b=btn(label,click);if(active){b.setBackground(bg(ACTIVE,9));b.setTextColor(0xffffffff);}
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(0,dp(44),1);p.setMargins(dp(2),dp(4),dp(2),dp(4));row.addView(b,p);}
    void navItem(String icon,String label,boolean active,Runnable action){
        LinearLayout tile=vertical();tile.setGravity(Gravity.CENTER);tile.setBackground(bg(active?SOFT:PANEL,10));tile.setPadding(dp(3),dp(4),dp(3),dp(4));
        TextView glyph=text(icon,21,active?GOLD:MUTED);glyph.setGravity(Gravity.CENTER);put(tile,glyph);
        TextView name=text(label,11,active?GOLD:MUTED);name.setGravity(Gravity.CENTER);put(tile,name);
        tile.setContentDescription(label);tile.setFocusable(true);tile.setOnClickListener(v->action.run());
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,dp(60),1);lp.setMargins(dp(2),0,dp(2),0);nav.addView(tile,lp);
    }
    void makeNav(){nav.removeAllViews();navItem("☆","منتخب‌ها",page.equals("watch")||(page.equals("detail")&&detailBack.equals("watch")),()->go("watch"));navItem("▥","بازار",page.equals("market")||(page.equals("detail")&&detailBack.equals("market")),()->go("market"));navItem("⇄","تبدیل",page.equals("tab"),()->go("tab"));navItem("♧","هشدار و تنظیمات",page.equals("alerts"),()->go("alerts"));}
    void go(String p){if(page.equals("detail")&&!p.equals("detail")){detailRequest++;compareRequest++;comparing=false;if(compareTask!=null)compareTask.cancel(true);if(detailTask!=null)detailTask.cancel(true);}page=p;scroll.scrollTo(0,0);makeNav();render();if(p.equals("tab")&&localMarkets==null&&!tabLoading)refreshTab();else if((p.equals("market")||p.equals("watch"))&&snapshot==null&&!binanceLoading)refreshBinance();}
    void render(){
        if(isFinishing()||isDestroyed())return;
        int y=scroll.getScrollY();makeNav();body.removeAllViews();marketSearch=null;marketUpdate=null;marketRefresh=null;marketError=null;
        updateStatus();
        switch(page){case "market": showMarket();break;case "tab":showTab();break;case "detail":showDetail();break;case "alerts":showAlerts();break;default:showWatch();}
        if(y>0)scroll.post(()->scroll.scrollTo(0,y));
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
        LinearLayout name=vertical();name.setPadding(dp(9),0,dp(4),0);
        TextView symbol=text(q.base,16,INK);symbol.setTypeface(null,Typeface.BOLD);put(name,symbol);put(name,text("USDT",10,MUTED));row.addView(name,new LinearLayout.LayoutParams(0,-2,1.05f));
        LinearLayout value=vertical();TextView priceView=text(price(q.price),15,INK);priceView.setGravity(Gravity.RIGHT);priceView.setTypeface(null,Typeface.BOLD);put(value,priceView);TextView vol=text(volume(q.volume)+" USDT",10,MUTED);vol.setGravity(Gravity.RIGHT);put(value,vol);row.addView(value,new LinearLayout.LayoutParams(0,-2,1.5f));
        TextView change=text(p(q.change),13,q.change>0?GREEN:q.change<0?RED:MUTED);change.setGravity(Gravity.CENTER);change.setBackground(bg(q.change>0?(dark?0xff1e3d35:0xffe4f5ef):q.change<0?(dark?0xff422b33:0xfffbe9ed):SOFT,8));
        LinearLayout.LayoutParams ch=new LinearLayout.LayoutParams(dp(77),dp(33));ch.leftMargin=dp(8);row.addView(change,ch);put(c,row);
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
        EditText search=new EditText(this);search.setSingleLine(true);search.setTextColor(INK);search.setHintTextColor(MUTED);search.setHint("جستجوی ارز، مثلاً SOL");search.setBackground(bg(PANEL,12));search.setPadding(dp(13),dp(10),dp(13),dp(10));search.setText(query);put(body,search);marketSearch=search;note("نماد                     قیمت / حجم             تغییر ۲۴ساعته");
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
    void openDetail(Market.Quote q){detailBack=page;selected=q.base;selectedSymbol=q.symbol;frame="1h";frameResults.clear();frameErrors.clear();chartSub="Volume";page="detail";detail=null;detailError="";scroll.scrollTo(0,0);loadDetail();}
    void loadDetail(){
        long request=++detailRequest;String symbol=selectedSymbol,interval=frame;if(detailTask!=null)detailTask.cancel(true);detail=null;detailLoading=true;detailError="";render();
        detailTask=exec.submit(()->{try{Indicators.Result r=Market.technical(symbol,interval);handler.post(()->{if(request!=detailRequest||isDestroyed())return;detail=r;frameResults.put(interval,r);detailLoading=false;if(page.equals("detail"))render();});}
        catch(Exception e){handler.post(()->{if(request!=detailRequest||isDestroyed())return;detailError=message(e);detailLoading=false;if(page.equals("detail"))render();});}});
    }
    void showDetail(){
        heading(selected+" / USDT | تحلیل بایننس");put(body,btn("بازگشت",()->go(detailBack)));
        put(body,btn(WatchSettings.watch(this).contains(selected)?"★ حذف از منتخب‌ها":"☆ افزودن به منتخب‌ها",()->{
            if(!WatchSettings.toggle(this,selected))Toast.makeText(this,"حداکثر ۱۵ ارز",Toast.LENGTH_SHORT).show();render();
        }));
        LinearLayout row=horizontal();for(String tf:Market.FRAMES)option(row,tf,frame.equals(tf),()->{frame=tf;loadDetail();});put(body,row);
        if(detailLoading){note("در حال دریافت کندل‌های بسته‌شده...");return;}
        if(detail==null){note("تحلیل موجود نیست: "+detailError);put(body,btn("تلاش مجدد",this::loadDetail));return;}
        Indicators.Result r=detail;LinearLayout c=card(body);
        put(c,text("آخرین کندل بسته شده • "+time(r.time),13,MUTED));
        put(c,text(val(r.close)+" USDT  |  "+p(r.change),22,r.change>=0?GREEN:RED));
        LinearLayout chartOptions=horizontal();
        for(String mode:new String[]{"Volume","RSI","MACD"})option(chartOptions,mode,chartSub.equals(mode),()->{chartSub=mode;render();});put(c,chartOptions);
        Switch band=new Switch(this);band.setText("باند بولینگر");band.setTextColor(INK);band.setChecked(boll);put(c,band);band.setOnCheckedChangeListener((b,x)->{boll=x;render();});
        put(c,text("EMA20  |  EMA50 "+(boll?" | BB20":""),11,MUTED));
        put(c,new CandleChart(this,r,INK,MUTED,LINE,GREEN,RED,GOLD,boll,chartSub));
        put(c,text("لمس: OHLC  •  کشیدن: تاریخچه  •  دو انگشت: زوم",11,MUTED));
        note("نمودار تنها کندل‌های بسته‌شده را نشان می‌دهد؛ قیمت لحظه‌ای نیست.");
        String risk=r.risk>=5?"نشانه‌های متعدد":r.risk>=3?"چند نشانه":"نشانه‌های محدود";
        put(c,text("نشانه‌های ضعف روند: "+r.risk+" از ۷ • "+risk,18,r.risk>=5?RED:r.risk>=3?GOLD:GREEN));
        note("نمره ۰ به معنی ایمن بودن نیست؛ این فقط تعداد قواعد ضعف روند است.");
        if(!r.reasons.isEmpty())put(c,text(r.reasons,13,GOLD));
        LinearLayout a=card(body);put(a,text("RSI 14     "+n(r.rsi),18,INK));
        put(a,text("EMA 20     "+val(r.ema20)+"\nEMA 50     "+val(r.ema50),15,INK));
        put(a,text("MACD     "+val(r.macd)+"\nSignal     "+val(r.signal)+"\nHistogram   "+val(r.macdHistogram),15,INK));
        put(a,text("Bollinger 20,2  |  "+val(r.bollLower)+" — "+val(r.bollUpper),14,INK));
        put(a,text("حجم کندل نسبت به ۲۰ کندل قبلی: "+n(r.volumeRatio)+"x",14,MUTED));
        put(a,text("ATR 14 (دامنه نوسان) "+val(r.atr)+" USDT | "+n(100*r.atr/r.close)+"٪",14,INK));
        put(a,text("فاصله از سقف ۲۰ کندل اخیر: "+p(r.drawdown),14,MUTED));
        heading("محدوده‌های مشاهده • ۲۰ کندل قبلی");
        LinearLayout z=card(body);put(z,text("حمایت تاریخی  "+val(r.support),17,GREEN));put(z,text("مقاومت تاریخی  "+val(r.resistance),17,RED));
        if(r.breakDown)put(z,text("شکست کف ۲۰ کندل قبلی در آخرین کندل بسته‌شده",14,RED));
        note("حمایت و مقاومت تاریخی تضمین بازگشت قیمت نیستند. قیمت تبدیل ممکن است متفاوت باشد.");
        put(body,btn("تازه‌سازی تحلیل",this::loadDetail));
        heading("مقایسه روند در چهار تایم‌فریم");
        Button compare=btn(comparing?"در حال دریافت...":"بررسی هم‌زمان 15m / 1h / 4h / 1d",this::compareFrames);compare.setEnabled(!comparing);put(body,compare);
        for(String tf:Market.FRAMES){
            Indicators.Result x=frameResults.get(tf);
            if(x!=null)put(body,text(tf+"  |  RSI "+n(x.rsi)+"  |  ضعف "+x.risk+"/7  |  "+time(x.time),13,x.risk>=5?RED:INK));
            else if(frameErrors.containsKey(tf))put(body,text(tf+"  |  "+frameErrors.get(tf),12,MUTED));
        }
        note("امتیاز تایم‌فریم‌ها مستقل است و احتمال آماری نیست.");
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

