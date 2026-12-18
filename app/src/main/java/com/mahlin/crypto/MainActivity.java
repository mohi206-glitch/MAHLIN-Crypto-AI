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
    static final int BG=0xff0d1016, PANEL=0xff191f29, GOLD=0xffe6bd63, INK=0xfff0f3f8,
        MUTED=0xffadb7c5, GREEN=0xff4edca1, RED=0xffff797e;
    LinearLayout root, body, nav; TextView title,status; ScrollView scroll;
    final Handler handler=new Handler(Looper.getMainLooper());
    final ExecutorService exec=Executors.newFixedThreadPool(3);
    Market.Snapshot snapshot; List<Market.TabMarket> localMarkets;
    final Map<String,Market.Trade> localQuotes=new HashMap<>();
    final Map<String,String> localErrors=new HashMap<>();
    String page="watch", sort="volume", query="", selected="BTC", frame="1h";
    String binanceError="",tabError="",detailError="";
    boolean binanceLoading,tabLoading,detailLoading,localLoading;
    Indicators.Result detail; long detailRequest;
    boolean foreground, auto=true;
    int tabQuoteMode=0;
    final Runnable tick=new Runnable(){public void run(){
        if(foreground && auto && ("watch".equals(page)||"market".equals(page))) refreshBinance();
        handler.postDelayed(this,60000);
    }};
    @Override public void onCreate(Bundle b){
        super.onCreate(b);getWindow().setStatusBarColor(BG);getWindow().setNavigationBarColor(BG);
        auto=getPreferences(0).getBoolean("auto",true);
        root=vertical();root.setBackgroundColor(BG);root.setPadding(dp(16),dp(10),dp(16),dp(4));setContentView(root);
        LinearLayout brand=horizontal();brand.setGravity(Gravity.CENTER_VERTICAL);
        title=text("MAHLIN Crypto AI",23,GOLD);title.setTypeface(null,Typeface.BOLD);
        brand.addView(title,new LinearLayout.LayoutParams(0,-2,1));
        TextView version=text("۲.۰",14,MUTED);brand.addView(version);root.addView(brand);
        status=text("در حال اتصال...",12,MUTED);root.addView(status);
        nav=horizontal();root.addView(nav);makeNav();
        scroll=new ScrollView(this);scroll.setFillViewport(false);
        body=vertical();body.setPadding(0,dp(8),0,dp(18));scroll.addView(body);
        root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        render();refreshBinance();handler.postDelayed(tick,60000);
    }
    @Override protected void onStart(){super.onStart();foreground=true;}
    @Override protected void onStop(){foreground=false;super.onStop();}
    @Override protected void onDestroy(){handler.removeCallbacksAndMessages(null);exec.shutdownNow();super.onDestroy();}
    int dp(float x){return (int)(getResources().getDisplayMetrics().density*x+.5f);}
    LinearLayout vertical(){LinearLayout l=new LinearLayout(this);l.setOrientation(LinearLayout.VERTICAL);return l;}
    LinearLayout horizontal(){LinearLayout l=new LinearLayout(this);l.setOrientation(LinearLayout.HORIZONTAL);return l;}
    TextView text(String s,int size,int color){TextView v=new TextView(this);v.setText(s);v.setTextSize(size);v.setTextColor(color);v.setPadding(0,dp(3),0,dp(3));return v;}
    GradientDrawable bg(int color,int corner){GradientDrawable g=new GradientDrawable();g.setColor(color);g.setCornerRadius(dp(corner));return g;}
    void put(LinearLayout parent,View v){parent.addView(v,new LinearLayout.LayoutParams(-1,-2));}
    void heading(String s){TextView t=text(s,17,GOLD);t.setTypeface(null,Typeface.BOLD);t.setPadding(0,dp(13),0,dp(6));put(body,t);}
    void note(String s){TextView t=text(s,13,MUTED);put(body,t);}
    LinearLayout card(LinearLayout parent){LinearLayout c=vertical();c.setBackground(bg(PANEL,12));c.setPadding(dp(13),dp(10),dp(13),dp(10));
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.bottomMargin=dp(7);parent.addView(c,lp);return c;}
    Button btn(String label,Runnable action){Button b=new Button(this);b.setText(label);b.setAllCaps(false);b.setTextSize(13);b.setTextColor(INK);b.setBackground(bg(0xff293343,9));b.setMinHeight(dp(44));b.setPadding(dp(8),dp(5),dp(8),dp(5));b.setOnClickListener(v->action.run());return b;}
    void option(LinearLayout row,String label,boolean active,Runnable click){Button b=btn(label,click);if(active){b.setBackground(bg(GOLD,8));b.setTextColor(BG);}
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(0,dp(44),1);p.setMargins(dp(2),dp(4),dp(2),dp(4));row.addView(b,p);}
    void makeNav(){nav.removeAllViews();option(nav,"دارایی‌ها",page.equals("watch")||page.equals("detail"),()->go("watch"));option(nav,"کل بازار",page.equals("market"),()->go("market"));option(nav,"تبدیل",page.equals("tab"),()->go("tab"));option(nav,"هشدار",page.equals("alerts"),()->go("alerts"));}
    void go(String p){page=p;scroll.scrollTo(0,0);makeNav();render();if(p.equals("tab")&&localMarkets==null&&!tabLoading)refreshTab();else if((p.equals("market")||p.equals("watch"))&&snapshot==null&&!binanceLoading)refreshBinance();}
    void render(){
        if(isFinishing()||isDestroyed())return;makeNav();body.removeAllViews();
        status.setText(binanceLoading?"Binance • در حال دریافت داده":snapshot==null?"Binance • اتصال بررسی نشده":"Binance • "+snapshot.rows.size()+" بازار • "+time(snapshot.received)+(binanceError.isEmpty()?"":" • داده قبلی"));
        switch(page){case "market": showMarket();break;case "tab":showTab();break;case "detail":showDetail();break;case "alerts":showAlerts();break;default:showWatch();}
    }
    static String time(long t){return new java.text.SimpleDateFormat("MM/dd  HH:mm",Locale.US).format(new Date(t));}
    static String price(String p){try{return new BigDecimal(p).stripTrailingZeros().toPlainString();}catch(Exception e){return p;}}
    static String n(double a){return Double.isFinite(a)?String.format(Locale.US,"%.2f",a):"—";}
    static String p(double a){if(!Double.isFinite(a))return "—";return String.format(Locale.US,"%+.2f%%",a);}
    static String val(double a){return Double.isFinite(a)?price(String.format(Locale.US,"%.10f",a)):"—";}
    static String volume(double v){return v>=1000000?n(v/1000000)+"M":v>=1000?n(v/1000)+"K":n(v);}
    void refreshBinance(){
        if(binanceLoading)return;binanceLoading=true;render();
        exec.execute(()->{try{Market.Snapshot s=Market.binance();handler.post(()->{if(isDestroyed())return;snapshot=s;binanceError="";binanceLoading=false;if(page.equals("market")||page.equals("watch"))render();else status.setText("Binance • "+s.rows.size()+" بازار • "+time(s.received));});}
        catch(Exception e){handler.post(()->{if(isDestroyed())return;binanceError=message(e);binanceLoading=false;if(page.equals("market")||page.equals("watch"))render();else status.setText("Binance • دریافت داده ناموفق");});}});
    }
    static String message(Exception e){String m=e.getMessage();return m==null?e.getClass().getSimpleName():m;}
    void refreshButton(){Button b=btn(binanceLoading?"در حال دریافت...":"به‌روزرسانی بازار",this::refreshBinance);b.setEnabled(!binanceLoading);put(body,b);
        if(!binanceError.isEmpty())note("خطای بایننس: "+binanceError+(snapshot!=null?"؛ آخرین داده موفق نمایش داده می‌شود":""));}
    void showWatch(){
        heading("پایش اختصاصی | Binance / USDT");refreshButton();
        if(snapshot==null){note("داده بازار پس از اتصال نمایش داده می‌شود.");return;}
        for(String coin:Market.WATCH){Market.Quote q=snapshot.byBase.get(coin);if(q==null){LinearLayout c=card(body);put(c,text(coin+" • داده موجود نیست",15,MUTED));}else quoteRow(body,q,true);}
        heading("نمای کلی بازار");
        int up=0,down=0;for(Market.Quote q:snapshot.rows){if(q.change>0)up++;else if(q.change<0)down++;}
        LinearLayout c=card(body);put(c,text("رشد: "+up+"      افت: "+down+"      کل: "+snapshot.rows.size(),15,INK));
        note("برای RSI، MACD، حمایت و مقاومت هر ارز را لمس کن. رتبه‌بندی ۲۴ساعته، پیش‌بینی نیست.");
    }
    void quoteRow(LinearLayout parent,Market.Quote q,boolean watch){
        LinearLayout c=card(parent), row=horizontal();row.setGravity(Gravity.CENTER_VERTICAL);
        TextView symbol=text(q.base,18,INK);symbol.setTypeface(null,Typeface.BOLD);row.addView(symbol,new LinearLayout.LayoutParams(0,-2,1));
        TextView change=text(p(q.change),16,q.change>=0?GREEN:RED);row.addView(change);put(c,row);
        LinearLayout rr=horizontal();TextView value=text(price(q.price)+" USDT",16,INK);rr.addView(value,new LinearLayout.LayoutParams(0,-2,1));
        rr.addView(text("Vol "+volume(q.volume),12,MUTED));put(c,rr);
        if(watch&&q.change<=-5)put(c,text("هشدار: افت ۲۴ ساعته حداقل ۵٪",12,RED));
        c.setOnClickListener(v->openDetail(q.base));c.setContentDescription(q.base+" "+q.price+" USDT "+p(q.change)+" تحلیل");
    }
    void showMarket(){
        heading("اسکن بازار اسپات | USDT");refreshButton();
        LinearLayout controls=horizontal();option(controls,"حجم",sort.equals("volume"),()->{sort="volume";render();});option(controls,"رشد",sort.equals("gain"),()->{sort="gain";render();});option(controls,"افت",sort.equals("loss"),()->{sort="loss";render();});put(body,controls);
        EditText search=new EditText(this);search.setSingleLine(true);search.setTextColor(INK);search.setHintTextColor(MUTED);search.setHint("جستجوی نماد • SOL");search.setText(query);put(body,search);
        LinearLayout results=vertical();put(body,results); Runnable update=()->{
            results.removeAllViews();if(snapshot==null)return;
            ArrayList<Market.Quote> list=new ArrayList<>(snapshot.rows);
            if(sort.equals("gain"))list.sort((a,b)->Double.compare(b.change,a.change));
            else if(sort.equals("loss"))list.sort((a,b)->Double.compare(a.change,b.change));
            else list.sort((a,b)->Double.compare(b.volume,a.volume));
            int count=0;String q=query.trim().toUpperCase(Locale.ROOT);
            for(Market.Quote x:list){if(!x.symbol.contains(q))continue;if(count<60)quoteRow(results,x,false);count++;}
            put(results,text("نمایش "+Math.min(60,count)+" از "+count+" نتیجه • برای بقیه جستجو کن",12,MUTED));
        };search.addTextChangedListener(new TextWatcher(){public void beforeTextChanged(CharSequence s,int a,int c,int f){}public void onTextChanged(CharSequence s,int st,int before,int count){query=s.toString();update.run();}public void afterTextChanged(Editable e){}});update.run();
    }
    void openDetail(String coin){selected=coin;frame="1h";page="detail";detail=null;detailError="";scroll.scrollTo(0,0);loadDetail();}
    void loadDetail(){
        long request=++detailRequest;String coin=selected,interval=frame;detail=null;detailLoading=true;detailError="";render();
        exec.execute(()->{try{Indicators.Result r=Market.technical(coin+"USDT",interval);handler.post(()->{if(request!=detailRequest||isDestroyed())return;detail=r;detailLoading=false;if(page.equals("detail"))render();});}
        catch(Exception e){handler.post(()->{if(request!=detailRequest||isDestroyed())return;detailError=message(e);detailLoading=false;if(page.equals("detail"))render();});}});
    }
    void showDetail(){
        heading(selected+" / USDT | تحلیل بایننس");put(body,btn("بازگشت به دارایی‌ها",()->go("watch")));
        LinearLayout row=horizontal();for(String tf:Market.FRAMES)option(row,tf,frame.equals(tf),()->{frame=tf;loadDetail();});put(body,row);
        if(detailLoading){note("در حال دریافت کندل‌های بسته‌شده...");return;}
        if(detail==null){note("تحلیل موجود نیست: "+detailError);put(body,btn("تلاش مجدد",this::loadDetail));return;}
        Indicators.Result r=detail;LinearLayout c=card(body);
        put(c,text("آخرین کندل بسته شده • "+time(r.time),13,MUTED));
        put(c,text(val(r.close)+" USDT  |  "+p(r.change),22,r.change>=0?GREEN:RED));
        put(c,new Spark(this,r.closes));
        String risk=r.risk>=5?"بالا":r.risk>=3?"متوسط":"کم";
        put(c,text("نشانه‌های ضعف روند: "+r.risk+" از ۷ • "+risk,18,r.risk>=5?RED:r.risk>=3?GOLD:GREEN));
        note("این امتیاز قاعده‌محور است؛ احتمال آماری ریزش یا توصیه معامله نیست.");
        LinearLayout a=card(body);put(a,text("RSI 14     "+n(r.rsi),18,INK));
        put(a,text("EMA 20     "+val(r.ema20)+"\nEMA 50     "+val(r.ema50),15,INK));
        put(a,text("MACD     "+val(r.macd)+"\nSignal     "+val(r.signal),15,INK));
        put(a,text("حجم کندل نسبت به ۲۰ کندل قبلی: "+n(r.volumeRatio)+"x",14,MUTED));
        heading("محدوده‌های مشاهده • ۲۰ کندل قبلی");
        LinearLayout z=card(body);put(z,text("حمایت تاریخی  "+val(r.support),17,GREEN));put(z,text("مقاومت تاریخی  "+val(r.resistance),17,RED));
        if(r.breakDown)put(z,text("شکست کف ۲۰ کندل قبلی در آخرین کندل بسته‌شده",14,RED));
        note("حمایت و مقاومت تاریخی تضمین بازگشت قیمت نیستند. قیمت تبدیل ممکن است متفاوت باشد.");
        put(body,btn("تازه‌سازی تحلیل",this::loadDetail));
    }
    class Spark extends View{
        final double[] values;final Paint paint=new Paint(3);
        Spark(Context c,double[] d){super(c);values=d;setLayoutParams(new LinearLayout.LayoutParams(-1,dp(110)));setContentDescription("نمودار قیمت بسته شدن کندل‌ها");}
        @Override protected void onMeasure(int w,int h){setMeasuredDimension(MeasureSpec.getSize(w),dp(110));}
        @Override protected void onDraw(Canvas c){int from=Math.max(0,values.length-60);double min=Double.POSITIVE_INFINITY,max=0;
            for(int i=from;i<values.length;i++){min=Math.min(min,values[i]);max=Math.max(max,values[i]);}
            float width=getWidth()-dp(8),height=getHeight()-dp(12);paint.setColor(0xff323d49);paint.setStrokeWidth(1);
            for(int j=0;j<4;j++)c.drawLine(dp(4),dp(6)+height*j/3,dp(4)+width,dp(6)+height*j/3,paint);
            Path path=new Path();for(int i=from;i<values.length;i++){float x=dp(4)+width*(i-from)/(values.length-1-from);float y=dp(6)+height*(float)(max==min?.5:(max-values[i])/(max-min));if(i==from)path.moveTo(x,y);else path.lineTo(x,y);}
            paint.setColor(GOLD);paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(dp(2));c.drawPath(path,paint);paint.setStyle(Paint.Style.FILL);}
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
        EditText search=new EditText(this);search.setSingleLine(true);search.setTextColor(INK);search.setHintTextColor(MUTED);search.setHint("جستجوی بازار تبدیل");put(body,search);
        LinearLayout list=vertical();put(body,list);
        Runnable fill=()->{list.removeAllViews();String s=search.getText().toString().trim().toUpperCase(Locale.ROOT);
            ArrayList<Market.TabMarket> markets=new ArrayList<>();for(Market.TabMarket m:localMarkets)if(m.quote.equals(quote)&&m.symbol.contains(s))markets.add(m);
            markets.sort((a,z)->{int ar=Arrays.asList(Market.WATCH).indexOf(a.base),br=Arrays.asList(Market.WATCH).indexOf(z.base);if(ar<0)ar=99;if(br<0)br=99;return ar==br?a.base.compareTo(z.base):Integer.compare(ar,br);});
            for(int i=0;i<Math.min(60,markets.size());i++){Market.TabMarket m=markets.get(i);LinearLayout c=card(list);put(c,text(m.base+" / "+m.quote,16,INK));
                Market.Trade t=localQuotes.get(m.symbol);
                if(t!=null)put(c,text(price(t.price)+" "+m.quote+" • "+time(t.time)+" (زمان معامله)",14,GREEN));
                if(localErrors.containsKey(m.symbol))put(c,text("خطا: "+localErrors.get(m.symbol),13,RED));
                Button get=btn(localLoading?"در حال دریافت...":"آخرین معامله",()->localQuote(m));get.setEnabled(!localLoading);put(c,get);}
            put(list,text("نمایش "+Math.min(60,markets.size())+" از "+markets.size(),12,MUTED));};
        search.addTextChangedListener(new TextWatcher(){public void beforeTextChanged(CharSequence s,int a,int c,int f){}public void onTextChanged(CharSequence s,int st,int before,int count){fill.run();}public void afterTextChanged(Editable e){}});fill.run();
    }
    void showAlerts(){
        heading("پایش ریسک و اعلان");LinearLayout c=card(body);
        Switch sw=new Switch(this);sw.setText("به‌روزرسانی خودکار در صفحه بازار • ۱ دقیقه");sw.setTextColor(INK);sw.setChecked(auto);put(c,sw);sw.setOnCheckedChangeListener((b,x)->{auto=x;getPreferences(0).edit().putBoolean("auto",x).apply();});
        Switch alerts=new Switch(this);alerts.setText("هشدار پس‌زمینه ۷ ارز");alerts.setTextColor(INK);alerts.setChecked(getPreferences(0).getBoolean("risk",false));put(c,alerts);
        alerts.setOnCheckedChangeListener((b,x)->{if(x&&Build.VERSION.SDK_INT>=33&&checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED){requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS},72);return;}setAlerts(x);});
        note("هر ۱۵ دقیقه یا بیشتر با توجه به زمان‌بندی اندروید؛ نیازمند اینترنت و اجازه اعلان. برای افت ۲۴ساعته حداقل ۵٪ یا ضعف ۵ از ۷ در کندل ۱ساعته. تکرار حداکثر هر چهار ساعت برای هر ارز.");
        note("این ابزار پایش داده و قواعد تکنیکال است، نه مدل پیش‌بینی AI؛ بدون تضمین سود و بدون معامله خودکار.");
    }
    void setAlerts(boolean x){boolean enabled=x&&RiskJob.schedule(this);if(!enabled)RiskJob.cancel(this);getPreferences(0).edit().putBoolean("risk",enabled).apply();if(x&&!enabled)Toast.makeText(this,"زمان‌بندی هشدار فعال نشد",Toast.LENGTH_LONG).show();}
    @Override public void onRequestPermissionsResult(int code,String[] p,int[] result){super.onRequestPermissionsResult(code,p,result);if(code==72){setAlerts(result.length>0&&result[0]==PackageManager.PERMISSION_GRANTED);if(page.equals("alerts"))render();}}
}
