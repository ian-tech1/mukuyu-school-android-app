package com.mukuyujuniorschool.portal.shell;

import android.content.Context;
import android.view.Gravity;
import android.view.View;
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
 *
 * <p>Shell-wiring tranche: rows are focusable with a single spoken
 * description (header: value pairs) so TalkBack users on the Redmi
 * 14C can move row by row instead of cell by cell; zoom changes are
 * announced; comfortable density keeps 48dp row height. Pinch zoom is
 * deliberately not faked here — the shell provides labelled zoom
 * in/out buttons, which are also the accessible path.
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
        // Portal table wrapper: rounded-md, border-line, bg-card.
        setBackground(PortalUi.rounded(BrandTokens.CARD, BrandTokens.LINE,
                PortalUi.RADIUS_MD, context));
        setClipToOutline(true);

        HorizontalScrollView headerScroll = new HorizontalScrollView(context);
        headerScroll.setHorizontalScrollBarEnabled(false);
        headerTable = new TableLayout(context);
        headerTable.setBackgroundColor(BrandTokens.PAPER);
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

    /** Button zoom, clamped to the design range and announced. */
    public void setZoom(float zoom) {
        float clamped = Math.max(MIN_ZOOM, Math.min(MAX_ZOOM, zoom));
        boolean changed = clamped != this.zoom;
        this.zoom = clamped;
        render();
        if (changed) {
            announceForAccessibility("Table zoom "
                    + Math.round(clamped * 100) + " percent");
        }
    }

    public float zoom() { return zoom; }

    private void render() {
        headerTable.removeAllViews();
        bodyTable.removeAllViews();
        TableRow headerRow = new TableRow(getContext());
        StringBuilder headerDescription = new StringBuilder("Columns: ");
        for (int i = 0; i < headers.length; i++) {
            headerRow.addView(cell(headers[i], true));
            if (i > 0) headerDescription.append(", ");
            headerDescription.append(headers[i]);
        }
        headerRow.setContentDescription(headerDescription.toString());
        headerRow.setFocusable(true);
        headerTable.addView(headerRow);
        if (rows == null) return;
        int index = 0;
        for (String[] row : rows) {
            TableRow tableRow = new TableRow(getContext());
            tableRow.setBackgroundColor(BrandTokens.CARD);
            StringBuilder description = new StringBuilder();
            description.append("Row ").append(index + 1).append(" of ")
                    .append(rows.size()).append(". ");
            for (int i = 0; i < row.length; i++) {
                TextView cell = cell(row[i], false);
                // Row speaks as one unit; cells are not separate stops.
                cell.setImportantForAccessibility(
                        View.IMPORTANT_FOR_ACCESSIBILITY_NO);
                tableRow.addView(cell);
                if (i < headers.length) {
                    if (i > 0) description.append(", ");
                    description.append(headers[i]).append(": ")
                            .append(row[i] == null ? "blank" : row[i]);
                }
            }
            tableRow.setContentDescription(description.toString());
            tableRow.setFocusable(true);
            tableRow.setMinimumHeight(dp(compact ? 32 : 48));
            bodyTable.addView(tableRow);
            index++;
        }
    }

    private TextView cell(String text, boolean header) {
        TextView view = new TextView(getContext());
        view.setText(header && text != null
                ? text.toUpperCase(java.util.Locale.US)
                : text == null ? "" : text);
        view.setTextSize((header ? 12f : compact ? 12f : 14f) * zoom);
        view.setTextColor(header ? BrandTokens.MUTED : BrandTokens.INK);
        view.setTypeface(PortalUi.sans(getContext(), header ? 600 : 400));
        if (header) view.setLetterSpacing(0.05f);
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
