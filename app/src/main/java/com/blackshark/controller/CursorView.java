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

        // iPadOS 风格指针：半透明灰色圆点 + 细白描边，任何背景上都清晰可见
        outer.setStyle(Paint.Style.FILL);
        outer.setColor(0xB38E8E93);
        outer.setShadowLayer(4 * density, 0, 1 * density, 0x40000000);
        setLayerType(LAYER_TYPE_SOFTWARE, outer);

        inner.setStyle(Paint.Style.STROKE);
        inner.setStrokeWidth(1.5f * density);
        inner.setColor(0xE6FFFFFF);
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
    }
}
