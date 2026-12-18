package com.mukuyujuniorschool.portal.shell;

import android.content.Context;
import android.graphics.Typeface;
import android.view.Gravity;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TableLayout;
import android.widget.TableRow;
import android.widget.TextView;
import java.util.List;

/**
 * Desktop-density table for marks/marklists/analysis (design section
 * 6): sticky header row, horizontal scrolling for wide tables,
 * compact/comfortable density, zoom 0.8x–1.6x via text scaling, brand
 * tokens, and TalkBack descriptions per row. No clipped columns: the
 * table sizes to content and scrolls instead.
 */
public final class DenseTableView extends LinearLayout {
    public static final float MIN_ZOOM = 0.8f;
    public static final float MAX_ZOOM = 1.6f;

    private final TableLayout headerTable;
    private final TableLayout bodyTable;
    private boolean compact;
    private float zoom = 1.0f;
    private String[] headers = new String[0];
    private List<String[]> rows;

    public DenseTableView(Context context) {
        super(context);
        setOrientation(VERTICAL);
        setBackgroundColor(BrandTokens.CARD);

        HorizontalScrollView headerScroll = new HorizontalScrollView(context);
        headerScroll.setHorizontalScrollBarEnabled(false);
        headerTable = new TableLayout(context);
        headerTable.setBackgroundColor(BrandTokens.NAVY);
        headerScroll.addView(headerTable);
        addView(headerScroll, new LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        ScrollView vertical = new ScrollView(context);
        HorizontalScrollView bodyScroll = new HorizontalScrollView(context);
        bodyTable = new TableLayout(context);
        bodyScroll.addView(bodyTable);
        vertical.addView(bodyScroll);
        addView(vertical, new LayoutParams(
                LayoutParams.MATCH_PARENT, 0, 1f));

        // Keep header and body horizontally in step (sticky header).
        bodyScroll.getViewTreeObserver().addOnScrollChangedListener(() ->
                headerScroll.scrollTo(bodyScroll.getScrollX(), 0));
    }

    public void setData(String[] headers, List<String[]> rows) {
        this.headers = headers == null ? new String[0] : headers;
        this.rows = rows;
        render();
    }

    public void setCompact(boolean compact) {
        this.compact = compact;
        render();
    }

    public boolean isCompact() { return compact; }

    /** Pinch/button zoom, clamped to the design range. */
    public void setZoom(float zoom) {
        this.zoom = Math.max(MIN_ZOOM, Math.min(MAX_ZOOM, zoom));
        render();
    }

    public float zoom() { return zoom; }

    private void render() {
        headerTable.removeAllViews();
        bodyTable.removeAllViews();
        TableRow headerRow = new TableRow(getContext());
        for (String header : headers) {
            headerRow.addView(cell(header, true));
        }
        headerTable.addView(headerRow);
        if (rows == null) return;
        int index = 0;
        for (String[] row : rows) {
            TableRow tableRow = new TableRow(getContext());
            tableRow.setBackgroundColor(
                    index % 2 == 0 ? BrandTokens.CARD : BrandTokens.PAPER);
            StringBuilder description = new StringBuilder();
            for (int i = 0; i < row.length; i++) {
                tableRow.addView(cell(row[i], false));
                if (i < headers.length) {
                    if (description.length() > 0) description.append(", ");
                    description.append(headers[i]).append(": ").append(row[i]);
                }
            }
            tableRow.setContentDescription(description.toString());
            bodyTable.addView(tableRow);
            index++;
        }
    }

    private TextView cell(String text, boolean header) {
        TextView view = new TextView(getContext());
        view.setText(text == null ? "" : text);
        view.setTextSize((compact ? 12f : 14f) * zoom);
        view.setTextColor(header ? BrandTokens.ON_NAVY : BrandTokens.INK);
        if (header) view.setTypeface(Typeface.DEFAULT_BOLD);
        view.setGravity(Gravity.CENTER_VERTICAL);
        int horizontal = dp(compact ? 8 : 12);
        int vertical = dp(compact ? 4 : 8);
        view.setPadding(horizontal, vertical, horizontal, vertical);
        view.setMinHeight(dp(compact ? 32 : 48));
        view.setMinWidth(dp(72));
        return view;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
