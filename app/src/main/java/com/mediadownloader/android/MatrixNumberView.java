package com.mediadownloader.android;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;

/** Exact original 3x5 PC matrix digits and percentage glyph. */
final class MatrixNumberView extends View {
    private static final int[][] DIGITS={{7,5,5,5,7},{2,6,2,2,7},{7,1,7,4,7},{7,1,7,1,7},{5,5,7,1,1},{7,4,7,1,7},{7,4,7,5,7},{7,1,2,2,2},{7,5,7,5,7},{7,5,7,1,7}};
    private static final int[] PERCENT={25,26,4,11,19};
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final String value;
    MatrixNumberView(Context context,int percent,int color){
        super(context);value=String.valueOf(Math.max(0,Math.min(100,percent)))+"%";paint.setColor(color);
        setContentDescription("Download "+value);setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
    }
    @Override protected void onDraw(Canvas c){
        super.onDraw(c);int cols=(value.length()-1)*4+5;
        float pitch=Math.min(Math.min(getWidth()/(float)cols,getHeight()/5f),3*getResources().getDisplayMetrics().density);
        float left=(getWidth()-cols*pitch)/2f,top=(getHeight()-5*pitch)/2f;
        int index=0;
        for(int i=0;i<value.length();i++){
            char ch=value.charAt(i);int width=ch=='%'?5:3;int[] rows=ch=='%'?PERCENT:DIGITS[ch-'0'];
            for(int y=0;y<5;y++)for(int x=0;x<width;x++)if((rows[y]&(1<<(width-1-x)))!=0){
                float px=left+(index+x)*pitch,py=top+y*pitch;
                c.drawRect(px,py,px+pitch*.82f,py+pitch*.82f,paint);
            }index+=width+1;
        }
    }
}
