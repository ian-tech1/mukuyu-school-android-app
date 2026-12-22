package com.mukuyujuniorschool.portal.reports;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;
import java.util.List;

/**
 * In-app preview of one report sheet, drawn from exactly the same
 * local bundle and {@link ReportCardLayout} ops as the PDF writer,
 * so what is previewed is what downloads. The A4-landscape sheet is
 * scaled to the available width (360-412dp phones included); sheet
 * text is small at phone width, so pinch zooms 1x-4x around the
 * fingers, double-tap toggles 1x/2.5x, and dragging pans with the
 * sheet clamped to the view. Layout ops are built once per
 * bundle/page and cached — zoom/pan frames only redraw them.
 * No file is written for a preview.
 */
public final class ReportSheetPreviewView extends View {
    public static final float MIN_ZOOM = 1f;
    public static final float MAX_ZOOM = 4f;
    private static final float DOUBLE_TAP_ZOOM = 2.5f;

    /** Notified after pinch/double-tap/button zoom changes. */
    public interface OnZoomChangedListener {
        void onZoomChanged(String zoomLabel);
    }

    private ReportRepository.Bundle bundle;
    private Bitmap logo;
    private int pageIndex;
    private float zoom = 1f;
    private float panX;
    private float panY;
    private float lastTouchX;
    private float lastTouchY;
    private boolean panning;
    private OnZoomChangedListener zoomListener;

    // Cached layout ops for the current bundle+page.
    private List<ReportCardLayout.Op> cachedOps;
    private ReportRepository.Bundle cachedBundle;
    private int cachedPage = -1;
    private boolean cachedHasLogo;
    private int opsBuildCount;

    private final ScaleGestureDetector scaleDetector;
    private final GestureDetector gestureDetector;

    public ReportSheetPreviewView(Context context) {
        super(context);
        setContentDescription("Report sheet preview");
        setClickable(true);
        scaleDetector = new ScaleGestureDetector(context,
                new ScaleGestureDetector.SimpleOnScaleGestureListener() {
                    @Override public boolean onScale(
                            ScaleGestureDetector detector) {
                        setZoom(zoom * detector.getScaleFactor(),
                                detector.getFocusX(), detector.getFocusY());
                        return true;
                    }

                    @Override public boolean onScaleBegin(
                            ScaleGestureDetector detector) {
                        panning = false;
                        disallowParentIntercept(true);
                        return true;
                    }

                    @Override public void onScaleEnd(
                            ScaleGestureDetector detector) {
                        disallowParentIntercept(zoom > MIN_ZOOM);
                    }
                });
        gestureDetector = new GestureDetector(context,
                new GestureDetector.SimpleOnGestureListener() {
                    @Override public boolean onDoubleTap(MotionEvent e) {
                        if (zoom > MIN_ZOOM + 0.05f) {
                            zoom = MIN_ZOOM;
                            panX = 0f;
                            panY = 0f;
                            clampPan();
                            invalidate();
                            notifyZoomChanged();
                        } else {
                            setZoom(DOUBLE_TAP_ZOOM, e.getX(), e.getY());
                        }
                        return true;
                    }
                });
    }

    public void setOnZoomChangedListener(OnZoomChangedListener listener) {
        this.zoomListener = listener;
    }

    /** Show a bundle from page one; null/empty clears the preview. */
    public void show(ReportRepository.Bundle bundle, Bitmap logo) {
        this.bundle = bundle;
        // Synced school logo wins over the bundled fallback.
        Bitmap synced = bundle == null ? null
                : ReportPdfWriter.decodeLogoData(bundle.branding.logoData);
        this.logo = synced != null ? synced : logo;
        this.pageIndex = 0;
        this.zoom = 1f;
        this.panX = 0f;
        this.panY = 0f;
        invalidateOpsCache();
        updateDescription();
        invalidate();
        notifyZoomChanged();
    }

    public void clear() { show(null, null); }

    public int pageCount() {
        return bundle == null ? 0 : bundle.toRender.size();
    }

    public int pageIndex() { return pageIndex; }

    public boolean hasPrevious() { return pageIndex > 0; }

    public boolean hasNext() { return pageIndex + 1 < pageCount(); }

    /** Learner name for the current page, "" when none. */
    public String learnerName() {
        if (pageCount() == 0) return "";
        ReportCalculator.LearnerReport learner =
                bundle.toRender.get(pageIndex);
        return learner.learner == null || learner.learner.fullName == null
                ? "" : learner.learner.fullName;
    }

    public void showPage(int index) {
        if (index < 0 || index >= pageCount()) return;
        pageIndex = index;
        panX = 0f;
        panY = 0f;
        invalidateOpsCache();
        updateDescription();
        invalidate();
    }

    public float zoom() { return zoom; }

    /** Cycles 1x -> 1.5x -> 2x -> 3x -> 4x -> 1x (button path). */
    public String cycleZoom() {
        float next = zoom < 1.25f ? 1.5f
                : zoom < 1.75f ? 2f
                : zoom < 2.5f ? 3f
                : zoom < 3.5f ? MAX_ZOOM : MIN_ZOOM;
        setZoom(next, getWidth() / 2f, getHeight() / 2f);
        return zoomLabel();
    }

    public String zoomLabel() {
        if (zoom <= MIN_ZOOM + 0.01f) {
            return "Zoom in (pinch or double-tap)";
        }
        return "Zoom " + trimZoom(zoom)
                + "x (pinch, drag, double-tap to reset)";
    }

    private static String trimZoom(float value) {
        return value == Math.floor(value)
                ? String.valueOf((int) value)
                : String.valueOf(Math.round(value * 10) / 10f);
    }

