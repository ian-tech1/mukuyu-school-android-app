package com.mukuyujuniorschool.portal.shell;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.os.Handler;
import android.os.Looper;
import android.view.View;

/**
 * Approximation of the portal's animated backdrop (spec section 1):
 * a cosmic base with faint coloured beams and star dots, seen
 * through a warm paper overlay at roughly 88% opacity, so content
 * reads as paper with faint colour behind it. Beam colours rotate
 * per section like the portal's auto-sections scenes.
 *
 * <p>Performance (API 23, low-end devices): this is a single
 * sibling view behind the content, ticked at 10fps only while
 * attached, visible and motion is enabled; it never invalidates
 * the content above it. When motion is off it draws one static
 * frame. The shell stops it in onPause and the Settings
 * "Background motion" toggle (plus the system animator scale and
 * power-save mode, see {@link PortalUi#motionEnabled}) disables it.
 */
public final class PortalBackground extends View {
    /** Portal scene rotation period. */
    static final long SCENE_MS = 30000L;
    /** Shadow-card tint cycle period (spec: 5.4s ease-in-out). */
    static final long TINT_CYCLE_MS = 5400L;
    private static final long TICK_MS = 100L;

    /** Shadow-card tint stops: #fffefa -> #f1f9ff -> #fff7e9. */
    static final int[] CARD_TINTS = {0xFFFFFEFA, 0xFFF1F9FF, 0xFFFFF7E9};

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Handler handler = new Handler(Looper.getMainLooper());
    private int[] beams = paletteFor("home");
    private boolean motion;
    private boolean running;
    private long startedAtMs;
    private float phase;

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (!running) return;
            phase = ((System.currentTimeMillis() - startedAtMs) % SCENE_MS)
                    / (float) SCENE_MS;
            invalidate();
            handler.postDelayed(this, TICK_MS);
        }
    };

    public PortalBackground(Context context) {
        super(context);
        setClickable(false);
        setFocusable(false);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    /** Beam colours per portal section (home = spec example). */
    public static int[] paletteFor(String routeKey) {
        if (routeKey == null) routeKey = "home";
        switch (routeKey) {
            case "learners":
                return new int[]{0xFF2FBF9B, 0xFF19C4E7, 0xFF416CE5};
            case "marks":
                return new int[]{0xFFF4C96B, 0xFFD852CF, 0xFF416CE5};
            case "reports":
                return new int[]{0xFF9A7430, 0xFF19C4E7, 0xFF2E7182};
            case "services":
            case "attendance":
                return new int[]{0xFF2E7182, 0xFF2FBF9B, 0xFF19C4E7};
            case "settings":
                return new int[]{0xFF416CE5, 0xFF7C5CD6, 0xFF19C4E7};
            case "home":
            default:
                return new int[]{0xFF19C4E7, 0xFFD852CF, 0xFF416CE5};
        }
    }

    /** Linear blend of two ARGB colours, t in [0,1]. */
    public static int blend(int from, int to, float t) {
        float clamped = Math.max(0f, Math.min(1f, t));
        int a = channel(from, 24) + Math.round(
                (channel(to, 24) - channel(from, 24)) * clamped);
        int r = channel(from, 16) + Math.round(
                (channel(to, 16) - channel(from, 16)) * clamped);
        int g = channel(from, 8) + Math.round(
                (channel(to, 8) - channel(from, 8)) * clamped);
        int b = channel(from, 0) + Math.round(
                (channel(to, 0) - channel(from, 0)) * clamped);
        return (a << 24) | (r << 16) | (g << 8) | b;
    }

    private static int channel(int argb, int shift) {
        return (argb >> shift) & 0xFF;
    }

    /**
     * Shadow-card background at a cycle phase in [0,1): the three
     * spec tints cross-faded with an ease-in-out curve, wrapping
     * back to the first tint.
     */
    public static int cardTintAt(float phase) {
        float wrapped = phase - (float) Math.floor(phase);
        float scaled = wrapped * CARD_TINTS.length;
        int index = (int) scaled % CARD_TINTS.length;
        float local = scaled - (int) scaled;
        float eased = 0.5f - 0.5f * (float) Math.cos(local * Math.PI);
        return blend(CARD_TINTS[index],
                CARD_TINTS[(index + 1) % CARD_TINTS.length], eased);
    }

    public void setRoute(String routeKey) {
        beams = paletteFor(routeKey);
        invalidate();
    }

    public void setMotionEnabled(boolean enabled) {
        motion = enabled;
        if (enabled) {
            start();
        } else {
            stop();
            phase = 0f;
            invalidate();
        }
    }

    public boolean isMotionEnabled() { return motion; }

    public void start() {
        if (!motion || running || !isAttachedToWindow()) return;
        running = true;
        startedAtMs = System.currentTimeMillis()
                - (long) (phase * SCENE_MS);
        handler.postDelayed(tick, TICK_MS);
    }

    public void stop() {
        running = false;
        handler.removeCallbacks(tick);
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        start();
    }

    @Override protected void onDetachedFromWindow() {
        stop();
        super.onDetachedFromWindow();
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int width = getWidth();
        int height = getHeight();
        if (width == 0 || height == 0) return;
        // Cosmic base, then beams, then the paper overlay: the
        // portal composites rgba(244,240,230,.82-.90) over the
        // animated canvas; the same stacking is used here.
        canvas.drawColor(BrandTokens.COSMIC);
        drawBeams(canvas, width, height);
        drawStars(canvas, width, height);
        paint.setShader(null);
        paint.setColor(BrandTokens.withAlpha(BrandTokens.PAPER, 224));
        canvas.drawRect(0, 0, width, height, paint);
    }

    private void drawBeams(Canvas canvas, int width, int height) {
        float drift = phase * width * 0.35f;
        canvas.save();
        canvas.rotate(-16f, width / 2f, height / 2f);
        for (int i = 0; i < beams.length; i++) {
            float bandWidth = width * (0.42f + 0.12f * i);
            float left = -width * 0.25f + i * width * 0.34f
                    + (i % 2 == 0 ? drift : -drift);
            int colour = BrandTokens.withAlpha(beams[i], 150);
            paint.setShader(new LinearGradient(left, 0, left + bandWidth, 0,
                    new int[]{BrandTokens.withAlpha(beams[i], 0), colour,
                            BrandTokens.withAlpha(beams[i], 0)},
                    new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP));
            canvas.drawRect(left, -height * 0.4f, left + bandWidth,
                    height * 1.4f, paint);
        }
        canvas.restore();
        paint.setShader(null);
    }

    private void drawStars(Canvas canvas, int width, int height) {
        // Deterministic pseudo-random dots (no allocation, same
        // field every frame so only the beams move).
        paint.setColor(BrandTokens.withAlpha(0xFFFFFFFF, 170));
        long seed = 0x4D554B55L;
        float density = getResources().getDisplayMetrics().density;
        for (int i = 0; i < 90; i++) {
            seed = seed * 6364136223846793005L + 1442695040888963407L;
            float x = ((seed >>> 33) % 10000) / 10000f * width;
            seed = seed * 6364136223846793005L + 1442695040888963407L;
            float y = ((seed >>> 33) % 10000) / 10000f * height;
            float radius = (i % 7 == 0 ? 1.4f : 0.8f) * density;
            canvas.drawCircle(x, y, radius, paint);
        }
    }
}
