package com.mukuyujuniorschool.portal;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Insets;
import android.graphics.pdf.PdfRenderer;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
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
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * PDF viewer. Opening the document and rendering pages happen on a
 * single background executor: {@link PdfRenderer} is not thread-safe,
 * so the renderer and its file descriptor are only ever touched on
 * that one thread (open, page renders, and the final close queued by
 * {@link #onDestroy()}). The main thread only swaps finished bitmaps
 * into the ImageView.
 *
 * <p>Every request takes a fresh generation token. A render that
 * finishes after a newer request (rapid next/previous) or after
 * destroy is stale: its bitmap is recycled and never displayed.
 */
public class PdfViewerActivity extends Activity {
    private static final long MAX_PAGE_BITMAP_PIXELS = 6_000_000L;

    /**
     * Monotonic request tokens. {@link #next()} supersedes every
     * earlier token; {@link #invalidate()} (destroy) supersedes all.
     * Pure logic, unit-tested without Android.
     */
    static final class GenerationGate {
        private final AtomicInteger current = new AtomicInteger();

        int next() {
            return current.incrementAndGet();
        }

        void invalidate() {
            current.incrementAndGet();
        }

        boolean isCurrent(int token) {
            return token == current.get();
        }
    }

    private final GenerationGate generations = new GenerationGate();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService executor = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "pdf-viewer");
        thread.setDaemon(true);
        return thread;
    });

    // Executor-thread only: never read or written on the main thread.
    private ParcelFileDescriptor fileDescriptor;
    private PdfRenderer renderer;

    // Main-thread only.
    private Bitmap currentBitmap;
    private ImageView pageImage;
    private TextView pageLabel;
    private Button previousButton;
    private Button nextButton;
    private View loadingView;
    private int pageCount = -1;
    private int pageIndex;
    private int displayedPageIndex = -1;
    private boolean loading;
    private boolean destroyed;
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
        loadingView = findViewById(R.id.pdf_loading);
        PortalUi.restyleText(pageLabel, 14, 600, BrandTokens.NAVY, false);
        PortalUi.restyleText(findViewById(R.id.pdf_loading_label), 14, 600, BrandTokens.NAVY, false);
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
        int token = generations.next();
        setLoading(true);
        int availableWidth = availableWidth();
        try {
            executor.execute(() -> openDocument(uri, token, availableWidth));
        } catch (RejectedExecutionException rejected) {
            setLoading(false);
            showFailure();
        }
    }

    private int availableWidth() {
        return Math.max(320, getResources().getDisplayMetrics().widthPixels - 24);
    }

    /** Executor thread: open the document, then render page 0. */
    private void openDocument(Uri uri, int token, int availableWidth) {
        boolean opened = false;
        int count = -1;
        try {
            fileDescriptor = getContentResolver().openFileDescriptor(uri, "r");
            if (fileDescriptor == null) throw new IllegalStateException("Document cannot be opened");
            renderer = new PdfRenderer(fileDescriptor);
            opened = true;
            if (!generations.isCurrent(token)) return;
            count = renderer.getPageCount();
            Bitmap bitmap = renderPage(0, availableWidth);
            deliverPage(token, 0, count, bitmap);
        } catch (Exception | OutOfMemoryError failure) {
            deliverFailure(token, !opened, count);
        }
    }

    /** Executor thread: render one page of the open document. */
    private void renderRequestedPage(int index, int token, int availableWidth) {
        if (!generations.isCurrent(token)) return;
        int count = -1;
        try {
            if (renderer == null) throw new IllegalStateException("Document is not open");
            count = renderer.getPageCount();
            Bitmap bitmap = renderPage(index, availableWidth);
            deliverPage(token, index, count, bitmap);
        } catch (Exception | OutOfMemoryError failure) {
            deliverFailure(token, false, count);
        }
    }

    /**
     * Executor thread only. Renders into a fresh bitmap; on failure
     * the partial bitmap is recycled before rethrowing.
     */
    private Bitmap renderPage(int index, int availableWidth) {
        PdfRenderer.Page page = null;
        Bitmap bitmap = null;
        try {
            page = renderer.openPage(index);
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
            bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
            bitmap.eraseColor(Color.WHITE);
            page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
            Bitmap finished = bitmap;
            bitmap = null;
            return finished;
        } finally {
            if (bitmap != null && !bitmap.isRecycled()) bitmap.recycle();
            if (page != null) page.close();
        }
    }

    /**
     * Executor thread: hand a finished page to the main thread. If
     * the request was superseded (or the activity destroyed) while
     * rendering, recycle the bitmap here instead of showing it.
     */
    private void deliverPage(int token, int index, int count, Bitmap bitmap) {
        if (!generations.isCurrent(token)) {
            if (!bitmap.isRecycled()) bitmap.recycle();
            return;
        }
        mainHandler.post(() -> {
            if (destroyed || !generations.isCurrent(token)) {
                if (!bitmap.isRecycled()) bitmap.recycle();
                return;
            }
            pageCount = count;
            pageIndex = index;
            displayedPageIndex = index;
            Bitmap replaced = currentBitmap;
            currentBitmap = bitmap;
            pageImage.setImageBitmap(currentBitmap);
            // Recycle the replaced bitmap only after the swap, so the
            // displayed bitmap is never the recycled one.
            if (replaced != null && replaced != bitmap && !replaced.isRecycled()) {
                replaced.recycle();
            }
            setZoom(1f);
            pageLabel.setText("Page " + (index + 1) + " of " + count
                    + " · pinch to zoom");
            setLoading(false);
        });
    }

    /** Executor thread: report a failure on the main thread. */
    private void deliverFailure(int token, boolean openFailure, int count) {
        mainHandler.post(() -> {
            if (destroyed || !generations.isCurrent(token)) return;
            if (count >= 0) pageCount = count;
            setLoading(false);
            if (openFailure) {
                showFailure();
                return;
            }
            pageIndex = displayedPageIndex;
            if (displayedPageIndex < 0 && pageCount > 0) {
                pageLabel.setText("Page – of " + pageCount + " · pinch to zoom");
            }
            updateControls();
            Toast.makeText(this, "This PDF page could not be displayed.", Toast.LENGTH_LONG).show();
        });
    }

    private void showPage(int requestedIndex) {
        if (destroyed || pageCount < 0
                || requestedIndex < 0 || requestedIndex >= pageCount) return;
        int token = generations.next();
        pageIndex = requestedIndex;
        setLoading(true);
        int availableWidth = availableWidth();
        try {
            executor.execute(() -> renderRequestedPage(requestedIndex, token, availableWidth));
        } catch (RejectedExecutionException rejected) {
            pageIndex = displayedPageIndex;
            setLoading(false);
        }
    }

    private void setLoading(boolean isLoading) {
        loading = isLoading;
        loadingView.setVisibility(isLoading ? View.VISIBLE : View.GONE);
        updateControls();
    }

    private void updateControls() {
        previousButton.setEnabled(!loading && pageCount > 0 && pageIndex > 0);
        nextButton.setEnabled(!loading && pageCount > 0 && pageIndex + 1 < pageCount);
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

    private void showFailure() {
        Toast.makeText(this, "This PDF could not be opened. Try another PDF viewer.", Toast.LENGTH_LONG).show();
        finish();
    }

    @Override
    protected void onDestroy() {
        destroyed = true;
        // Any in-flight or queued render is now stale: queued tasks
        // skip, a finishing render recycles its bitmap, and a page
        // already posted to the main thread is recycled there.
        generations.invalidate();
        if (currentBitmap != null) {
            pageImage.setImageBitmap(null);
            if (!currentBitmap.isRecycled()) currentBitmap.recycle();
            currentBitmap = null;
        }
        // Close on the executor, after any pending render, since the
        // renderer/descriptor may only be touched on that thread.
        // shutdown() still runs already-queued tasks.
        try {
            executor.execute(() -> {
                if (renderer != null) {
                    renderer.close();
                    renderer = null;
                }
                if (fileDescriptor != null) {
                    try { fileDescriptor.close(); } catch (Exception ignored) { }
                    fileDescriptor = null;
                }
            });
        } catch (RejectedExecutionException ignored) {
            // Executor already shut down; nothing was opened through it
            // that a queued close has not already handled.
        }
        executor.shutdown();
        super.onDestroy();
    }
}
