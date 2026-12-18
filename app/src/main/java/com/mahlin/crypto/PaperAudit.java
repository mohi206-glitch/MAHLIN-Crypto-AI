package com.mahlin.crypto;
import java.util.*;
/** Evidence-based counter-check; it does not invent news or a probability of success. */
final class PaperAudit {
    static List<String> review(Indicators.Result r,PaperSignal.Plan p,long now){
        ArrayList<String> lines=new ArrayList<>();
        int d=p.eligible()?p.direction():r.ema20>=r.ema50?1:-1;
        if(!p.fresh(now))lines.add("رد: زمان سناریو منقضی شده یا ساعت دستگاه نامعتبر است.");
        if(!(d*(r.close-r.ema20)>0&&d*(r.ema20-r.ema50)>0))lines.add("رد: ترتیب قیمت و EMA20/50 هم‌جهت نیست.");
        if(!(d>0?r.rsi>=45&&r.rsi<=68:r.rsi>=32&&r.rsi<=55))lines.add("رد: RSI خارج از بازه ورود مدل است.");
        if(!(d*(r.macd-r.signal)>0))lines.add("رد: MACD و خط سیگنال جهت یکسان ندارند.");
        if(!Double.isFinite(r.volumeRatio)||r.volumeRatio<.65)lines.add("رد: حجم نسبی کافی نیست.");
        if(!Double.isFinite(r.atr)||r.close<=0||r.atr/r.close<.001||r.atr/r.close>.08)lines.add("رد: دامنه نوسان خارج از محدوده مدل است.");
        if(d>0&&(r.breakDown||r.risk>2))lines.add("رد: نشانه‌های ضعف یا شکست حمایت.");
        if(d<0&&PaperSignal.SPOT.equals(p.market))lines.add("رد: فروش استقراضی در اسپات دمو مجاز نیست.");
        if(d<0&&r.risk<3)lines.add("رد: نشانه‌های ضعف برای سناریوی نزولی کافی نیست.");
        if(lines.isEmpty())lines.add("شروط کندلی برقرار است؛ قیمت، بودجه ریسک، کارمزد و وضعیت حساب هنگام ورود مجدداً بررسی می‌شوند.");
        if(r.candles!=null&&r.candles.length>0){
            CandlePatterns.Shape shape=CandlePatterns.detect(r.candles,r.candles.length-1);
            if(shape.bias!=0&&shape.bias!=d)lines.add("هشدار شکل کندل: "+shape.label+" در جهت مخالف سناریو؛ تأیید بیشتر لازم است.");
            else if("DOJI".equals(shape.code))lines.add("هشدار شکل کندل: دوجی؛ جهت به‌تنهایی مشخص نیست.");
        }
        lines.add("ریسک باقیمانده: بازار رنج، جهش قیمت و تغییر حجم می‌توانند حتی سناریوی معتبر را ناموفق کنند.");
        return lines;
    }
}
