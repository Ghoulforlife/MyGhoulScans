package com.myghoulscans.app;

import android.content.Context;
import android.content.Intent;
import android.os.AsyncTask;
import android.os.Bundle;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import com.bumptech.glide.Glide;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** Library: Webtoon-style table (Title / Continue / Status / Last Read / Updated / Added). */
public class LibraryActivity extends AppCompatActivity {
    private LinearLayout list;
    private List<JSONObject> items = new ArrayList<>();
    private String typeFilter = "All types";
    private String statusFilter = "All status";
    private String loadError;
    private String sortBy = "lastRead";
    private boolean sortAsc = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        ApiClient.init(this);
        setContentView(R.layout.activity_library);
        Nav.attach(this, 2);
        list = findViewById(R.id.libraryList);

        findViewById(R.id.libType).setOnClickListener(v -> choose("All types",
                new String[]{"All types", "Manhua", "Manga", "Manhwa", "Oneshot"}, picked -> {
            typeFilter = picked; paint();
        }));
        findViewById(R.id.libStatus).setOnClickListener(v -> choose("All status",
                new String[]{"All status", "OnGoing", "Completed", "On Hiatus"}, picked -> {
            statusFilter = picked; paint();
        }));
        findViewById(R.id.libClear).setOnClickListener(v ->
                new android.app.AlertDialog.Builder(this)
                        .setTitle("Clear library")
                        .setMessage("Remove every comic from your library?")
                        .setPositiveButton("Clear all", (d, w) -> {
                            new AsyncTask<Void, Void, Void>() {
                                @Override protected Void doInBackground(Void... u) {
                                    try { ApiClient.del("/library"); } catch (Exception ignored) {}
                                    return null;
                                }
                                @Override protected void onPostExecute(Void x) { items.clear(); paint(); }
                            }.execute();
                        })
                        .setNegativeButton("Cancel", null)
                        .show());

        findViewById(R.id.libHeadTitle).setOnClickListener(v -> sortBy("title"));
        findViewById(R.id.libHeadContinue).setOnClickListener(v -> sortBy("continue"));
        findViewById(R.id.libHeadStatus).setOnClickListener(v -> sortBy("status"));
        findViewById(R.id.libHeadLastRead).setOnClickListener(v -> sortBy("lastRead"));

