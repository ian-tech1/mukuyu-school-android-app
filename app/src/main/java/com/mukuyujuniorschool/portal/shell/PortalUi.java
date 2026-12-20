package com.mukuyujuniorschool.portal.shell;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Portal-parity component kit: mirrors the online portal visual
 * system (cream paper background, white rounded cards, navy serif
 * headings, brass eyebrow labels, pill chips and navy pill buttons)
 * so native offline screens appear the same as the online system.
 * Programmatic only, API 23 safe, no new dependencies.
 */
public final class PortalUi {
    private PortalUi() { }

    public static int dp(Context context, int value) {
        return Math.round(value * context.getResources()
                .getDisplayMetrics().density);
    }

    public static GradientDrawable rounded(int fill, int stroke, float radiusDp,
            Context context) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setShape(GradientDrawable.RECTANGLE);
        drawable.setColor(fill);
        drawable.setCornerRadius(dp(context, Math.round(radiusDp)));
        if (stroke != 0) drawable.setStroke(dp(context, 1), stroke);
        return drawable;
    }

    /** White portal card: rounded, hairline border, soft elevation. */
    public static LinearLayout card(Context context) {
        LinearLayout card = new LinearLayout(context);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(rounded(BrandTokens.CARD, BrandTokens.LINE, 16, context));
        card.setElevation(dp(context, 2));
        int pad = dp(context, 16);
        card.setPadding(pad, pad, pad, pad);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        params.topMargin = dp(context, 12);
        card.setLayoutParams(params);
        return card;
    }

    /** Brass letter-spaced eyebrow, e.g. "SCHOOL OVERVIEW". */
    public static TextView eyebrow(Context context, String text) {
        return eyebrow(context, text, BrandTokens.BRASS);
    }

    public static TextView eyebrow(Context context, String text, int color) {
        TextView view = new TextView(context);
        view.setText(text);
        view.setTextColor(color);
        view.setTextSize(12);
        view.setTypeface(Typeface.DEFAULT_BOLD);
        view.setLetterSpacing(0.18f);
        return view;
    }

    /** Navy serif display heading, as the portal greeting/titles. */
    public static TextView serifHeading(Context context, String text, float sizeSp) {
        TextView view = new TextView(context);
        view.setText(text);
        view.setTextColor(BrandTokens.NAVY);
        view.setTextSize(sizeSp);
        view.setTypeface(Typeface.create("serif", Typeface.NORMAL));
        view.setLineSpacing(0, 1.08f);
        return view;
    }

    public static TextView cardTitle(Context context, String text) {
        return serifHeading(context, text, 22);
    }

    public static TextView body(Context context, String text) {
        TextView view = new TextView(context);
        view.setText(text);
        view.setTextColor(BrandTokens.INK);
        view.setTextSize(15);
        view.setLineSpacing(0, 1.25f);
        return view;
    }

    public static TextView muted(Context context, String text) {
        TextView view = body(context, text);
        view.setTextColor(BrandTokens.MUTED);
        view.setTextSize(14);
        return view;
    }

    /** Pill chip, e.g. "0 unread" on the portal cards. */
    public static TextView chip(Context context, String text) {
        TextView view = new TextView(context);
        view.setText(text);
        view.setTextColor(BrandTokens.NAVY);
        view.setTextSize(13);
        view.setTypeface(Typeface.DEFAULT_BOLD);
        view.setGravity(Gravity.CENTER);
        view.setBackground(rounded(0xFFE8E4D8, 0, 999, context));
        int padH = dp(context, 14);
        view.setPadding(padH, dp(context, 7), padH, dp(context, 7));
        return view;
    }

    /** Navy pill primary button, portal style. */
    public static Button primaryButton(Context context, String label) {
        Button button = baseButton(context, label);
        button.setTextColor(BrandTokens.ON_NAVY);
        button.setBackground(rounded(BrandTokens.NAVY, 0, 14, context));
        return button;
    }

    /** White pill secondary button with navy text and hairline border. */
    public static Button secondaryButton(Context context, String label) {
        Button button = baseButton(context, label);
        button.setTextColor(BrandTokens.NAVY);
        button.setBackground(rounded(BrandTokens.CARD, BrandTokens.LINE, 14, context));
        return button;
    }

    private static Button baseButton(Context context, String label) {
        Button button = new Button(context);
        button.setText(label);
        button.setAllCaps(false);
        button.setTextSize(15);
        button.setTypeface(Typeface.DEFAULT_BOLD);
        button.setMinHeight(dp(context, 48));
        button.setContentDescription(label);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        params.topMargin = dp(context, 10);
        button.setLayoutParams(params);
        return button;
    }

    /** Portal text input: white, rounded, hairline border. */
    public static void styleInput(EditText field) {
        Context context = field.getContext();
        field.setBackground(rounded(BrandTokens.CARD, BrandTokens.LINE, 14, context));
        field.setTextColor(BrandTokens.INK);
        field.setHintTextColor(BrandTokens.MUTED);
        field.setTextSize(15);
        int pad = dp(context, 14);
        field.setPadding(pad, dp(context, 12), pad, dp(context, 12));
        field.setMinHeight(dp(context, 48));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        params.topMargin = dp(context, 10);
        field.setLayoutParams(params);
    }

    /** Horizontal row with weighted first child (title + chip layouts). */
    public static LinearLayout row(Context context) {
        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        return row;
    }

    public static LinearLayout.LayoutParams weighted() {
        return new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
    }

    public static void topMargin(View view, int marginDp) {
        android.view.ViewGroup.LayoutParams existing = view.getLayoutParams();
        LinearLayout.LayoutParams params;
        if (existing instanceof LinearLayout.LayoutParams) {
            params = (LinearLayout.LayoutParams) existing;
        } else {
            params = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT);
        }
        params.topMargin = dp(view.getContext(), marginDp);
        view.setLayoutParams(params);
    }
}
