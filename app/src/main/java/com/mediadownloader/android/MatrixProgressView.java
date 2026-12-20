package com.mediadownloader.android;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;

/** Lightweight dotted progress, no idle animation or bitmap allocation. */
final class MatrixProgressView extends View {
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final int progress,foreground,background;
    MatrixProgressView(Context c,int value,int foreground,int background){
        super(c);progress=Math.max(0,Math.min(100,value));
        this.foreground=foreground;this.background=background;
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
        setContentDescription("Download progress "+progress+" percent");
    }
    @Override protected void onDraw(Canvas canvas){
        super.onDraw(canvas);
        float density=getResources().getDisplayMetrics().density;
        float pitch=5.5f*density;
        int dots=Math.max(1,(int)(getWidth()/pitch));
        float radius=Math.min(getHeight()/2f,1.7f*density);
        float y=getHeight()/2f;
        for(int i=0;i<dots;i++){
            paint.setColor(i<Math.round(dots*progress/100f)?foreground:background);
            canvas.drawCircle((i+.5f)*getWidth()/dots,y,radius,paint);
        }
    }
    @Override public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info){
        super.onInitializeAccessibilityNodeInfo(info);
        info.setClassName("android.widget.ProgressBar");
        info.setRangeInfo(AccessibilityNodeInfo.RangeInfo.obtain(AccessibilityNodeInfo.RangeInfo.RANGE_TYPE_INT,0,100,progress));
    }
}
