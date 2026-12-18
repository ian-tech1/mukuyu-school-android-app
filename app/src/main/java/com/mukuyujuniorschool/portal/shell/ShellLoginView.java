package com.mukuyujuniorschool.portal.shell;

import android.content.Context;
import android.graphics.Typeface;
import android.text.InputType;
import android.view.Gravity;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/**
 * Native sign-in surface with the corrected background arrangement
 * (Ian requirement): full-bleed navy background, centred card, no
 * cropping/distortion/overlap on first login, subsequent login or
 * reopening, portrait or landscape. Credential handling is a callback;
 * provisioning (A7) owns authentication. The password field is never
 * logged or persisted by this view.
 */
public final class ShellLoginView extends FrameLayout {
    public interface Listener {
        void onSignIn(String email, String password);
    }

    private final EditText emailField;
    private final EditText passwordField;
    private final TextView errorLine;

    public ShellLoginView(Context context, final Listener listener) {
        super(context);
        setBackgroundColor(BrandTokens.NAVY);

        ScrollView scroll = new ScrollView(context);
        LinearLayout column = new LinearLayout(context);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setGravity(Gravity.CENTER_HORIZONTAL);
        int padding = dp(24);
        column.setPadding(padding, padding, padding, padding);

        TextView title = new TextView(context);
        title.setText("MUKUYU JUNIOR SCHOOL");
        title.setTextColor(BrandTokens.ON_NAVY);
        title.setTextSize(22);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setGravity(Gravity.CENTER);
        column.addView(title);

        TextView tagline = new TextView(context);
        tagline.setText("Learning · Character · Excellence");
        tagline.setTextColor(BrandTokens.BRASS_SOFT);
        tagline.setTextSize(14);
        tagline.setGravity(Gravity.CENTER);
        column.addView(tagline);

        LinearLayout card = new LinearLayout(context);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackgroundColor(BrandTokens.CARD);
        int cardPadding = dp(20);
        card.setPadding(cardPadding, cardPadding, cardPadding, cardPadding);
        LinearLayout.LayoutParams cardParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        cardParams.topMargin = dp(28);
        card.setLayoutParams(cardParams);

        TextView heading = new TextView(context);
        heading.setText("Sign in");
        heading.setTextColor(BrandTokens.INK);
        heading.setTextSize(18);
        heading.setTypeface(Typeface.DEFAULT_BOLD);
        card.addView(heading);

        emailField = new EditText(context);
        emailField.setHint("Email");
        emailField.setContentDescription("Email address");
        emailField.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS);
        emailField.setMinHeight(dp(48));
        card.addView(emailField);

        passwordField = new EditText(context);
        passwordField.setHint("Password");
        passwordField.setContentDescription("Password");
        passwordField.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        passwordField.setMinHeight(dp(48));
        card.addView(passwordField);

        errorLine = new TextView(context);
        errorLine.setTextColor(BrandTokens.BAD);
        errorLine.setTextSize(13);
        errorLine.setVisibility(GONE);
        card.addView(errorLine);

        Button signIn = new Button(context);
        signIn.setText("Sign in");
        signIn.setMinHeight(dp(48));
        signIn.setContentDescription("Sign in to Mukuyu Junior School");
        signIn.setOnClickListener(view -> {
            if (listener != null) {
                listener.onSignIn(emailField.getText().toString().trim(),
                        passwordField.getText().toString());
            }
        });
        card.addView(signIn);
        column.addView(card);
        scroll.addView(column);
        addView(scroll, new LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
    }

    public void showError(String message) {
        errorLine.setText(message);
        errorLine.setVisibility(message == null || message.isEmpty() ? GONE : VISIBLE);
        if (message != null && !message.isEmpty()) {
            errorLine.announceForAccessibility(message);
        }
    }

    public void clearPassword() {
        passwordField.setText("");
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
