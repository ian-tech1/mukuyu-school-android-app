package com.mukuyujuniorschool.portal;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Strict boundary for a server-authorized workspace handed to native Android.
 * This is deliberately smaller than the full Workspace until each module has a
 * versioned native contract. No password or bearer token is stored here.
 */
public final class NativeWorkspaceDto {
    public static final Set<String> SUPPORTED_ROLES;
    static {
        Set<String> roles = new HashSet<>();
        roles.add("super_admin");
        roles.add("admin");
        roles.add("teacher");
        roles.add("parent");
        roles.add("student");
        SUPPORTED_ROLES = Collections.unmodifiableSet(roles);
    }

    public final String actorId;
    public final String email;
    public final String fullName;
    public final String role;
    public final boolean active;
    public final boolean isDeputy;
    public final boolean privStaff;
    public final Set<String> delegatedResponsibilities;
    private final Map<String, Boolean> viewAccess;

    private NativeWorkspaceDto(
        String actorId,
        String email,
        String fullName,
        String role,
        boolean active,
        boolean isDeputy,
        boolean privStaff,
        Set<String> delegatedResponsibilities,
        Map<String, Boolean> viewAccess
    ) {
        this.actorId = actorId;
        this.email = email;
        this.fullName = fullName;
        this.role = role;
        this.active = active;
        this.isDeputy = isDeputy;
        this.privStaff = privStaff;
        this.delegatedResponsibilities = Collections.unmodifiableSet(new HashSet<>(delegatedResponsibilities));
        this.viewAccess = Collections.unmodifiableMap(new HashMap<>(viewAccess));
    }

    public boolean canView(String area) {
        return "super_admin".equals(role) || Boolean.TRUE.equals(viewAccess.get(role + "." + area));
    }

    public boolean canViewFamilyResults() {
        return "super_admin".equals(role) || canView("familyResults");
    }

    public static NativeWorkspaceDto parse(String json) throws JSONException {
        if (json == null || json.trim().isEmpty()) throw new JSONException("Native workspace handoff is empty");
        JSONObject root = new JSONObject(json);
        JSONObject me = root.optJSONObject("me");
        JSONObject roleAccess = root.optJSONObject("roleAccess");
        if (me == null) throw new JSONException("Native workspace is missing me");
        if (roleAccess == null) throw new JSONException("Native workspace is missing roleAccess");

        String actorId = requiredString(me, "id");
        String email = requiredString(me, "email");
        String fullName = requiredString(me, "fullName");
        String role = requiredString(me, "role");
        if (!SUPPORTED_ROLES.contains(role)) throw new JSONException("Unsupported workspace role");
        if (!me.has("active") || me.isNull("active")) throw new JSONException("Workspace active state is missing");

        Set<String> delegated = new HashSet<>();
        for (String item : jsonStringArray(me, "delegatedResponsibilities")) delegated.add(item);
        Map<String, Boolean> access = new HashMap<>();
        String[] groups = {"admin", "teacher", "parent", "student", "qr_guest"};
        String[] areas = {"reports", "analysis", "marklists", "familyResults", "parentDetails"};
        for (String group : groups) {
            JSONObject groupObject = roleAccess.optJSONObject(group);
            if (groupObject == null) continue;
            for (String area : areas) {
                JSONObject rule = groupObject.optJSONObject(area);
                if (rule != null && rule.has("view") && !rule.isNull("view")) {
                    access.put(group + "." + area, rule.getBoolean("view"));
                }
            }
        }
        return new NativeWorkspaceDto(
            actorId,
            email,
            fullName,
            role,
            me.getBoolean("active"),
            me.optBoolean("isDeputy", false),
            me.optBoolean("privStaff", false),
            delegated,
            access
        );
    }

    private static String requiredString(JSONObject object, String key) throws JSONException {
        String value = object.optString(key, "").trim();
        if (value.isEmpty()) throw new JSONException("Workspace field is missing: " + key);
        return value;
    }

    private static Set<String> jsonStringArray(JSONObject object, String key) throws JSONException {
        Set<String> values = new HashSet<>();
        if (!object.has(key) || object.isNull(key)) return values;
        org.json.JSONArray array = object.optJSONArray(key);
        if (array == null) throw new JSONException("Workspace field is not an array: " + key);
        for (int i = 0; i < array.length(); i++) {
            String value = array.optString(i, "").trim();
            if (!value.isEmpty()) values.add(value);
        }
        return values;
    }
}
