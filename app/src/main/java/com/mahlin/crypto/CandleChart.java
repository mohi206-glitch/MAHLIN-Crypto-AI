package com.mahlin.crypto;

import android.content.Context;
import android.graphics.*;
import android.view.*;
import java.util.Locale;

final class CandleChart extends View {
    static final class State {
        int visible=0,end=0,chosen=-1;
        void reset(int n){visible=0;end=n;chosen=-1;}
    }
    interface Selection { void selected(int index); }
    private final Indicators.Result r;
    private final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final int ink,muted,grid,up,down,accent,panel;
    static final int EMA20=0xffd69a23, EMA50=0xff9670e5, BB=0xff508ccd;
    private final boolean ema,boll,levels;
    private final String sub;
    private final ScaleGestureDetector scale;
    final State state;
    private final Selection selection; private final PaperSignal.Plan plan;
    private final int desiredDp;
    private float downX,downY,lastX,plotLeft,plotRight,plotTop,plotBottom;
    private boolean moved,horizontal,scaling;
    CandleChart(Context c,Indicators.Result result,int ink,int muted,int grid,int up,int down,int accent,int panel,
                boolean ema,boolean boll,boolean levels,String sub,State state,int desiredDp,PaperSignal.Plan plan,Selection selection){
        super(c);r=result;this.ink=ink;this.muted=muted;this.grid=grid;this.up=up;this.down=down;this.accent=accent;this.panel=panel;
        this.ema=ema;this.boll=boll;this.levels=levels;this.sub=sub;this.state=state;this.desiredDp=desiredDp;this.plan=plan;this.selection=selection;
        if(state.end<=0||state.end>r.candles.length)state.end=r.candles.length;
        scale=new ScaleGestureDetector(c,new ScaleGestureDetector.SimpleOnScaleGestureListener(){
            @Override public boolean onScaleBegin(ScaleGestureDetector d){scaling=true;moved=true;getParent().requestDisallowInterceptTouchEvent(true);return true;}
            @Override public boolean onScale(ScaleGestureDetector d){zoom(d.getScaleFactor(),d.getFocusX());return true;}
            @Override public void onScaleEnd(ScaleGestureDetector d){scaling=false;}
        });
        setContentDescription("نمودار کندلی قابل بزرگ‌نمایی؛ لمس کندل برای قیمت باز، بالا، پایین و بسته");
        setFocusable(true);
    }
    float dp(float v){return v*getResources().getDisplayMetrics().density;}
    @Override protected void onMeasure(int w,int h){setMeasuredDimension(MeasureSpec.getSize(w),resolveSize(Math.round(dp(desiredDp)),h));}
    private void label(Canvas c,String s,float x,float y,int color,float size,Paint.Align align){
        p.setColor(color);p.setTextSize(dp(size));p.setStyle(Paint.Style.FILL);p.setTextAlign(align);c.drawText(s,x,y,p);p.setTextAlign(Paint.Align.LEFT);
    }
    private void line(Canvas c,float x,float y,float x2,float y2,int color,float width){
        p.setColor(color);p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(dp(width));c.drawLine(x,y,x2,y2,p);p.setStyle(Paint.Style.FILL);
    }
    private void dashed(Canvas c,float x,float y,float x2,float y2,int color){
        p.setPathEffect(new DashPathEffect(new float[]{dp(4),dp(3)},0));line(c,x,y,x2,y2,color,.8f);p.setPathEffect(null);
    }
    private float y(double value,double lo,double hi,float top,float bottom){return ChartMath.priceY(value,lo,hi,top,bottom);}
    private void series(Canvas c,double[] values,int start,int stop,float left,float step,double lo,double hi,float top,float bottom,int color){
        for(int i=start+1;i<stop;i++)if(Double.isFinite(values[i-1])&&Double.isFinite(values[i]))
            line(c,left+(i-start-.5f)*step,y(values[i-1],lo,hi,top,bottom),left+(i-start+.5f)*step,y(values[i],lo,hi,top,bottom),color,1.35f);
    }
    private void axisBadge(Canvas c,String s,float x,float yy,int color){
        p.setTextSize(dp(10));float w=Math.min(getWidth()-x-dp(2),p.measureText(s)+dp(10));
        if(w<=dp(8))return;
        p.setStyle(Paint.Style.FILL);p.setColor(color);c.drawRoundRect(x,yy-dp(8),x+w,yy+dp(8),dp(4),dp(4),p);
        label(c,s,x+w/2,yy+dp(3.2f),0xffffffff,10,Paint.Align.CENTER);
    }
    private void setChosen(int i){state.chosen=i;if(selection!=null)selection.selected(i<0?r.candles.length-1:i);invalidate();}
    public void zoom(float factor){zoom(factor,(plotLeft+plotRight)/2);}
    private void zoom(float factor,float focus){
        if(!Float.isFinite(factor)||factor<=0)return;
        int n=r.candles.length,old=state.visible>0?state.visible:Math.min(45,n);
        float frac=plotRight>plotLeft?Math.max(0,Math.min(1,(focus-plotLeft)/(plotRight-plotLeft))):.5f;
        int next=ChartMath.clamp(Math.round(old/factor),Math.min(10,n),n);
        int oldStart=Math.max(0,state.end-old);int anchor=oldStart+Math.round(frac*old);
        state.visible=next;state.end=ChartMath.clamp(anchor+Math.round((1-frac)*next),next,n);setChosen(-1);
    }
    public void resetView(){state.reset(r.candles.length);setChosen(-1);invalidate();}
    @Override protected void onDraw(Canvas c){
        super.onDraw(c);c.drawColor(panel);
        int n=r.candles.length;float width=getWidth(),height=getHeight();
        if(n<2||width<dp(120)||height<dp(160))return;
        if(state.visible<=0)state.visible=ChartMath.countForWidth(width-dp(64),getResources().getDisplayMetrics().density,n);
        int stop=ChartMath.clamp(state.end,Math.min(state.visible,n),n),start=Math.max(0,stop-state.visible);
        if(stop-start<2)return;
        double lo=Double.POSITIVE_INFINITY,hi=Double.NEGATIVE_INFINITY,maxVolume=0;
        for(int i=start;i<stop;i++){
            Indicators.Candle k=r.candles[i];lo=Math.min(lo,k.low);hi=Math.max(hi,k.high);
            if(ema){lo=Math.min(lo,Math.min(r.ema20Line[i],r.ema50Line[i]));hi=Math.max(hi,Math.max(r.ema20Line[i],r.ema50Line[i]));}
            if(boll&&Double.isFinite(r.lowerLine[i])){lo=Math.min(lo,r.lowerLine[i]);hi=Math.max(hi,r.upperLine[i]);}
            maxVolume=Math.max(maxVolume,k.volume);
        }
        // Historical support/resistance refer to the current analysis, so do not distort
        // older windows when the user has panned away from the latest bar.
        if(levels&&stop==n){lo=Math.min(lo,r.support);hi=Math.max(hi,r.resistance);}
        if(plan!=null&&plan.drawable()&&stop==n){lo=Math.min(lo,Math.min(plan.entry,Math.min(plan.stop,plan.target)));hi=Math.max(hi,Math.max(plan.entry,Math.max(plan.stop,plan.target)));}
        double pad=Math.max((hi-lo)*.075,Math.max(Math.abs(hi)*1e-8,1e-14));lo-=pad;hi+=pad;
        final double interval=(hi-lo)/4;
        p.setTextSize(dp(10));float widest=0;
        for(int j=0;j<=4;j++)widest=Math.max(widest,p.measureText(ChartMath.axis(hi-interval*j,interval)));
        int idx=state.chosen>=start&&state.chosen<stop?state.chosen:stop-1;
        widest=Math.max(widest,p.measureText(ChartMath.axis(r.candles[idx].close,interval)));
        float axis=Math.min(width*.34f,Math.max(dp(56),widest+dp(14)));
        float left=dp(8),right=width-axis,top=dp(15),timeY=height-dp(7);
        float lowerHeight=Math.max(dp(66),Math.min(dp(112),height*.25f));
        float bottom=timeY-dp(25)-lowerHeight,subTop=bottom+dp(21),subBottom=timeY-dp(15);
        if(right<=left+dp(30)||bottom<=top+dp(35))return;
        plotLeft=left;plotRight=right;plotTop=top;plotBottom=bottom;
        float step=(right-left)/(stop-start);
        float markerY=y(r.candles[idx].close,lo,hi,top,bottom);
        // Price grid and independently measured right-side labels.
        for(int j=0;j<=4;j++){
            float yy=top+(bottom-top)*j/4;line(c,left,yy,right,yy,grid,.65f);
            if(Math.abs(yy-markerY)>dp(14))label(c,ChartMath.axis(hi-interval*j,interval),width-dp(3),yy+dp(3),muted,10,Paint.Align.RIGHT);
        }
        line(c,right,top,right,subBottom,grid,.7f);
        int tickCount=Math.max(2,Math.min(4,(int)((right-left)/dp(76))));
        for(int j=0;j<tickCount;j++){
            int i=start+Math.round((stop-start-1)*j/(float)(tickCount-1));float x=left+(i-start+.5f)*step;
            line(c,x,top,x,subBottom,grid,.6f);
            String tm=new java.text.SimpleDateFormat(stop-start>80?"MM/dd":"MM/dd HH:mm",Locale.US).format(new java.util.Date(r.candles[i].time));
            Paint.Align align=j==0?Paint.Align.LEFT:j==tickCount-1?Paint.Align.RIGHT:Paint.Align.CENTER;
            label(c,tm,j==0?left:j==tickCount-1?right:x,timeY,muted,9.5f,align);
        }
        c.save();c.clipRect(left,top,right,bottom);
        if(levels&&stop==n){
            dashed(c,left,y(r.support,lo,hi,top,bottom),right,y(r.support,lo,hi,top,bottom),up);
            dashed(c,left,y(r.resistance,lo,hi,top,bottom),right,y(r.resistance,lo,hi,top,bottom),down);
            float sy=y(r.support,lo,hi,top,bottom),ry=y(r.resistance,lo,hi,top,bottom);
            label(c,"S",left+dp(3),Math.max(top+dp(10),Math.min(bottom-dp(3),sy-dp(3))),up,10,Paint.Align.LEFT);
            label(c,"R",right-dp(3),Math.max(top+dp(10),Math.min(bottom-dp(3),ry-dp(3))),down,10,Paint.Align.RIGHT);
        }
        for(int i=start;i<stop;i++){
            Indicators.Candle k=r.candles[i];float x=left+(i-start+.5f)*step;int color=k.close>=k.open?up:down;
            line(c,x,y(k.high,lo,hi,top,bottom),x,y(k.low,lo,hi,top,bottom),color,.95f);
            float a=y(Math.max(k.open,k.close),lo,hi,top,bottom),b=y(Math.min(k.open,k.close),lo,hi,top,bottom);
            p.setColor(color);p.setStyle(Paint.Style.FILL);float half=Math.max(dp(.5f),step*.31f);c.drawRect(x-half,a,x+half,Math.max(a+dp(1),b),p);
        }
        if(ema){series(c,r.ema20Line,start,stop,left,step,lo,hi,top,bottom,EMA20);series(c,r.ema50Line,start,stop,left,step,lo,hi,top,bottom,EMA50);}
        if(boll){series(c,r.upperLine,start,stop,left,step,lo,hi,top,bottom,BB);series(c,r.lowerLine,start,stop,left,step,lo,hi,top,bottom,BB);}
        if(plan!=null&&plan.drawable()&&stop==n){
            double[] values={plan.entry,plan.stop,plan.firstTarget,plan.target};String[] tags={plan.side.equals("SHORT")?"E SHORT":"E LONG","SL","TP1","TP2"};int[] colors={accent,down,up,up};
            for(int j=0;j<values.length;j++){if(values[j]<=0||!Double.isFinite(values[j]))continue;float yy=y(values[j],lo,hi,top,bottom);dashed(c,left,yy,right,yy,colors[j]);label(c,tags[j]+" "+ChartMath.shortPrice(values[j]),left+dp(19),Math.max(top+dp(10),Math.min(bottom-dp(3),yy-dp(3))),colors[j],9,Paint.Align.LEFT);}
        }
        int markerColor=r.candles[idx].close>=r.candles[idx].open?up:down;
        dashed(c,left,markerY,right,markerY,markerColor);
        c.restore();
        axisBadge(c,ChartMath.axis(r.candles[idx].close,interval),right+dp(2),markerY,markerColor);
        line(c,left,bottom+dp(8),right,bottom+dp(8),grid,1);
        if("RSI".equals(sub)){
            for(int level:new int[]{30,50,70}){float yy=y(level,0,100,subTop,subBottom);dashed(c,left,yy,right,yy,grid);label(c,""+level,width-dp(3),yy+dp(3),muted,10,Paint.Align.RIGHT);}
            series(c,r.rsiLine,start,stop,left,step,0,100,subTop,subBottom,accent);
            label(c,"RSI 14",left,subTop-dp(4),ink,10,Paint.Align.LEFT);
            label(c,MainActivity.n(r.rsiLine[idx]),right,subTop-dp(4),accent,10,Paint.Align.RIGHT);
        }else if("MACD".equals(sub)){
            double m=1e-14;for(int i=start;i<stop;i++)m=Math.max(m,Math.max(Math.abs(r.macdLine[i]),Math.max(Math.abs(r.signalLine[i]),Math.abs(r.macdLine[i]-r.signalLine[i]))));m*=1.08;
            float zero=y(0,-m,m,subTop,subBottom);line(c,left,zero,right,zero,grid,.8f);label(c,"0",width-dp(3),zero+dp(3),muted,10,Paint.Align.RIGHT);
            for(int i=start;i<stop;i++){double v=r.macdLine[i]-r.signalLine[i];float x=left+(i-start+.5f)*step,yy=y(v,-m,m,subTop,subBottom);p.setStyle(Paint.Style.FILL);p.setColor(v>=0?up:down);c.drawRect(x-step*.24f,Math.min(yy,zero),x+step*.24f,Math.max(yy,zero)+1,p);}
            series(c,r.macdLine,start,stop,left,step,-m,m,subTop,subBottom,accent);series(c,r.signalLine,start,stop,left,step,-m,m,subTop,subBottom,EMA50);
            label(c,"MACD",left,subTop-dp(4),ink,10,Paint.Align.LEFT);label(c,ChartMath.shortPrice(r.macdLine[idx]),right,subTop-dp(4),accent,10,Paint.Align.RIGHT);
        }else{
            for(int i=start;i<stop;i++){Indicators.Candle k=r.candles[i];float x=left+(i-start+.5f)*step;float yy=subBottom-(float)(maxVolume==0?0:k.volume/maxVolume)*(subBottom-subTop);p.setColor(k.close>=k.open?up:down);p.setStyle(Paint.Style.FILL);c.drawRect(x-step*.3f,yy,x+step*.3f,subBottom,p);}
            label(c,"VOL",left,subTop-dp(4),ink,10,Paint.Align.LEFT);
            label(c,MainActivity.volume(r.candles[idx].volume),right,subTop-dp(4),muted,10,Paint.Align.RIGHT);
        }
        if(state.chosen>=start&&state.chosen<stop){
            float x=left+(state.chosen-start+.5f)*step;dashed(c,x,top,x,subBottom,muted);
        }
    }
    @Override public boolean onTouchEvent(MotionEvent e){
        scale.onTouchEvent(e);float x=e.getX(),yy=e.getY();
        switch(e.getActionMasked()){
            case MotionEvent.ACTION_DOWN:downX=lastX=x;downY=yy;moved=false;horizontal=false;scaling=false;return true;
            case MotionEvent.ACTION_POINTER_DOWN:moved=true;scaling=true;getParent().requestDisallowInterceptTouchEvent(true);return true;
            case MotionEvent.ACTION_MOVE:
                if(!scaling&&!scale.isInProgress()&&e.getPointerCount()==1){
                    float dx=x-downX,dy=yy-downY;
                    if(!horizontal&&Math.abs(dx)>dp(6)&&Math.abs(dx)>Math.abs(dy)){horizontal=true;getParent().requestDisallowInterceptTouchEvent(true);}
                    if(horizontal){float step=Math.max(1,(plotRight-plotLeft)/Math.max(1,Math.min(state.visible,state.end)));
                        int shift=(int)((x-lastX)/step);
                        if(shift!=0){state.end=ChartMath.clamp(state.end-shift,Math.min(state.visible,r.candles.length),r.candles.length);lastX+=shift*step;setChosen(-1);}moved=true;
                    }else if(Math.abs(dy)>dp(6))moved=true;
                }return true;
            case MotionEvent.ACTION_UP:
                if(!moved&&plotRight>plotLeft){int start=Math.max(0,state.end-state.visible);setChosen(ChartMath.selectedAt(x,plotLeft,plotRight,start,state.end));performClick();}
                getParent().requestDisallowInterceptTouchEvent(false);scaling=false;return true;
            case MotionEvent.ACTION_CANCEL:getParent().requestDisallowInterceptTouchEvent(false);scaling=false;return true;
        }
        return true;
    }
    @Override public boolean performClick(){super.performClick();return true;}
}
