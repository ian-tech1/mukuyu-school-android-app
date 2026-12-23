package com.mukuyujuniorschool.portal.shell;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.os.Handler;
import android.os.Looper;
import android.view.View;

/**
 * Approximation of the portal's animated backdrop (spec section 1):
 * an animated gradient (grey-blue / lilac / pink / purple, the
 * 2026-12-21 live-tour description) cycling through 18 scenes
 * over 30 s, with faint coloured beams, soft drifting glows and
 * star dots, seen through a warm paper overlay inside the
 * portal's 82-90% opacity range, so content reads as paper with
 * colour shifting behind it and wide coloured margins on larger
 * screens. Beam colours rotate per section like the portal's
 * auto-sections scenes, and the whole scene rethemes with the
 * selected Colour palette ({@link PortalPalette}): gradient
 * stops, beams, glows, cosmic base and paper overlay all derive
 * from the live {@link BrandTokens} values. The portal's nature
 * videos are not reproduced (honest gap).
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
    /** Portal scene rotation period: 18 scenes over 30 s. */
    static final long SCENE_MS = 30000L;
    static final int SCENE_COUNT = 18;
    /** Paper overlay alpha: 216/255 = 85%, inside portal 82-90%. */
    static final int PAPER_OVERLAY_ALPHA = 216;

    /**
     * The 18 gradient scenes (3 stops each): grey-blue, lilac,
     * pink and purple families with teal/gold turns, matching the
     * live portal's shifting backdrop. Crossfaded continuously,
     * so the background never jumps between scenes.
     */
    static final int[][] SCENES = {
            {0xFF2B3A55, 0xFF5B5F97, 0xFF9A7BB8},
            {0xFF33415C, 0xFF6D6FA8, 0xFFB08CC6},
            {0xFF3A3F63, 0xFF7C6AAE, 0xFFC48FB8},
            {0xFF2E2A5A, 0xFF6A5ACD, 0xFFD852CF},
            {0xFF1D3557, 0xFF416CE5, 0xFF19C4E7},
            {0xFF14324A, 0xFF2E7182, 0xFF2FBF9B},
            {0xFF27354D, 0xFF546E8A, 0xFF9FB6C9},
            {0xFF3D3355, 0xFF7C5CD6, 0xFFC4A8FF},
            {0xFF452A4D, 0xFF8E5EA2, 0xFFE0A3C0},
            {0xFF4A2C40, 0xFF9C4A6E, 0xFFE8B4A0},
            {0xFF3A2E4F, 0xFF7A5C9E, 0xFFF4C96B},
            {0xFF22304A, 0xFF4A6FA5, 0xFFA8C3E0},
            {0xFF2C3E50, 0xFF5D7FA3, 0xFFB8CCE0},
            {0xFF35284F, 0xFF6B4FA1, 0xFFD8B4E2},
            {0xFF40284A, 0xFF8A5A8E, 0xFFF0C8D8},
            {0xFF2A2A55, 0xFF5555AA, 0xFF9A9AE0},
            {0xFF1E3A4A, 0xFF3E7C8C, 0xFFA0D8D0},
            {0xFF2B3A55, 0xFF5B5F97, 0xFFC9A8D8},
    };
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

    /**
     * Beam colours per portal section (home = spec example).
     * Every one of the 17 staff drawer sections has its own
     * palette (2026-12-22 parity clone; previously only six
     * routes differed and the other eleven silently fell back
     * to the home beams, so the backdrop never shifted per
     * module as it does online), plus the family My results
     * route and the internal attendance route. Colours stay in
     * the portal beam family (cyan/magenta/blue, teal/gold/
     * purple turns); each triple is distinct, pinned by test
     * over ShellTabs.ALL. Unknown/null routes keep home.
     */
    public static int[] paletteFor(String routeKey) {
        if (routeKey == null) routeKey = "home";
        switch (routeKey) {
            case "textbooks":
                return new int[]{0xFF2E7182, 0xFFF4C96B, 0xFF2FBF9B};
            case "learners":
                return new int[]{0xFF2FBF9B, 0xFF19C4E7, 0xFF416CE5};
            case "marks":
                return new int[]{0xFFF4C96B, 0xFFD852CF, 0xFF416CE5};
            case "timetable":
                return new int[]{0xFF416CE5, 0xFF19C4E7, 0xFF2FBF9B};
            case "services":
                return new int[]{0xFF2E7182, 0xFF2FBF9B, 0xFF19C4E7};
            case "attendance":
                return new int[]{0xFF2FBF9B, 0xFF2E7182, 0xFFF4C96B};
            case "parent-feedback":
                return new int[]{0xFFD852CF, 0xFFF4C96B, 0xFF7C5CD6};
            case "notifications":
                return new int[]{0xFF19C4E7, 0xFFF4C96B, 0xFFD852CF};
            case "newsletters":
                return new int[]{0xFF9A7430, 0xFFD852CF, 0xFF19C4E7};
            case "documents":
                return new int[]{0xFF416CE5, 0xFF2E7182, 0xFF9A7430};
            case "analysis":
                return new int[]{0xFF7C5CD6, 0xFF19C4E7, 0xFF2FBF9B};
            case "reports":
                return new int[]{0xFF9A7430, 0xFF19C4E7, 0xFF2E7182};
            case "marklists":
                return new int[]{0xFFF4C96B, 0xFF2FBF9B, 0xFFD852CF};
            case "students-progress":
                return new int[]{0xFF2FBF9B, 0xFF7C5CD6, 0xFFF4C96B};
            case "staff":
                return new int[]{0xFF416CE5, 0xFF9A7430, 0xFF7C5CD6};
            case "mail":
                return new int[]{0xFF2E7182, 0xFF416CE5, 0xFFD852CF};
            case "settings":
                return new int[]{0xFF416CE5, 0xFF7C5CD6, 0xFF19C4E7};
            case "updates":
                return new int[]{0xFF2FBF9B, 0xFF416CE5, 0xFFD852CF};
            case "results":
                return new int[]{0xFF19C4E7, 0xFF2FBF9B, 0xFFF4C96B};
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

    /**
     * Gradient stops at a cycle phase in [0,1): the 18 scenes
     * crossfaded with an ease-in-out curve, wrapping to scene 0.
     * Pure, so tests can pin endpoints and the wrap.
     */
    public static int[] sceneStopsAt(float phase) {
        float wrapped = phase - (float) Math.floor(phase);
        float scaled = wrapped * SCENE_COUNT;
        int index = (int) scaled % SCENE_COUNT;
        float local = scaled - (int) scaled;
        float eased = 0.5f - 0.5f * (float) Math.cos(local * Math.PI);
        int[] from = SCENES[index];
        int[] to = SCENES[(index + 1) % SCENE_COUNT];
        return new int[]{blend(from[0], to[0], eased),
                blend(from[1], to[1], eased),
                blend(from[2], to[2], eased)};
    }

    /**
     * Scene stops as drawn: the mid stop leans toward the
     * section's beam colour (background shifts per module, as
     * online), and a non-Original palette pulls every stop toward
     * its hero colours so Forest/Royal/Burgundy retheme the
     * backdrop too. Original keeps the scene table exact apart
     * from the section lean.
     */
    public static int[] sceneStopsFor(String routeKey, float phase,
            PortalPalette palette) {
        int[] stops = sceneStopsAt(phase);
        stops[1] = blend(stops[1], paletteFor(routeKey)[0], 0.25f);
        if (palette != null && !palette.isDefault()) {
            stops[0] = blend(stops[0], palette.cosmic, 0.45f);
            stops[1] = blend(stops[1], palette.heroMid, 0.40f);
            stops[2] = blend(stops[2], palette.heroEnd, 0.40f);
        }
        return stops;
    }

    /**
     * Beam colour as drawn: exact portal beam under Original;
     * pulled toward the palette's info/accent/primary under the
     * other palettes so beams match the rethemed chrome.
     */
    public static int beamColourFor(int beam, int index,
            PortalPalette palette) {
        if (palette == null || palette.isDefault()) return beam;
        int target = index % 3 == 0 ? palette.info
                : index % 3 == 1 ? palette.accent : palette.primary;
        return blend(beam, target, 0.55f);
    }

    /**
     * Shadow-card tint under a palette: exact spec cycle under
     * Original; pulled toward the palette card colour otherwise,
     * so tinted cards sit inside the rethemed paper.
     */
    public static int cardTintAt(float phase, PortalPalette palette) {
        int tint = cardTintAt(phase);
        if (palette == null || palette.isDefault()) return tint;
        return blend(tint, palette.card, 0.6f);
    }

    private String routeKey = "home";

    public void setRoute(String routeKey) {
        this.routeKey = routeKey == null ? "home" : routeKey;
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
        PortalPalette palette = PortalPalette.current();
        int[] stops = sceneStopsFor(routeKey, phase, palette);
        // Animated gradient base (diagonal, like the portal's
        // shifting grey-blue/lilac/pink/purple backdrop), then
        // beams, glows and stars, then the paper overlay: the
        // portal composites rgba(244,240,230,.82-.90) over the
        // animated canvas; the same stacking is used here, with
        // the overlay in the selected palette's paper.
        paint.setShader(new LinearGradient(0, 0, width, height,
                new int[]{stops[0], stops[1], stops[2]},
                new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP));
        canvas.drawRect(0, 0, width, height, paint);
        paint.setShader(null);
        drawGlows(canvas, width, height, stops);
        drawBeams(canvas, width, height, palette);
        drawStars(canvas, width, height);
        paint.setShader(null);
        paint.setColor(BrandTokens.withAlpha(BrandTokens.PAPER,
                PAPER_OVERLAY_ALPHA));
        canvas.drawRect(0, 0, width, height, paint);
    }

    /** Two soft colour glows drifting slowly across the scene. */
    private void drawGlows(Canvas canvas, int width, int height,
            int[] stops) {
        float angle = phase * (float) (Math.PI * 2);
        float[][] centres = {
                {0.22f + 0.10f * (float) Math.sin(angle),
                        0.18f + 0.08f * (float) Math.cos(angle)},
                {0.82f + 0.10f * (float) Math.cos(angle * 0.7f),
                        0.78f + 0.08f * (float) Math.sin(angle * 0.7f)}};
        float radius = Math.max(width, height) * 0.55f;
        for (int i = 0; i < centres.length; i++) {
            float cx = centres[i][0] * width;
            float cy = centres[i][1] * height;
            int colour = stops[(i + 2) % stops.length];
            paint.setShader(new RadialGradient(cx, cy, radius,
                    new int[]{BrandTokens.withAlpha(colour, 110),
                            BrandTokens.withAlpha(colour, 0)},
                    new float[]{0f, 1f}, Shader.TileMode.CLAMP));
            canvas.drawCircle(cx, cy, radius, paint);
        }
        paint.setShader(null);
    }

    private void drawBeams(Canvas canvas, int width, int height,
            PortalPalette palette) {
        float drift = phase * width * 0.35f;
        canvas.save();
        canvas.rotate(-16f, width / 2f, height / 2f);
        for (int i = 0; i < beams.length; i++) {
            float bandWidth = width * (0.42f + 0.12f * i);
            float left = -width * 0.25f + i * width * 0.34f
                    + (i % 2 == 0 ? drift : -drift);
            int beam = beamColourFor(beams[i], i, palette);
            int colour = BrandTokens.withAlpha(beam, 150);
            paint.setShader(new LinearGradient(left, 0, left + bandWidth, 0,
                    new int[]{BrandTokens.withAlpha(beam, 0), colour,
                            BrandTokens.withAlpha(beam, 0)},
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
