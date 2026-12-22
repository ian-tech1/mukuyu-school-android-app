package com.mukuyujuniorschool.portal.shell;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.PowerManager;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Spinner;
import android.widget.TextView;
import android.util.Base64;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Portal-parity component kit: mirrors the online portal visual
 * system (spec sections 1-2) so native offline screens appear the
 * same as the online system: Source Sans 3 body / Source Serif 4
 * headings, paper background, unified 16dp shadow cards,
 * 14.4dp control radius (the portal's rounded-md override),
 * 1dp line borders, h44 controls, pill
 * chips, navy primary buttons. Programmatic only, API 23 safe,
 * no new dependencies.
 *
 * <p>Fonts are bundled subset TTFs under assets/fonts (SIL OFL
 * 1.1, licence files alongside; see docs/fonts.md). Loading falls
 * back to the platform sans/serif if an asset is ever missing, so
 * text never disappears.
 */
public final class PortalUi {
    /** Portal rounded-md: the standard card/button/input radius. */
    public static final float RADIUS_MD = 14.4f;
    public static final float RADIUS_LG = 8f;
    public static final float RADIUS_XL = 12f;
    public static final float RADIUS_2XL = 16f;
    public static final float RADIUS_3XL = 24f;
    /** Portal control height (inputClass/btnClass). */
    public static final int CONTROL_HEIGHT_DP = 44;
    /**
     * Unified card treatment (2026-12-22 parity clone): every
     * PortalUi card is 16dp radius (rounded-2xl) with the soft
     * shadow-card elevation, plain and shadow cards alike, so
     * offline screens stop mixing flat 14.4dp boxes with 16dp
     * shadow cards. Only shadowCard adds the tint cycle.
     */
    public static final float CARD_RADIUS_DP = RADIUS_2XL;
    public static final int CARD_ELEVATION_DP = 3;
    /** Portal dialog: max-w-xl card, 16dp screen margin on phone. */
    public static final int DIALOG_MAX_WIDTH_DP = 560;
    public static final int DIALOG_MARGIN_DP = 16;

    /**
     * Dialog width at a screen width: full width minus margins on
     * phone (328dp at 360, 358 at 390, 380 at 412), capped at the
     * portal's max-w-xl on larger screens. Pure for width tests.
     */
    public static int dialogWidthDp(int screenWidthDp) {
        return Math.min(DIALOG_MAX_WIDTH_DP,
                Math.max(0, screenWidthDp - 2 * DIALOG_MARGIN_DP));
    }

    /**
     * Make sure the saved Colour palette is live before building
     * themed views, so screens reached without the shell (fresh
     * process, Updates/Downloads) still retheme. One in-memory
     * SharedPreferences lookup; a no-op once applied.
     */
    static void ensurePalette(Context context) {
        PortalPalette.ensureApplied(context);
    }

    private static final Map<String, Typeface> FONT_CACHE =
            new HashMap<String, Typeface>();
    private static int tintStagger;

    private PortalUi() { }

    // ------------------------------------------------------------------
    // Fonts
    // ------------------------------------------------------------------

    /**
     * Source Sans 3 at weight 400/500/600/700 (the weights the
     * portal loads); other weights snap to the nearest bundled one.
     */
    public static Typeface sans(Context context, int weight) {
        String asset = weight <= 400 ? "fonts/source_sans_3_regular.ttf"
                : weight <= 500 ? "fonts/source_sans_3_medium.ttf"
                : weight <= 600 ? "fonts/source_sans_3_semibold.ttf"
                : "fonts/source_sans_3_bold.ttf";
        return load(context, asset,
                weight >= 600 ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
    }

    /**
     * Source Serif 4 for headings. The portal loads weight 560/700;
     * static instances are bundled at 600/700 (560 is not published
     * as a static instance), so headings use 600.
     */
    public static Typeface serif(Context context, int weight) {
        String asset = weight >= 700 ? "fonts/source_serif_4_bold.ttf"
                : "fonts/source_serif_4_semibold.ttf";
        return load(context, asset, Typeface.create("serif", Typeface.BOLD));
    }

    private static Typeface load(Context context, String asset,
            Typeface fallback) {
        synchronized (FONT_CACHE) {
            Typeface cached = FONT_CACHE.get(asset);
            if (cached != null) return cached;
            Typeface loaded;
            try {
                loaded = loadBundledFont(context.getApplicationContext(), asset);
            } catch (Exception failure) {
                loaded = fallback;
            }
            if (loaded == null) loaded = fallback;
            FONT_CACHE.put(asset, loaded);
            return loaded;
        }
    }

    /**
     * Fonts ship base64-encoded in assets (the repository push
     * path is text-only); decode once into the cache dir and load
     * from file. Falls back to a plain asset if present.
     */
    private static Typeface loadBundledFont(Context context, String asset)
            throws Exception {
        String name = asset.substring(asset.lastIndexOf('/') + 1);
        File dir = new File(context.getCacheDir(), "fonts");
        if (!dir.exists()) dir.mkdirs();
        File file = new File(dir, name);
        if (!file.exists() || file.length() == 0) {
            InputStream in = context.getAssets().open(asset + ".b64");
            try {
                ByteArrayOutputStream encoded = new ByteArrayOutputStream();
                byte[] buffer = new byte[8192];
                int read;
                while ((read = in.read(buffer)) != -1) {
                    encoded.write(buffer, 0, read);
                }
                byte[] decoded = Base64.decode(encoded.toByteArray(),
                        Base64.DEFAULT);
                File tmp = new File(dir, name + ".tmp");
                FileOutputStream out = new FileOutputStream(tmp);
                try {
                    out.write(decoded);
                } finally {
                    out.close();
                }
                if (!tmp.renameTo(file)) {
                    tmp.delete();
                    throw new IllegalStateException("font cache rename failed");
                }
            } finally {
                in.close();
            }
        }
        return Typeface.createFromFile(file);
    }

    public static void applySans(TextView view, int weight) {
        view.setTypeface(sans(view.getContext(), weight));
    }

    // ------------------------------------------------------------------
    // Motion gate
    // ------------------------------------------------------------------

    /**
     * Portal default is animated; the user toggle in Settings, the
     * system animator scale (accessibility) and power-save mode all
     * turn motion off.
     */
    public static boolean motionEnabled(Context context) {
        if (!ShellFlags.fromContext(context).animatedBackground()) {
            return false;
        }
        try {
            float scale = Settings.Global.getFloat(
                    context.getContentResolver(),
                    Settings.Global.ANIMATOR_DURATION_SCALE, 1f);
            if (scale == 0f) return false;
            PowerManager power = (PowerManager) context
                    .getSystemService(Context.POWER_SERVICE);
            if (power != null && power.isPowerSaveMode()) return false;
        } catch (RuntimeException ignored) {
            // Motion stays on; a failed check must not break layout.
        }
        return true;
    }

    // ------------------------------------------------------------------
    // Shapes and cards
    // ------------------------------------------------------------------

    public static int dp(Context context, int value) {
        return Math.round(value * context.getResources()
                .getDisplayMetrics().density);
    }

    public static float dpFloat(Context context, float value) {
        return value * context.getResources().getDisplayMetrics().density;
    }

    /** Rounded fill whose disabled state is 50% (portal disabled:opacity-50). */
    public static android.graphics.drawable.Drawable roundedState(int fill,
            int stroke, float radiusDp, Context context) {
        android.graphics.drawable.StateListDrawable states =
                new android.graphics.drawable.StateListDrawable();
        states.addState(new int[]{-android.R.attr.state_enabled},
                rounded(BrandTokens.withAlpha(fill, 128),
                        stroke == 0 ? 0 : BrandTokens.withAlpha(stroke, 128),
                        radiusDp, context));
        states.addState(new int[]{}, rounded(fill, stroke, radiusDp, context));
        return states;
    }

    /** Input background: line border, info border on focus (portal focus:border-info). */
    public static android.graphics.drawable.Drawable inputBackground(
            Context context) {
        android.graphics.drawable.StateListDrawable states =
                new android.graphics.drawable.StateListDrawable();
        states.addState(new int[]{android.R.attr.state_focused},
                rounded(BrandTokens.CARD, BrandTokens.INFO, RADIUS_MD, context));
        states.addState(new int[]{},
                rounded(BrandTokens.CARD, BrandTokens.LINE, RADIUS_MD, context));
        return states;
    }

    /** 1dp bottom border over a fill (portal table row border-t line). */
    public static android.graphics.drawable.Drawable bottomBorder(int fill,
            int border, Context context) {
        final int strokePx = Math.max(1, dp(context, 1));
        return new android.graphics.drawable.Drawable() {
            private final android.graphics.Paint paint =
                    new android.graphics.Paint();
            @Override public void draw(android.graphics.Canvas canvas) {
                android.graphics.Rect b = getBounds();
                paint.setColor(fill);
                canvas.drawRect(b, paint);
                paint.setColor(border);
                canvas.drawRect(b.left, b.bottom - strokePx, b.right,
                        b.bottom, paint);
            }
            @Override public void setAlpha(int alpha) { paint.setAlpha(alpha); }
            @Override public void setColorFilter(
                    android.graphics.ColorFilter filter) {
                paint.setColorFilter(filter);
            }
            @Override public int getOpacity() {
                return android.graphics.PixelFormat.OPAQUE;
            }
        };
    }

    /**
     * Pad a root view by the system-bar insets (status/navigation/
     * cutout) on top of its existing padding. targetSdk 35 draws
     * edge-to-edge on Android 15+, so without this titles sit under
     * the status-bar clock (Ian's Updates screenshot). API 23 safe:
     * getSystemWindowInset* exists since API 20.
     */
    public static void applySystemBarInsets(final View root) {
        final int left = root.getPaddingLeft();
        final int top = root.getPaddingTop();
        final int right = root.getPaddingRight();
        final int bottom = root.getPaddingBottom();
        root.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
            @Override public android.view.WindowInsets onApplyWindowInsets(
                    View view, android.view.WindowInsets insets) {
                view.setPadding(left + insets.getSystemWindowInsetLeft(),
                        top + insets.getSystemWindowInsetTop(),
                        right + insets.getSystemWindowInsetRight(),
                        bottom + insets.getSystemWindowInsetBottom());
                return insets;
            }
        });
        root.requestApplyInsets();
    }

    /** Restyle an inflated/plain button as portal primary or ghost (h44, radius-md). */
    public static void restyleButton(Button button, boolean primary) {
        Context context = button.getContext();
        button.setAllCaps(false);
        button.setTextSize(14);
        button.setTypeface(sans(context, 600));
        button.setTextColor(primary ? BrandTokens.PAPER : BrandTokens.INK);
        button.setBackground(primary
                ? roundedState(BrandTokens.NAVY, 0, RADIUS_MD, context)
                : roundedState(BrandTokens.CARD, BrandTokens.LINE, RADIUS_MD, context));
        button.setMinHeight(dp(context, CONTROL_HEIGHT_DP));
        button.setPadding(dp(context, 16), dp(context, 8),
                dp(context, 16), dp(context, 8));
        button.setElevation(0);
        button.setStateListAnimator(null);
    }

    /** Restyle an inflated/plain text view with portal type. */
    public static void restyleText(TextView view, float sizeSp, int weight,
            int colour, boolean serif) {
        view.setTextSize(sizeSp);
        view.setTextColor(colour);
        view.setTypeface(serif ? serif(view.getContext(), weight)
                : sans(view.getContext(), weight));
        view.setLineSpacing(0, sizeSp >= 30 ? 1.2f : sizeSp >= 24 ? 1.33f
                : sizeSp >= 20 ? 1.4f : 1.43f);
    }

    public static GradientDrawable rounded(int fill, int stroke,
            float radiusDp, Context context) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setShape(GradientDrawable.RECTANGLE);
        drawable.setColor(fill);
        drawable.setCornerRadius(dpFloat(context, radiusDp));
        if (stroke != 0) drawable.setStroke(dp(context, 1), stroke);
        return drawable;
    }

    /**
     * Portal card: unified 16dp radius, border-line, bg-card,
     * p-16, soft shadow elevation (see {@link #CARD_RADIUS_DP}).
     */
    public static LinearLayout card(Context context) {
        return card(context, CARD_RADIUS_DP, false);
    }

    /**
     * Portal shadow-card (comms/workspace/services cards): the
     * same unified 16dp card plus the 5.4s background tint cycle
     * (#fffefa -> #f1f9ff -> #fff7e9, staggered), when motion is
     * enabled. The animator stops when the card detaches. The
     * tint animator stays opt-in here: running one per card on
     * dense screens would cost the low-end devices this app
     * targets, for no visual difference at rest.
     */
    public static LinearLayout shadowCard(Context context) {
        return card(context, CARD_RADIUS_DP, true);
    }

    /**
     * Unified card builder. {@code radiusDp} is retained for
     * call-site compatibility but no longer varies the card:
     * every card renders at {@link #CARD_RADIUS_DP} with the
     * shadow elevation, whatever radius a legacy caller asked
     * for (14.4dp plain / 12dp list cards were the parity drift).
     * {@code shadow} now only opts into the tint cycle.
     */
    public static LinearLayout card(Context context, float radiusDp,
            boolean shadow) {
        ensurePalette(context);
        LinearLayout card = new LinearLayout(context);
        card.setOrientation(LinearLayout.VERTICAL);
        final GradientDrawable background = rounded(
                shadow ? PortalBackground.cardTintAt(0f,
                        PortalPalette.current()) : BrandTokens.CARD,
                BrandTokens.LINE, CARD_RADIUS_DP, context);
        card.setBackground(background);
        // shadow-card: 0 1px 0 rgba(ink,.04),
        // 0 12px 30px rgba(navy,.06) - approximated by elevation,
        // now on every card so the shadow is uniform too.
        card.setElevation(dp(context, CARD_ELEVATION_DP));
        if (shadow) {
            startTintCycle(card, background);
        }
        int pad = dp(context, 16);
        card.setPadding(pad, pad, pad, pad);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        params.topMargin = dp(context, 16);
        card.setLayoutParams(params);
        return card;
    }

    private static void startTintCycle(final View card,
            final GradientDrawable background) {
        if (!motionEnabled(card.getContext())) return;
        // Portal staggers cards by -1.8s / -3.6s (thirds of 5.4s).
        final float offset = (tintStagger++ % 3) / 3f;
        final ValueAnimator animator = ValueAnimator.ofFloat(0f, 1f);
        animator.setDuration(PortalBackground.TINT_CYCLE_MS);
        animator.setRepeatCount(ValueAnimator.INFINITE);
        animator.setInterpolator(null);
        animator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override public void onAnimationUpdate(ValueAnimator animation) {
                float phase = (Float) animation.getAnimatedValue() + offset;
                background.setColor(PortalBackground.cardTintAt(phase,
                        PortalPalette.current()));
            }
        });
        card.addOnAttachStateChangeListener(
                new View.OnAttachStateChangeListener() {
                    @Override public void onViewAttachedToWindow(View view) {
                        if (!animator.isStarted()) animator.start();
                    }
                    @Override public void onViewDetachedFromWindow(View view) {
                        animator.cancel();
                    }
                });
        if (card.isAttachedToWindow()) animator.start();
    }

    /**
     * Lucide-style stroke icon (portal header/drawer icons are
     * 16dp, 2dp stroke, round caps, navy/paper — never emoji).
     * Names: menu, x, bell, newspaper, palette, sliders, hard-drive.
     */
    public static android.widget.ImageView icon(Context context,
            final String name, final int colour, int sizeDp) {
        android.widget.ImageView view = new android.widget.ImageView(context);
        final float density = context.getResources()
                .getDisplayMetrics().density;
        view.setImageDrawable(new android.graphics.drawable.Drawable() {
            private final android.graphics.Paint paint =
                    new android.graphics.Paint(
                            android.graphics.Paint.ANTI_ALIAS_FLAG);
            @Override public void draw(android.graphics.Canvas canvas) {
                android.graphics.Rect b = getBounds();
                float u = Math.min(b.width(), b.height()) / 24f;
                float ox = b.centerX() - 12f * u;
                float oy = b.centerY() - 12f * u;
                paint.setColor(colour);
                paint.setStyle(android.graphics.Paint.Style.STROKE);
                paint.setStrokeWidth(2f * u);
                paint.setStrokeCap(android.graphics.Paint.Cap.ROUND);
                paint.setStrokeJoin(android.graphics.Paint.Join.ROUND);
                android.graphics.Path path = new android.graphics.Path();
                if ("menu".equals(name)) {
                    line(canvas, ox, oy, u, 4, 6, 20, 6);
                    line(canvas, ox, oy, u, 4, 12, 20, 12);
                    line(canvas, ox, oy, u, 4, 18, 20, 18);
                } else if ("x".equals(name)) {
                    line(canvas, ox, oy, u, 18, 6, 6, 18);
                    line(canvas, ox, oy, u, 6, 6, 18, 18);
                } else if ("bell".equals(name)) {
                    path.moveTo(ox + 6 * u, oy + 8 * u);
                    path.cubicTo(ox + 6 * u, oy + 4.5f * u, ox + 8.7f * u,
                            oy + 3 * u, ox + 12 * u, oy + 3 * u);
                    path.cubicTo(ox + 15.3f * u, oy + 3 * u, ox + 18 * u,
                            oy + 4.5f * u, ox + 18 * u, oy + 8 * u);
                    path.lineTo(ox + 18 * u, oy + 16 * u);
                    path.lineTo(ox + 19.5f * u, oy + 19 * u);
                    path.lineTo(ox + 4.5f * u, oy + 19 * u);
                    path.lineTo(ox + 6 * u, oy + 16 * u);
                    path.close();
                    canvas.drawPath(path, paint);
                    path.reset();
                    path.arcTo(new android.graphics.RectF(ox + 9.5f * u,
                            oy + 18 * u, ox + 14.5f * u, oy + 23 * u),
                            20, 140);
                    canvas.drawPath(path, paint);
                } else if ("newspaper".equals(name)) {
                    canvas.drawRoundRect(new android.graphics.RectF(
                            ox + 3 * u, oy + 5 * u, ox + 17 * u,
                            oy + 19 * u), 2 * u, 2 * u, paint);
                    path.moveTo(ox + 17 * u, oy + 8 * u);
                    path.lineTo(ox + 20 * u, oy + 8 * u);
                    path.lineTo(ox + 20 * u, oy + 17 * u);
                    path.cubicTo(ox + 20 * u, oy + 19 * u, ox + 18.5f * u,
                            oy + 20 * u, ox + 17 * u, oy + 19 * u);
                    canvas.drawPath(path, paint);
                    line(canvas, ox, oy, u, 7, 9, 13, 9);
                    line(canvas, ox, oy, u, 7, 13, 13, 13);
                    line(canvas, ox, oy, u, 7, 17, 11, 17);
                } else if ("palette".equals(name)) {
                    canvas.drawCircle(ox + 12 * u, oy + 12 * u, 9 * u, paint);
                    paint.setStyle(android.graphics.Paint.Style.FILL);
                    float[][] dots = {{8, 10}, {12, 7.5f}, {16, 10},
                            {15.5f, 15}};
                    for (float[] dot : dots) {
                        canvas.drawCircle(ox + dot[0] * u, oy + dot[1] * u,
                                1.1f * u, paint);
                    }
                } else if ("hard-drive".equals(name)) {
                    // Lucide hard-drive: tray outline + indicator dot.
                    path.moveTo(ox + 4 * u, oy + 5 * u);
                    path.lineTo(ox + 20 * u, oy + 5 * u);
                    path.lineTo(ox + 21.5f * u, oy + 14 * u);
                    path.lineTo(ox + 2.5f * u, oy + 14 * u);
                    path.close();
                    canvas.drawPath(path, paint);
                    canvas.drawRoundRect(new android.graphics.RectF(
                            ox + 2.5f * u, oy + 14 * u, ox + 21.5f * u,
                            oy + 19 * u), 1.5f * u, 1.5f * u, paint);
                    paint.setStyle(android.graphics.Paint.Style.FILL);
                    canvas.drawCircle(ox + 17.5f * u, oy + 16.5f * u,
                            1.1f * u, paint);
                } else if ("sliders".equals(name)) {
                    line(canvas, ox, oy, u, 4, 7, 20, 7);
                    line(canvas, ox, oy, u, 4, 12, 20, 12);
                    line(canvas, ox, oy, u, 4, 17, 20, 17);
                    paint.setStyle(android.graphics.Paint.Style.FILL);
                    paint.setColor(BrandTokens.CARD);
                    canvas.drawCircle(ox + 9 * u, oy + 7 * u, 2.2f * u, paint);
                    canvas.drawCircle(ox + 15 * u, oy + 12 * u, 2.2f * u, paint);
                    canvas.drawCircle(ox + 8 * u, oy + 17 * u, 2.2f * u, paint);
                    paint.setStyle(android.graphics.Paint.Style.STROKE);
                    paint.setColor(colour);
                    canvas.drawCircle(ox + 9 * u, oy + 7 * u, 2.2f * u, paint);
                    canvas.drawCircle(ox + 15 * u, oy + 12 * u, 2.2f * u, paint);
                    canvas.drawCircle(ox + 8 * u, oy + 17 * u, 2.2f * u, paint);
                }
            }
            private void line(android.graphics.Canvas canvas, float ox,
                    float oy, float u, float x1, float y1, float x2,
                    float y2) {
                canvas.drawLine(ox + x1 * u, oy + y1 * u, ox + x2 * u,
                        oy + y2 * u, paint);
            }
            @Override public void setAlpha(int alpha) { paint.setAlpha(alpha); }
            @Override public void setColorFilter(
                    android.graphics.ColorFilter filter) {
                paint.setColorFilter(filter);
            }
            @Override public int getOpacity() {
                return android.graphics.PixelFormat.TRANSLUCENT;
            }
        });
        view.setLayoutParams(new LinearLayout.LayoutParams(
                dp(context, sizeDp), dp(context, sizeDp)));
        view.setImportantForAccessibility(
                View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        return view;
    }

    /** 1dp line divider (header/drawer/table borders). */
    public static View divider(Context context, int colour) {
        View view = new View(context);
        view.setBackgroundColor(colour);
        view.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(context, 1)));
        return view;
    }

    // ------------------------------------------------------------------
    // Text
    // ------------------------------------------------------------------

    /** Eyebrow: 12sp bold, uppercase, tracking 0.18em. */
    public static TextView eyebrow(Context context, String text) {
        return eyebrow(context, text, BrandTokens.BRASS);
    }

    public static TextView eyebrow(Context context, String text, int color) {
        ensurePalette(context);
        TextView view = new TextView(context);
        view.setText(text);
        view.setTextColor(color);
        view.setTextSize(12);
        view.setTypeface(sans(context, 700));
        view.setLetterSpacing(0.18f);
        return view;
    }

    /** Serif display heading (portal h1 30 / section h2 24). */
    public static TextView serifHeading(Context context, String text,
            float sizeSp) {
        ensurePalette(context);
        TextView view = new TextView(context);
        view.setText(text);
        view.setTextColor(BrandTokens.NAVY_HEADING);
        view.setTextSize(sizeSp);
        view.setTypeface(serif(context, 600));
        view.setLineSpacing(0, sizeSp >= 30 ? 1.2f
                : sizeSp >= 24 ? 1.33f : 1.4f);
        return view;
    }

    /** Card h2: serif 20 (portal text-xl). */
    public static TextView cardTitle(Context context, String text) {
        return serifHeading(context, text, 20);
    }

    /** Dominant portal body: Source Sans 14, ink. */
    public static TextView body(Context context, String text) {
        ensurePalette(context);
        TextView view = new TextView(context);
        view.setText(text);
        view.setTextColor(BrandTokens.INK);
        view.setTextSize(14);
        view.setTypeface(sans(context, 400));
        view.setLineSpacing(0, 1.43f);
        return view;
    }

    /** Semibold body (portal font-semibold, dominant emphasis). */
    public static TextView bodySemibold(Context context, String text) {
        TextView view = body(context, text);
        view.setTypeface(sans(context, 600));
        return view;
    }

    /** Secondary text: 14, muted forced in-card value. */
    public static TextView muted(Context context, String text) {
        TextView view = body(context, text);
        view.setTextColor(BrandTokens.MUTED_IN_CARD);
        return view;
    }

    /** Filter label: 12 semibold navy (portal filter controls). */
    public static TextView filterLabel(Context context, String text) {
        ensurePalette(context);
        TextView view = new TextView(context);
        view.setText(text);
        view.setTextColor(BrandTokens.NAVY);
        view.setTextSize(12);
        view.setTypeface(sans(context, 600));
        return view;
    }

    // ------------------------------------------------------------------
    // Chips, buttons, inputs
    // ------------------------------------------------------------------

    /** Unread/status pill: rounded-full, px-12 py-4, 12 bold. */
    public static TextView chip(Context context, String text) {
        return chip(context, text, BrandTokens.withAlpha(BrandTokens.BRASS, 26),
                BrandTokens.NAVY);
    }

    public static TextView chipInfo(Context context, String text) {
        return chip(context, text, BrandTokens.withAlpha(BrandTokens.INFO, 26),
                BrandTokens.INFO);
    }

    public static TextView chip(Context context, String text, int fill,
            int textColour) {
        ensurePalette(context);
        TextView view = new TextView(context);
        view.setText(text);
        view.setTextColor(textColour);
        view.setTextSize(14);
        view.setTypeface(sans(context, 700));
        view.setGravity(Gravity.CENTER);
        view.setBackground(rounded(fill, 0, 999, context));
        view.setPadding(dp(context, 12), dp(context, 4),
                dp(context, 12), dp(context, 4));
        view.setMinHeight(dp(context, 28));
        // A long pill wraps inside a cap instead of squeezing the
        // weighted title beside it to nothing at 360dp.
        view.setSingleLine(false);
        view.setMaxWidth(dp(context, 168));
        return view;
    }

    /** Portal btnClass: h44, radius-md, navy, paper semibold 14. */
    public static Button primaryButton(Context context, String label) {
        Button button = baseButton(context, label);
        button.setTextColor(BrandTokens.PAPER);
        button.setBackground(roundedState(BrandTokens.NAVY, 0, RADIUS_MD, context));
        return button;
    }

    /** Portal btnGhost: card bg, line border, ink text. */
    public static Button secondaryButton(Context context, String label) {
        Button button = baseButton(context, label);
        button.setTextColor(BrandTokens.INK);
        button.setBackground(roundedState(BrandTokens.CARD, BrandTokens.LINE,
                RADIUS_MD, context));
        return button;
    }

    /** Portal small button: rounded-lg, px-12 py-8, text-sm semibold. */
    public static Button smallPrimaryButton(Context context, String label) {
        Button button = baseButton(context, label);
        button.setTextColor(BrandTokens.PAPER);
        button.setBackground(rounded(BrandTokens.NAVY, 0, RADIUS_LG, context));
        button.setPadding(dp(context, 12), dp(context, 8),
                dp(context, 12), dp(context, 8));
        button.setMinHeight(dp(context, 36));
        return button;
    }

    public static Button smallGhostButton(Context context, String label) {
        Button button = baseButton(context, label);
        button.setTextColor(BrandTokens.NAVY);
        button.setBackground(rounded(BrandTokens.CARD, BrandTokens.LINE,
                RADIUS_LG, context));
        button.setPadding(dp(context, 12), dp(context, 8),
                dp(context, 12), dp(context, 8));
        button.setMinHeight(dp(context, 36));
        return button;
    }

    /** Download button: h44, white text on emerald/blue/rose-700. */
    public static Button downloadButton(Context context, String label,
            int fill) {
        Button button = baseButton(context, label);
        button.setTextColor(BrandTokens.WHITE);
        button.setBackground(roundedState(fill, 0, RADIUS_MD, context));
        return button;
    }

    private static Button baseButton(Context context, String label) {
        ensurePalette(context);
        Button button = new Button(context);
        button.setText(label);
        button.setAllCaps(false);
        button.setTextSize(14);
        button.setTypeface(sans(context, 600));
        button.setMinHeight(dp(context, CONTROL_HEIGHT_DP));
        // Long labels wrap at 360dp / large font; vertical padding
        // keeps the wrapped lines inside the button background.
        button.setSingleLine(false);
        button.setPadding(dp(context, 16), dp(context, 8),
                dp(context, 16), dp(context, 8));
        button.setContentDescription(label);
        button.setElevation(0);
        button.setStateListAnimator(null);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        params.topMargin = dp(context, 10);
        button.setLayoutParams(params);
        return button;
    }

    /** Portal inputClass: h44, radius-md, line border, card, px-12. */
    public static void styleInput(EditText field) {
        Context context = field.getContext();
        ensurePalette(context);
        field.setBackground(inputBackground(context));
        field.setTextColor(BrandTokens.INK);
        field.setHintTextColor(BrandTokens.PLACEHOLDER);
        field.setTextSize(14);
        field.setTypeface(sans(context, 400));
        field.setPadding(dp(context, 12), dp(context, 8),
                dp(context, 12), dp(context, 8));
        field.setMinHeight(dp(context, CONTROL_HEIGHT_DP));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        params.topMargin = dp(context, 10);
        field.setLayoutParams(params);
    }

    /** Portal select: same box as inputClass. */
    public static void styleSpinner(Spinner spinner) {
        Context context = spinner.getContext();
        ensurePalette(context);
        spinner.setMinimumHeight(dp(context, CONTROL_HEIGHT_DP));
        // Keep a visible chevron: replacing the platform background
        // otherwise makes the select look like a plain text box.
        android.graphics.drawable.LayerDrawable layers =
                new android.graphics.drawable.LayerDrawable(
                        new android.graphics.drawable.Drawable[]{
                                rounded(BrandTokens.CARD, BrandTokens.LINE,
                                        RADIUS_MD, context),
                                new ChevronDrawable(context)});
        spinner.setBackground(layers);
        spinner.setPadding(dp(context, 12), 0, dp(context, 36), 0);
    }

    /** Down chevron drawn at the right edge of a select box. */
    private static final class ChevronDrawable
            extends android.graphics.drawable.Drawable {
        private final android.graphics.Paint paint =
                new android.graphics.Paint(
                        android.graphics.Paint.ANTI_ALIAS_FLAG);
        private final float density;

        ChevronDrawable(Context context) {
            density = context.getResources().getDisplayMetrics().density;
            paint.setColor(BrandTokens.MUTED);
            paint.setStyle(android.graphics.Paint.Style.STROKE);
            paint.setStrokeWidth(2f * density);
            paint.setStrokeCap(android.graphics.Paint.Cap.ROUND);
        }

        @Override public void draw(android.graphics.Canvas canvas) {
            android.graphics.Rect bounds = getBounds();
            float cx = bounds.right - 20f * density;
            float cy = bounds.centerY();
            float half = 5f * density;
            canvas.drawLine(cx - half, cy - half / 2, cx, cy + half / 2,
                    paint);
            canvas.drawLine(cx, cy + half / 2, cx + half, cy - half / 2,
                    paint);
        }

        @Override public void setAlpha(int alpha) {
            paint.setAlpha(alpha);
        }

        @Override public void setColorFilter(
                android.graphics.ColorFilter colorFilter) {
            paint.setColorFilter(colorFilter);
        }

        @Override public int getOpacity() {
            return android.graphics.PixelFormat.TRANSLUCENT;
        }
    }

    /**
     * Spinner adapter in Source Sans (platform item layouts would
     * otherwise render Roboto and break the portal look).
     */
    public static <T> ArrayAdapter<T> spinnerAdapter(final Context context,
            List<T> items) {
        return new ArrayAdapter<T>(context,
                android.R.layout.simple_spinner_item, items) {
            @Override public View getView(int position, View convertView,
                    ViewGroup parent) {
                TextView view = (TextView) super.getView(
                        position, convertView, parent);
                styleSpinnerText(view, false);
                return view;
            }
            @Override public View getDropDownView(int position,
                    View convertView, ViewGroup parent) {
                TextView view = (TextView) super.getDropDownView(
                        position, convertView, parent);
                styleSpinnerText(view, true);
                return view;
            }
            private void styleSpinnerText(TextView view, boolean dropdown) {
                view.setTypeface(sans(context, 400));
                view.setTextSize(14);
                view.setTextColor(BrandTokens.INK);
                view.setMinHeight(dp(context, dropdown ? 48 : 44));
                view.setGravity(Gravity.CENTER_VERTICAL);
                view.setPadding(dp(context, dropdown ? 16 : 0), 0,
                        dp(context, 8), 0);
                // Selected value ellipsizes in the closed box (the
                // full text is in the dropdown, where it wraps).
                view.setSingleLine(!dropdown);
                view.setEllipsize(dropdown ? null
                        : android.text.TextUtils.TruncateAt.END);
                if (dropdown) view.setBackgroundColor(BrandTokens.CARD);
            }
        };
    }

    /** Progress bar: h8 rounded-full, line track, info fill. */
    public static LinearLayout progressBar(Context context, float fraction) {
        LinearLayout track = new LinearLayout(context);
        track.setOrientation(LinearLayout.HORIZONTAL);
        track.setBackground(rounded(BrandTokens.LINE, 0, 999, context));
        View fill = new View(context);
        fill.setBackground(rounded(BrandTokens.INFO, 0, 999, context));
        float clamped = Math.max(0f, Math.min(1f, fraction));
        track.addView(fill, new LinearLayout.LayoutParams(0,
                dp(context, 8), clamped));
        track.addView(new View(context), new LinearLayout.LayoutParams(0,
                dp(context, 8), 1f - clamped));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        params.topMargin = dp(context, 6);
        track.setLayoutParams(params);
        track.setContentDescription(Math.round(clamped * 100) + " percent");
        return track;
    }

    // ------------------------------------------------------------------
    // Portal dialogs
    // ------------------------------------------------------------------

    /**
     * Portal dialog content column (p-16; the rounded-2xl card
     * surface and line border come from the dialog window in
     * {@link #stylePortalDialog}, so the button bar sits inside
     * the same card): serif 20 heading in the palette heading
     * colour,
     * muted 14 message, then the caller's content. Title/message
     * may be null. Use with {@link #portalDialog} +
     * {@link #showPortalDialog} so every native AlertDialog gets
     * the same chrome instead of the platform grey box.
     */
    public static LinearLayout portalDialogContent(Context context,
            String title, String message, View content) {
        ensurePalette(context);
        LinearLayout column = new LinearLayout(context);
        column.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(context, 16);
        column.setPadding(pad, pad, pad, pad);
        if (title != null && !title.isEmpty()) {
            TextView heading = cardTitle(context, title);
            heading.setContentDescription(title);
            column.addView(heading);
        }
        if (message != null && !message.isEmpty()) {
            TextView body = muted(context, message);
            topMargin(body, 8);
            column.addView(body);
        }
        if (content != null) {
            topMargin(content, 12);
            column.addView(content);
        }
        return column;
    }

    /**
     * AlertDialog.Builder pre-loaded with portal dialog chrome
     * content. Add positive/negative/neutral buttons as usual,
     * then show via {@link #showPortalDialog} (which styles the
     * window and buttons and caps the width) — never show() the
     * builder directly or the platform chrome returns.
     */
    public static android.app.AlertDialog.Builder portalDialog(
            Context context, String title, String message,
            View content) {
        return new android.app.AlertDialog.Builder(context)
                .setView(portalDialogContent(context, title, message,
                        content));
    }

    /** Create, show and portal-style a dialog from portalDialog(). */
    public static android.app.AlertDialog showPortalDialog(
            android.app.AlertDialog.Builder builder) {
        android.app.AlertDialog dialog = builder.create();
        dialog.show();
        stylePortalDialog(dialog);
        return dialog;
    }

    /**
     * Portal chrome for an already-shown AlertDialog: rounded-2xl
     * card window with line border, dimmed scrim, width
     * capped at {@link #dialogWidthDp}, and info-coloured
     * semibold Source Sans buttons with 48dp touch height.
     * Safe to call on dialogs built elsewhere (legacy callers).
     */
    public static void stylePortalDialog(
            android.app.AlertDialog dialog) {
        if (dialog == null) return;
        Context context = dialog.getContext();
        ensurePalette(context);
        android.view.Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(rounded(BrandTokens.CARD,
                    BrandTokens.LINE, RADIUS_2XL, context));
            window.setDimAmount(0.5f);
            int screenDp = Math.round(context.getResources()
                    .getDisplayMetrics().widthPixels
                    / context.getResources().getDisplayMetrics().density);
            window.setLayout(dp(context, dialogWidthDp(screenDp)),
                    android.view.ViewGroup.LayoutParams.WRAP_CONTENT);
        }
        stylePortalDialogButtons(dialog);
    }

    /** Portal-coloured AlertDialog buttons (info, semibold). */
    public static void stylePortalDialogButtons(
            android.app.AlertDialog dialog) {
        if (dialog == null) return;
        int[] ids = {android.app.AlertDialog.BUTTON_POSITIVE,
                android.app.AlertDialog.BUTTON_NEGATIVE,
                android.app.AlertDialog.BUTTON_NEUTRAL};
        for (int id : ids) {
            Button button = dialog.getButton(id);
            if (button != null) {
                button.setTextColor(BrandTokens.INFO);
                button.setTypeface(sans(button.getContext(), 600));
                button.setTextSize(14);
                button.setAllCaps(false);
                button.setMinHeight(dp(button.getContext(), 48));
            }
        }
    }

    // ------------------------------------------------------------------
    // Layout helpers
    // ------------------------------------------------------------------

    /** Horizontal row with weighted first child (title + chip). */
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
        ViewGroup.LayoutParams existing = view.getLayoutParams();
        LinearLayout.LayoutParams params;
        if (existing instanceof LinearLayout.LayoutParams) {
            params = (LinearLayout.LayoutParams) existing;
        } else if (existing != null) {
            // Preserve an explicit width/height (e.g. the capped
            // dialog scroll area) instead of forcing wrap-content.
            params = new LinearLayout.LayoutParams(
                    existing.width, existing.height);
        } else {
            params = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT);
        }
        params.topMargin = dp(view.getContext(), marginDp);
        view.setLayoutParams(params);
    }
}
