package com.muse.web;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * AI G v1.7.9 — penyimpanan grup chat + pesan grup + pesan tertunda
 * (port dari method grup di Store Multi Agen; di sana satu file JSON
 * untuk semua data, di sini file sendiri "ai_g_groups.json").
 *
 * Member dalam bentuk "siteId:index", mis. "muse:0", "flow:1".
 * Pesan tertunda: pesan grup untuk akun 2/3 (atau akun-1 Flow/Gemini
 * di flavor separated yang cookie-nya di proses lain) — dikirim
 * otomatis saat chat akun itu dibuka (lihat GroupPending).
 */
public final class GroupStore {

    private static final String FILE = "ai_g_groups.json";

    private GroupStore() {}

    private static File file(Context ctx) {
        return new File(ctx.getFilesDir(), FILE);
    }

    private static JSONObject read(Context ctx) {
        try {
            File f = file(ctx);
            if (!f.exists()) return new JSONObject();
            StringBuilder sb = new StringBuilder();
            try (BufferedReader r = new BufferedReader(new InputStreamReader(
                    new FileInputStream(f), StandardCharsets.UTF_8))) {
                String line;
                while ((line = r.readLine()) != null) sb.append(line).append('\n');
            }
            return new JSONObject(sb.toString());
        } catch (Exception e) {
            return new JSONObject();
        }
    }

    private static void write(Context ctx, JSONObject root) {
        try {
            try (OutputStreamWriter w = new OutputStreamWriter(
                    new FileOutputStream(file(ctx), false), StandardCharsets.UTF_8)) {
                w.write(root.toString());
            }
        } catch (Exception ignored) {
        }
    }

    private static void putQuiet(JSONObject o, String key, Object value) {
        try { o.put(key, value); } catch (Exception ignored) { }
    }

    // ---- grup ----

    public static final class Group {
        public final String id;
        public final String name;
        /** Member dalam bentuk "siteId:index". */
        public final List<String> members;
        public Group(String id, String name, List<String> members) {
            this.id = id; this.name = name; this.members = members;
        }
    }

