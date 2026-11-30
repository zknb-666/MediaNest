package com.juying.medianest.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Rect;
import android.util.AttributeSet;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

/**
 * FrameLayout whose single visual coordinate system is the 1920x1080 design canvas.
 * Children are measured and laid out in design pixels, then uniformly scaled for the screen.
 */
public class DesignCanvasLayout extends FrameLayout {

    public static final int DESIGN_WIDTH = 1920;
    public static final int DESIGN_HEIGHT = 1080;

    private UiScale uiScale = new UiScale(DESIGN_WIDTH, DESIGN_HEIGHT);
    private int topInset;
    private final Matrix touchTransform = new Matrix();
    private final Rect designRect = new Rect();
    private final Rect childRect = new Rect();

    public DesignCanvasLayout(Context context) {
        super(context);
    }

    public DesignCanvasLayout(Context context, AttributeSet attrs) {
        super(context, attrs);
    }

    public void setTopInset(int inset) {
        int safe = Math.max(0, inset);
        if (topInset != safe) {
            topInset = safe;
            if (getWidth() > 0 && getHeight() > 0) {
                uiScale = new UiScale(getWidth(), getHeight(), topInset);
            }
            requestLayout();
            invalidate();
        }
    }

    public UiScale uiScale() {
        return uiScale;
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int width = getDefaultSize(getSuggestedMinimumWidth(), widthMeasureSpec);
        int height = getDefaultSize(getSuggestedMinimumHeight(), heightMeasureSpec);
        setMeasuredDimension(width, height);

        final int count = getChildCount();
        for (int i = 0; i < count; i++) {
            View child = getChildAt(i);
            if (child.getVisibility() == View.GONE) {
                continue;
            }
            ViewGroup.LayoutParams params = child.getLayoutParams();
            int childWidthSpec = measureChildSpec(params.width, DESIGN_WIDTH);
            int childHeightSpec = measureChildSpec(params.height, DESIGN_HEIGHT);
            child.measure(childWidthSpec, childHeightSpec);
        }
    }

    private static int measureChildSpec(int layoutParam, int designSize) {
        if (layoutParam == ViewGroup.LayoutParams.MATCH_PARENT) {
            return View.MeasureSpec.makeMeasureSpec(designSize, View.MeasureSpec.EXACTLY);
        }
        if (layoutParam == ViewGroup.LayoutParams.WRAP_CONTENT) {
            return View.MeasureSpec.makeMeasureSpec(designSize, View.MeasureSpec.AT_MOST);
        }
        return View.MeasureSpec.makeMeasureSpec(layoutParam, View.MeasureSpec.EXACTLY);
    }

    @Override
    protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        final int count = getChildCount();
        for (int i = 0; i < count; i++) {
            View child = getChildAt(i);
            if (child.getVisibility() == View.GONE) {
                continue;
            }
            FrameLayout.LayoutParams params = (FrameLayout.LayoutParams) child.getLayoutParams();
            int gravity = params.gravity;
            if (gravity == FrameLayout.LayoutParams.UNSPECIFIED_GRAVITY) {
                gravity = Gravity.TOP | Gravity.LEFT;
            }

            int containerLeft = params.leftMargin;
            int containerTop = params.topMargin;
            int containerRight = DESIGN_WIDTH - params.rightMargin;
            int containerBottom = DESIGN_HEIGHT - params.bottomMargin;
            designRect.set(containerLeft, containerTop, containerRight, containerBottom);
            Gravity.apply(gravity, child.getMeasuredWidth(), child.getMeasuredHeight(),
                    designRect, childRect);
            child.layout(childRect.left, childRect.top, childRect.right, childRect.bottom);
        }
    }

    @Override
    protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
        super.onSizeChanged(width, height, oldWidth, oldHeight);
        uiScale = new UiScale(width, height, topInset);
    }

    @Override
    protected boolean drawChild(Canvas canvas, View child, long drawingTime) {
        int saveCount = canvas.save();
        canvas.translate(uiScale.offsetX(), uiScale.offsetY());
        canvas.scale(uiScale.scale(), uiScale.scale());
        try {
            return super.drawChild(canvas, child, drawingTime);
        } finally {
            canvas.restoreToCount(saveCount);
        }
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent event) {
        MotionEvent transformed = MotionEvent.obtain(event);
        float inverseScale = 1f / uiScale.scale();
        float[] values = new float[]{
                inverseScale, 0f, -uiScale.offsetX() * inverseScale,
                0f, inverseScale, -uiScale.offsetY() * inverseScale,
                0f, 0f, 1f
        };
        touchTransform.setValues(values);
        transformed.transform(touchTransform);
        try {
            return super.dispatchTouchEvent(transformed);
        } finally {
            transformed.recycle();
        }
    }
}
