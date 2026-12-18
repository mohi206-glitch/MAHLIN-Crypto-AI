package com.mahlin.crypto;

/** Explicit shape heuristics using only the selected closed bar and preceding bars. */
final class CandlePatterns {
    static final class Shape {
        final String code,label,context;final int bias;
        final double body,upper,lower;
        Shape(String code,String label,String context,int bias,double body,double upper,double lower){this.code=code;this.label=label;this.context=context;this.bias=bias;this.body=body;this.upper=upper;this.lower=lower;}
    }
    static Shape detect(Indicators.Candle[] candles,int i){
        if(candles==null||i<0||i>=candles.length)return new Shape("NONE","ناموجود","داده کافی نیست",0,0,0,0);
        Indicators.Candle c=candles[i];double range=c.high-c.low;
        if(!Double.isFinite(range)||range<=0)return new Shape("FLAT","بدون دامنه","بدون جهت قابل تشخیص",0,0,0,0);
        double body=Math.abs(c.close-c.open)/range,upper=(c.high-Math.max(c.open,c.close))/range,lower=(Math.min(c.open,c.close)-c.low)/range;
        int trend=0;
        if(i>=4){
            double first=candles[i-4].close,last=candles[i-1].close;
            double movement=last-first;
            if(movement>range*.25)trend=1;else if(movement<-range*.25)trend=-1;
        }
        String context=trend>0?"پس از رشد کوتاه":trend<0?"پس از افت کوتاه":"بدون روند قبلی مشخص";
        String code="NORMAL",label="کندل معمولی";int bias=0;
        if(body<=.10){code="DOJI";label="دوجی / تردید";}
        else if(i>0){
            Indicators.Candle prev=candles[i-1];
            double oldBody=Math.abs(prev.close-prev.open);
            if(oldBody>0&&c.close>c.open&&prev.close<prev.open&&c.open<=prev.close&&c.close>=prev.open&&Math.abs(c.close-c.open)>oldBody){
                code="BULL_ENGULF";label="پوشای صعودی";bias=trend==-1?1:0;
            }else if(oldBody>0&&c.close<c.open&&prev.close>prev.open&&c.open>=prev.close&&c.close<=prev.open&&Math.abs(c.close-c.open)>oldBody){
                code="BEAR_ENGULF";label="پوشای نزولی";bias=trend==1?-1:0;
            }
        }
        if("NORMAL".equals(code)&&body<=.35&&lower>=2*body&&upper<=.20){
            if(trend<0){code="HAMMER";label="چکش";bias=1;}else if(trend>0){code="HANGING_MAN";label="مرد آویزان";bias=-1;}else{code="LOWER_WICK";label="سایه پایین بلند";}
        }else if("NORMAL".equals(code)&&body<=.35&&upper>=2*body&&lower<=.20){
            if(trend>0){code="SHOOTING_STAR";label="ستاره ثاقب";bias=-1;}else if(trend<0){code="INVERTED_HAMMER";label="چکش وارونه";bias=1;}else{code="UPPER_WICK";label="سایه بالا بلند";}
        }
        if("NORMAL".equals(code)&&i>0&&c.high<candles[i-1].high&&c.low>candles[i-1].low){code="INSIDE";label="کندل داخل دامنه";}
        if("NORMAL".equals(code)&&body>=.75){code="LARGE_BODY";label=c.close>c.open?"بدنه صعودی بلند":"بدنه نزولی بلند";}
        return new Shape(code,label,context,bias,body,upper,lower);
    }
}
