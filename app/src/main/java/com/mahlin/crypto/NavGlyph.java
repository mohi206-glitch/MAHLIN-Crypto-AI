package com.mahlin.crypto;
import android.content.Context;
import android.graphics.*;
import android.view.View;

final class NavGlyph extends View {
    private final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final String kind; private final int color;
    NavGlyph(Context c,String kind,int color){super(c);this.kind=kind;this.color=color;setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);}
    @Override protected void onDraw(Canvas c){
        super.onDraw(c);float size=Math.min(getWidth(),getHeight());c.save();c.translate((getWidth()-size)/2,(getHeight()-size)/2);c.scale(size/24f,size/24f);
        p.setColor(color);p.setStrokeWidth(1.7f);p.setStrokeCap(Paint.Cap.ROUND);p.setStrokeJoin(Paint.Join.ROUND);p.setStyle(Paint.Style.STROKE);
        Path q=new Path();
        switch(kind){
            case "watch":
                for(int i=0;i<10;i++){double a=Math.PI*i/5-Math.PI/2;float rad=i%2==0?9.8f:4.7f;float x=12+(float)Math.cos(a)*rad,y=12+(float)Math.sin(a)*rad;if(i==0)q.moveTo(x,y);else q.lineTo(x,y);}q.close();c.drawPath(q,p);break;
            case "market":
                c.drawLine(3,20,21,20,p);c.drawRoundRect(4,12,7,17,1,1,p);c.drawRoundRect(10.5f,7,13.5f,17,1,1,p);c.drawRoundRect(17,3,20,17,1,1,p);break;
            case "tab":
                c.drawLine(3,8,21,8,p);c.drawLine(17,4,21,8,p);c.drawLine(17,12,21,8,p);c.drawLine(21,16,3,16,p);c.drawLine(7,12,3,16,p);c.drawLine(7,20,3,16,p);break;
            case "demo":
                c.drawRoundRect(3,5,21,19,3,3,p);c.drawLine(3,9,21,9,p);c.drawRoundRect(14,11,21,16,1,1,p);c.drawCircle(17,13.5f,.5f,p);break;
            default:
                q.moveTo(5,17);q.lineTo(7,14);q.lineTo(7,9);q.cubicTo(7,2,17,2,17,9);q.lineTo(17,14);q.lineTo(19,17);q.close();c.drawPath(q,p);c.drawArc(9,17,15,22,0,180,false,p);
        }
        c.restore();
    }
}
