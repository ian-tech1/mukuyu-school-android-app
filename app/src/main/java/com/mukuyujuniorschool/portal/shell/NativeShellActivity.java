package com.mukuyujuniorschool.portal.shell;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;

/**
 * Native shell (design section 6): one shell online and offline,
 * WebView becomes a tab content type. Bottom navigation + More,
 * role-filtered tabs, persistent sync-status header, per-tab routing
 * with honest internet-required states, back-stack and process-death
 * restoration of the selected tab.
 *
 * FLAG-GATED: if the shell flag is off this activity finishes
 * immediately, and nothing in production launches it yet. Tab content
 * surfaces land module by module behind TabRouter flags; until a tab
 * is native it resolves to WebView-online or internet-required, never
 * a fake offline screen.
 */
public final class NativeShellActivity extends Activity {
    public static final String EXTRA_ROLE = "shell_role";
    public static final String EXTRA_ONLINE = "shell_online";
    private static final String STATE_TAB = "shell_selected_tab";

    private String role = "teacher";
    private boolean online;
    private TabRouter router = TabRouter.defaults();
    private SyncStatusView syncStatusView;
    private FrameLayout content;
    private LinearLayout bottomBar;
    private String selectedRouteKey = "home";
    private final List<String> backStack = new ArrayList<String>();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (!ShellFlags.fromContext(this).shellEnabled()) {
            finish();
            return;
        }
        if (getIntent() != null) {
            String intentRole = getIntent().getStringExtra(EXTRA_ROLE);
            if (intentRole != null) role = intentRole;
            online = getIntent().getBooleanExtra(EXTRA_ONLINE, false);
        }
        SharedPreferences prefs = getSharedPreferences(ShellFlags.PREFS, MODE_PRIVATE);
        router = TabRouter.fromJson(prefs.getString(ShellFlags.KEY_TAB_ROUTES_JSON, null));
        if (savedInstanceState != null) {
            String restored = savedInstanceState.getString(STATE_TAB);
            if (restored != null) selectedRouteKey = restored;
        }

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BrandTokens.PAPER);

        syncStatusView = new SyncStatusView(this);
        root.addView(syncStatusView);

        content = new FrameLayout(this);
        root.addView(content, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        bottomBar = new LinearLayout(this);
        bottomBar.setOrientation(LinearLayout.HORIZONTAL);
        bottomBar.setBackgroundColor(BrandTokens.NAVY);
        root.addView(bottomBar);

        setContentView(root);
        buildBottomBar();
        selectTab(selectedRouteKey, false);
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putString(STATE_TAB, selectedRouteKey);
    }

    @Override
    public void onBackPressed() {
        if (!backStack.isEmpty()) {
            String previous = backStack.remove(backStack.size() - 1);
            selectTab(previous, false);
            return;
        }
        super.onBackPressed();
    }

    /** Visible for tests and provisioning wiring. */
    public String selectedRouteKey() { return selectedRouteKey; }

    public void selectTab(String routeKey, boolean pushBackStack) {
        ShellTabs.Tab tab = ShellTabs.byRouteKey(routeKey);
        if (tab == null || !tab.visibleFor(role)) return;
        if (pushBackStack && !routeKey.equals(selectedRouteKey)) {
            backStack.add(selectedRouteKey);
        }
        selectedRouteKey = routeKey;
        content.removeAllViews();
        content.addView(tabContent(tab), new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT));
        buildBottomBar();
    }

    private TextView tabContent(ShellTabs.Tab tab) {
        TabRouter.Resolution resolution = router.resolve(tab.routeKey, online);
        String message;
        switch (resolution) {
            case NATIVE:
                message = tab.title + " (native)";
                break;
            case NATIVE_READONLY:
                message = tab.title + " — offline, read-only. "
                        + "Changes need an internet connection.";
                break;
            case WEBVIEW_ONLINE:
                message = tab.title + " opens in the school portal.";
                break;
            case HIDDEN:
                message = tab.title + " is not available for your role.";
                break;
            case INTERNET_REQUIRED:
            default:
                message = tab.title + " needs an internet connection. "
                        + "It is not available offline yet.";
                break;
        }
        TextView view = new TextView(this);
        view.setText(message);
        view.setTextColor(BrandTokens.INK);
        view.setTextSize(16);
        view.setGravity(Gravity.CENTER);
        int padding = dp(24);
        view.setPadding(padding, padding, padding, padding);
        view.setContentDescription(message);
        return view;
    }

    private void buildBottomBar() {
        bottomBar.removeAllViews();
        List<ShellTabs.Tab> visible = ShellTabs.visibleFor(role);
        List<ShellTabs.Tab> primary = new ArrayList<ShellTabs.Tab>();
        final List<ShellTabs.Tab> more = new ArrayList<ShellTabs.Tab>();
        for (ShellTabs.Tab tab : visible) {
            if (tab.primary && primary.size() < 4) primary.add(tab);
            else more.add(tab);
        }
        for (ShellTabs.Tab tab : primary) {
            bottomBar.addView(navButton(tab.title, tab.routeKey.equals(selectedRouteKey),
                    () -> selectTab(tab.routeKey, true)));
        }
        if (!more.isEmpty()) {
            bottomBar.addView(navButton("More", false, () -> showMore(more)));
        }
    }

    private Button navButton(String label, boolean selected, Runnable action) {
        Button button = new Button(this);
        button.setText(label);
        button.setTextSize(12);
        button.setMinHeight(dp(48));
        button.setTextColor(selected ? BrandTokens.BRASS_SOFT : BrandTokens.ON_NAVY);
        if (selected) button.setTypeface(Typeface.DEFAULT_BOLD);
        button.setBackgroundColor(BrandTokens.NAVY);
        button.setContentDescription(label + (selected ? ", selected tab" : " tab"));
        button.setOnClickListener(view -> action.run());
        button.setLayoutParams(new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        return button;
    }

    private void showMore(final List<ShellTabs.Tab> more) {
        String[] titles = new String[more.size()];
        for (int i = 0; i < more.size(); i++) titles[i] = more.get(i).title;
        new AlertDialog.Builder(this)
                .setTitle("More")
                .setItems(titles, (dialog, which) ->
                        selectTab(more.get(which).routeKey, true))
                .show();
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
