package com.vbm.logger.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.util.AttributeSet;
import android.view.View;

import androidx.annotation.Nullable;

/**
 * Leading space of a JSON tree row. Draws one vertical guide per ancestor level, lined up under
 * that ancestor's chevron, so rows read as connected branches like in a code editor.
 */
public class IndentGuideView extends View {

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private int levels;
    private int startPx;
    private int indentPx;
    private int guideOffsetPx;

    public IndentGuideView(Context context) {
        this(context, null);
    }

    public IndentGuideView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        paint.setStrokeWidth(Math.max(1f, getResources().getDisplayMetrics().density));
    }

    /**
     * @param levels        how many ancestor guides to draw
     * @param startPx       space before the first level
     * @param indentPx      width of one level
     * @param guideOffsetPx x of a guide within its level (the chevron's centre)
     */
    void setup(int levels, int startPx, int indentPx, int guideOffsetPx, int color) {
        boolean resize = this.levels != levels || this.startPx != startPx || this.indentPx != indentPx;
        this.levels = levels;
        this.startPx = startPx;
        this.indentPx = indentPx;
        this.guideOffsetPx = guideOffsetPx;
        paint.setColor(color);
        if (resize) {
            requestLayout();
        }
        invalidate();
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        setMeasuredDimension(startPx + levels * indentPx, getDefaultSize(0, heightMeasureSpec));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float height = getHeight();
        boolean rtl = getLayoutDirection() == LAYOUT_DIRECTION_RTL;
        for (int i = 0; i < levels; i++) {
            float x = startPx + i * indentPx + guideOffsetPx;
            if (rtl) {
                x = getWidth() - x;
            }
            canvas.drawLine(x, 0, x, height, paint);
        }
    }
}