    public static List<Group> getGroups(Context ctx) {
        List<Group> out = new ArrayList<>();
        try {
            JSONArray a = read(ctx).optJSONArray("groups");
            if (a == null) return out;
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.optJSONObject(i);
                if (o == null) continue;
                List<String> m = new ArrayList<>();
                JSONArray ma = o.optJSONArray("members");
                if (ma != null) for (int j = 0; j < ma.length(); j++) m.add(ma.optString(j));
                out.add(new Group(o.optString("id", ""), o.optString("name", "Grup"), m));
            }
        } catch (Exception ignored) {
        }
        return out;
    }

    public static Group getGroup(Context ctx, String id) {
        for (Group g : getGroups(ctx)) if (g.id.equals(id)) return g;
        return null;
    }

    public static String addGroup(Context ctx, String name, List<String> members) {
        if (members == null || members.isEmpty()) return null;
        name = name == null ? "" : name.trim();
        if (name.isEmpty()) name = "Group chat " + (getGroups(ctx).size() + 1);
        if (name.length() > 30) name = name.substring(0, 30);
        JSONObject root = read(ctx);
        JSONArray a = root.optJSONArray("groups");
        if (a == null) { a = new JSONArray(); putQuiet(root, "groups", a); }
        String id = "g" + System.currentTimeMillis();
        try {
            JSONObject o = new JSONObject();
            o.put("id", id);
            o.put("name", name);
            JSONArray ma = new JSONArray();
            for (String m : members) ma.put(m);
            o.put("members", ma);
            a.put(o);
        } catch (Exception e) {
            return null;
        }
        write(ctx, root);
        DebugLog.log(ctx, "Grup", "grup dibuat: " + name + " (" + members.size() + " anggota)");
        return id;
    }

    public static boolean deleteGroup(Context ctx, String id) {
        JSONObject root = read(ctx);
        JSONArray a = root.optJSONArray("groups");
        if (a == null) return false;
        JSONArray kept = new JSONArray();
        boolean found = false;
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            if (o != null && id.equals(o.optString("id"))) { found = true; continue; }
            if (o != null) kept.put(o);
        }
        if (!found) return false;
        putQuiet(root, "groups", kept);
        JSONObject msgs = root.optJSONObject("groupMessages");
        if (msgs != null) msgs.remove(id);
        write(ctx, root);
        DebugLog.log(ctx, "Grup", "grup dihapus: " + id);
        return true;
    }

    /**
     * v1.7.14 — perbaiki member grup setelah satu akun dihapus.
     * Member yang menunjuk akun yang dihapus dibuang; member site
     * yang sama dengan index di atasnya geser turun satu (mengikuti
     * pergeseran slot), supaya grup tidak mengirim ke akun yang salah.
     * Grup yang kehabisan member ikut dihapus (beserta pesannya).
     */
    public static void fixMembersForDeletedAccount(Context ctx, String siteId, int deletedIndex) {
        JSONObject root = read(ctx);
        JSONArray a = root.optJSONArray("groups");
        if (a == null) return;
        JSONArray kept = new JSONArray();
        boolean changed = false;
        java.util.List<String> emptiedIds = new java.util.ArrayList<>();
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            if (o == null) continue;
            JSONArray ma = o.optJSONArray("members");
            if (ma == null) { kept.put(o); continue; }
            JSONArray nm = new JSONArray();
            boolean groupChanged = false;
            for (int j = 0; j < ma.length(); j++) {
                String m = ma.optString(j);
                String[] parts = m.split(":");
                if (parts.length == 2 && siteId.equals(parts[0])) {
                    try {
                        int idx = Integer.parseInt(parts[1]);
                        if (idx == deletedIndex) { groupChanged = true; continue; } // buang
                        if (idx > deletedIndex) {
                            nm.put(siteId + ":" + (idx - 1));
                            groupChanged = true;
                            continue;
                        }
                    } catch (Exception ignored) {}
                }
                nm.put(m);
            }
            if (nm.length() == 0) {
                emptiedIds.add(o.optString("id", ""));
                changed = true;
                continue;
            }
            if (groupChanged) {
                try { o.put("members", nm); } catch (Exception ignored) {}
                changed = true;
            }
            kept.put(o);
        }
        if (!changed) return;
        putQuiet(root, "groups", kept);
        JSONObject msgs = root.optJSONObject("groupMessages");
        if (msgs != null) for (String id : emptiedIds) msgs.remove(id);
        write(ctx, root);
        DebugLog.log(ctx, "Grup", "member grup diperbaiki setelah hapus akun "
                + siteId + ":" + deletedIndex);
    }

    // ---- pesan grup ----

    public static final class GroupMsg {
        public final String sender;
        public final String text;
        public final long ts;
        public GroupMsg(String sender, String text, long ts) {
            this.sender = sender; this.text = text; this.ts = ts;
        }
    }

    public static List<GroupMsg> getGroupMessages(Context ctx, String groupId) {
        List<GroupMsg> out = new ArrayList<>();
        try {
            JSONObject root = read(ctx);
            JSONObject msgs = root.optJSONObject("groupMessages");
            if (msgs == null) return out;
            JSONArray a = msgs.optJSONArray(groupId);
            if (a == null) return out;
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.optJSONObject(i);
                if (o != null) out.add(new GroupMsg(
                        o.optString("sender", ""), o.optString("text", ""), o.optLong("ts", 0)));
            }
        } catch (Exception ignored) {
        }
        return out;
    }

    public static void addGroupMessage(Context ctx, String groupId, String sender, String text) {
        if (text == null || text.trim().isEmpty()) return;
        JSONObject root = read(ctx);
        JSONObject msgs = root.optJSONObject("groupMessages");
        if (msgs == null) { msgs = new JSONObject(); putQuiet(root, "groupMessages", msgs); }
        JSONArray a = msgs.optJSONArray(groupId);
        if (a == null) { a = new JSONArray(); }
        try {
            JSONObject o = new JSONObject();
            o.put("sender", sender);
            o.put("text", text);
            o.put("ts", System.currentTimeMillis());
            a.put(o);
            // batasi 200 pesan per grup supaya file tidak membengkak
            while (a.length() > 200) a.remove(0);
            msgs.put(groupId, a);
        } catch (Exception ignored) {
        }
        write(ctx, root);
    }

    public static void clearGroupMessages(Context ctx, String groupId) {
        JSONObject root = read(ctx);
        JSONObject msgs = root.optJSONObject("groupMessages");
        if (msgs != null) msgs.remove(groupId);
        write(ctx, root);
    }

    // ---- pesan tertunda (group chat → buka akun manual) ----

    /** Pesan grup yang menunggu dikirim saat akun itu dibuka di chat. */
    public static void setPendingMessage(Context ctx, String siteId, int index, String text) {
        JSONObject root = read(ctx);
        JSONObject all = root.optJSONObject("pendingMessages");
        if (all == null) { all = new JSONObject(); putQuiet(root, "pendingMessages", all); }
        try {
            if (text == null || text.isEmpty()) all.remove(siteId + ":" + index);
            else all.put(siteId + ":" + index, text);
        } catch (Exception ignored) {
        }
        write(ctx, root);
    }

    /** Ambil + hapus pesan tertunda untuk (siteId, index), atau null. */
    public static String takePendingMessage(Context ctx, String siteId, int index) {
        JSONObject root = read(ctx);
        JSONObject all = root.optJSONObject("pendingMessages");
        if (all == null) return null;
        String v = all.optString(siteId + ":" + index, null);
        if (v == null || v.isEmpty()) return null;
        all.remove(siteId + ":" + index);
        write(ctx, root);
        return v;
    }

    /** Ada pesan tertunda untuk (siteId, index)? (tanpa menghapus). */
    public static boolean hasPendingMessage(Context ctx, String siteId, int index) {
        JSONObject all = read(ctx).optJSONObject("pendingMessages");
        if (all == null) return false;
        String v = all.optString(siteId + ":" + index, null);
        return v != null && !v.isEmpty();
    }
}
