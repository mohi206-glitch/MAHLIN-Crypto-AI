package com.mahlin.crypto;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Locale;

final class ChartMath {
    private ChartMath(){}
    static String axis(double v,double interval){
        if(!Double.isFinite(v))return "—";
        double step=Math.abs(interval);
        int digits=step>0?(int)Math.ceil(-Math.log10(step))+1:4;
        digits=Math.max(0,Math.min(14,digits));
        if((Math.abs(v)>0&&Math.abs(v)<1e-10)||Math.abs(v)>=1e9)
            return String.format(Locale.US,"%.5g",v);
        return BigDecimal.valueOf(v).setScale(digits,RoundingMode.HALF_UP).stripTrailingZeros().toPlainString();
    }
    static String shortPrice(double v){
        if(!Double.isFinite(v))return "—";
        if(Math.abs(v)>0&&Math.abs(v)<1e-10)return String.format(Locale.US,"%.5g",v);
        return MainActivity.val(v);
    }
    static int clamp(int x,int a,int b){return Math.max(a,Math.min(b,x));}
    static int countForWidth(float plotWidth,float density,int available){return clamp(Math.round(plotWidth/(7*density)),Math.min(12,available),Math.min(60,available));}
    static int selectedAt(float x,float left,float right,int start,int stop){
        if(stop<=start||right<=left)return start;
        return clamp(start+(int)((x-left)/(right-left)*(stop-start)),start,stop-1);
    }
    static float priceY(double v,double lo,double hi,float top,float bottom){
        if(!Double.isFinite(v)||!(hi>lo))return (top+bottom)/2;
        return bottom-(float)((v-lo)/(hi-lo))*(bottom-top);
    }
}
