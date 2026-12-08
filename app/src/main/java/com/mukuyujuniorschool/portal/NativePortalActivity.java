package com.mukuyujuniorschool.portal;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import org.json.JSONException;

import java.util.List;

/**
 * Stage-1 native host. It is intentionally a shell until each tab has a typed
 * repository and parity-tested implementation. It never invents workspace data.
 */
public final class NativePortalActivity extends Activity {
    private NativeWorkspaceDto workspace;
    private TextView title;
    private TextView message;
    private ProgressBar loading;
    private LinearLayout tabStrip;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().setStatusBarColor(getResources().getColor(R.color.school_navy));
        getWindow().setNavigationBarColor(getResources().getColor(R.color.school_navy));
        setContentView(R.layout.activity_native_portal);
        title = findViewById(R.id.native_content_title);
        message = findViewById(R.id.native_content_message);
        loading = findViewById(R.id.native_loading);
        tabStrip = findViewById(R.id.native_tab_strip);

        try {
            String handoff = getIntent().getStringExtra(NativeSessionStore.EXTRA_WORKSPACE_JSON);
            if (handoff != null) {
                NativeWorkspaceDto candidate = NativeWorkspaceDto.parse(handoff);
                NativeSessionStore.acceptHandoff(this, getIntent());
                workspace = candidate;
            } else {
                workspace = NativeSessionStore.read(this);
            }
            renderAuthorizedShell();
        } catch (JSONException exception) {
            renderHandoffPending();
        }
    }

    private void renderAuthorizedShell() {
        TextView actor = findViewById(R.id.native_actor_label);
        actor.setText(workspace.fullName + " · " + workspace.role);
        findViewById(R.id.native_connection_status).setContentDescription("Authorized native portal workspace");
        List<NativePortalTab> tabs = NativePortalTab.visibleTabs(workspace);
        if (tabs.isEmpty()) {
            renderMessage("No authorized portal views", "The server returned no active views for this account. Reconnect to revalidate access.");
            return;
        }
        for (NativePortalTab tab : tabs) {
            Button button = new Button(this);
            button.setAllCaps(false);
            button.setText(tab.title());
            button.setTextColor(Color.WHITE);
            button.setTextSize(12);
            button.setMinHeight(dp(42));
            button.setOnClickListener(view -> selectTab(tab));
            tabStrip.addView(button, new LinearLayout.LayoutParams(-2, dp(46)));
        }
        selectTab(tabs.get(0));
        findViewById(R.id.native_sync_status).setOnClickListener(view ->
            renderMessage("Automatic synchronization", "Native repositories and endpoint-specific mutation queues will report pending, synced, and conflict states here. No unsupported action is replayed automatically."));
    }

    private void selectTab(NativePortalTab tab) {
        loading.setVisibility(View.GONE);
        title.setText(tab.title());
        message.setText("This native tab is registered and role-gated. Its typed repository and parity-tested business workflow will be enabled in the corresponding rebuild stage. Until then, use the normal desktop portal fallback for this view.");
        ((TextView) findViewById(R.id.native_sync_status)).setText("Native foundation · " + tab.routeKey() + " · desktop fallback remains available");
    }

    private void renderHandoffPending() {
        ((TextView) findViewById(R.id.native_actor_label)).setText("Typed session handoff required");
        for (NativePortalTab ignored : NativePortalTab.values()) { }
        renderMessage("Native workspace not activated", "This build preserves the production desktop portal until a server-authorized Workspace handoff and the tab’s typed API contract have been validated. No placeholder school or actor data is shown.");
        Button fallback = new Button(this);
        fallback.setAllCaps(false);
        fallback.setText("Continue to desktop portal");
        fallback.setOnClickListener(view -> openDesktopPortal());
        ((LinearLayout) findViewById(R.id.native_content)).addView(fallback, new LinearLayout.LayoutParams(-2, dp(52)));
    }

    private void renderMessage(String heading, String body) {
        loading.setVisibility(View.GONE);
        title.setText(heading);
        message.setText(body);
    }

    private void openDesktopPortal() {
        Intent intent = new Intent(this, MainActivity.class);
        intent.putExtra("force_desktop_portal", true);
        startActivity(intent);
        finish();
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
