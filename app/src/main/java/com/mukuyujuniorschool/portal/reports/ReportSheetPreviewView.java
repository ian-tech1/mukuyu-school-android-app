package com.mukuyujuniorschool.portal.reports;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.MotionEvent;
import android.view.View;

/**
 * In-app preview of one report sheet, drawn from exactly the same
 * local bundle and {@link ReportCardLayout} ops as the PDF writer,
 * so what is previewed is what downloads. The A4-landscape sheet is
 * scaled to the available width (360-412dp phones included); zoom
 * enlarges it and drag pans, because sheet text is small at phone
 * width. No file is written for a preview.
 */
public final class ReportSheetPreviewView extends View {
    private ReportRepository.Bundle bundle;
    private Bitmap logo;
    private int pageIndex;
    private float zoom = 1f;
    private float panX;
    private float panY;
    private float lastTouchX;
    private float lastTouchY;

    public ReportSheetPreviewView(Context context) {
        super(context);
        setContentDescription("Report sheet preview");
    }

    /** Show a bundle from page one; null/empty clears the preview. */
    public void show(ReportRepository.Bundle bundle, Bitmap logo) {
        this.bundle = bundle;
        this.logo = logo;
        this.pageIndex = 0;
        this.zoom = 1f;
        this.panX = 0f;
        this.panY = 0f;
        updateDescription();
        invalidate();
    }

    public void clear() { show(null, null); }

    public int pageCount() {
        return bundle == null ? 0 : bundle.toRender.size();
    }

    public int pageIndex() { return pageIndex; }

    public boolean hasPrevious() { return pageIndex > 0; }

    public boolean hasNext() { return pageIndex + 1 < pageCount(); }

    public void showPage(int index) {
        if (index < 0 || index >= pageCount()) return;
        pageIndex = index;
        panX = 0f;
        panY = 0f;
        updateDescription();
        invalidate();
    }

    /** Cycles 1x -> 1.5x -> 2x -> 1x; returns the new zoom label. */
    public String cycleZoom() {
        zoom = zoom < 1.25f ? 1.5f : zoom < 1.75f ? 2f : 1f;
        if (zoom == 1f) {
            panX = 0f;
            panY = 0f;
        }
        clampPan();
        invalidate();
        return zoomLabel();
    }

    public String zoomLabel() {
        return zoom == 1f ? "Zoom in" : "Zoom " + zoom + "x (drag to move)";
    }

    private void updateDescription() {
        if (pageCount() == 0) {
            setContentDescription("Report sheet preview, nothing to show");
            return;
        }
        ReportCalculator.LearnerReport learner =
                bundle.toRender.get(pageIndex);
        String name = learner.learner == null ? "" : learner.learner.fullName;
        setContentDescription("Report sheet preview, page "
                + (pageIndex + 1) + " of " + pageCount()
                + (name == null || name.isEmpty() ? "" : ", " + name));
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
        ReportCalculator.LearnerReport learner =
                bundle.toRender.get(pageIndex);
        ReportCardLayout.Card card = ReportPdfWriter.cardFor(
                bundle, learner, logo != null && !logo.isRecycled());
        // Same honesty as the PDF: no synced link code, no QR box.
        card.hasQr = false;
        card.showQr = false;
        float unitPx = (float) (getWidth() / ReportCardSpec.PAGE_WIDTH_MM)
                * zoom;
        canvas.save();
        canvas.translate(panX, panY);
        ReportPdfWriter.drawOps(canvas, ReportCardLayout.build(card),
                logo, null, unitPx);
        canvas.restore();
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Math.max(1f,
                getResources().getDisplayMetrics().density));
        paint.setColor(0xFF000000 | ReportCardSpec.FOOT_RULE);
        canvas.drawRect(0, 0, getWidth() - 1, getHeight() - 1, paint);
    }

    @Override public boolean onTouchEvent(MotionEvent event) {
        if (zoom <= 1f) return super.onTouchEvent(event);
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                lastTouchX = event.getX();
                lastTouchY = event.getY();
                if (getParent() != null) {
                    getParent().requestDisallowInterceptTouchEvent(true);
                }
                return true;
            case MotionEvent.ACTION_MOVE:
                panX += event.getX() - lastTouchX;
                panY += event.getY() - lastTouchY;
                lastTouchX = event.getX();
                lastTouchY = event.getY();
                clampPan();
                invalidate();
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                if (getParent() != null) {
                    getParent().requestDisallowInterceptTouchEvent(false);
                }
                performClick();
                return true;
            default:
                return super.onTouchEvent(event);
        }
    }

    @Override public boolean performClick() {
        super.performClick();
        return true;
    }

    private void clampPan() {
        float maxPanX = 0f;
        float minPanX = getWidth() - getWidth() * zoom;
        float minPanY = getHeight() - getHeight() * zoom;
        panX = Math.max(minPanX, Math.min(maxPanX, panX));
        panY = Math.max(minPanY, Math.min(0f, panY));
    }
}
