package com.mukuyujuniorschool.portal;

import android.app.Activity;
import android.app.DownloadManager;
import android.content.ClipData;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.webkit.CookieManager;
import android.webkit.URLUtil;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.mukuyujuniorschool.portal.reports.ReportFileActions;
import com.mukuyujuniorschool.portal.shell.BrandTokens;
import com.mukuyujuniorschool.portal.shell.PortalUi;
import java.util.Locale;

/** Native, offline-capable view of files managed by Android DownloadManager. */
public final class DownloadsActivity extends Activity {
    private DownloadManager manager;
    private LinearLayout list;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        manager = (DownloadManager) getSystemService(DOWNLOAD_SERVICE);
        getWindow().setStatusBarColor(BrandTokens.NAVY);
        getWindow().setNavigationBarColor(BrandTokens.NAVY);

        // Portal page pattern: paper, px-16 py-24, eyebrow + serif
        // h1, ghost refresh, portal cards (not the plain navy bar).
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BrandTokens.PAPER);
        root.setPadding(dp(16), dp(24), dp(16), dp(24));
        root.addView(PortalUi.eyebrow(this, "APP DOWNLOADS"));
        LinearLayout header = PortalUi.row(this);
        TextView title = PortalUi.serifHeading(this, "Downloads", 30);
        header.addView(title, PortalUi.weighted());
        Button refresh = PortalUi.secondaryButton(this, "Refresh");
        refresh.setOnClickListener(v -> loadDownloads());
        LinearLayout.LayoutParams refreshParams =
                new LinearLayout.LayoutParams(dp(112),
                        LinearLayout.LayoutParams.WRAP_CONTENT);
        refreshParams.topMargin = 0;
        refreshParams.leftMargin = dp(8);
        header.addView(refresh, refreshParams);
        PortalUi.topMargin(header, 4);
        root.addView(header);
        TextView sub = PortalUi.muted(this,
                "Files saved from the school portal, available offline.");
        PortalUi.topMargin(sub, 8);
        root.addView(sub);

        ScrollView scroll = new ScrollView(this);
        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(list);
        LinearLayout.LayoutParams scrollParams =
                new LinearLayout.LayoutParams(-1, 0, 1f);
        scrollParams.topMargin = dp(8);
        root.addView(scroll, scrollParams);
        PortalUi.applySystemBarInsets(root);
        setContentView(root);
        loadDownloads();
    }

    private void loadDownloads() {
        list.removeAllViews();
        if (manager == null) {
            addMessage("Android download storage is unavailable on this device.");
            return;
        }
        Cursor cursor = null;
        int count = 0;
        try {
            cursor = manager.query(new DownloadManager.Query().setFilterByStatus(
                DownloadManager.STATUS_PENDING | DownloadManager.STATUS_RUNNING
                    | DownloadManager.STATUS_PAUSED | DownloadManager.STATUS_SUCCESSFUL
                    | DownloadManager.STATUS_FAILED));
            if (cursor != null) {
                int idIndex = cursor.getColumnIndex(DownloadManager.COLUMN_ID);
                int titleIndex = cursor.getColumnIndex(DownloadManager.COLUMN_TITLE);
                int statusIndex = cursor.getColumnIndex(DownloadManager.COLUMN_STATUS);
                int sizeIndex = cursor.getColumnIndex(DownloadManager.COLUMN_TOTAL_SIZE_BYTES);
                int doneIndex = cursor.getColumnIndex(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR);
                int modifiedIndex = cursor.getColumnIndex(DownloadManager.COLUMN_LAST_MODIFIED_TIMESTAMP);
                while (cursor.moveToNext()) {
                    count++;
                    long id = cursor.getLong(idIndex);
                    String name = titleIndex >= 0 ? cursor.getString(titleIndex) : "Mukuyu download";
                    int status = statusIndex >= 0 ? cursor.getInt(statusIndex) : -1;
                    long total = sizeIndex >= 0 ? cursor.getLong(sizeIndex) : -1;
                    long done = doneIndex >= 0 ? cursor.getLong(doneIndex) : -1;
                    long modified = modifiedIndex >= 0 ? cursor.getLong(modifiedIndex) : 0;
                    addDownloadRow(id, name, status, done, total, modified);
                }
            }
        } catch (Exception exception) {
            addMessage("Downloads could not be read. Try again.");
        } finally {
            if (cursor != null) cursor.close();
        }
        if (count == 0) addMessage("No downloads yet. Files saved from the school portal will appear here.");
    }

    private void addDownloadRow(long id, String name, int status, long done, long total, long modified) {
        LinearLayout card = PortalUi.card(this);
        PortalUi.topMargin(card, 12);
        TextView nameView = PortalUi.bodySemibold(this,
                name == null || name.trim().isEmpty()
                        ? "Mukuyu download" : name);
        nameView.setTextColor(BrandTokens.NAVY_HEADING);
        card.addView(nameView);
        String state = statusLabel(status, done, total)
                + detailSuffix(total, modified);
        TextView stateView = PortalUi.muted(this, state);
        stateView.setTextSize(12);
        PortalUi.topMargin(stateView, 4);
        card.addView(stateView);

        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        if (status == DownloadManager.STATUS_SUCCESSFUL) {
            Button open = button("Open");
            open.setOnClickListener(v -> openDownload(id));
            actions.addView(open, new LinearLayout.LayoutParams(0, dp(44), 1f));
            PortalUi.restyleButton(open, true);
            Button share = button("Share");
            share.setOnClickListener(v -> shareDownload(id));
            PortalUi.restyleButton(share, false);
            LinearLayout.LayoutParams shareParams = new LinearLayout.LayoutParams(0, dp(44), 1f);
            shareParams.setMargins(dp(8), 0, 0, 0);
            actions.addView(share, shareParams);
        } else if (status == DownloadManager.STATUS_FAILED) {
            Button retry = button("Retry");
            retry.setOnClickListener(v -> {
                try { retryDownload(id); loadDownloads(); }
                catch (Exception exception) { Toast.makeText(this, "Retry could not be started.", Toast.LENGTH_LONG).show(); }
            });
            PortalUi.restyleButton(retry, true);
            actions.addView(retry, new LinearLayout.LayoutParams(-1, dp(44)));
        }
        if (actions.getChildCount() > 0) {
            LinearLayout.LayoutParams actionsParams =
                    new LinearLayout.LayoutParams(-1, -2);
            actionsParams.topMargin = dp(12);
            card.addView(actions, actionsParams);
        }
        list.addView(card);
    }

    private void retryDownload(long id) {
        Cursor cursor = null;
        try {
            cursor = manager.query(new DownloadManager.Query().setFilterById(id));
            if (cursor == null || !cursor.moveToFirst()) throw new IllegalStateException("Download not found");
            int uriIndex = cursor.getColumnIndex(DownloadManager.COLUMN_URI);
            int titleIndex = cursor.getColumnIndex(DownloadManager.COLUMN_TITLE);
            int mimeIndex = cursor.getColumnIndex(DownloadManager.COLUMN_MEDIA_TYPE);
            if (uriIndex < 0) throw new IllegalStateException("Download URL not found");
            String source = cursor.getString(uriIndex);
            if (DownloadUrlPolicy.classify(source) != DownloadUrlPolicy.Kind.HTTPS) {
                throw new IllegalStateException("Only secure HTTPS downloads can be retried");
            }
            String title = titleIndex >= 0 ? cursor.getString(titleIndex) : "Mukuyu-download";
            String rawMime = mimeIndex >= 0 ? cursor.getString(mimeIndex) : null;
            String guessed = URLUtil.guessFileName(source, null, rawMime);
            String fileName = DownloadFilePolicy.ensureExtension(
                title == null || title.trim().isEmpty() ? guessed : title, rawMime);
            String mime = DownloadFilePolicy.normalizeMimeType(rawMime, fileName);
            String stamp = new java.text.SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT)
                .format(new java.util.Date());
            // Retry keeps the exact linked-document name from the website.
            DownloadManager.Request request = new DownloadManager.Request(Uri.parse(source));
            request.setTitle(fileName);
            request.setDescription("Retrying Mukuyu Junior School download");
            request.setMimeType(mime);
            request.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
            request.setAllowedOverMetered(true);
            request.setAllowedOverRoaming(false);
            request.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, "Mukuyu Junior School/" + fileName);
            String cookie = CookieManager.getInstance().getCookie(source);
            if (cookie != null && !cookie.isEmpty()) request.addRequestHeader("Cookie", cookie);
            String referer = PortalOriginPolicy.refererOriginFor(source);
            if (referer != null) request.addRequestHeader("Referer", referer);
            manager.enqueue(request);
        } finally {
            if (cursor != null) cursor.close();
        }
    }

    /** " · 1.2 MB · 21 Dec 2026" when Android knows them. */
    static String detailSuffix(long total, long modified) {
        StringBuilder out = new StringBuilder();
        if (total > 0) {
            out.append(" · ");
            if (total < 1024) out.append(total).append(" B");
            else if (total < 1024 * 1024)
                out.append(String.format(Locale.ROOT, "%.0f KB", total / 1024.0));
            else out.append(String.format(Locale.ROOT, "%.1f MB",
                    total / (1024.0 * 1024.0)));
        }
        if (modified > 0) {
            out.append(" · ").append(new java.text.SimpleDateFormat(
                    "d MMM yyyy", Locale.ROOT)
                    .format(new java.util.Date(modified)));
        }
        return out.toString();
    }

    private String statusLabel(int status, long done, long total) {
        if (status == DownloadManager.STATUS_SUCCESSFUL) return "Completed — available offline";
        if (status == DownloadManager.STATUS_FAILED) return "Failed — tap Retry";
        if (status == DownloadManager.STATUS_PENDING) return "Waiting to start";
        if (status == DownloadManager.STATUS_RUNNING) {
            if (done >= 0 && total > 0) return String.format(Locale.ROOT, "Downloading — %d%%", Math.min(100, done * 100 / total));
            return "Downloading";
        }
        if (status == DownloadManager.STATUS_PAUSED) return "Paused — Android will retry when possible";
        return "Download status unavailable";
    }

    /** content:// only: DownloadManager may hand back file://. */
    private Uri downloadContentUri(long id) {
        return ReportFileActions.contentUriForDownload(
                this, manager.getUriForDownloadedFile(id));
    }

    private void openDownload(long id) {
        Uri uri = downloadContentUri(id);
        if (uri == null) { Toast.makeText(this, "The file is no longer available.", Toast.LENGTH_LONG).show(); return; }
        String mime = DownloadFilePolicy.normalizeMimeType(
            manager.getMimeTypeForDownloadedFile(id), uri.getLastPathSegment());
        if (DownloadFilePolicy.isPdf(uri.getLastPathSegment(), mime)) {
            Intent pdf = new Intent(this, PdfViewerActivity.class)
                .setDataAndType(uri, "application/pdf")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(pdf);
            return;
        }
        Intent intent = new Intent(Intent.ACTION_VIEW).setDataAndType(uri, mime);
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try { startActivity(Intent.createChooser(intent, "Open with")); }
        catch (Exception exception) { Toast.makeText(this, "Install an app that can open this file type.", Toast.LENGTH_LONG).show(); }
    }

    private void shareDownload(long id) {
        Uri uri = downloadContentUri(id);
        if (uri == null) { Toast.makeText(this, "The file is no longer available.", Toast.LENGTH_LONG).show(); return; }
        String mime = DownloadFilePolicy.normalizeMimeType(
            manager.getMimeTypeForDownloadedFile(id), uri.getLastPathSegment());
        Intent intent = new Intent(Intent.ACTION_SEND).setType(mime);
        intent.putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        intent.setClipData(ClipData.newRawUri("", uri));
        try { startActivity(Intent.createChooser(intent, "Share file")); }
        catch (Exception exception) { Toast.makeText(this, "No sharing app is available.", Toast.LENGTH_LONG).show(); }
    }

    private void addMessage(String message) {
        LinearLayout card = PortalUi.card(this);
        PortalUi.topMargin(card, 12);
        card.addView(PortalUi.muted(this, message));
        list.addView(card);
    }

    private Button button(String label) {
        Button button = new Button(this);
        button.setText(label);
        button.setAllCaps(false);
        return button;
    }


    private int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }
}
