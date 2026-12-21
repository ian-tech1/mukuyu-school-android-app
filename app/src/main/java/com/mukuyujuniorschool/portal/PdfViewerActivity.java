package com.mukuyujuniorschool.portal;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Insets;
import android.graphics.pdf.PdfRenderer;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;
import com.mukuyujuniorschool.portal.shell.BrandTokens;
import com.mukuyujuniorschool.portal.shell.PortalUi;

public class PdfViewerActivity extends Activity {
    private static final long MAX_PAGE_BITMAP_PIXELS = 6_000_000L;
    private ParcelFileDescriptor fileDescriptor;
    private PdfRenderer renderer;
    private Bitmap currentBitmap;
    private ImageView pageImage;
    private TextView pageLabel;
    private Button previousButton;
    private Button nextButton;
    private int pageIndex;
    private float zoom = 1f;
    private boolean panning;
    private float lastTouchX;
    private float lastTouchY;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().setStatusBarColor(BrandTokens.NAVY);
        getWindow().setNavigationBarColor(BrandTokens.NAVY);
        setContentView(R.layout.activity_pdf_viewer);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            getWindow().setDecorFitsSystemWindows(false);
            getWindow().setStatusBarColor(Color.TRANSPARENT);
            getWindow().setNavigationBarColor(Color.TRANSPARENT);
            getWindow().setNavigationBarContrastEnforced(false);
            View root = findViewById(R.id.pdf_root);
            root.setOnApplyWindowInsetsListener((view, insets) -> {
                Insets safe = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                view.setPadding(safe.left, safe.top, safe.right, safe.bottom);
                return insets;
            });
            root.requestApplyInsets();
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            PortalUi.applySystemBarInsets(findViewById(R.id.pdf_root));
        }
        pageImage = findViewById(R.id.pdf_page_image);
        pageLabel = findViewById(R.id.pdf_page_label);
        previousButton = findViewById(R.id.pdf_previous);
        nextButton = findViewById(R.id.pdf_next);
        PortalUi.restyleText(pageLabel, 14, 600, BrandTokens.NAVY, false);
        PortalUi.restyleButton(previousButton, false);
        PortalUi.restyleButton(nextButton, false);
        previousButton.setTextSize(12);
        nextButton.setTextSize(12);
        previousButton.setOnClickListener(v -> showPage(pageIndex - 1));
        nextButton.setOnClickListener(v -> showPage(pageIndex + 1));
        installZoomGestures();
        Uri uri = getIntent().getData();
        if (uri == null) {
            showFailure();
            return;
        }
        try {
            fileDescriptor = getContentResolver().openFileDescriptor(uri, "r");
            if (fileDescriptor == null) throw new IllegalStateException("Document cannot be opened");
            renderer = new PdfRenderer(fileDescriptor);
            showPage(0);
        } catch (Exception exception) {
            showFailure();
        }
    }

    /**
     * Pinch zoom 1x-4x, double-tap toggle, drag to pan while
     * zoomed. The page bitmap is rendered above display width so
     * zoomed text stays readable; translation is clamped so the
     * page cannot be dragged off screen.
     */
    private void installZoomGestures() {
        final ScaleGestureDetector scaleDetector =
                new ScaleGestureDetector(this,
                        new ScaleGestureDetector
                                .SimpleOnScaleGestureListener() {
                            @Override public boolean onScale(
                                    ScaleGestureDetector detector) {
                                setZoom(zoom * detector.getScaleFactor());
                                return true;
                            }
                        });
        final GestureDetector gestureDetector = new GestureDetector(this,
                new GestureDetector.SimpleOnGestureListener() {
                    @Override public boolean onDoubleTap(MotionEvent e) {
                        setZoom(zoom > 1.05f ? 1f : 2.5f);
                        return true;
                    }
                });
        pageImage.setOnTouchListener((view, event) -> {
            scaleDetector.onTouchEvent(event);
            gestureDetector.onTouchEvent(event);
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    lastTouchX = event.getX();
                    lastTouchY = event.getY();
                    panning = zoom > 1f;
                    if (panning && view.getParent() != null) {
                        view.getParent()
                                .requestDisallowInterceptTouchEvent(true);
                    }
                    return true;
                case MotionEvent.ACTION_POINTER_DOWN:
                    panning = false;
                    if (view.getParent() != null) {
                        view.getParent()
                                .requestDisallowInterceptTouchEvent(true);
                    }
                    return true;
                case MotionEvent.ACTION_MOVE:
                    if (panning && !scaleDetector.isInProgress()
                            && event.getPointerCount() == 1) {
                        pageImage.setTranslationX(
                                pageImage.getTranslationX()
                                        + event.getX() - lastTouchX);
                        pageImage.setTranslationY(
                                pageImage.getTranslationY()
                                        + event.getY() - lastTouchY);
                        clampTranslation();
                    }
                    lastTouchX = event.getX();
                    lastTouchY = event.getY();
                    return true;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    panning = false;
                    if (view.getParent() != null) {
                        view.getParent()
                                .requestDisallowInterceptTouchEvent(false);
                    }
                    view.performClick();
                    return true;
                default:
                    return true;
            }
        });
    }

    private void setZoom(float newZoom) {
        zoom = Math.max(1f, Math.min(4f, newZoom));
        pageImage.setScaleX(zoom);
        pageImage.setScaleY(zoom);
        if (zoom == 1f) {
            pageImage.setTranslationX(0f);
            pageImage.setTranslationY(0f);
        }
        clampTranslation();
    }

    private void clampTranslation() {
        float maxX = (zoom - 1f) * pageImage.getWidth() / 2f;
        float maxY = (zoom - 1f) * pageImage.getHeight() / 2f;
        pageImage.setTranslationX(Math.max(-maxX,
                Math.min(maxX, pageImage.getTranslationX())));
        pageImage.setTranslationY(Math.max(-maxY,
                Math.min(maxY, pageImage.getTranslationY())));
    }

    private void showPage(int requestedIndex) {
        if (renderer == null || requestedIndex < 0 || requestedIndex >= renderer.getPageCount()) return;
        pageIndex = requestedIndex;
        PdfRenderer.Page page = null;
        try {
            page = renderer.openPage(pageIndex);
            int availableWidth = Math.max(320, getResources().getDisplayMetrics().widthPixels - 24);
            // Render at up to twice display width so pinch zoom
            // stays sharp (pixel cap below still applies).
            float scale = Math.min(3.0f, (float) (availableWidth * 2) / page.getWidth());
            double sourcePixels = (double) page.getWidth() * page.getHeight();
            double renderedPixels = sourcePixels * scale * scale;
            if (renderedPixels > MAX_PAGE_BITMAP_PIXELS) {
                scale *= (float) Math.sqrt(MAX_PAGE_BITMAP_PIXELS / renderedPixels);
            }
            int width = Math.max(1, Math.round(page.getWidth() * scale));
            int height = Math.max(1, Math.round(page.getHeight() * scale));
            Bitmap nextBitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
            nextBitmap.eraseColor(Color.WHITE);
            page.render(nextBitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
            if (currentBitmap != null && !currentBitmap.isRecycled()) currentBitmap.recycle();
            currentBitmap = nextBitmap;
            pageImage.setImageBitmap(currentBitmap);
            setZoom(1f);
            pageLabel.setText("Page " + (pageIndex + 1) + " of " + renderer.getPageCount()
                    + " · pinch to zoom");
            previousButton.setEnabled(pageIndex > 0);
            nextButton.setEnabled(pageIndex + 1 < renderer.getPageCount());
        } catch (Exception exception) {
            Toast.makeText(this, "This PDF page could not be displayed.", Toast.LENGTH_LONG).show();
        } finally {
            if (page != null) page.close();
        }
    }

    private void showFailure() {
        Toast.makeText(this, "This PDF could not be opened. Try another PDF viewer.", Toast.LENGTH_LONG).show();
        finish();
    }

    @Override
    protected void onDestroy() {
        if (currentBitmap != null && !currentBitmap.isRecycled()) currentBitmap.recycle();
        if (renderer != null) renderer.close();
        if (fileDescriptor != null) {
            try { fileDescriptor.close(); } catch (Exception ignored) { }
        }
        super.onDestroy();
    }
}