    /**
     * Set zoom clamped to 1x-4x, keeping the sheet point under
     * (focusX, focusY) stationary, then clamp pan to the view.
     */
    public void setZoom(float newZoom, float focusX, float focusY) {
        float clamped = Math.max(MIN_ZOOM, Math.min(MAX_ZOOM, newZoom));
        if (clamped == zoom) {
            clampPan();
            return;
        }
        float ratio = clamped / zoom;
        panX = focusX - (focusX - panX) * ratio;
        panY = focusY - (focusY - panY) * ratio;
        zoom = clamped;
        if (zoom == MIN_ZOOM) {
            panX = 0f;
            panY = 0f;
        }
        clampPan();
        invalidate();
        notifyZoomChanged();
    }

    private void notifyZoomChanged() {
        if (zoomListener != null) zoomListener.onZoomChanged(zoomLabel());
    }

    private void invalidateOpsCache() {
        cachedOps = null;
        cachedBundle = null;
        cachedPage = -1;
    }

    /** Layout ops for the current page, built once and cached. */
    private List<ReportCardLayout.Op> ops() {
        boolean hasLogo = logo != null && !logo.isRecycled();
        if (cachedOps != null && cachedBundle == bundle
                && cachedPage == pageIndex && cachedHasLogo == hasLogo) {
            return cachedOps;
        }
        ReportCalculator.LearnerReport learner =
                bundle.toRender.get(pageIndex);
        ReportCardLayout.Card card = ReportPdfWriter.cardFor(
                bundle, learner, hasLogo);
        // Same honesty as the PDF: no synced link code, no QR box.
        card.hasQr = false;
        card.showQr = false;
        cachedOps = ReportCardLayout.build(card);
        cachedBundle = bundle;
        cachedPage = pageIndex;
        cachedHasLogo = hasLogo;
        opsBuildCount++;
        return cachedOps;
    }

    /** Test/diagnostic hook: how often layout ops were rebuilt. */
    int opsBuildCount() { return opsBuildCount; }

    private void updateDescription() {
        if (pageCount() == 0) {
            setContentDescription("Report sheet preview, nothing to show");
            return;
        }
        String name = learnerName();
        setContentDescription("Report sheet preview, page "
                + (pageIndex + 1) + " of " + pageCount()
                + (name.isEmpty() ? "" : ", " + name)
                + ". Pinch or double-tap to zoom.");
    }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        int width = MeasureSpec.getSize(widthSpec);
        if (width <= 0) {
            width = Math.round(328
                    * getResources().getDisplayMetrics().density);
        }
        int height = Math.round(width
                * (float) (ReportCardSpec.PAGE_HEIGHT_MM
                        / ReportCardSpec.PAGE_WIDTH_MM));
        setMeasuredDimension(width, height);
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setColor(0xFF000000 | ReportCardSpec.PAPER);
        canvas.drawRect(0, 0, getWidth(), getHeight(), paint);
        if (pageCount() == 0) {
            paint.setColor(0xFF000000 | ReportCardSpec.INK);
            paint.setTextSize(14 * getResources().getDisplayMetrics().density);
            canvas.drawText("No report data to preview yet.",
                    16 * getResources().getDisplayMetrics().density,
                    getHeight() / 2f, paint);
            return;
        }
        float unitPx = (float) (getWidth() / ReportCardSpec.PAGE_WIDTH_MM)
                * zoom;
        canvas.save();
        canvas.clipRect(0, 0, getWidth(), getHeight());
        canvas.translate(panX, panY);
        ReportPdfWriter.drawOps(canvas, ops(), logo, null, unitPx,
                getContext());
        canvas.restore();
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Math.max(1f,
                getResources().getDisplayMetrics().density));
        paint.setColor(0xFF000000 | ReportCardSpec.FOOT_RULE);
        canvas.drawRect(0, 0, getWidth() - 1, getHeight() - 1, paint);
    }

    @Override public boolean onTouchEvent(MotionEvent event) {
        if (pageCount() == 0) return super.onTouchEvent(event);
        scaleDetector.onTouchEvent(event);
        gestureDetector.onTouchEvent(event);
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                lastTouchX = event.getX();
                lastTouchY = event.getY();
                panning = zoom > MIN_ZOOM;
                if (panning) disallowParentIntercept(true);
                return true;
            case MotionEvent.ACTION_POINTER_DOWN:
                panning = false;
                disallowParentIntercept(true);
                return true;
            case MotionEvent.ACTION_MOVE:
                if (panning && !scaleDetector.isInProgress()
                        && event.getPointerCount() == 1) {
                    panX += event.getX() - lastTouchX;
                    panY += event.getY() - lastTouchY;
                    clampPan();
                    invalidate();
                }
                lastTouchX = event.getX();
                lastTouchY = event.getY();
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                panning = false;
                disallowParentIntercept(false);
                performClick();
                return true;
            default:
                return true;
        }
    }

    private void disallowParentIntercept(boolean disallow) {
        if (getParent() != null) {
            getParent().requestDisallowInterceptTouchEvent(disallow);
        }
    }

    @Override public boolean performClick() {
        super.performClick();
        return true;
    }

    /** Pan clamp: sheet edges never leave a gap inside the view. */
    private void clampPan() {
        float minPanX = getWidth() - getWidth() * zoom;
        float minPanY = getHeight() - getHeight() * zoom;
        panX = Math.max(minPanX, Math.min(0f, panX));
        panY = Math.max(minPanY, Math.min(0f, panY));
    }

    float panXForTest() { return panX; }
    float panYForTest() { return panY; }
}
