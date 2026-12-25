package com.mahlin.crypto;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.content.res.Configuration;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import android.widget.LinearLayout;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import java.io.*;
import java.util.ArrayList;
import java.util.List;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=34,qualifiers="w360dp-h720dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class MobileLayoutTest {
    public static class TestActivity extends EntryLockTest.TestHost {
        @Override void paintStream(){}
        @Override List<String> scanSymbols(){return java.util.Collections.singletonList("BTCUSDT");}
        @Override PaperSignal.Plan analyzeSymbol(String s,String market,int leverage){
            return PaperSignal.evaluate(s,market,"1h",PaperTradingTest.indicators(false));
        }
        int calls; @Override void refreshToobit(){calls++;}
        @Override void refreshTab(){}
        @Override void loadDetail(){}
    }
    static Indicators.Result sample(){
        List<Indicators.Candle> candles=new ArrayList<>();
        long base=1700000000000L;
        double last=0.0000138;
        for(int i=0;i<180;i++){
            double close=.0000136+Math.sin(i*.27)*.0000008-i*.000000007;
            candles.add(new Indicators.Candle(last,Math.max(last,close)+.00000016,Math.min(last,close)-.00000013,close,300000+100000*Math.cos(i*.55),base+i*3600000L));last=close;
        }
        return Indicators.calculate(candles);
    }
    void layout(TestActivity a,int w,int h){
        a.root.measure(View.MeasureSpec.makeMeasureSpec(a.dp(w),View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(a.dp(h),View.MeasureSpec.EXACTLY));
        a.root.layout(0,0,a.dp(w),a.dp(h));
    }
    void screenshot(View v,String name) throws Exception {
        File dir=new File("build/visual-check");assertTrue(dir.exists()||dir.mkdirs());
        Bitmap bm=Bitmap.createBitmap(v.getWidth(),v.getHeight(),Bitmap.Config.ARGB_8888);
        v.draw(new Canvas(bm));try(FileOutputStream file=new FileOutputStream(new File(dir,name+".png"))){assertTrue(bm.compress(Bitmap.CompressFormat.PNG,100,file));}
        bm.recycle();
    }
    @Test public void pinSetupOnSmallPhone() throws Exception {
        try(var controller=Robolectric.buildActivity(MainActivity.class).setup()){
            MainActivity a=controller.get();
            View content=a.findViewById(android.R.id.content);
            content.measure(View.MeasureSpec.makeMeasureSpec(a.dp(320),View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(a.dp(600),View.MeasureSpec.EXACTLY));
            content.layout(0,0,a.dp(320),a.dp(600));
            assertNull(a.root);
            assertTrue(EntryLockTest.find(content,"0").getHeight()>=a.dp(48));
            screenshot(content,"pin-setup-320");
        }
    }
    @Test public void launcherIconIsAdaptiveAndHasStablePackage() throws Exception {
        android.content.Context context=org.robolectric.RuntimeEnvironment.getApplication();
        assertEquals("com.mahlin.crypto.release",context.getPackageName());
        android.content.pm.ApplicationInfo app=context.getApplicationInfo();
        assertEquals("MAHLIN Crypto AI",app.loadLabel(context.getPackageManager()).toString());
        assertEquals(R.mipmap.ic_launcher,app.icon);
        android.graphics.drawable.Drawable icon=context.getDrawable(R.mipmap.ic_launcher);
        assertTrue(icon instanceof android.graphics.drawable.AdaptiveIconDrawable);
        Bitmap bm=Bitmap.createBitmap(216,216,Bitmap.Config.ARGB_8888);
        icon.setBounds(0,0,216,216);icon.draw(new Canvas(bm));
        File dir=new File("build/visual-check");assertTrue(dir.exists()||dir.mkdirs());
        try(FileOutputStream file=new FileOutputStream(new File(dir,"launcher-icon.png"))){
            assertTrue(bm.compress(Bitmap.CompressFormat.PNG,100,file));
        }
        bm.recycle();
    }
    @Test public void narrowMenuLabelsDoNotClip() throws Exception {
        try(org.robolectric.android.controller.ActivityController<TestActivity> c=Robolectric.buildActivity(TestActivity.class).setup()){
            TestActivity a=c.get();EntryLockTest.setupPin(a);
            Configuration cfg=new Configuration(a.getResources().getConfiguration());cfg.fontScale=1.35f;a.getResources().updateConfiguration(cfg,a.getResources().getDisplayMetrics());
            a.render();layout(a,320,640);assertEquals(5,a.nav.getChildCount());assertTrue(a.nav.getBottom()<=a.root.getHeight());
            for(int i=0;i<5;i++){LinearLayout tile=(LinearLayout)a.nav.getChildAt(i);TextView label=(TextView)tile.getChildAt(1);
                assertNotNull(label.getLayout());assertTrue(label.getHeight()>=label.getLayout().getHeight()+label.getCompoundPaddingTop()+label.getCompoundPaddingBottom());
                assertTrue(tile.getBottom()<=a.nav.getHeight());assertTrue(tile.getWidth()>a.dp(43));}
            screenshot(a.root,"menu-320-large-font");
        }
    }
    @Test public void rendersChartAndFullScreenWithRealViewGeometry() throws Exception {
        try(org.robolectric.android.controller.ActivityController<TestActivity> c=Robolectric.buildActivity(TestActivity.class).setup()){
            TestActivity a=c.get();EntryLockTest.setupPin(a);a.page="detail";a.selected="TEST";a.selectedSymbol="TESTUSDT";a.detail=sample();a.chartSub="RSI";a.boll=true;a.render();layout(a,360,720);
            assertNotNull(a.chartView);assertTrue(a.chartView.getWidth()>=a.dp(300));assertTrue(a.chartView.getHeight()>=a.dp(300));screenshot(a.root,"chart-360");
            a.chartFull=true;a.render();layout(a,360,720);assertEquals(View.GONE,a.nav.getVisibility());assertTrue(a.chartView.getWidth()>=a.dp(340));
            int[] loc=new int[2];int[] rootLoc=new int[2];a.chartView.getLocationOnScreen(loc);a.root.getLocationOnScreen(rootLoc);
            assertTrue("Full chart must fit its screen",loc[1]-rootLoc[1]+a.chartView.getHeight()<=a.root.getHeight());
            screenshot(a.root,"full-chart-360");screenshot(a.chartView,"chart-rsi-360");
            int original=a.chartState.visible;a.chartView.zoom(1.5f);assertTrue(a.chartState.visible<original);a.chartView.resetView();
            a.chartSub="MACD";a.render();layout(a,320,640);screenshot(a.chartView,"chart-macd-320");
        }
    }
    @Test public void demoLayoutAndLedgerSurviveReload() throws Exception {
        try(org.robolectric.android.controller.ActivityController<TestActivity> c=Robolectric.buildActivity(TestActivity.class).setup()){
            TestActivity a=c.get();EntryLockTest.setupPin(a);a.page="demo";a.demoTab="opportunities";
            long now=System.currentTimeMillis();Indicators.Result r=PaperTradingTest.indicators(true);r.time=now-1000;
            PaperSignal.Plan p=PaperSignal.evaluate("BTCUSDT",PaperSignal.SPOT,"1h",r);
            PaperMarket.Price q=new PaperMarket.Price(p.symbol,p.market,100,now);
            a.demoPlans.put(q.key(),p);a.demoPrices.put(q.key(),q);a.render();layout(a,320,640);
            assertEquals(5,a.nav.getChildCount());assertNotNull(a.demoPriceViews.get(q.key()));screenshot(a.root,"demo-320");
            PaperStore.transact(a,ledger->PaperLedger.open(ledger,p,q,10,"MANUAL",now));
            assertEquals(1,PaperStore.load(a).open.size());a.demoTab="positions";a.render();layout(a,360,720);
            screenshot(a.root,"demo-position-360");
            a.demoTab="robot";a.render();layout(a,320,640);screenshot(a.root,"demo-robot-320");
            List<Indicators.Candle> candles=new ArrayList<>();double prior=99;
            for(int i=0;i<180;i++){double close=99+Math.sin(i*.27)*1.3+i*.005;
                candles.add(new Indicators.Candle(prior,Math.max(prior,close)+.3,Math.min(prior,close)-.3,close,1000,now-(179-i)*3600000L));prior=close;}
            a.page="detail";a.selected="BTC";a.selectedSymbol="BTCUSDT";a.detail=Indicators.calculate(candles);a.chartFull=true;a.render();layout(a,360,720);
            PaperSignal.Plan actual=a.displayPlan(a.detail);assertEquals(PaperStore.load(a).open.get(0).entry,actual.entry,0);assertTrue(actual.eligible());screenshot(a.root,"demo-position-chart-360");
            PaperStore.transact(a,ledger->PaperLedger.close(ledger,ledger.open.get(0).id,q,"test",now));
            assertEquals(1,PaperStore.load(a).history.size());
            a.page="demo";a.demoTab="history";a.chartFull=false;a.render();layout(a,360,720);screenshot(a.root,"demo-report-360");
        }
    }
    @Test public void robotStopActionDisablesNewEntries() {
        android.content.Context context=org.robolectric.RuntimeEnvironment.getApplication();
        PaperStore.transact(context,a->{a.auto=true;a.autoUntil=Long.MAX_VALUE;return null;});
        org.robolectric.android.controller.ServiceController<PaperRunner> controller=Robolectric.buildService(PaperRunner.class).create();
        try{
            PaperRunner service=controller.get();
            service.onStartCommand(new android.content.Intent(context,PaperRunner.class).setAction("com.mahlin.crypto.STOP_PAPER"),0,1);
            assertFalse(PaperStore.load(context).auto);
        }finally{controller.destroy();}
    }
    @Test public void upgradeDisarmsOldAutoWithoutDeletingLedger() throws Exception {
        android.content.Context context=org.robolectric.RuntimeEnvironment.getApplication();
        PaperLedger.Account old=new PaperLedger.Account();old.auto=true;old.autoUntil=Long.MAX_VALUE;
        long now=System.currentTimeMillis();Indicators.Result r=PaperTradingTest.indicators(true);r.time=now-1000;
        PaperSignal.Plan p=PaperSignal.evaluate("BTCUSDT",PaperSignal.SPOT,"1h",r);
        PaperLedger.open(old,p,new PaperMarket.Price(p.symbol,p.market,100,now),10,0,"MANUAL",false,now);
        java.io.File file=new java.io.File(context.getFilesDir(),"demo-ledger-v1.json");
        try(java.io.FileOutputStream stream=new java.io.FileOutputStream(file)){stream.write(new com.google.gson.Gson().toJson(old).getBytes(java.nio.charset.StandardCharsets.UTF_8));}
        PaperLedger.Account upgraded=PaperStore.load(context);
        assertFalse(upgraded.auto);assertEquals(2,upgraded.riskRulesVersion);assertEquals(1,upgraded.open.size());assertEquals(old.cash,upgraded.cash,0);
    }

    @Test public void refreshWhileMarketVisibleAndRenderNewPrices() throws Exception {
        try(org.robolectric.android.controller.ActivityController<TestActivity> c=Robolectric.buildActivity(TestActivity.class).setup()){
            TestActivity a=c.get();EntryLockTest.setupPin(a);a.go("market");a.auto=true;int before=a.calls;
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(15,java.util.concurrent.TimeUnit.SECONDS);
            assertEquals(before+1,a.calls);
            a.auto=false;
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(15,java.util.concurrent.TimeUnit.SECONDS);
            assertEquals(before+1,a.calls);
            a.auto=true;
            for(String value:new String[]{"0.04282","0.04289"}){
                Market.Snapshot s=new Market.Snapshot();s.expected=1;s.received=System.currentTimeMillis();
                s.rows.add(new Market.Quote("UPUSDT","UP",value,-19,123650,s.received,1));
                a.snapshot=s;a.updateMarketUI();layout(a,360,720);
                ArrayList<View> found=new ArrayList<>();
                a.body.findViewsWithText(found,value,View.FIND_VIEWS_WITH_TEXT);
                assertFalse(found.isEmpty());
            }
            screenshot(a.root,"market-refresh");
        }
    }

    @Test public void manualCheckWithoutRobotOrPosition() throws Exception {
        try(org.robolectric.android.controller.ActivityController<TestActivity> c=Robolectric.buildActivity(TestActivity.class).setup()){
            TestActivity a=c.get();EntryLockTest.setupPin(a);a.demoTab="robot";a.demoMarket=PaperSignal.SPOT;a.page="demo";a.render();
            ArrayList<View> found=new ArrayList<>();
            a.body.findViewsWithText(found,"بررسی اکنون",View.FIND_VIEWS_WITH_TEXT);
            assertEquals(1,found.size());assertTrue(found.get(0).performClick());
            assertTrue(a.demoScanning);assertNotNull(a.progressView);
            a.scanTask.get(5,java.util.concurrent.TimeUnit.SECONDS);
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
            assertFalse(a.demoScanning);assertEquals(1,a.demoPlans.size());
            assertTrue(a.progressView.getText().toString().contains("1 از 1"));
            assertFalse(PaperStore.load(a).auto);assertTrue(PaperStore.load(a).open.isEmpty());
            found.clear();a.body.findViewsWithText(found,"مشاهده نتیجه در فرصت‌ها",View.FIND_VIEWS_WITH_TEXT);
            assertTrue(found.get(0).performClick());assertEquals("opportunities",a.demoTab);
        }
    }
}
