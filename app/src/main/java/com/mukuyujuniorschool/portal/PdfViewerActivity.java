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

    private void showPage(int requestedIndex) {
        if (renderer == null || requestedIndex < 0 || requestedIndex >= renderer.getPageCount()) return;
        pageIndex = requestedIndex;
        PdfRenderer.Page page = null;
        try {
            page = renderer.openPage(pageIndex);
            int availableWidth = Math.max(320, getResources().getDisplayMetrics().widthPixels - 24);
            float scale = Math.min(2.0f, (float) availableWidth / page.getWidth());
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
            pageLabel.setText("Page " + (pageIndex + 1) + " of " + renderer.getPageCount());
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