        if (!ApiClient.isSignedIn()) {
            TextView t = new TextView(this);
            t.setText("Sign in to see your library");
            t.setTextColor(0xFF979BA8);
            t.setGravity(Gravity.CENTER);
            t.setPadding(0, 60, 0, 0);
            list.addView(t);
            return;
        }
        new LoadTask().execute();
    }

    private interface Pick { void onPick(String value); }

    private void choose(String title, String[] opts, final Pick cb) {
        new android.app.AlertDialog.Builder(this)
                .setTitle(title)
                .setItems(opts, (d, which) -> cb.onPick(opts[which]))
                .show();
    }

    private class LoadTask extends AsyncTask<Void, Void, List<JSONObject>> {
        @Override protected List<JSONObject> doInBackground(Void... unused) {
            List<JSONObject> out = new ArrayList<>();
            String lib = ApiClient.getCached("/library", 30000);
            if (lib == null) { loadError = "Could not load library"; return out; }
            JSONArray ids;
            JSONObject added = new JSONObject();
            try {
                JSONObject l = new JSONObject(lib);
                ids = l.optJSONArray("mangaIds");
                added = l.optJSONObject("added");
            } catch (Exception e) { loadError = e.getMessage(); return out; }
            if (ids == null) return out;

            JSONObject progress = new JSONObject();
            try {
                JSONArray pr = ApiClient.progress();
                if (pr != null) for (int i = 0; i < pr.length(); i++) {
                    JSONObject p = pr.getJSONObject(i);
                    progress.put(p.optString("manga_id", ""), p);
                }
            } catch (Exception ignored) {}

            for (int i = 0; i < ids.length(); i++) {
                String id = ids.optString(i, "");
                if (id.isEmpty()) continue;
                JSONObject c = new JSONObject();
                try {
                    String raw = ApiClient.getCached("/comick/title?id=" + ApiClient.q(id), 10 * 60 * 1000);
                    JSONObject t = raw == null ? null : new JSONObject(raw).optJSONObject("data");
                    String apiTitle = t == null ? "" : t.optString("title", "");
                    if (apiTitle.isEmpty() || "Untitled".equals(apiTitle)) apiTitle = titleFromId(id);
                    c.put("id", id);
                    c.put("title", apiTitle);
                    c.put("cover", t == null ? "" : t.optString("cover", ""));
                    c.put("type", t == null ? "" : t.optString("type", ""));
                    // Title details don't carry a chapter count — the chapters endpoint does.
                    String total = "";
                    try {
                        String chRaw = ApiClient.getCached("/comick/chapters?id=" + ApiClient.q(id), 10 * 60 * 1000);
                        JSONArray ch = chRaw == null ? null : new JSONObject(chRaw).optJSONArray("data");
                        if (ch != null && ch.length() > 0) total = String.valueOf(ch.length());
                    } catch (Exception ignored) {}
                    c.put("chapterTotal", total);
                    String st = t == null ? "" : t.optString("status", "");
                    c.put("status", prettyStatus(st));
                    c.put("rawStatus", st);
                    c.put("updated", t == null ? "" : t.optString("latestChapter", ""));
                    JSONObject p = progress.optJSONObject(id);
                    if (p != null) {
                        total = c.optString("chapterTotal", "");
                        c.put("continueLabel", "Ch. " + chapNum(p.optString("chapter_label", "1")) + (total.isEmpty() ? "" : "/" + total));
                        c.put("lastRead", relTime(p.optString("updated_at", "")));
                        c.put("lastReadTs", ts(p.optString("updated_at", "")));
                    } else {
                        c.put("continueLabel", "Start Ch. 1");
                        c.put("lastRead", "—");
                        c.put("lastReadTs", 0L);
                    }
                    String addedStr = added != null && added.has(id) ? added.optString(id, "") : "";
                    c.put("added", relTime(addedStr));
                    c.put("addedTs", ts(addedStr));
                } catch (Exception e) {
                    try {
                        c.put("id", id); c.put("title", titleFromId(id)); c.put("cover", "");
                        c.put("type", ""); c.put("status", "—"); c.put("rawStatus", "");
                        c.put("updated", ""); c.put("continueLabel", "Start Ch. 1");
                        c.put("lastRead", "—"); c.put("added", "");
                    } catch (Exception ignored) {}
                }
                out.add(c);
            }
            return out;
        }
        @Override protected void onPostExecute(List<JSONObject> result) {
            if (isFinishing() || isDestroyed()) return;
            items = result;
            if (loadError != null) {
                TextView t = new TextView(LibraryActivity.this);
                t.setText("Could not load: " + loadError);
                t.setTextColor(0xFFE11D2E);
                list.addView(t);
            }
            paint();
        }
    }

    private void sortBy(String key) {
        if (sortBy.equals(key)) sortAsc = !sortAsc;
        else { sortBy = key; sortAsc = false; }
        paint();
    }

    private void paint() {
        list.removeAllViews();
        if (!ApiClient.isSignedIn()) return;
        List<JSONObject> shown = new ArrayList<>();
        for (JSONObject o : items) {
            try {
                String type = o.optString("type", "");
                String rawStatus = o.optString("rawStatus", "");
                if (!"All types".equals(typeFilter) && !typeFilter.equalsIgnoreCase(type)) continue;
                if (!"All status".equals(statusFilter)) {
                    String want = "OnGoing".equals(statusFilter) ? "ongoing" : statusFilter.toLowerCase().replace(" ", "");
                    String have = rawStatus.toLowerCase().replace("_", "").replace("-", "");
                    if (!have.contains(want.replace(" ", ""))) continue;
                }
                shown.add(o);
            } catch (Exception ignored) {}
        }
        final boolean asc = sortAsc;
        java.util.Collections.sort(shown, (a, b) -> {
            int c = 0;
            try {
                switch (sortBy) {
                    case "title": c = a.optString("title", "").compareToIgnoreCase(b.optString("title", "")); break;
                    case "continue": c = Double.compare(num(a.optString("continueLabel", "")), num(b.optString("continueLabel", ""))); break;
                    case "status": c = a.optString("status", "").compareToIgnoreCase(b.optString("status", "")); break;
                    case "lastRead": c = Long.compare(a.optLong("lastReadTs", 0), b.optLong("lastReadTs", 0)); break;
                    case "updated": c = Double.compare(num(a.optString("updated", "")), num(b.optString("updated", ""))); break;
                    default: c = Long.compare(a.optLong("addedTs", 0), b.optLong("addedTs", 0)); break;
                }
            } catch (Exception ignored) {}
            return asc ? c : -c;
        });
        int count = 0;
        for (JSONObject o : shown) {
            list.addView(row(o));
            count++;
        }
        if (count == 0) {
            TextView t = new TextView(this);
            t.setText(items.isEmpty() ? "Your library is empty — bookmark comics to see them here."
                    : "No comics match these filters.");
            t.setTextColor(0xFF979BA8);
            t.setGravity(Gravity.CENTER);
            t.setPadding(0, 50, 0, 0);
            list.addView(t);
        }
    }

    private static double num(String s) {
        if (s == null) return 0;
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(\\d+(?:\\.\\d+)?)").matcher(s);
        return m.find() ? Double.parseDouble(m.group(1)) : 0;
    }

    private LinearLayout row(JSONObject o) {
        final String id = o.optString("id", "");
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(Views.dp(this, 6), Views.dp(this, 8), Views.dp(this, 4), Views.dp(this, 8));
        r.setBackgroundResource(R.drawable.mgs_card);
        LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rp.bottomMargin = Views.dp(this, 4);
        r.setLayoutParams(rp);

        ImageView cover = new ImageView(this);
        cover.setScaleType(ImageView.ScaleType.CENTER_CROP);
        Glide.with(getApplicationContext()).load(ApiClient.imgUrl(o.optString("cover", ""))).override(80, 112)
                .placeholder(R.mipmap.ic_launcher).error(R.mipmap.ic_launcher).into(cover);
        cover.setLayoutParams(new LinearLayout.LayoutParams(Views.dp(this, 38), Views.dp(this, 54)));
        r.addView(cover);

        TextView title = new TextView(this);
        String t = o.optString("title", "Untitled");
        String ty = o.optString("type", "");
        title.setText(ty.isEmpty() ? t : t + "  ·  " + ty);
        title.setTextColor(0xFFFFFFFF);
        title.setTextSize(11);
        title.setMaxLines(2);
        title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        title.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 2.8f));
        r.addView(title);

        TextView cont = new TextView(this);
        cont.setText(o.optString("continueLabel", "Start Ch. 1"));
        cont.setTextColor(0xFF2ECC71);
        cont.setTextSize(10);
        cont.setMaxLines(1);
        cont.setEllipsize(android.text.TextUtils.TruncateAt.END);
        cont.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.3f));
        r.addView(cont);

        addCell(r, o.optString("status", "—"), 0.8f, 0xFFBBBBBB);
        addCell(r, o.optString("lastRead", "—"), 0.9f, 0xFF979BA8);

        Button del = new Button(this);
        del.setText("x");
        del.setTextSize(12);
        del.setAllCaps(false);
        del.setTextColor(0xFF979BA8);
        del.setBackgroundResource(android.R.color.transparent);
        del.setPadding(Views.dp(this, 6), 0, Views.dp(this, 6), 0);
        del.setOnClickListener(v -> {
            new Thread(() -> ApiClient.bookmark(id, false)).start(); // network off the UI thread
            items.remove(o);
            paint();
            Toast.makeText(this, "Removed", Toast.LENGTH_SHORT).show();
        });
        del.setLayoutParams(new LinearLayout.LayoutParams(Views.dp(this, 24), ViewGroup.LayoutParams.WRAP_CONTENT));
        r.addView(del);

        r.setOnClickListener(v -> {
            Intent i = new Intent(this, ComicDetailActivity.class);
            i.putExtra("id", id);
            i.putExtra("title", o.optString("title", ""));
            i.putExtra("cover", o.optString("cover", ""));
            startActivity(i);
        });
        return r;
    }

    private void addCell(LinearLayout row, String text, float weight, int color) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(color);
        tv.setTextSize(10);
        tv.setMaxLines(1);
        tv.setEllipsize(android.text.TextUtils.TruncateAt.END);
        tv.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, weight));
        row.addView(tv);
    }

    /** Fallback for IDs whose title lookup fails: decode cx:<source>:<base64url>. */
    private static String titleFromId(String id) {
        if (id == null) return "Untitled";
        try {
            String[] parts = id.split(":", 3);
            if (parts.length != 3) return id;
            String b64 = parts[2].replace('-', '+').replace('_', '/');
            while (b64.length() % 4 != 0) b64 += "=";
            byte[] bytes = android.util.Base64.decode(b64, android.util.Base64.DEFAULT);
            String url = new String(bytes, "UTF-8");
            java.net.URI u = new java.net.URI(url);
            String path = u.getPath();
            if (path == null || path.isEmpty()) return id;
            String[] seg = path.split("/");
            String slug = "";
            for (int i = seg.length - 1; i >= 0; i--) {
                if (!seg[i].isEmpty()) { slug = seg[i]; break; }
            }
            if (slug.isEmpty()) return id;
            slug = java.net.URLDecoder.decode(slug, "UTF-8").replaceAll("\\.(html?|php)$", "");
            String[] words = slug.replaceAll("[-_]+", " ").trim().split("\\s+");
            StringBuilder b = new StringBuilder();
            for (String w : words) {
                if (w.isEmpty()) continue;
                if (b.length() > 0) b.append(' ');
                b.append(Character.toUpperCase(w.charAt(0))).append(w.length() > 1 ? w.substring(1) : "");
            }
            String out = b.toString().trim();
            return out.isEmpty() ? id : out;
        } catch (Exception e) {
            return id;
        }
    }

    private static String prettyStatus(String s) {
        if (s == null || s.isEmpty()) return "—";
        String t = s.replace('_', ' ').replace('-', ' ').trim().toLowerCase();
        if (t.contains("ongo")) return "OnGoing";
        if (t.contains("complete") || t.contains("finish")) return "Completed";
        if (t.contains("hiatus") || t.contains("pause")) return "On Hiatus";
        if (t.isEmpty()) return "—";
        return Character.toUpperCase(t.charAt(0)) + t.substring(1);
    }

    private static long ts(String iso) {
        if (iso == null || iso.isEmpty()) return 0;
        try {
            java.text.SimpleDateFormat f = new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.US);
            return f.parse(iso.replace('T', ' ').substring(0, Math.min(19, iso.length()))).getTime();
        } catch (Exception e) { return 0; }
    }

    /** Strip a leading "Ch." / "Chapter" so progress labels never double up. */
    private static String chapNum(String s) {
        if (s == null) return "?";
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("\\d+(?:\\.\\d+)?").matcher(s);
        return m.find() ? m.group() : "?";
    }

    private static String relTime(String iso) {
        if (iso == null || iso.isEmpty()) return "";
        try {
            java.text.SimpleDateFormat f = new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.US);
            java.util.Date d = f.parse(iso.replace('T', ' ').substring(0, Math.min(19, iso.length())));
            long diff = System.currentTimeMillis() - d.getTime();
            long days = diff / 86400000L;
            if (days <= 0) return "today";
            if (days == 1) return "1 day ago";
            return days + " days ago";
        } catch (Exception e) { return ""; }
    }

    @Override
    public void onBackPressed() { Nav.home(this); }
}
