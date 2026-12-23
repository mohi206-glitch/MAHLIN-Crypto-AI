package com.mahlin.crypto;
import com.google.gson.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;

final class ServerDesk {
    private final ServerEngine engine;
    private final ServerStore store;
    private volatile Market.Snapshot prices;
    private volatile String error="";
    private final AtomicBoolean loading=new AtomicBoolean();
    private List<Market.TabMarket> tab=List.of();
    private long tabAt;
    ServerDesk(ServerEngine e){engine=e;store=e.store;}
    void poll(){
        if(!loading.compareAndSet(false,true))return;
        try{
            Market.Snapshot snap=Market.toobit();prices=snap;error="";
            ServerStore.State state=store.snapshot();
            if(state.alertsOn){
                long now=System.currentTimeMillis();
                for(String symbol:state.watch){
                    Market.Quote q=snap.byBase.get(PaperMarket.base(symbol));
                    if(q==null||!q.fresh(now)||q.change>-state.drop)continue;
                    if(now-state.alertTimes.getOrDefault(symbol,0L)<14400000L)continue;
                    store.transact(s->{
                        if(s.alertsOn&&s.watch.contains(symbol)&&q.change<=-s.drop){
                            s.alertTimes.put(symbol,now);
                            s.alerts.add(0,new Notice(symbol,q.change,now));
                            while(s.alerts.size()>100)s.alerts.remove(s.alerts.size()-1);
                        }return null;
                    });
                }
            }
        }catch(Exception ex){error=ServerEngine.diagnostic(ex);}
        finally{loading.set(false);}
    }
    record Notice(String symbol,double change,long time){}
    Object markets(){
        Market.Snapshot snap=prices;
        return Map.of("rows",snap==null?List.of():snap.rows,"time",snap==null?0L:snap.received,"error",error);
    }
    synchronized Object tabdeal(String symbol)throws Exception{
        if(tab.isEmpty()||System.currentTimeMillis()-tabAt>600000){tab=Market.tabdeal();tabAt=System.currentTimeMillis();}
        if(symbol==null)return tab;
        for(Market.TabMarket m:tab)if(m.symbol.equals(symbol))return Market.trade(m);
        throw new IllegalArgumentException("نماد تبدیل یافت نشد");
    }
    static String market(String value){
        if(!Set.of("SPOT","FUTURES").contains(value))throw new IllegalArgumentException("بازار نامعتبر");
        return value;
    }
    void settings(JsonObject p){
        if(p.has("symbol")){
            String sym=PaperMarket.symbol(p.get("symbol").getAsString());
            boolean add=p.get("add").getAsBoolean();
            store.transact(s->{
                if(add){if(s.watch.size()>=60)throw new IllegalArgumentException("حداکثر ۶۰ نماد");s.watch.add(sym);}
                else {s.watch.remove(sym);s.alertTimes.remove(sym);}return null;});
        }else{
            int drop=p.get("drop").getAsBigDecimal().intValueExact();
            if(!List.of(3,5,8,10).contains(drop))throw new IllegalArgumentException("آستانه نامعتبر");
            boolean on=p.get("enabled").getAsBoolean();
            store.transact(s->{s.drop=drop;s.alertsOn=on;return null;});
        }
    }
    Object manual(JsonObject input,boolean execute)throws Exception{
        String symbol=PaperMarket.symbol(input.get("symbol").getAsString()),market=market(input.get("market").getAsString());
        int lev=input.get("leverage").getAsBigDecimal().intValueExact();
        if(lev<0||lev>5)throw new IllegalArgumentException("اهرم نامعتبر");
        PaperSignal.Plan p=engine.feed.plan(symbol,market,lev);
        if(!execute)return p;
        if(!p.eligible()||!p.id().equals(input.get("signal").getAsString())||p.leverage!=input.get("expectedLev").getAsInt())
            throw new IllegalArgumentException("سیگنال تغییر کرده است؛ دوباره بررسی کنید");
        double margin=input.get("margin").getAsDouble(),risk=input.get("risk").getAsDouble();
        boolean managed=input.get("managed").getAsBoolean();
        PaperMarket.Price q=engine.feed.quote(symbol,market);
        return store.transact(s->{
            long now=System.currentTimeMillis();
            String block=PaperLedger.autoBlock(s.account,now);
            if(!block.isEmpty())throw new IllegalArgumentException(block);
            var pos=PaperLedger.open(s.account,p,q,margin,risk,"MANUAL",managed,now);s.event("MANUAL",pos.id);return pos;
        });
    }
}
