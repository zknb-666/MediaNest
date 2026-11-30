package com.juying.medianest.ui;

import android.app.Dialog;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.FrameLayout;

/**
 * Immutable mapping between the physical screen and the 1920x1080 design canvas.
 * The canvas is uniformly scaled and centered; it is never stretched per axis.
 */
public final class UiScale {

    public static final int DESIGN_WIDTH = 1920;
    public static final int DESIGN_HEIGHT = 1080;

    /**
     * Context for system dialogs.  A density of 2 maps one dp/sp unit to two
     * 1920x1080 design pixels, matching the application canvas on every screen.
     */
    public static Context dialogContext(Context context) {
        return new DialogContext(context);
    }

    private static final class DialogContext extends ContextWrapper {
        private Resources dialogResources;

        DialogContext(Context base) {
            super(base);
        }

        @Override
        public Resources getResources() {
            if (dialogResources == null) {
                Resources baseResources = getBaseContext().getResources();
                Configuration config = new Configuration(baseResources.getConfiguration());

                DisplayMetrics metrics = new DisplayMetrics();
                metrics.setTo(baseResources.getDisplayMetrics());
                metrics.density = 2f;
                metrics.scaledDensity = 2f;
                metrics.densityDpi = DisplayMetrics.DENSITY_XHIGH;

                dialogResources = new Resources(getBaseContext().getAssets(), metrics, config);
                dialogResources.getDisplayMetrics().density = 2f;
                dialogResources.getDisplayMetrics().scaledDensity = 2f;
                dialogResources.getDisplayMetrics().densityDpi = DisplayMetrics.DENSITY_XHIGH;
            }
            return dialogResources;
        }

        @Override
        public Object getSystemService(String name) {
            Object service = super.getSystemService(name);
            if (Context.LAYOUT_INFLATER_SERVICE.equals(name) && service instanceof LayoutInflater) {
                return ((LayoutInflater) service).cloneInContext(this);
            }
            return service;
        }
    }

    /** Convert a legacy dp design value to the 1920x1080 design-pixel canvas. */
    public static int fromDp(float dp) {
        return Math.round(dp * 2f);
    }

    /** Convert a legacy sp design value to the 1920x1080 design-pixel canvas. */
    public static int fromSp(float sp) {
        return Math.round(sp * 2f);
    }

    private final float scale;
    private final int offsetX;
    private final int offsetY;

    public UiScale(int screenWidth, int screenHeight) {
        this(screenWidth, screenHeight, 0);
    }

    public UiScale(int screenWidth, int screenHeight, int topInset) {
        int safeWidth = Math.max(1, screenWidth);
        int safeHeight = Math.max(1, screenHeight);
        int safeInset = Math.max(0, topInset);
        int availableHeight = Math.max(1, safeHeight - safeInset);
        float widthScale = safeWidth / (float) DESIGN_WIDTH;
        float heightScale = availableHeight / (float) DESIGN_HEIGHT;
        scale = Math.max(0.0001f, Math.min(widthScale, heightScale));
        offsetX = Math.round((safeWidth - DESIGN_WIDTH * scale) / 2f);
        offsetY = safeInset + Math.round((availableHeight - DESIGN_HEIGHT * scale) / 2f);
    }

    public float scale() {
        return scale;
    }

    public int offsetX() {
        return offsetX;
    }

    public int offsetY() {
        return offsetY;
    }

    public int designWidth() {
        return DESIGN_WIDTH;
    }

    public int designHeight() {
        return DESIGN_HEIGHT;
    }

    public float toDesignX(float screenX) {
        return (screenX - offsetX) / scale;
    }

    public float toDesignY(float screenY) {
        return (screenY - offsetY) / scale;
    }

    public int toScreenX(float designX) {
        return Math.round(offsetX + designX * scale);
    }

    public int toScreenY(float designY) {
        return Math.round(offsetY + designY * scale);
    }

    /** Wrap a child in a design-coordinate canvas while retaining its layout parameters. */
    public static View wrap(Context context, View child) {
        DesignCanvasLayout canvas = new DesignCanvasLayout(context);
        FrameLayout.LayoutParams childParams = convertLayoutParams(child.getLayoutParams());
        if (childParams == null) {
            childParams = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT);
        }
        canvas.addView(child, childParams);
        return canvas;
    }

    /** Convert common layout parameters to FrameLayout parameters without losing margins or gravity. */
    static FrameLayout.LayoutParams convertLayoutParams(ViewGroup.LayoutParams source) {
        if (source == null) {
            return null;
        }
        FrameLayout.LayoutParams converted = new FrameLayout.LayoutParams(source.width, source.height);
        if (source instanceof FrameLayout.LayoutParams) {
            converted.gravity = ((FrameLayout.LayoutParams) source).gravity;
        }
        if (source instanceof ViewGroup.MarginLayoutParams) {
            ViewGroup.MarginLayoutParams margins = (ViewGroup.MarginLayoutParams) source;
            converted.leftMargin = margins.leftMargin;
            converted.topMargin = margins.topMargin;
            converted.rightMargin = margins.rightMargin;
            converted.bottomMargin = margins.bottomMargin;
        }
        return converted;
    }

    /**
     * Make a dialog full-screen and place its original content inside a design canvas.
     * Calling this more than once is safe.
     */
    public static void wrapDialog(Dialog dialog) {
        if (dialog == null) {
            return;
        }
        Window window = dialog.getWindow();
        if (window == null) {
            return;
        }
        window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT);
        Drawable background = window.getDecorView().getBackground();
        boolean translucentScrim = background instanceof ColorDrawable
                && ((ColorDrawable) background).getAlpha() > Color.TRANSPARENT
                && ((ColorDrawable) background).getAlpha() < 255;
        if (!translucentScrim) {
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        }

        View decor = window.getDecorView();
        if (decor == null) {
            return;
        }
        View content = decor.findViewById(android.R.id.content);
        if (!(content instanceof ViewGroup)) {
            return;
        }
        ViewGroup container = (ViewGroup) content;
        if (container.getChildCount() == 0) {
            return;
        }
        View child = container.getChildAt(0);
        if (child instanceof DesignCanvasLayout) {
            return;
        }

        FrameLayout.LayoutParams childParams = convertLayoutParams(child.getLayoutParams());
        if (childParams == null) {
            childParams = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT);
        }
        if (childParams.gravity == FrameLayout.LayoutParams.UNSPECIFIED_GRAVITY
                || childParams.gravity == Gravity.NO_GRAVITY) {
            childParams.gravity = Gravity.CENTER;
        }

        container.removeViewAt(0);
        DesignCanvasLayout canvas = new DesignCanvasLayout(child.getContext());
        canvas.addView(child, childParams);
        container.addView(canvas, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
    }
}
