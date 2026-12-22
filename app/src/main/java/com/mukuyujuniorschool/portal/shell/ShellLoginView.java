package com.mukuyujuniorschool.portal.shell;

import android.content.Context;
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
    private final TextView noticeLine;
    private final TextView errorLine;
    private LinearLayout card;
    private Button signInButton;
    private boolean submitting;
    private final Runnable reenableSignIn = () -> {
        submitting = false;
        if (signInButton != null) {
            signInButton.setEnabled(true);
            signInButton.setText("Sign in");
        }
    };

    public ShellLoginView(Context context, final Listener listener) {
        super(context);
        setBackgroundColor(0xFF5B1220); // website burgundy panel

        ScrollView scroll = new ScrollView(context);
        scroll.setFillViewport(true);
        LinearLayout column = new LinearLayout(context);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setGravity(Gravity.CENTER);
        // Portal sign-in/offline-access page: px-16 py-40, card
        // max-w-lg centred vertically (never stranded at the top
        // of a tall empty panel).
        column.setPadding(dp(16), dp(40), dp(16), dp(40));

        android.widget.ImageView logo =
                new android.widget.ImageView(context);
        logo.setImageResource(
                com.mukuyujuniorschool.portal.R.drawable.mukuyu_school_brand);
        logo.setContentDescription("MUKUYU JUNIOR SECONDARY SCHOOL");
        logo.setBackground(PortalUi.rounded(BrandTokens.WHITE, 0, 999, context));
        logo.setPadding(dp(2), dp(2), dp(2), dp(2));
        LinearLayout.LayoutParams logoParams = new LinearLayout.LayoutParams(
                dp(80), dp(80));
        logoParams.gravity = Gravity.CENTER_HORIZONTAL;
        column.addView(logo, logoParams);

        TextView title = new TextView(context);
        title.setText("MUKUYU JUNIOR SECONDARY SCHOOL");
        title.setTextColor(BrandTokens.ON_NAVY);
        title.setTextSize(26);
        title.setTypeface(PortalUi.serif(context, 600));
        title.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        titleParams.topMargin = dp(16);
        column.addView(title, titleParams);

        TextView tagline = new TextView(context);
        tagline.setText("Education For Excellence");
        tagline.setTextColor(BrandTokens.BRASS_SOFT);
        tagline.setTextSize(16);
        tagline.setTypeface(PortalUi.sans(context, 600));
        tagline.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams taglineParams =
                new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT);
        taglineParams.topMargin = dp(8);
        column.addView(tagline, taglineParams);

        card = new LinearLayout(context);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(PortalUi.rounded(BrandTokens.CARD,
                BrandTokens.LINE, PortalUi.RADIUS_2XL, context));
        card.setElevation(dp(3));
        int cardPadding = dp(24);
        card.setPadding(cardPadding, cardPadding, cardPadding, cardPadding);
        LinearLayout.LayoutParams cardParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        cardParams.topMargin = dp(24);
        // Width follows the current window (see onSizeChanged):
        // rotation is handled in place, so freezing the width here
        // clipped the card after landscape -> portrait.
        cardParams.width = dp(com.mukuyujuniorschool.portal
                .PortalDesktopPolicy.loginCardWidthDp(Math.round(
                        getResources().getDisplayMetrics().widthPixels
                                / getResources().getDisplayMetrics()
                                        .density)));
        cardParams.gravity = Gravity.CENTER_HORIZONTAL;
        card.setLayoutParams(cardParams);

        card.addView(PortalUi.eyebrow(context,
                "SCHOOL PORTAL · SECURE ACCESS",
                BrandTokens.INFO));
        TextView heading = PortalUi.serifHeading(context, "Sign in", 30);
        PortalUi.topMargin(heading, 8);
        card.addView(heading);

        // Informational banner (e.g. test-accounts-only warning). Kept
        // separate from the error line so a warning is never styled or
        // read as a credential error. Explicit ink/info colours on the
        // card: theme defaults rendered dark-on-dark on some devices.
        noticeLine = new TextView(context);
        noticeLine.setTextColor(BrandTokens.INFO);
        noticeLine.setTextSize(14);
        noticeLine.setTypeface(PortalUi.sans(context, 400));
        noticeLine.setVisibility(GONE);
        LinearLayout.LayoutParams noticeParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        noticeParams.topMargin = dp(8);
        noticeParams.bottomMargin = dp(4);
        noticeLine.setLayoutParams(noticeParams);
        card.addView(noticeLine);

        card.addView(fieldLabel(context, "Email"));
        emailField = new EditText(context);
        emailField.setHint("Email");
        emailField.setContentDescription("Email address");
        emailField.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS);
        PortalUi.styleInput(emailField);
        if (android.os.Build.VERSION.SDK_INT >= 26) emailField.setAutofillHints(android.view.View.AUTOFILL_HINT_USERNAME);
        emailField.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_NEXT);
        card.addView(emailField);

        card.addView(fieldLabel(context, "Password"));
        passwordField = new EditText(context);
        passwordField.setHint("Password");
        passwordField.setContentDescription("Password");
        passwordField.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        PortalUi.styleInput(passwordField);
        if (android.os.Build.VERSION.SDK_INT >= 26) passwordField.setAutofillHints(android.view.View.AUTOFILL_HINT_PASSWORD);
        passwordField.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_DONE);
        card.addView(passwordField);
        final Button show = PortalUi.secondaryButton(context, "Show password");
        show.setOnClickListener(v -> {
            boolean hidden = (passwordField.getInputType()
                    & InputType.TYPE_TEXT_VARIATION_PASSWORD) != 0;
            passwordField.setInputType(InputType.TYPE_CLASS_TEXT
                    | (hidden ? InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
                              : InputType.TYPE_TEXT_VARIATION_PASSWORD));
            passwordField.setSelection(passwordField.getText().length());
            show.setText(hidden ? "Hide password" : "Show password");
        });
        card.addView(show);

        errorLine = new TextView(context);
        errorLine.setTextColor(BrandTokens.BAD);
        errorLine.setTextSize(14);
        errorLine.setTypeface(PortalUi.sans(context, 400));
        PortalUi.topMargin(errorLine, 8);
        errorLine.setVisibility(GONE);
        card.addView(errorLine);

        Button signIn = PortalUi.primaryButton(context, "Sign in");
        signInButton = signIn;
        signIn.setContentDescription("Sign in to Mukuyu Junior School");
        signIn.setOnClickListener(view -> {
            // Guard in the handler itself: IME Done reaches here via
            // performClick(), which ignores the disabled state, so
            // setEnabled(false) alone allowed double submits.
            if (submitting) return;
            String email = emailField.getText().toString().trim();
            String password = passwordField.getText().toString();
            if (!com.mukuyujuniorschool.portal.PortalDesktopPolicy
                    .isPlausibleLoginEmail(email)) {
                showError("Enter a valid school email address.");
                emailField.requestFocus(); return;
            }
            if (password.isEmpty()) {
                showError("Enter your password.");
                passwordField.requestFocus(); return;
            }
            showError("");
            submitting = true;
            signIn.setEnabled(false);
            signIn.setText("Signing in…");
            // Safety net only; showError() re-enables immediately so
            // a failed attempt can be retried without a 15s lockout.
            signIn.removeCallbacks(reenableSignIn);
            signIn.postDelayed(reenableSignIn, 15000);
            if (listener != null) listener.onSignIn(email, password);
        });
        passwordField.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == android.view.inputmethod.EditorInfo.IME_ACTION_DONE) { signIn.performClick(); return true; } return false;
        });
        card.addView(signIn);
        TextView forgot = PortalUi.muted(context,
                "Forgot password? Use “Forgot password” on the online "
                + "school portal, or ask the school office. Parents: "
                + "use “Sign in as PARENTS” on the online portal.");
        PortalUi.topMargin(forgot, 12);
        card.addView(forgot);
        TextView secure = PortalUi.muted(context,
                "Secure access · Offline data stays encrypted on this device "
                + "and syncs automatically when you are back online.");
        PortalUi.topMargin(secure, 8);
        card.addView(secure);
        column.addView(card);
        scroll.addView(column);
        addView(scroll, new LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
    }

    /** Show an informational banner above the fields (not an error). */
    public void showNotice(String message) {
        noticeLine.setText(message);
        noticeLine.setVisibility(
                message == null || message.isEmpty() ? GONE : VISIBLE);
        if (message != null && !message.isEmpty()) {
            noticeLine.setContentDescription(message);
        }
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (card == null || w <= 0 || w == oldw) return;
        float density = getResources().getDisplayMetrics().density;
        int widthDp = density > 0 ? Math.round(w / density) : w;
        LinearLayout.LayoutParams params =
                (LinearLayout.LayoutParams) card.getLayoutParams();
        int target = dp(com.mukuyujuniorschool.portal
                .PortalDesktopPolicy.loginCardWidthDp(widthDp));
        if (params != null && params.width != target) {
            params.width = target;
            card.setLayoutParams(params);
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        if (signInButton != null) {
            signInButton.removeCallbacks(reenableSignIn);
        }
        super.onDetachedFromWindow();
    }

    public void showError(String message) {
        if (message != null && !message.isEmpty() && submitting) {
            // Attempt finished with an error: allow retry now, not
            // after the 15s safety timeout.
            if (signInButton != null) {
                signInButton.removeCallbacks(reenableSignIn);
            }
            reenableSignIn.run();
        }
        errorLine.setText(message);
        errorLine.setVisibility(message == null || message.isEmpty() ? GONE : VISIBLE);
        if (message != null && !message.isEmpty()) {
            errorLine.announceForAccessibility(message);
        }
    }

    public void clearPassword() {
        passwordField.setText("");
    }

    private TextView fieldLabel(Context context, String text) {
        TextView label = new TextView(context);
        label.setText(text);
        label.setTextSize(14);
        label.setTextColor(BrandTokens.INK);
        label.setTypeface(PortalUi.sans(context, 500));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        params.topMargin = dp(12);
        params.bottomMargin = dp(-4);
        label.setLayoutParams(params);
        return label;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
