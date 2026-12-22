package com.mukuyujuniorschool.portal;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.os.Bundle;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Spinner;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import com.mukuyujuniorschool.portal.shell.BrandTokens;
import com.mukuyujuniorschool.portal.shell.PortalUi;
import java.util.ArrayList;
import java.util.List;

/** Stage-2 native read-only parity host backed only by the validated encrypted cache. */
public final class NativePortalActivity extends Activity {
    private static final long AUTHORIZED_MODULE_MAX_AGE_MS = 7L * 24L * 60L * 60L * 1000L;
    private NativeWorkspaceDto workspace;
    private JSONObject cachedWorkspace;
    private JSONObject offlineSnapshot;
    private NativeWorkspaceAnalytics analytics;
    private TextView title;
    private TextView message;
    private View loading;
    private LinearLayout tabStrip;
    private LinearLayout rows;
    private Spinner yearPicker;
    private Spinner termPicker;
    private Spinner gradePicker;
    private Spinner streamPicker;
    private NativePortalTab selectedTab;
    private String selectedYear="", selectedTerm="", selectedGrade="", selectedStream="";
    private String learnerSearchQuery="";
    private UpdateManager updateManager;

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().setStatusBarColor(BrandTokens.NAVY);
        getWindow().setNavigationBarColor(BrandTokens.NAVY);
        setContentView(R.layout.activity_native_portal);
        PortalUi.applySystemBarInsets(findViewById(R.id.native_portal_root));
        title=findViewById(R.id.native_content_title); message=findViewById(R.id.native_content_message);
        PortalUi.restyleText(title, 30, 600, BrandTokens.NAVY_HEADING, true);
        PortalUi.restyleText(message, 14, 400, BrandTokens.MUTED_IN_CARD, false);
        PortalUi.restyleText((TextView) findViewById(R.id.native_sync_status), 14, 400, BrandTokens.AMBER_TEXT, false);
        loading=findViewById(R.id.native_loading); tabStrip=findViewById(R.id.native_tab_strip); rows=findViewById(R.id.native_content_rows);
        // ANR round 2: decrypting + validating the multi-MB workspace
        // and building analytics in onCreate froze offline cold starts.
        // Load on a background thread; render on the UI thread.
        if (loading != null) loading.setVisibility(View.VISIBLE);
        new Thread(() -> {
        try {
            OfflineCacheStore store=new OfflineCacheStore(getApplicationContext());
            String launchHandoff=getIntent().getStringExtra(NativeSessionStore.EXTRA_WORKSPACE_JSON);
            String handoff=store.getAuthorizedWorkspace();
            if (launchHandoff!=null && !launchHandoff.trim().isEmpty()) {
                JSONObject incoming=new JSONObject(launchHandoff);
                String incomingActor=incoming.optString("actorId", "");
                if (incomingActor.isEmpty()) throw new JSONException("The signed-in account identifier is missing.");
                AuthorizedWorkspaceValidator.validate(incomingActor, launchHandoff);
                if (handoff==null || handoff.trim().isEmpty()) {
                    store.saveAuthorizedWorkspace(incomingActor, launchHandoff);
                    handoff=store.getAuthorizedWorkspace();
                } else {
                    JSONObject persisted=new JSONObject(handoff);
                    String persistedActor=persisted.optString("actorId", "");
                    if (!incomingActor.equals(persistedActor)) {
                        throw new JSONException("The signed-in account does not match this phone's saved offline workspace. Return to the portal to confirm the account before opening offline records.");
                    }
                }
            }
            if (handoff!=null && !handoff.trim().isEmpty()) {
                JSONObject envelope=new JSONObject(handoff);
                String actorId=envelope.optString("actorId", "");
                if (actorId.isEmpty()) throw new JSONException("The cached account identifier is missing.");
                AuthorizedWorkspaceValidator.validate(actorId, handoff);
                if (store.getAuthorizedWorkspace()==null) store.saveAuthorizedWorkspace(actorId, handoff);
                loadCachedWorkspace(handoff);
                String paired=store.getSnapshotForActor(workspace.actorId);
                String pairedSavedAt=store.getSavedAtForActor(workspace.actorId);
                String workspaceSavedAt=store.getAuthorizedWorkspaceSavedAt();
                if (paired!=null && OfflineSnapshotSelectionPolicy.shouldUsePairedSnapshot(true, pairedSavedAt, workspaceSavedAt)) {
                    JSONObject refreshed=new JSONObject(paired);
                    OfflineSnapshotValidator.validate(refreshed);
                    offlineSnapshot=refreshed;
                }
            } else {
                throw new JSONException("No validated offline workspace is available.");
            }
            store.close();
            analytics=new NativeWorkspaceAnalytics(offlineSnapshot,cachedWorkspace);
            runOnUiThread(() -> {
                if (loading != null) loading.setVisibility(View.GONE);
                if (!isFinishing() && !isDestroyed()) renderAuthorizedShell();
            });
        } catch(Exception exception) {
            String failure = exception.getMessage();
            runOnUiThread(() -> {
                if (loading != null) loading.setVisibility(View.GONE);
                if (!isFinishing() && !isDestroyed()) renderHandoffPending(failure);
            });
        }
        }, "mukuyu-native-portal-load").start();
    }

    @Override protected void onStart() {
        super.onStart();
        // The native offline portal can be the first activity shown after a cold start.
        // Schedule from here as well as MainActivity so cached users do not need to open
        // the website or press a sync button before background refresh begins.
        if (analytics != null) {
            try {
                OfflineSyncWorker.schedulePeriodic(this);
                if (isNetworkAvailable()) OfflineSyncWorker.schedule(this);
            } catch (RuntimeException exception) {
                android.util.Log.w("MukuyuOffline", "Automatic native-portal sync scheduling failed ("
                    + exception.getClass().getSimpleName() + ").");
            }
            if (isNetworkAvailable()) checkForPublishedUpdate();
        }
    }

    private void loadCachedWorkspace(String raw) throws Exception {
        if(raw==null || raw.trim().isEmpty()) throw new JSONException("No validated offline workspace is available.");
        JSONObject envelope=new JSONObject(raw); String actorId=envelope.optString("actorId", "");
        envelope=AuthorizedWorkspaceValidator.validate(actorId, raw);
        cachedWorkspace=envelope.optJSONObject("workspace"); offlineSnapshot=envelope.optJSONObject("offlineSnapshot");
        if(cachedWorkspace==null || offlineSnapshot==null) throw new JSONException("The cached workspace is incomplete.");
        JSONObject nativeView=new JSONObject().put("me",cachedWorkspace.optJSONObject("me")).put("roleAccess",cachedWorkspace.optJSONObject("roleAccess"));
        workspace=NativeWorkspaceDto.parse(nativeView.toString()); NativeSessionStore.acceptActor(this,workspace.actorId);
    }

    private void renderAuthorizedShell() {
        ((TextView)findViewById(R.id.native_actor_label)).setText(workspace.fullName+" · "+workspace.role);
        findViewById(R.id.native_connection_status).setContentDescription("Authorized native portal workspace");
        List<NativePortalTab> tabs=NativePortalTab.visibleTabs(workspace);
        if(tabs.isEmpty()){ renderMessage("No authorized portal views","The server returned no active views for this account. Reconnect to revalidate access."); return; }
        for(final NativePortalTab tab:tabs){ Button button=new Button(this); button.setAllCaps(false); button.setText(tab.title()); button.setTag(tab); button.setTextSize(14); button.setTypeface(PortalUi.sans(this,600)); button.setPadding(dp(16),dp(10),dp(16),dp(10)); button.setElevation(0); button.setStateListAnimator(null); button.setOnClickListener(v->selectTab(tab)); LinearLayout.LayoutParams bp=new LinearLayout.LayoutParams(-2,dp(40)); bp.rightMargin=dp(8); tabStrip.addView(button,bp); }
        buildSelectors(); selectTab(tabs.get(0));
        TextView sync=findViewById(R.id.native_sync_status); sync.setText(buildSyncStatus()); sync.setOnClickListener(v->renderMessage("Synchronization",buildSyncStatus()+". Reconnect to send approved queued changes and refresh this account-bound workspace."));
    }

    private void checkForPublishedUpdate() {
        if (updateManager == null) updateManager = new UpdateManager(this);
        updateManager.checkForUpdates(true, result -> {
            if (!result.isSuccess() || result.metadata == null) return;
            if (UpdaterUtils.compareVersions(result.metadata.tag, updateManager.getInstalledVersionName()) <= 0) return;
            TextView sync=findViewById(R.id.native_sync_status);
            sync.setText("App update available: " + result.metadata.tag + " · tap to review");
            sync.setOnClickListener(v -> startActivity(new Intent(this, UpdatesActivity.class)));
        });
    }

    private void buildSelectors() {
        yearPicker=addPicker("Academic year", values("academicYears","name")); termPicker=addPicker("Term", values("terms","name"));
        gradePicker=addPicker("Grade", values("grades","name")); streamPicker=addPicker("Stream", values("streams","name"));
        selectedYear=firstId("academicYears"); selectedTerm=firstId("terms");
        if(selectedYear.isEmpty()) selectedYear=analytics.activeYearId();
        attachSelector(yearPicker, "academicYears"); attachSelector(termPicker,"terms"); attachSelector(gradePicker,"grades"); attachSelector(streamPicker,"streams");
    }

    private Spinner addPicker(String label,List<String> values) {
        TextView caption=PortalUi.filterLabel(this,label); caption.setPadding(0,dp(12),0,dp(4)); ((LinearLayout)findViewById(R.id.native_content_panel)).addView(caption);
        Spinner spinner=new Spinner(this); PortalUi.styleSpinner(spinner); spinner.setAdapter(PortalUi.spinnerAdapter(this,values)); ((LinearLayout)findViewById(R.id.native_content_panel)).addView(spinner,new LinearLayout.LayoutParams(-1,dp(44))); return spinner;
    }
    private void attachSelector(Spinner spinner,final String key) { spinner.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener(){ public void onNothingSelected(android.widget.AdapterView<?> p){} public void onItemSelected(android.widget.AdapterView<?> p,View v,int pos,long id){ String value=firstId(key); JSONArray a=offlineSnapshot.optJSONArray(key); int rowIndex=("grades".equals(key)||"streams".equals(key))?pos-1:pos; if(a!=null && rowIndex>=0 && rowIndex<a.length()) value=a.optJSONObject(rowIndex)==null?value:a.optJSONObject(rowIndex).optString("id",value); if("academicYears".equals(key)) selectedYear=value; else if("terms".equals(key)) selectedTerm=value; else if("grades".equals(key)) selectedGrade=pos==0?"":value; else if("streams".equals(key)) selectedStream=pos==0?"":value; if(selectedTab!=null) renderTab(selectedTab); }}); }

    private void selectTab(NativePortalTab tab) { selectedTab=tab; loading.setVisibility(View.GONE); title.setText(tab.title()); for(int i=0;i<tabStrip.getChildCount();i++){ View child=tabStrip.getChildAt(i); if(child instanceof Button){ boolean active=child.getTag()==tab; ((Button)child).setTextColor(active?BrandTokens.PAPER:BrandTokens.NAVY); child.setBackground(PortalUi.rounded(active?BrandTokens.NAVY:BrandTokens.CARD, active?0:BrandTokens.LINE, 999, this)); } } renderTab(tab); }
    private void renderTab(NativePortalTab tab) {
        rows.removeAllViews(); message.setText("");
        if(tab==NativePortalTab.ENTER_MARKS){ addLines("Offline mark entry remains available from the encrypted cached snapshot. Changes are queued until synchronization is accepted by the server."); addOpenRecordsButton(); return; }
        if (tab == NativePortalTab.NOTIFICATIONS) { renderMessages("communications_inbox", "Notifications"); return; }
        if (tab == NativePortalTab.MAIL_LOG) { renderMailLog(); return; }
        if (tab == NativePortalTab.NEWSLETTERS) { renderNewsletters(); return; }
        if (tab == NativePortalTab.TIMETABLE) { renderWorkspaceCollection("timetableEntries", "Timetable"); return; }
        if (tab == NativePortalTab.STAFF) { renderWorkspaceCollection("staff", "Staff"); return; }
        if (tab == NativePortalTab.SETTINGS) { renderSettings(); return; }
        if (tab == NativePortalTab.SCHOOL_SERVICES) { renderSchoolServices(); return; }
        if (tab == NativePortalTab.PARENTS_FEEDBACK) { renderParentFeedback(); return; }
        boolean parity=tab==NativePortalTab.OVERVIEW||tab==NativePortalTab.LEARNERS||tab==NativePortalTab.ANALYSIS||tab==NativePortalTab.REPORT_CARDS||tab==NativePortalTab.MARK_LISTS||tab==NativePortalTab.STUDENTS_PROGRESS||tab==NativePortalTab.MY_RESULTS;
        if(!parity){ message.setText(tab.title()+" is authorized, but its endpoint-specific offline contract is not enabled. Continue online for live records."); return; }
        if(tab==NativePortalTab.OVERVIEW) addLines(analytics.overviewLines(selectedYear,selectedTerm));
        else if(tab==NativePortalTab.LEARNERS) renderLearners();
        else if(tab==NativePortalTab.ANALYSIS) renderAnalysis();
        else if(tab==NativePortalTab.REPORT_CARDS) renderReports();
        else if(tab==NativePortalTab.MARK_LISTS) addLines(analytics.markListLines(selectedYear,selectedTerm,selectedGrade,selectedStream));
        else if(tab==NativePortalTab.STUDENTS_PROGRESS) renderProgress();
        else renderResults();
        if(tab==NativePortalTab.ENTER_MARKS||tab==NativePortalTab.REPORT_CARDS||tab==NativePortalTab.MARK_LISTS) addOpenRecordsButton();
    }
    private void renderMessages(String key, String label) {
        try {
            OfflineCacheStore store = new OfflineCacheStore(getApplicationContext());
            addLines(OfflineModuleFormatter.messages(store.getAuthorizedModule(workspace.actorId, key, AUTHORIZED_MODULE_MAX_AGE_MS), label));
            addLines("Live delivery and read/unread mutations require a connection. This cached view is read-only.");
        } catch (Exception exception) { addLines(label + " cache could not be validated. Stored data was preserved; reconnect for live records."); }
    }
    private void renderMailLog() {
        renderMessages("communications_inbox", "Mail inbox");
        renderMessages("communications_sent", "Sent mail");
        addLines("Sending, delivery status, and server-side mutations require a connection. Cached mail is read-only.");
    }

    private void renderWorkspaceCollection(String key, String label) {
        JSONArray collection = cachedWorkspace == null ? null : cachedWorkspace.optJSONArray(key);
        if (collection == null || collection.length() == 0) {
            addLines("No " + label.toLowerCase(java.util.Locale.US) + " records are present in the last authenticated workspace refresh.");
            return;
        }
        addLines("Encrypted local " + label.toLowerCase(java.util.Locale.US) + " records · " + collection.length() + " row(s)",
            "This is the last account-authorized refresh. Editing and server delivery require a connection.");
        for (int index = 0; index < collection.length(); index++) {
            JSONObject row = collection.optJSONObject(index);
            if (row == null) continue;
            StringBuilder text = new StringBuilder();
            java.util.Iterator<String> keys = row.keys();
            while (keys.hasNext()) {
                String field = keys.next();
                Object value = row.opt(field);
                if (value == null || value == JSONObject.NULL || value instanceof JSONObject || value instanceof JSONArray) continue;
                String rendered = String.valueOf(value).trim();
                if (rendered.isEmpty()) continue;
                if (text.length() > 0) text.append(" · ");
                text.append(field).append(": ").append(rendered);
                if (text.length() >= 280) break;
            }
            addLine(text.length() == 0 ? "Record " + (index + 1) : text.toString());
        }
    }

    private void renderSettings() {
        JSONObject profile = cachedWorkspace == null ? null : cachedWorkspace.optJSONObject("profile");
        if (profile != null) {
            addLines("Account profile", "Name: " + profile.optString("fullName", workspace.fullName),
                "Email: " + profile.optString("email", workspace.email),
                "Active academic year: " + profile.optString("activeYearId", "not specified"));
        }
        addLines("Offline authorization is account-bound and encrypted on this phone.",
            "Security-sensitive account changes require normal authentication online.",
            "Local records are preserved if authorization expires or decryption fails; reconnect to re-authenticate and refresh.");
    }

    private void renderNewsletters() {
        try {
            OfflineCacheStore store = new OfflineCacheStore(getApplicationContext());
            addLines(OfflineModuleFormatter.messages(store.getAuthorizedModule(workspace.actorId, "newsletters_inbox", AUTHORIZED_MODULE_MAX_AGE_MS), "Newsletter inbox"));
            addLines(OfflineModuleFormatter.messages(store.getAuthorizedModule(workspace.actorId, "newsletters_sent", AUTHORIZED_MODULE_MAX_AGE_MS), "Sent newsletters"));
            addLines("Sending and email delivery require a connection. Cached newsletters are read-only.");
        } catch (Exception exception) { addLines("Newsletter cache could not be validated. Stored data was preserved; reconnect for live records."); }
    }
    private void renderSchoolServices() {
        try {
            OfflineCacheStore store = new OfflineCacheStore(getApplicationContext());
            addLines(OfflineModuleFormatter.schoolServices(store.getAuthorizedModule(workspace.actorId, "school_services_latest", AUTHORIZED_MODULE_MAX_AGE_MS)));
            addLines("Offline School Services shows only the general capability-authorized partition. Private or sensitive records remain withheld unless the website reassembles them for this account.");
        } catch (Exception exception) { addLines("School Services cache could not be validated. Stored data was preserved; reconnect for live records."); }
    }
    private void renderParentFeedback() {
        try {
            OfflineCacheStore store = new OfflineCacheStore(getApplicationContext());
            addLines(OfflineModuleFormatter.feedback(store.getAuthorizedModule(workspace.actorId, "parent_feedback", AUTHORIZED_MODULE_MAX_AGE_MS)));
            String queue = store.getAuthorizedModule(workspace.actorId, "parent_feedback_status_queue", AUTHORIZED_MODULE_MAX_AGE_MS);
            int pending = OfflineModuleFormatter.pendingFeedbackCount(queue);
            addLines(pending == 0 ? "No cached feedback status changes are pending." : pending + " feedback status change(s) are saved locally and pending replay; no reply was sent offline.");
            addLines("Replies and status changes require a connection to reach the school server. This cached view is read-only.");
        } catch (Exception exception) { addLines("Parent Feedback cache could not be validated. Stored data was preserved; reconnect for live records."); }
    }
    private void renderLearners(){
        addLines("Cached learner records (read-only). Guardian details are not part of the cached offline snapshot, so they are not shown here; reconnect for live learner records.");
        final EditText search=new EditText(this); search.setSingleLine(true); PortalUi.styleInput(search); search.setHint("Search name, admission number, grade, stream or status"); search.setText(learnerSearchQuery); search.setSelection(search.getText().length());
        rows.addView(search,new LinearLayout.LayoutParams(-1,dp(44)));
        Button searchButton=PortalUi.primaryButton(this,"Search cached learners");
        searchButton.setOnClickListener(v->{ learnerSearchQuery=search.getText().toString(); renderTab(NativePortalTab.LEARNERS); });
        rows.addView(searchButton,new LinearLayout.LayoutParams(-1,dp(44)));
        addLines(analytics.learnerRecordLines(selectedYear,selectedGrade,selectedStream,learnerSearchQuery));
    }
    private void renderAnalysis(){ NativeWorkspaceAnalytics.Analysis a=analytics.analysis(selectedYear,selectedTerm,selectedGrade,selectedStream); addLines("Learners: "+a.learners,"Marks coverage: "+format(a.coverage)+"% ("+a.marks+"/"+a.possibleMarks+")","Class mean: "+(a.classMean==null?"—":format(a.classMean)),"Passing learners: "+a.passCount,"Risk learners: "+a.riskCount,"Grade bands: "+a.bands.toString()); }
    private void renderReports(){ List<NativeWorkspaceAnalytics.LearnerSummary> learners=analytics.learnerSummaries(selectedYear,selectedTerm,selectedGrade,selectedStream); if(learners.isEmpty()){addLines("No learners are available for this selection.");return;} for(NativeWorkspaceAnalytics.LearnerSummary row:learners){ String readiness=analytics.reportReadiness(row.id,selectedYear,selectedTerm); addLines(row.roll+". "+row.name+" · "+readiness); } }
    private void renderProgress(){ for(String line:analytics.markListLines(selectedYear,selectedTerm,selectedGrade,selectedStream)) addLines(line); addLines("Progress is calculated from cached period marks. Attendance and narrative progress remain unavailable when their rows were not synchronized."); }
    private void renderResults(){ List<NativeWorkspaceAnalytics.LearnerSummary> learners=analytics.learnerSummaries(selectedYear,selectedTerm,"",""); if(learners.isEmpty()) addLines("No authorized learner results are cached."); else for(NativeWorkspaceAnalytics.LearnerSummary row:learners) addLines(row.name+" · "+(Double.isNaN(row.mean)?"No marks":format(row.mean)+"%")+" · position "+row.position+"/"+row.outOf); }
    private void addOpenRecordsButton(){ Button open=PortalUi.primaryButton(this,"Open offline academic records"); open.setOnClickListener(v->startActivity(new Intent(this,OfflineDataActivity.class))); rows.addView(open,new LinearLayout.LayoutParams(-1,dp(44))); }
    private void addLines(String... lines){ for(String line:lines) addLine(line); }
    private void addLines(List<String> lines){ for(String line:lines) addLine(line); }
    private void addLine(String line){ LinearLayout card=PortalUi.card(this); PortalUi.topMargin(card,8); card.addView(PortalUi.body(this,line)); rows.addView(card); }
    private List<String> values(String key,String field){ List<String> result=new ArrayList<>(); if("grades".equals(key)||"streams".equals(key)) result.add("All "+("grades".equals(key)?"grades":"streams")); JSONArray a=offlineSnapshot.optJSONArray(key); if(a!=null) for(int i=0;i<a.length();i++) result.add(a.optJSONObject(i)==null?"":a.optJSONObject(i).optString(field)); return result; }
    private String firstId(String key){ JSONArray a=offlineSnapshot.optJSONArray(key); return a==null||a.length()==0?"":a.optJSONObject(0)==null?"":a.optJSONObject(0).optString("id"); }
    private String format(double value){ return String.format(java.util.Locale.US,"%.2f",value); }
    private String buildSyncStatus(){ try{ OfflineCacheStore store=new OfflineCacheStore(getApplicationContext()); String last=store.getLastSuccessfulSyncAt(); int pending=store.pendingOperationCount(); int genericPending=store.countLocalFirstOperations("pending")+store.countLocalFirstOperations("in_flight"); int genericConflicts=store.countLocalFirstOperations("conflict"); int genericBlocked=store.countLocalFirstOperations("blocked"); boolean enrolled=store.getToken()!=null && !store.getToken().isEmpty(); store.close(); String mode=enrolled?"Offline records ready; enrolled mark editing available":"Offline records ready; read-only cached access"; String generic=" · "+genericPending+" generic change(s) pending"+(genericConflicts==0?"":" · "+genericConflicts+" conflict(s)")+(genericBlocked==0?"":" · "+genericBlocked+" awaiting transport"); return mode+" · "+pending+" pending mark change(s)"+generic+" · last sync "+(last==null?"not recorded":last); }catch(Exception e){return "Offline cache status unavailable; no synchronization state was assumed";} }
    private boolean isNetworkAvailable(){
        android.net.ConnectivityManager cm=(android.net.ConnectivityManager)getSystemService(CONNECTIVITY_SERVICE);
        if(cm==null)return false;
        android.net.Network network=cm.getActiveNetwork();
        android.net.NetworkCapabilities capabilities=network==null?null:cm.getNetworkCapabilities(network);
        return capabilities!=null && capabilities.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET)
            && (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.M
                || capabilities.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED));
    }
    private void renderHandoffPending(String reason){ ((TextView)findViewById(R.id.native_actor_label)).setText("Typed session handoff required"); renderMessage("Connect once to prepare offline mode",reason==null?"No validated account workspace is saved on this phone.":reason); Button fallback=new Button(this); fallback.setAllCaps(false); fallback.setText("Continue to desktop portal"); fallback.setOnClickListener(v->openDesktopPortal()); ((LinearLayout)findViewById(R.id.native_content_rows)).addView(fallback,new LinearLayout.LayoutParams(-2,dp(52))); }
    private void renderMessage(String heading,String body){ loading.setVisibility(View.GONE); title.setText(heading); message.setText(body); }
    private void openDesktopPortal(){ Intent intent=new Intent(this,MainActivity.class); intent.putExtra("force_desktop_portal",true); startActivity(intent); finish(); }
    private int dp(int value){return Math.round(value*getResources().getDisplayMetrics().density);}
}
