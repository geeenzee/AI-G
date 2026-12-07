package com.muse.web;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;

/**
 * AI G v1.5 — login profiles (Google Sign-In / email fallback).
 *
 * A profile is just an identity: a Google account (name + email from
 * Google Sign-In) or a manually typed email. NO password is ever
 * asked for or stored — Google login is handled entirely by Google
 * Play Services, and the email fallback stores only the email
 * address itself.
 *
 * Profiles own the workspace: WorkspaceStore's SharedPreferences
 * file is chosen per active profile (see workspacePrefsName), so
 * switching Google account switches the whole workspace (site list,
 * + SITE additions, renamed account names, settings). Logging in
 * for the first time migrates the pre-v1.5 workspace
 * ("ai_g_workspace_v14", the v1.4.2 data) into the new profile, so
 * nothing is lost on upgrade.
 *
 * Known profiles are remembered so the login screen can offer
 * "Lanjutkan sebagai ..." without re-picking every time. Logging
 * out only clears the ACTIVE profile; the workspace data stays on
 * the device under that profile and comes back on next login.
 */
public final class ProfileStore {

    /** Type of a Google Sign-In profile (name + email verified by Google). */
    public static final String TYPE_GOOGLE = "google";
    /** Type of a manually typed email profile (local only, never synced). */
    public static final String TYPE_EMAIL = "email";

    private static final String PREFS = "ai_g_profiles_v15";
    /** Legacy v1.4.2 workspace file — migrated once per profile, never deleted. */
    static final String LEGACY_WORKSPACE_PREFS = "ai_g_workspace_v14";

    private static final String KEY_ACTIVE_EMAIL = "active_email";
    private static final String KEY_ACTIVE_NAME = "active_name";
    private static final String KEY_ACTIVE_TYPE = "active_type";
    private static final String KEY_ACTIVE_PHOTO = "active_photo";
    /** JSON array of {"type","email","name"} — profiles seen on this device. */
    private static final String KEY_KNOWN = "known_profiles";

    private ProfileStore() {}

    /** One login identity. */
    public static final class Profile {
        public final String type;
        public final String email;
        public final String name;
        /** Google profile photo URL, may be null (email profiles have none). */
        public final String photoUrl;

        public Profile(String type, String email, String name, String photoUrl) {
            this.type = type == null ? TYPE_EMAIL : type;
            this.email = email == null ? "" : email.trim();
            this.name = (name == null || name.trim().isEmpty()) ? this.email : name.trim();
            this.photoUrl = photoUrl;
        }

        public boolean isGoogle() {
            return TYPE_GOOGLE.equals(type);
        }

        public String displayName() {
            return name;
        }
    }

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /** Short stable tag for an email: first 12 hex chars of SHA-256(lowercase email). */
    public static String profileTag(String email) {
        try {
            String norm = email == null ? "" : email.trim().toLowerCase();
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(norm.getBytes("UTF-8"));
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 6; i++) {
                sb.append(String.format("%02x", digest[i] & 0xff));
            }
            return sb.toString();
        } catch (Exception e) {
            return "default";
        }
    }

    /**
     * SharedPreferences file that holds THIS profile's workspace.
     * No active profile (should not happen past the login screen) →
     * the legacy v1.4.2 file, so old code paths keep working.
     */
    public static String workspacePrefsName(Context ctx) {
        Profile active = getActiveProfile(ctx);
        if (active == null || active.email.isEmpty()) return LEGACY_WORKSPACE_PREFS;
        return "ai_g_ws_" + profileTag(active.email);
    }

    public static Profile getActiveProfile(Context ctx) {
        SharedPreferences p = prefs(ctx);
        String email = p.getString(KEY_ACTIVE_EMAIL, null);
        if (email == null || email.trim().isEmpty()) return null;
        return new Profile(
                p.getString(KEY_ACTIVE_TYPE, TYPE_EMAIL),
                email,
                p.getString(KEY_ACTIVE_NAME, email),
                p.getString(KEY_ACTIVE_PHOTO, null));
    }

    /** Make this profile active (and remember it in the known list). */
    public static void setActiveProfile(Context ctx, Profile profile) {
        if (profile == null || profile.email.isEmpty()) return;
        prefs(ctx).edit()
                .putString(KEY_ACTIVE_EMAIL, profile.email)
                .putString(KEY_ACTIVE_NAME, profile.name)
                .putString(KEY_ACTIVE_TYPE, profile.type)
                .putString(KEY_ACTIVE_PHOTO, profile.photoUrl)
                .apply();
        addKnownProfile(ctx, profile);
    }

    /** Log out: only the ACTIVE marker is cleared. Workspace data stays on-device. */
    public static void clearActiveProfile(Context ctx) {
        prefs(ctx).edit()
                .remove(KEY_ACTIVE_EMAIL)
                .remove(KEY_ACTIVE_NAME)
                .remove(KEY_ACTIVE_TYPE)
                .remove(KEY_ACTIVE_PHOTO)
                .apply();
    }

    /** Profiles seen on this device (active one first, if any). */
    public static List<Profile> getKnownProfiles(Context ctx) {
        List<Profile> out = new ArrayList<>();
        Profile active = getActiveProfile(ctx);
        if (active != null) out.add(active);
        String raw = prefs(ctx).getString(KEY_KNOWN, null);
        if (raw == null) return out;
        try {
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                String email = o.optString("email", "");
                if (email.isEmpty()) continue;
                boolean dup = false;
                for (Profile p : out) {
                    if (p.email.equalsIgnoreCase(email)) { dup = true; break; }
                }
                if (!dup) {
                    out.add(new Profile(
                            o.optString("type", TYPE_EMAIL),
                            email,
                            o.optString("name", email),
                            null));
                }
            }
        } catch (Exception ignored) {
        }
        return out;
    }

    private static void addKnownProfile(Context ctx, Profile profile) {
        try {
            List<Profile> known = getKnownProfiles(ctx);
            boolean exists = false;
            for (Profile p : known) {
                if (p.email.equalsIgnoreCase(profile.email)) { exists = true; break; }
            }
            if (exists) return;
            JSONArray arr = new JSONArray();
            // Keep the new profile first; cap the list at 5.
            JSONObject o = new JSONObject();
            o.put("type", profile.type);
            o.put("email", profile.email);
            o.put("name", profile.name);
            arr.put(o);
            for (Profile p : known) {
                if (arr.length() >= 5) break;
                JSONObject q = new JSONObject();
                q.put("type", p.type);
                q.put("email", p.email);
                q.put("name", p.name);
                arr.put(q);
            }
            prefs(ctx).edit().putString(KEY_KNOWN, arr.toString()).apply();
        } catch (Exception ignored) {
        }
    }
}
