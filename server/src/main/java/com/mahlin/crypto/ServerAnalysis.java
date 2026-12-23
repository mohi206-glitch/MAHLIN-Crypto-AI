package com.mahlin.crypto;

import java.util.*;

final class ServerAnalysis {
    private static Double finite(double x){return Double.isFinite(x)?x:null;}
    static Map<String,Object> values(Indicators.Result r){
        Indicators.Candle[] c=r.candles;int n=c.length;
        ExtraIndicators.Values extra=ExtraIndicators.calculate(r);
        ServerIndicators.Context context=ServerIndicators.context(r);var v=context.values();
        Map<String,Object> m=new LinkedHashMap<>();
        m.put("tenkan",finite(v.tenkan()));m.put("kijun",finite(v.kijun()));m.put("spanA",finite(v.spanA()));m.put("spanB",finite(v.spanB()));
        m.put("slowK",finite(v.slowK()));m.put("slowD",finite(v.slowD()));m.put("regime",ServerIndicators.label(context.regime()));
        m.put("directions",Map.of("Ichimoku",ServerIndicators.direction(context.ich()),"Bollinger",ServerIndicators.direction(context.bands()),"RSI",ServerIndicators.direction(context.rsi()),"Stochastic",ServerIndicators.direction(context.stoch())));
        m.put("close",r.close);m.put("ema20",r.ema20);m.put("ema50",r.ema50);m.put("rsi",r.rsi);m.put("macd",r.macd);m.put("signal",r.signal);
        m.put("macdHistogram",r.macdHistogram);m.put("upper",r.bollUpper);m.put("lower",r.bollLower);m.put("atr",r.atr);m.put("adx",extra.adx);
        m.put("vwap20",finite(extra.vwap20));m.put("obvDelta20",extra.obvDelta20);m.put("stochRsi",finite(extra.stochRsi));
        m.put("volumeRatio",Double.isFinite(r.volumeRatio)?r.volumeRatio:null);m.put("support",r.support);m.put("resistance",r.resistance);m.put("time",r.time);
        List<Map<String,Object>> bars=new ArrayList<>();
        for(int i=Math.max(0,n-100);i<n;i++){
            Indicators.Candle b=c[i];Map<String,Object> bar=new LinkedHashMap<>();
            bar.put("t",b.time);bar.put("o",b.open);bar.put("h",b.high);bar.put("l",b.low);bar.put("c",b.close);bar.put("v",b.volume);
            var iv=ServerIndicators.at(c,i);bar.put("tenkan",finite(iv.tenkan()));bar.put("kijun",finite(iv.kijun()));bar.put("spanA",finite(iv.spanA()));bar.put("spanB",finite(iv.spanB()));
            bar.put("slowK",finite(iv.slowK()));bar.put("slowD",finite(iv.slowD()));bar.put("rsi",finite(r.rsiLine[i]));
            bar.put("e20",r.ema20Line[i]);bar.put("e50",r.ema50Line[i]);bar.put("upper",Double.isFinite(r.upperLine[i])?r.upperLine[i]:null);bar.put("lower",Double.isFinite(r.lowerLine[i])?r.lowerLine[i]:null);bars.add(bar);
        }
        m.put("bars",bars);return m;
    }
}

