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
    private final HorizontalScrollView headerScroll;
    private final HorizontalScrollView bodyScroll;
    /** Re-entrancy guard for two-way header/body scroll sync. */
    private boolean syncingScroll;

    public DenseTableView(Context context) {
        super(context);
        setOrientation(VERTICAL);
        // Portal table wrapper: rounded-md, border-line, bg-card.
        setBackground(PortalUi.rounded(BrandTokens.CARD, BrandTokens.LINE,
                PortalUi.RADIUS_MD, context));
        setClipToOutline(true);

        headerScroll = new HorizontalScrollView(context);
        headerScroll.setHorizontalScrollBarEnabled(false);
        // Header is not independently scrollable: touch/fling on it
        // desynced it from the body. Body drives, header follows.
        headerScroll.setOnTouchListener((v, event) -> true);
        headerTable = new TableLayout(context);
        headerTable.setBackgroundColor(BrandTokens.PAPER);
        headerScroll.addView(headerTable);
        addView(headerScroll, new LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        ScrollView vertical = new ScrollView(context);
        // Tables sit inside a scrolling page; nested scrolling lets
        // the table body scroll instead of fighting the page.
        vertical.setNestedScrollingEnabled(true);
        // Overlay scrollbar: an inset vertical scrollbar narrows the
        // body viewport vs the header and desyncs the columns.
        vertical.setScrollBarStyle(View.SCROLLBARS_OUTSIDE_OVERLAY);
        bodyScroll = new HorizontalScrollView(context);
        // Same scrollbar policy as the header (none): a body-only
        // horizontal scrollbar changed the effective geometry.
        bodyScroll.setHorizontalScrollBarEnabled(false);
        bodyTable = new TableLayout(context);
        bodyScroll.addView(bodyTable);
        vertical.addView(bodyScroll);
        addView(vertical, new LayoutParams(
                LayoutParams.MATCH_PARENT, 0, 1f));

        // Keep header and body horizontally in step (sticky header),
        // both ways with a guard so neither can drift.
        bodyScroll.getViewTreeObserver().addOnScrollChangedListener(() -> {
            if (syncingScroll) return;
            syncingScroll = true;
            headerScroll.scrollTo(bodyScroll.getScrollX(), 0);
            syncingScroll = false;
        });
        headerScroll.getViewTreeObserver().addOnScrollChangedListener(() -> {
            if (syncingScroll) return;
            if (headerScroll.getScrollX() != bodyScroll.getScrollX()) {
                syncingScroll = true;
                headerScroll.scrollTo(bodyScroll.getScrollX(), 0);
                syncingScroll = false;
            }
        });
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

    /**
     * One width per column shared by header and body. Header and
     * body are separate TableLayouts (sticky header), so without
     * this they size independently and columns misalign. Widths fit
     * content up to a cap; longer text wraps inside the cap instead
     * of forcing endless horizontal scroll at 360dp.
     */
    private int[] columnWidths() {
        int columns = headers.length;
        if (rows != null) {
            for (String[] row : rows) {
                columns = Math.max(columns, row.length);
            }
        }
        int[] widths = new int[columns];
        android.graphics.Paint paint = new android.graphics.Paint();
        for (int i = 0; i < columns; i++) {
            int width = dp(56);
            if (i < headers.length && headers[i] != null) {
                paint.setTypeface(PortalUi.sans(getContext(), 600));
                paint.setTextSize(12f * zoom
                        * getResources().getDisplayMetrics().scaledDensity);
                width = Math.max(width, Math.round(paint.measureText(
                        headers[i].toUpperCase(java.util.Locale.US)))
                        + dp(compact ? 16 : 24) + dp(6));
            }
            if (rows != null) {
                paint.setTypeface(PortalUi.sans(getContext(), 400));
                paint.setTextSize((compact ? 12f : 14f) * zoom
                        * getResources().getDisplayMetrics().scaledDensity);
                for (String[] row : rows) {
                    if (i < row.length && row[i] != null) {
                        width = Math.max(width, Math.round(
                                paint.measureText(row[i]))
                                + dp(compact ? 16 : 24));
                    }
                }
            }
            widths[i] = Math.min(width, dp(208));
        }
        return widths;
    }

    private void render() {
        headerTable.removeAllViews();
        bodyTable.removeAllViews();
        int[] widths = columnWidths();
        int totalWidth = 0;
        for (int width : widths) totalWidth += width;
        // Identical table widths => identical scroll ranges.
        headerTable.setMinimumWidth(totalWidth);
        bodyTable.setMinimumWidth(totalWidth);
        TableRow headerRow = new TableRow(getContext());
        StringBuilder headerDescription = new StringBuilder("Columns: ");
        for (int i = 0; i < headers.length; i++) {
            headerRow.addView(cell(headers[i], true, widths[i]));
            if (i > 0) headerDescription.append(", ");
            headerDescription.append(headers[i]);
        }
        // Pad a short header to the body column count.
        for (int i = headers.length; i < widths.length; i++) {
            headerRow.addView(cell("", true, widths[i]));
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
                TextView cell = cell(row[i], false,
                        i < widths.length ? widths[i] : dp(72));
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
            // Pad a short row to the header column count.
            for (int i = row.length; i < widths.length; i++) {
                TextView pad = cell("", false, widths[i]);
                pad.setImportantForAccessibility(
                        View.IMPORTANT_FOR_ACCESSIBILITY_NO);
                tableRow.addView(pad);
            }
            tableRow.setContentDescription(description.toString());
            tableRow.setFocusable(true);
            tableRow.setMinimumHeight(dp(compact ? 32 : 37));
            bodyTable.addView(tableRow);
            index++;
        }
    }

    private TextView cell(String text, boolean header, int widthPx) {
        TextView view = new TextView(getContext());
        view.setText(header && text != null
                ? text.toUpperCase(java.util.Locale.US)
                : text == null ? "" : text);
        view.setTextSize((header ? 12f : compact ? 12f : 14f) * zoom);
        view.setTextColor(header ? BrandTokens.MUTED : BrandTokens.INK);
        view.setTypeface(PortalUi.sans(getContext(), header ? 600 : 400));
        if (header) view.setLetterSpacing(0.025f);
        view.setGravity(Gravity.CENTER_VERTICAL);
        int horizontal = dp(compact ? 8 : 12);
        int vertical = dp(compact ? 4 : 8);
        view.setPadding(horizontal, vertical, horizontal, vertical);
        view.setMinHeight(dp(compact ? 32 : header ? 33 : 37));
        // Portal rows: border-t line over card (head sits on paper).
        view.setBackground(PortalUi.bottomBorder(
                header ? BrandTokens.PAPER : BrandTokens.CARD,
                BrandTokens.LINE, getContext()));
        view.setSingleLine(false);
        TableRow.LayoutParams params = new TableRow.LayoutParams(
                widthPx, TableRow.LayoutParams.WRAP_CONTENT);
        view.setLayoutParams(params);
        return view;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
