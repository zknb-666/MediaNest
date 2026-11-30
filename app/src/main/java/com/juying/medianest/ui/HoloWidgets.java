package com.juying.medianest.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.DialogInterface;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.ImageButton;
import android.widget.TextView;

import com.juying.medianest.app.R;

import java.util.WeakHashMap;

public final class HoloWidgets {
    private static final WeakHashMap<AlertDialog, View> TRIGGERS = new WeakHashMap<AlertDialog, View>();

    private HoloWidgets() {
    }

    public static TextView text(Context context, int textRes) {
        TextView view = (TextView) LayoutInflater.from(context).inflate(R.layout.holo_button, null, false);
        view.setText(textRes);
        return view;
    }

    public static TextView button(Context context, int textRes, View.OnClickListener click) {
        TextView view = text(context, textRes);
        makeFocusable(view);
        view.setOnClickListener(click);
        return view;
    }

    public static ImageButton iconButton(Context context, int iconRes, int descriptionRes,
                                         View.OnClickListener click) {
        ImageButton view = (ImageButton) LayoutInflater.from(context)
                .inflate(R.layout.holo_image_button, null, false);
        view.setImageResource(iconRes);
        view.setContentDescription(context.getString(descriptionRes));
        makeFocusable(view);
        view.setOnClickListener(click);
        return view;
    }

    public static TextView badge(Context context, CharSequence value) {
        TextView badge = new TextView(context);
        badge.setText(value);
        badge.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, 26);
        badge.setTextColor(color(context, R.attr.holoText));
        badge.setPadding(20, 8, 20, 8);
        setBackground(badge, R.attr.holoButtonBackground);
        badge.setFocusable(false);
        return badge;
    }

    public static int color(Context context, int attribute) {
        android.util.TypedValue value = new android.util.TypedValue();
        if (context.getTheme().resolveAttribute(attribute, value, true)) {
            return value.data;
        }
        return context.getResources().getColor(R.color.holo_text);
    }

    public static void setBackground(View view, int attribute) {
        android.util.TypedValue value = new android.util.TypedValue();
        if (view.getContext().getTheme().resolveAttribute(attribute, value, true)
                && value.resourceId != 0) {
            view.setBackgroundResource(value.resourceId);
        }
    }

    public static View state(Context context, int iconRes, int textRes) {
        View view = LayoutInflater.from(context).inflate(R.layout.holo_state, null, false);
        ((android.widget.ImageView) view.findViewById(R.id.state_icon)).setImageResource(iconRes);
        ((TextView) view.findViewById(R.id.state_text)).setText(textRes);
        return view;
    }

    public static void makeFocusable(View view) {
        if (view == null) {
            return;
        }
        view.setFocusable(true);
        view.setFocusableInTouchMode(true);
        view.setClickable(true);
    }

    /** Let row children draw with the focused row's enabled/selected state. */
    public static void inheritParentState(View... views) {
        for (View view : views) {
            if (view != null) {
                view.setDuplicateParentStateEnabled(true);
            }
        }
    }

    static Activity findActivity(Context context) {
        while (context != null) {
            if (context instanceof Activity) {
                return (Activity) context;
            }
            if (!(context instanceof ContextWrapper)) {
                return null;
            }
            context = ((ContextWrapper) context).getBaseContext();
        }
        return null;
    }

    public static AlertDialog dialog(Context context, int titleRes, CharSequence message,
                                     int positiveRes, final Runnable positive,
                                     int negativeRes, final Runnable negative) {
        Context dialogContext = UiScale.dialogContext(context);
        AlertDialog.Builder builder = new AlertDialog.Builder(dialogContext)
                .setTitle(titleRes)
                .setMessage(message)
                .setView(LayoutInflater.from(dialogContext)
                        .inflate(R.layout.holo_dialog_actions, null, false));
        final AlertDialog dialog = builder.create();
        dialog.setCanceledOnTouchOutside(false);
        Activity activity = findActivity(context);
        final View trigger = activity == null ? null : activity.getCurrentFocus();
        TRIGGERS.put(dialog, trigger);
        dialog.setOnShowListener(new DialogInterface.OnShowListener() {
            @Override
            public void onShow(DialogInterface shown) {
                UiScale.wrapDialog(dialog);
                TextView positiveButton = (TextView) dialog.findViewById(R.id.dialog_action_positive);
                TextView negativeButton = (TextView) dialog.findViewById(R.id.dialog_action_negative);
                makeFocusable(positiveButton);
                makeFocusable(negativeButton);
                positiveButton.setText(positiveRes);
                bindDialogAction(positiveButton, positive, dialog);
                if (negativeRes != 0) {
                    negativeButton.setText(negativeRes);
                    negativeButton.setVisibility(View.VISIBLE);
                    bindDialogAction(negativeButton, negative, dialog);
                }
                positiveButton.requestFocus();
            }
        });
        dialog.setOnDismissListener(new DialogInterface.OnDismissListener() {
            @Override
            public void onDismiss(DialogInterface shown) {
                final View restore = TRIGGERS.remove(dialog);
                if (restore != null) {
                    restore.post(new Runnable() {
                        @Override
                        public void run() {
                            if (restore.getWindowToken() != null && restore.isFocusable()) {
                                restore.requestFocus();
                            }
                        }
                    });
                }
            }
        });
        dialog.show();
        return dialog;
    }

    private static void bindDialogAction(View view, final Runnable action, final AlertDialog dialog) {
        view.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View clicked) {
                if (action != null) {
                    action.run();
                }
                dialog.dismiss();
            }
        });
    }
}
