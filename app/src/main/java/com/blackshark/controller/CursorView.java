package com.blackshark.controller;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.util.AttributeSet;
import android.view.View;

/**
 * 屏幕上的虚拟鼠标光标。
 */
class CursorView extends View {

    private final Paint outer = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint inner = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float density;
    private int sizePx;

    CursorView(Context context) {
        this(context, null);
    }

    CursorView(Context context, AttributeSet attrs) {
        super(context, attrs);
        density = context.getResources().getDisplayMetrics().density;
        sizePx = (int) (34 * density);

        outer.setStyle(Paint.Style.FILL);
        outer.setColor(Color.WHITE);
        outer.setShadowLayer(5 * density, 0, 2 * density, 0x73000000);
        setLayerType(LAYER_TYPE_SOFTWARE, outer);

        inner.setStyle(Paint.Style.STROKE);
        inner.setStrokeWidth(2 * density);
        inner.setColor(0xFF1A1D23);
    }

    int getSizePx() {
        return sizePx;
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        setMeasuredDimension(sizePx, sizePx);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float cx = getWidth() / 2f;
        float cy = getHeight() / 2f;
        float r = sizePx / 2f - 6 * density;
        canvas.drawCircle(cx, cy, r, outer);
        canvas.drawCircle(cx, cy, r, inner);
        canvas.drawCircle(cx, cy, 2.5f * density, inner);
    }
}
