package com.mahlin.crypto;

import android.content.Context;
import android.graphics.*;
import android.view.*;
import java.util.Locale;

final class CandleChart extends View {
    private final Indicators.Result r;
    private final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final int ink,muted,grid,up,down,accent;
    private final boolean boll;
    private final String sub;
    private final ScaleGestureDetector scale;
    private int visible=45,end,chosen=-1;
    private float downX,lastX; private boolean moved;
    CandleChart(Context c,Indicators.Result result,int ink,int muted,int grid,int up,int down,int accent,boolean boll,String sub){
        super(c);r=result;this.ink=ink;this.muted=muted;this.grid=grid;this.up=up;this.down=down;this.accent=accent;this.boll=boll;this.sub=sub;
        end=r.candles.length;
        scale=new ScaleGestureDetector(c,new ScaleGestureDetector.SimpleOnScaleGestureListener(){
            @Override public boolean onScale(ScaleGestureDetector d){
                visible=Math.max(15,Math.min(r.candles.length,Math.round(visible/d.getScaleFactor())));
                end=Math.max(visible,end);chosen=-1;moved=true;invalidate();return true;
            }
        });
        setContentDescription("نمودار کندلی؛ با دو انگشت بزرگ‌نمایی و با کشیدن مرور کن؛ لمس برای نمایش OHLC");
        setFocusable(true);
    }
    float dp(float v){return v*getResources().getDisplayMetrics().density;}
    @Override protected void onMeasure(int w,int h){setMeasuredDimension(MeasureSpec.getSize(w),Math.round(dp(340)));}
    private void label(Canvas c,String s,float x,float y,int color,float size){
        p.setColor(color);p.setTextSize(dp(size));p.setStyle(Paint.Style.FILL);c.drawText(s,x,y,p);
    }
    private void line(Canvas c,float x,float y,float x2,float y2,int color,float width){
        p.setColor(color);p.setStrokeWidth(dp(width));c.drawLine(x,y,x2,y2,p);
    }
    private float y(double value,double lo,double hi,float top,float bottom){return bottom-(float)((value-lo)/(hi-lo))*(bottom-top);}
    private String fmt(double v){return MainActivity.val(v);}
    private void series(Canvas c,double[] values,int start,int stop,float left,float step,double lo,double hi,float top,float bottom,int color){
        for(int i=start+1;i<stop;i++)if(Double.isFinite(values[i-1])&&Double.isFinite(values[i]))
            line(c,left+(i-start-.5f)*step,y(values[i-1],lo,hi,top,bottom),left+(i-start+.5f)*step,y(values[i],lo,hi,top,bottom),color,1.2f);
    }
    @Override protected void onDraw(Canvas c){
        int n=r.candles.length;int start=Math.max(0,end-visible);int stop=Math.min(n,end);
        if(stop-start<2)return;
        float left=dp(4),right=getWidth()-dp(69),top=dp(45),bottom=dp(217),vTop=dp(224),vBottom=dp(322);
        if(right<=left)return;
        float step=(right-left)/(stop-start);double lo=Double.POSITIVE_INFINITY,hi=0,maxVolume=0;
        for(int i=start;i<stop;i++){
            Indicators.Candle k=r.candles[i];lo=Math.min(lo,k.low);hi=Math.max(hi,k.high);
            lo=Math.min(lo,Math.min(r.ema20Line[i],r.ema50Line[i]));hi=Math.max(hi,Math.max(r.ema20Line[i],r.ema50Line[i]));
            if(boll&&Double.isFinite(r.lowerLine[i])){lo=Math.min(lo,r.lowerLine[i]);hi=Math.max(hi,r.upperLine[i]);}
            maxVolume=Math.max(maxVolume,k.volume);
        }
        double pad=Math.max((hi-lo)*.06,Math.max(hi*1e-8,1e-14));lo-=pad;hi+=pad;
        int idx=chosen>=start&&chosen<stop?chosen:stop-1;Indicators.Candle k=r.candles[idx];
        label(c,"O "+fmt(k.open)+"   H "+fmt(k.high),left,dp(14),ink,10);
        label(c,"L "+fmt(k.low)+"   C "+fmt(k.close),left,dp(29),k.close>=k.open?up:down,10);
        for(int j=0;j<=4;j++){float yy=top+(bottom-top)*j/4;line(c,left,yy,right,yy,grid,.65f);label(c,String.format(Locale.US,"%.5g",hi-(hi-lo)*j/4),right+dp(4),yy+dp(3),muted,9);}
        c.save();c.clipRect(left,top,right,bottom);
        for(int i=start;i<stop;i++){
            k=r.candles[i];float x=left+(i-start+.5f)*step;int color=k.close>=k.open?up:down;
            line(c,x,y(k.high,lo,hi,top,bottom),x,y(k.low,lo,hi,top,bottom),color,1);
            float a=y(Math.max(k.open,k.close),lo,hi,top,bottom),b=y(Math.min(k.open,k.close),lo,hi,top,bottom);
            p.setColor(color);p.setStyle(Paint.Style.FILL);float half=Math.max(dp(.5f),step*.31f);c.drawRect(x-half,a,x+half,Math.max(a+dp(1),b),p);
        }
        series(c,r.ema20Line,start,stop,left,step,lo,hi,top,bottom,accent);
        series(c,r.ema50Line,start,stop,left,step,lo,hi,top,bottom,0xff8e6ce0);
        if(boll){series(c,r.upperLine,start,stop,left,step,lo,hi,top,bottom,muted);series(c,r.lowerLine,start,stop,left,step,lo,hi,top,bottom,muted);}
        if(chosen>=start&&chosen<stop){float x=left+(chosen-start+.5f)*step;line(c,x,top,x,bottom,muted,.9f);float yy=y(r.candles[chosen].close,lo,hi,top,bottom);line(c,left,yy,right,yy,muted,.9f);}
        c.restore();
        if("RSI".equals(sub)){
            for(int level:new int[]{30,70}){float yy=y(level,0,100,vTop,vBottom);line(c,left,yy,right,yy,grid,.8f);label(c,""+level,right+dp(4),yy+dp(3),muted,9);}
            series(c,r.rsiLine,start,stop,left,step,0,100,vTop,vBottom,accent);
            label(c,"RSI 14",left,vTop+dp(12),muted,10);
        }else if("MACD".equals(sub)){
            double m=1e-14;for(int i=start;i<stop;i++)m=Math.max(m,Math.max(Math.abs(r.macdLine[i]),Math.max(Math.abs(r.signalLine[i]),Math.abs(r.macdLine[i]-r.signalLine[i]))));
            float zero=y(0,-m,m,vTop,vBottom);line(c,left,zero,right,zero,grid,.8f);
            for(int i=start;i<stop;i++){double v=r.macdLine[i]-r.signalLine[i];float x=left+(i-start+.5f)*step,yy=y(v,-m,m,vTop,vBottom);p.setColor(v>=0?up:down);c.drawRect(x-step*.24f,Math.min(yy,zero),x+step*.24f,Math.max(yy,zero)+1,p);}
            series(c,r.macdLine,start,stop,left,step,-m,m,vTop,vBottom,accent);series(c,r.signalLine,start,stop,left,step,-m,m,vTop,vBottom,0xff8e6ce0);label(c,"MACD",left,vTop+dp(12),muted,10);
        }else{
            for(int i=start;i<stop;i++){k=r.candles[i];float x=left+(i-start+.5f)*step;float yy=vBottom-(float)(maxVolume==0?0:k.volume/maxVolume)*(vBottom-vTop-dp(15));p.setColor(k.close>=k.open?up:down);c.drawRect(x-step*.3f,yy,x+step*.3f,vBottom,p);}label(c,"Volume",left,vTop+dp(12),muted,10);
        }
        label(c,MainActivity.time(r.candles[start].time),left,dp(337),muted,9);
        if(chosen>=start&&chosen<stop)label(c,MainActivity.time(r.candles[chosen].time),right-dp(78),dp(337),ink,9);
        else label(c,MainActivity.time(r.candles[stop-1].time),right-dp(78),dp(337),muted,9);
    }
    @Override public boolean onTouchEvent(android.view.MotionEvent e){
        scale.onTouchEvent(e);float x=e.getX();
        switch(e.getActionMasked()){
            case MotionEvent.ACTION_DOWN:downX=lastX=x;moved=false;getParent().requestDisallowInterceptTouchEvent(true);return true;
            case MotionEvent.ACTION_POINTER_DOWN:moved=true;return true;
            case MotionEvent.ACTION_MOVE:
                if(!scale.isInProgress()&&e.getPointerCount()==1&&Math.abs(x-downX)>dp(7)){
                    float step=Math.max(1,(getWidth()-dp(73))/Math.min(visible,end));
                    int shift=(int)((x-lastX)/step);
                    if(shift!=0){end=Math.max(Math.min(visible,r.candles.length),Math.min(r.candles.length,end-shift));lastX+=shift*step;chosen=-1;invalidate();}moved=true;
                }return true;
            case MotionEvent.ACTION_UP:
                if(!moved){int start=Math.max(0,end-visible);int i=start+(int)((x-dp(4))/(Math.max(1,getWidth()-dp(73)))*(end-start));chosen=Math.max(start,Math.min(end-1,i));invalidate();performClick();}
                getParent().requestDisallowInterceptTouchEvent(false);return true;
            case MotionEvent.ACTION_CANCEL:getParent().requestDisallowInterceptTouchEvent(false);return true;
        }return true;
    }
    @Override public boolean performClick(){super.performClick();return true;}
}
