package com.mukuyujuniorschool.portal;

import android.app.Activity;
import android.app.DownloadManager;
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

import java.util.Locale;

/** Native, offline-capable view of files managed by Android DownloadManager. */
public final class DownloadsActivity extends Activity {
    private DownloadManager manager;
    private LinearLayout list;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        manager = (DownloadManager) getSystemService(DOWNLOAD_SERVICE);
        getWindow().setStatusBarColor(getResources().getColor(R.color.school_navy));
        getWindow().setNavigationBarColor(getResources().getColor(R.color.school_navy));

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(0xFFF7F9FC);

        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(12), dp(6), dp(8), dp(6));
        header.setBackgroundColor(getResources().getColor(R.color.school_navy));
        TextView title = text("Downloads", 18, 0xFFFFFFFF, true);
        header.addView(title, new LinearLayout.LayoutParams(0, dp(52), 1f));
        Button refresh = button("Refresh");
        refresh.setOnClickListener(v -> loadDownloads());
        header.addView(refresh, new LinearLayout.LayoutParams(dp(96), dp(48)));
        root.addView(header);

        ScrollView scroll = new ScrollView(this);
        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(dp(12), dp(12), dp(12), dp(20));
        scroll.addView(list);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1f));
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
                while (cursor.moveToNext()) {
                    count++;
                    long id = cursor.getLong(idIndex);
                    String name = titleIndex >= 0 ? cursor.getString(titleIndex) : "Mukuyu download";
                    int status = statusIndex >= 0 ? cursor.getInt(statusIndex) : -1;
                    long total = sizeIndex >= 0 ? cursor.getLong(sizeIndex) : -1;
                    long done = doneIndex >= 0 ? cursor.getLong(doneIndex) : -1;
                    addDownloadRow(id, name, status, done, total);
                }
            }
        } catch (Exception exception) {
            addMessage("Downloads could not be read. Try again.");
        } finally {
            if (cursor != null) cursor.close();
        }
        if (count == 0) addMessage("No downloads yet. Files saved from the school portal will appear here.");
    }

    private void addDownloadRow(long id, String name, int status, long done, long total) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(12), dp(10), dp(12), dp(10));
        card.setBackgroundColor(0xFFFFFFFF);
        LinearLayout.LayoutParams cardParams = new LinearLayout.LayoutParams(-1, -2);
        cardParams.setMargins(0, 0, 0, dp(10));
        card.setLayoutParams(cardParams);

        TextView nameView = text(name == null || name.trim().isEmpty() ? "Mukuyu download" : name, 16, 0xFF172B4D, true);
        card.addView(nameView);
        String state = statusLabel(status, done, total);
        TextView stateView = text(state, 13, 0xFF59677A, false);
        stateView.setPadding(0, dp(4), 0, dp(6));
        card.addView(stateView);

        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        if (status == DownloadManager.STATUS_SUCCESSFUL) {
            Button open = button("Open");
            open.setOnClickListener(v -> openDownload(id));
            actions.addView(open, new LinearLayout.LayoutParams(0, dp(44), 1f));
            Button share = button("Share");
            share.setOnClickListener(v -> shareDownload(id));
            LinearLayout.LayoutParams shareParams = new LinearLayout.LayoutParams(0, dp(44), 1f);
            shareParams.setMargins(dp(6), 0, 0, 0);
            actions.addView(share, shareParams);
        } else if (status == DownloadManager.STATUS_FAILED) {
            Button retry = button("Retry");
            retry.setOnClickListener(v -> {
                try { retryDownload(id); loadDownloads(); }
                catch (Exception exception) { Toast.makeText(this, "Retry could not be started.", Toast.LENGTH_LONG).show(); }
            });
            actions.addView(retry, new LinearLayout.LayoutParams(-1, dp(44)));
        }
        if (actions.getChildCount() > 0) card.addView(actions);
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
            fileName = DownloadFilePolicy.uniqueFilename(fileName, stamp);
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

    private void openDownload(long id) {
        Uri uri = manager.getUriForDownloadedFile(id);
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
        Uri uri = manager.getUriForDownloadedFile(id);
        if (uri == null) { Toast.makeText(this, "The file is no longer available.", Toast.LENGTH_LONG).show(); return; }
        String mime = DownloadFilePolicy.normalizeMimeType(
            manager.getMimeTypeForDownloadedFile(id), uri.getLastPathSegment());
        Intent intent = new Intent(Intent.ACTION_SEND).setType(mime);
        intent.putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try { startActivity(Intent.createChooser(intent, "Share file")); }
        catch (Exception exception) { Toast.makeText(this, "No sharing app is available.", Toast.LENGTH_LONG).show(); }
    }

    private void addMessage(String message) {
        TextView view = text(message, 15, 0xFF59677A, false);
        view.setPadding(dp(8), dp(20), dp(8), dp(20));
        list.addView(view);
    }

    private Button button(String label) {
        Button button = new Button(this);
        button.setText(label);
        button.setAllCaps(false);
        return button;
    }

    private TextView text(String value, int size, int color, boolean bold) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        if (bold) view.setTypeface(null, 1);
        return view;
    }

    private int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }
}
