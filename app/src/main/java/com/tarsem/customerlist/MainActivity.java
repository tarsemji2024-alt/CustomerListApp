package com.tarsem.customerlist;

import android.annotation.SuppressLint;
import androidx.core.content.FileProvider;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.inputmethod.InputMethodManager;
import com.google.mlkit.vision.codescanner.GmsBarcodeScanner;
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions;
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning;
import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.app.Dialog;
import android.view.Window;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.ColorDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Environment;
import android.provider.MediaStore;
import android.provider.Settings;
import android.util.Xml;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.math.BigDecimal;
import org.xmlpull.v1.XmlPullParser;
import java.util.zip.ZipFile;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

public class MainActivity extends Activity {

    static class Customer {
        String id = "", name = "", village = "", mobile = "", rsn = "", type = "", status = "", stb = "", father = "", near = "", waSent = "", odu = "";
        // Done = green, Yes = orange, Call Not Picked = yellow, Not Returning = red
        int statusColor() {
            String l = status.toLowerCase(Locale.ROOT).trim();
            if (l.isEmpty()) return 0;
            if (l.contains("not pick")) return 0xFFFFD600;                                   // yellow
            if (l.startsWith("done")) return 0xFF2ECC71;                                     // green
            if (l.equals("yes") || l.equals("y") || l.equals("ok")) return 0xFFFF9800;      // orange
            if (l.startsWith("not") || l.equals("no") || l.contains("switch")) return 0xFFFF4D4D; // red
            return 0;
        }
        // customers who need a WhatsApp reminder: Call Not Picked (yellow) or Not Returning (red)
        boolean needsWhatsApp() {
            int c = statusColor();
            return c == 0xFFFFD600 || c == 0xFFFF4D4D;
        }

        String all() {
            return (id + " " + name + " " + village + " " + mobile + " " + rsn + " " + type + " " + status + " " + stb + " " + father + " " + near)
                    .toLowerCase(Locale.ROOT);
        }
    }

    static final String PREFS = "customer_list", KEY = "data";
    static final int REQ_CALL = 101;

    ArrayList<Customer> all = new ArrayList<>();
    ArrayList<Customer> shown = new ArrayList<>();
    String pendingNumber = null;
    Adapter adapter;
    SwipeListView list;
    TextView sendAll;
    EditText search;
    TextView count;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        setContentView(R.layout.activity_main);
        search = findViewById(R.id.search);
        count = findViewById(R.id.count);
        sendAll = findViewById(R.id.tvSendAll);
        sendAll.setOnClickListener(v -> startQueue());
        findViewById(R.id.tvEditMsg).setOnClickListener(v -> editMessage());
        list = findViewById(R.id.list);
        adapter = new Adapter();
        list.setAdapter(adapter);
        list.setEmptyView(findViewById(R.id.emptyView));
        list.setOnDeleteListener(pos -> {
            if (pos >= 0 && pos < shown.size()) deleteCustomer(shown.get(pos));
        });
        list.setOnItemClickListener((p, v, pos, id) -> {
            if (list.closeOpenRow()) return;
            showEdit(shown.get(pos), false);
        });

        loadData();
        fixTypes();
        applyFilter();

        search.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int c, int d) {}
            public void onTextChanged(CharSequence s, int a, int c, int d) { applyFilter(); }
            public void afterTextChanged(Editable s) {}
        });
        attachDoubleTapScan(search);
        attachProfileMenu();
        findViewById(R.id.btnNew).setOnClickListener(v -> showEdit(new Customer(), true));
    }

    // ---------- Save / Load ----------
    void loadData() {
        SharedPreferences sp = getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        String json = sp.getString(KEY, null);
        all.clear();
        try {
            if (json != null) {
                JSONArray arr = new JSONArray(json);
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject o = arr.getJSONObject(i);
                    Customer c = new Customer();
                    c.id = o.optString("id"); c.name = o.optString("name");
                    c.village = o.optString("village"); c.mobile = o.optString("mobile");
                    c.rsn = o.optString("rsn"); c.type = o.optString("type");
                    c.status = o.optString("status"); c.stb = o.optString("stb"); c.father = o.optString("father"); c.near = o.optString("near"); c.waSent = o.optString("wasent"); c.odu = o.optString("odu");
                    all.add(c);
                }
            }
        } catch (Exception e) { }
    }

    JSONArray toJson() throws Exception {
        JSONArray arr = new JSONArray();
        for (Customer c : all) {
            JSONObject o = new JSONObject();
            o.put("id", c.id); o.put("name", c.name); o.put("village", c.village);
            o.put("mobile", c.mobile); o.put("rsn", c.rsn); o.put("type", c.type);
            o.put("status", c.status); o.put("stb", c.stb); o.put("father", c.father); o.put("near", c.near); o.put("wasent", c.waSent); o.put("odu", c.odu);
            arr.put(o);
        }
        return arr;
    }

    void saveData() {
        try {
            getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, toJson().toString()).apply();
        } catch (Exception e) { }
        scheduleLinkedWrite();                       // जुड़ी हुई फ़ाइल में भी वही बदलाव सेव
    }

    // ---------- Smart detection ----------
    static String title(String s) {
        StringBuilder sb = new StringBuilder();
        boolean up = true;
        for (char ch : s.trim().toCharArray()) {
            sb.append(up ? Character.toUpperCase(ch) : Character.toLowerCase(ch));
            up = (ch == ' ' || ch == '/' || ch == '.' || ch == '-');
        }
        return sb.toString();
    }

    static int lev(String a, String b) {
        int[] p = new int[b.length() + 1], q = new int[b.length() + 1];
        for (int j = 0; j <= b.length(); j++) p[j] = j;
        for (int i = 1; i <= a.length(); i++) {
            q[0] = i;
            for (int j = 1; j <= b.length(); j++) {
                int cost = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
                q[j] = Math.min(Math.min(q[j - 1] + 1, p[j] + 1), p[j - 1] + cost);
            }
            int[] t = p; p = q; q = t;
        }
        return p[b.length()];
    }

    String canonVillage(String t, List<Customer> known) {
        String l = t.trim().toLowerCase(Locale.ROOT);
        if (l.length() < 3) return null;
        for (Customer c : known) {
            if (!c.village.isEmpty() && c.village.toLowerCase(Locale.ROOT).equals(l)) return title(c.village);
        }
        if (l.length() < 6) return null;
        int lim = l.length() >= 9 ? 2 : 1;
        for (Customer c : known) {
            String v = c.village.toLowerCase(Locale.ROOT);
            if (!v.isEmpty() && Math.abs(v.length() - l.length()) <= lim && lev(v, l) <= lim) return title(c.village);
        }
        return null;
    }

    static String[] splitLine(String line) {
        String[] f = line.split("\t");
        if (f.length < 3) f = line.trim().split("\\s*[,;|]\\s*");
        if (f.length < 3) f = line.trim().split("\\s{2,}");
        if (f.length < 3) f = line.trim().split("\\s+");
        return f;
    }

    static String join(String[] w, int from, int to) {
        StringBuilder sb = new StringBuilder();
        for (int i = from; i < to; i++) { if (sb.length() > 0) sb.append(' '); sb.append(w[i]); }
        return sb.toString();
    }

    Customer smartParse(String line, List<Customer> known) {
        String[] toks = splitLine(line);
        boolean delim = line.contains("\t") || line.contains(",") || line.contains("|") || line.trim().split("\\s{2,}").length >= 3;
        Customer c = new Customer();
        ArrayList<String> tens = new ArrayList<>();
        ArrayList<String> texts = new ArrayList<>();
        for (String t : toks) {
            String s = t.trim();
            if (s.isEmpty()) continue;
            String d = s.replaceAll("[\\s\\-]", "");
            if (d.startsWith("+91")) d = d.substring(3);
            else if (d.length() == 12 && d.startsWith("91")) d = d.substring(2);
            else if (d.length() == 11 && d.startsWith("0")) d = d.substring(1);
            if (d.matches("\\d{10}")) tens.add(d);
            else if (d.matches("7\\d{8}")) c.id = d;
            else if (d.matches("(?i)R[A-Z0-9]{9,}") && d.matches(".*\\d.*")) c.rsn = d.toUpperCase(Locale.ROOT);
            else if (d.matches("(?i)ODU|IDU|STB|C6")) c.type = d.toUpperCase(Locale.ROOT);
            else if (d.matches("(?i)yes|not|no|y|n")) c.status = d.toLowerCase(Locale.ROOT).startsWith("y") ? "Yes" : "Not Returning";
            else if (d.matches("\\d+")) { /* skip stray numbers */ }
            else texts.add(s);
        }
        if (tens.size() >= 2) {
            String a = tens.get(0), b = tens.get(1);
            if (!a.startsWith("7") && b.startsWith("7")) { c.mobile = a; c.id = b; }
            else { c.id = a; c.mobile = b; }
        } else if (tens.size() == 1) {
            String a = tens.get(0);
            if (c.id.isEmpty() && a.matches("(71|709)\\d{7,8}")) c.id = a;
            else c.mobile = a;
        }
        ArrayList<String> nameParts = new ArrayList<>();
        String village = "";
        for (String t : texts) {
            String cv = canonVillage(t, known);
            if (cv != null && village.isEmpty()) { village = cv; continue; }
            String[] w = t.split("\\s+");
            if (w.length > 1 && village.isEmpty()) {
                String last = canonVillage(w[w.length - 1], known);
                if (last != null) { village = last; t = join(w, 0, w.length - 1); }
                else {
                    String first = canonVillage(w[0], known);
                    if (first != null) { village = first; t = join(w, 1, w.length); }
                }
            }
            nameParts.add(t);
        }
        if (village.isEmpty()) {
            if (delim && nameParts.size() >= 2) village = title(nameParts.remove(nameParts.size() - 1));
            else if (!delim && nameParts.size() >= 3) village = title(nameParts.remove(nameParts.size() - 1));
        }
        StringBuilder nm = new StringBuilder();
        for (String p : nameParts) { if (nm.length() > 0) nm.append(' '); nm.append(p); }
        c.name = title(nm.toString());
        c.village = village;
        if (c.name.isEmpty() && c.mobile.isEmpty() && c.id.isEmpty() && c.rsn.isEmpty()) return null;
        return c;
    }

    boolean isDup(Customer n) {
        for (Customer c : all) {
            if (!n.id.isEmpty() && n.id.equals(c.id)) return true;
            if (!n.rsn.isEmpty() && n.rsn.equals(c.rsn)) return true;
        }
        return false;
    }

    // ---------- Excel import ----------
    static final int REQ_FILE = 202;
    ArrayList<Customer> pendingRows = new ArrayList<>();
    boolean pendingOwn = false;               // इसी ऐप की Export की हुई फ़ाइल है
    volatile boolean lastParsedOwn = false;

    interface RowSink { boolean row(ArrayList<String> cells) throws Exception; }

    void pickExcel() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        i.setType("*/*");
        i.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", "application/octet-stream"});
        startActivityForResult(i, REQ_FILE);
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == REQ_SAVE) {
            if (res == RESULT_OK && data != null && data.getData() != null && pendingExport != null) {
                try {
                    OutputStream o = getContentResolver().openOutputStream(data.getData());
                    o.write(pendingExport);
                    o.close();
                    Toast.makeText(this, "Saved ✅", Toast.LENGTH_LONG).show();
                } catch (Exception e) {
                    Toast.makeText(this, "Could not save: " + e.getMessage(), Toast.LENGTH_LONG).show();
                }
            }
            pendingExport = null;
            return;
        }
        if (req == REQ_FILE && res == RESULT_OK && data != null && data.getData() != null) {
            Uri u = data.getData();
            pendingUri = null;
            try {                                    // इस फ़ाइल को हमेशा के लिए पढ़ने+लिखने की इजाज़त
                getContentResolver().takePersistableUriPermission(u,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
                pendingUri = u;
            } catch (Exception e) {
                Toast.makeText(this, "This location cannot be kept linked for auto-saving. Pick the file from Files / Downloads / Documents.", Toast.LENGTH_LONG).show();
            }
            readExcel(u);
        }
    }

    void readExcel(final Uri uri) {
        Toast.makeText(this, "Reading Excel file…", Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            try {
                File tmp = new File(getCacheDir(), "import.xlsx");
                InputStream in = getContentResolver().openInputStream(uri);
                FileOutputStream out = new FileOutputStream(tmp);
                byte[] buf = new byte[65536];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                out.close();
                in.close();
                final ArrayList<Customer> rows = parseExcel(tmp);
                tmp.delete();
                runOnUiThread(() -> askImport(rows));
            } catch (final Exception e) {
                runOnUiThread(() -> new AlertDialog.Builder(this)
                        .setTitle("Could not read file")
                        .setMessage("Only .xlsx files are supported. For an old .xls file, open it in Excel and use Save As .xlsx.\n\n" + e)
                        .setPositiveButton("OK", null).show());
            }
        }).start();
    }

    void askImport(ArrayList<Customer> rows) {
        if (rows.isEmpty()) {
            Toast.makeText(this, "No customers found in the file", Toast.LENGTH_LONG).show();
            return;
        }
        pendingRows = rows;
        pendingOwn = lastParsedOwn;
        new AlertDialog.Builder(this)
                .setTitle(rows.size() + " customers found in Excel")
                .setMessage(pendingOwn
                        ? "This file was exported from this app. All columns (status, father, near by...) are read exactly as saved.\n\n\"Replace all\" gives back the same list as in the file."
                        : "Name, village, mobile, work order and RSN were detected automatically.")
                .setPositiveButton("Add to list", (d, w) -> applyImport(false))
                .setNeutralButton("Replace all", (d, w) -> applyImport(true))
                .setNegativeButton("Cancel", (d, w) -> pendingUri = null)
                .show();
    }

    Customer findDup(Customer n) {
        for (Customer c : all) {
            if (!n.id.isEmpty() && n.id.equals(c.id)) return c;
            if (!n.rsn.isEmpty() && n.rsn.equals(c.rsn)) return c;
        }
        if (n.id.isEmpty() && n.rsn.isEmpty() && !n.name.isEmpty()) {
            for (Customer c : all) {
                if (c.id.isEmpty() && c.rsn.isEmpty() && n.name.equalsIgnoreCase(c.name)
                        && n.mobile.equals(c.mobile)) return c;
            }
        }
        return null;
    }

    // अपनी Export वाली फ़ाइल में एक ही पंक्ति पहचानने की कुंजी: WO + RSN + नाम + मोबाइल
    Customer findSame(Customer n) {
        for (Customer c : all) {
            if (n.id.equals(c.id) && n.rsn.equals(c.rsn) && n.name.equalsIgnoreCase(c.name)
                    && n.mobile.equals(c.mobile)) return c;
        }
        return null;
    }

    void applyImport(boolean replace) {
        if (replace && pendingOwn) {                 // हूबहू वही लिस्ट वापस
            all.clear();
            all.addAll(pendingRows);
            int total = pendingRows.size();
            pendingRows = new ArrayList<>();
            saveData();
            applyFilter();
            Toast.makeText(this, total + " customers restored exactly as in the file", Toast.LENGTH_LONG).show();
            offerLink();
            return;
        }
        if (replace) all.clear();
        int added = 0, updated = 0;
        for (Customer n : pendingRows) {
            Customer ex = pendingOwn ? findSame(n) : findDup(n);
            if (ex == null) { all.add(n); added++; continue; }
            if (pendingOwn) {                        // फ़ाइल को सही मानो: बदली हुई चीज़ें अपडेट
                boolean chg = !(ex.status.equals(n.status) && ex.village.equals(n.village)
                        && ex.type.equals(n.type) && ex.stb.equals(n.stb)
                        && ex.father.equals(n.father) && ex.near.equals(n.near));
                ex.status = n.status; ex.village = n.village; ex.type = n.type;
                ex.stb = n.stb; ex.father = n.father; ex.near = n.near; ex.odu = n.odu;
                if (ex.waSent.isEmpty()) ex.waSent = n.waSent;
                if (chg) updated++;
                continue;
            }
            boolean ch = false;
            if (ex.father.isEmpty() && !n.father.isEmpty()) { ex.father = n.father; ch = true; }
            if (ex.near.isEmpty() && !n.near.isEmpty()) { ex.near = n.near; ch = true; }
            if (ex.status.isEmpty() && !n.status.isEmpty()) { ex.status = n.status; ch = true; }
            if (ex.village.isEmpty() && !n.village.isEmpty()) { ex.village = n.village; ch = true; }
            if (ex.mobile.isEmpty() && !n.mobile.isEmpty()) { ex.mobile = n.mobile; ch = true; }
            if (ex.type.isEmpty() && !n.type.isEmpty()) { ex.type = n.type; ch = true; }
            if (ex.stb.isEmpty() && !n.stb.isEmpty()) { ex.stb = n.stb; ch = true; }
            if (ex.odu.isEmpty() && !n.odu.isEmpty()) { ex.odu = n.odu; ch = true; }
            if (ch) updated++;
        }
        pendingRows = new ArrayList<>();
        saveData();
        applyFilter();
        Toast.makeText(this, added + " new added, " + updated + " updated", Toast.LENGTH_LONG).show();
        offerLink();
    }

    // ---------- जुड़ी हुई फ़ाइल: ऐप हर बदलाव इसी फ़ाइल में सेव करता है ----------
    Uri pendingUri = null;
    boolean linkDirty = false;
    final Object linkLock = new Object();
    final Handler saveHandler = new Handler(Looper.getMainLooper());
    final Runnable linkWriter = () -> { linkDirty = false; writeLinkedNow(false); };

    Uri linkUri() {
        String s = getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("link_uri", null);
        return s == null ? null : Uri.parse(s);
    }

    String linkName() {
        Uri u = linkUri();
        if (u == null) return "";
        try (android.database.Cursor c = getContentResolver().query(u,
                new String[]{android.provider.OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst()) return c.getString(0);
        } catch (Exception e) { }
        return "file";
    }

    void offerLink() {
        final Uri u = pendingUri;
        pendingUri = null;
        if (u == null) return;
        if (pendingOwn) { linkFile(u); return; }      // अपने ही फ़ॉर्मैट की फ़ाइल: सीधे जोड़ दो
        new AlertDialog.Builder(this)
                .setTitle("Keep this file updated?")
                .setMessage("Link this file so every change in the app is saved into it automatically.\n\n"
                        + "The file will be rewritten in this app's format (No., Work Order, Name, Village, Mobile, RSN, Type, Status, STB, Father, Near By, WA Sent). "
                        + "Keep a copy of the original if you need it.")
                .setPositiveButton("Link", (d, w) -> linkFile(u))
                .setNegativeButton("No", null)
                .show();
    }

    void linkFile(Uri u) {
        getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString("link_uri", u.toString()).apply();
        writeLinkedNow(true);
    }

    void scheduleLinkedWrite() {
        if (linkUri() == null) return;
        linkDirty = true;
        saveHandler.removeCallbacks(linkWriter);
        saveHandler.postDelayed(linkWriter, 1500);
    }

    void writeLinkedNow(final boolean report) {
        final Uri u = linkUri();
        if (u == null) return;
        final byte[] data;
        try { data = buildXlsx(); } catch (Exception e) { return; }
        new Thread(() -> {
            synchronized (linkLock) {
                try {
                    OutputStream o = getContentResolver().openOutputStream(u, "wt");
                    o.write(data);
                    o.close();
                    if (report) runOnUiThread(() -> Toast.makeText(this,
                            "Linked ✅ Every change now saves into: " + linkName(), Toast.LENGTH_LONG).show());
                } catch (final Exception e) {
                    runOnUiThread(() -> Toast.makeText(this,
                            "Could not save into the linked file (" + e.getMessage() + "). Use Import to link it again.",
                            Toast.LENGTH_LONG).show());
                }
            }
        }).start();
    }

    ArrayList<Customer> parseExcel(File f) throws Exception {
        final ArrayList<Customer> out = new ArrayList<>();
        lastParsedOwn = false;
        final ArrayList<Customer> known = new ArrayList<>(all);
        final int[][] map = {null};
        final boolean[] first = {true};
        ZipFile zf = new ZipFile(f);
        try {
            ArrayList<String> shared = readShared(zf);
            for (String[] sh : readSheetList(zf)) {
                final String sheetName = sh[0];
                map[0] = null;
                first[0] = true;
                readSheet(zf, sh[1], shared, cells -> {
                    if (first[0]) {
                        first[0] = false;
                        int[] m = headerMap(cells);
                        if (m != null) { map[0] = m; if (m[8] >= 0 || m[9] >= 0) lastParsedOwn = true; return true; }
                        map[0] = defaultMap(cells);
                    }
                    Customer c = rowToCustomer(sheetName, cells, map[0], known);
                    if (c != null) { out.add(c); known.add(c); }
                    return out.size() < 50000;
                });
            }
        } finally {
            zf.close();
        }
        return out;
    }

    static String clean(String s) {
        if (s == null) return "";
        s = s.replace('\u00a0', ' ').trim();
        return s.equals("#N/A") ? "" : s;
    }

    static String get(ArrayList<String> cells, int i) {
        return (i < 0 || i >= cells.size()) ? "" : clean(cells.get(i));
    }

    int[] headerMap(ArrayList<String> cells) {
        int[] m = {-1, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1};
        for (int i = 0; i < cells.size(); i++) {
            String h = clean(cells.get(i)).toLowerCase(Locale.ROOT);
            if (h.isEmpty()) continue;
            int k = -1;
            if (h.contains("wa sent")) k = 10;
            else if (h.equals("odu") || h.equals("odu / c6")) k = 11;
            else if (h.contains("father")) k = 8;
            else if (h.contains("near")) k = 9;
            else if (h.contains("order id") || h.contains("work order") || h.equals("wo") || h.equals("order")) k = 0;
            else if (h.equals("name") || h.contains("customer")) k = 1;
            else if (h.contains("address") || h.contains("village") || h.contains("location")) k = 2;
            else if (h.contains("mobile") || h.contains("phone") || h.contains("contact")) k = 3;
            else if (h.contains("stb")) k = 7;
            else if (h.contains("serial") || h.equals("rsn")) k = 4;
            else if (h.equals("type")) k = 5;
            else if (h.contains("remark") || h.contains("status")) k = 6;
            if (k >= 0 && m[k] < 0) m[k] = i;
        }
        return (m[1] >= 0 && m[3] >= 0) ? m : null;
    }

    int[] defaultMap(ArrayList<String> cells) {
        if (cells.size() >= 5 && get(cells, 0).replaceAll("\\D", "").matches("\\d{9,10}"))
            return new int[]{0, 1, 2, 3, 4, 5, 6, -1, -1, -1};
        return null;
    }

    Customer rowToCustomer(String sheet, ArrayList<String> cells, int[] m, List<Customer> known) {
        Customer c;
        if (m == null) {
            StringBuilder sb = new StringBuilder();
            for (String s : cells) sb.append(clean(s)).append('\t');
            c = smartParse(sb.toString(), known);
            if (c == null) return null;
        } else {
            c = new Customer();
            boolean own = m.length > 9 && (m[8] >= 0 || m[9] >= 0);   // इसी ऐप की Export की हुई फ़ाइल
            if (own) {
                // बिना कुछ बदले, जैसा सेव था वैसा ही वापस
                c.id = get(cells, m[0]);
                c.name = get(cells, m[1]);
                c.village = get(cells, m[2]);
                c.mobile = get(cells, m[3]);
                c.rsn = get(cells, m[4]);
                c.type = get(cells, m[5]);
                c.status = get(cells, m[6]);
                c.stb = get(cells, m[7]);
            } else {
                c.id = get(cells, m[0]).replaceAll("\\D", "");
                c.name = title(get(cells, m[1]));
                String v = get(cells, m[2]);
                if (!v.isEmpty()) {
                    String cv = canonVillage(v, known);
                    c.village = cv != null ? cv : title(v);
                }
                String mob = get(cells, m[3]).replaceAll("\\D", "");
                c.mobile = mob.length() > 10 ? mob.substring(mob.length() - 10) : mob;
                c.rsn = get(cells, m[4]).replace(" ", "").toUpperCase(Locale.ROOT);
                c.type = get(cells, m[5]).toUpperCase(Locale.ROOT);
                c.stb = get(cells, m[7]).replace(" ", "").toUpperCase(Locale.ROOT);
                String st = get(cells, m[6]);
                String sl = st.toLowerCase(Locale.ROOT);
                c.status = (sl.equals("yes") || sl.equals("y")) ? "Yes"
                        : (sl.equals("not") || sl.equals("no")) ? "Not Returning"
                        : sl.equals("done") ? "Done" : st;
            }
            c.father = get(cells, m.length > 8 ? m[8] : -1);
            c.near = get(cells, m.length > 9 ? m[9] : -1);
            c.waSent = get(cells, m.length > 10 ? m[10] : -1);
            c.odu = get(cells, m.length > 11 ? m[11] : -1);
        }
        String dk = kindOf(c.rsn);
        if (!dk.isEmpty()) c.type = dk;                      // RSN से पहचान: C6 / ODU / IDU / STB
        if (c.type.isEmpty()) {
            String sn = sheet.toLowerCase(Locale.ROOT);
            if (sn.contains("idu")) c.type = "IDU";
            else if (sn.contains("odu")) c.type = "ODU";
        }
        if (c.name.equalsIgnoreCase("name")) return null;
        if (c.name.isEmpty() && c.mobile.isEmpty() && c.id.isEmpty() && c.rsn.isEmpty()) return null;
        return c;
    }

    // ---------- xlsx reader (no library) ----------
    static int colIndex(String ref) {
        int idx = 0;
        for (int i = 0; i < ref.length(); i++) {
            char ch = ref.charAt(i);
            if (!Character.isLetter(ch)) break;
            idx = idx * 26 + (Character.toUpperCase(ch) - 'A' + 1);
        }
        return idx - 1;
    }

    static String normNum(String v) {
        v = v.trim();
        if (v.matches("-?\\d+(\\.\\d+)?[eE][+-]?\\d+")) {
            try { return new BigDecimal(v).toPlainString(); } catch (Exception e) { }
        }
        if (v.matches("\\d+\\.0+")) return v.substring(0, v.indexOf('.'));
        return v;
    }

    ArrayList<String> readShared(ZipFile zf) throws Exception {
        ArrayList<String> out = new ArrayList<>();
        ZipEntry ze = zf.getEntry("xl/sharedStrings.xml");
        if (ze == null) return out;
        XmlPullParser p = Xml.newPullParser();
        p.setInput(zf.getInputStream(ze), null);
        StringBuilder sb = null;
        boolean inRph = false;
        int ev = p.getEventType();
        while (ev != XmlPullParser.END_DOCUMENT) {
            if (ev == XmlPullParser.START_TAG) {
                String n = p.getName();
                if (n.equals("si")) sb = new StringBuilder();
                else if (n.equals("rPh")) inRph = true;
                else if (n.equals("t") && sb != null && !inRph) sb.append(p.nextText());
            } else if (ev == XmlPullParser.END_TAG) {
                String n = p.getName();
                if (n.equals("rPh")) inRph = false;
                else if (n.equals("si")) { out.add(sb == null ? "" : sb.toString()); sb = null; }
            }
            ev = p.next();
        }
        return out;
    }

    ArrayList<String[]> readSheetList(ZipFile zf) throws Exception {
        java.util.HashMap<String, String> rel = new java.util.HashMap<>();
        XmlPullParser p = Xml.newPullParser();
        p.setInput(zf.getInputStream(zf.getEntry("xl/_rels/workbook.xml.rels")), null);
        for (int ev = p.getEventType(); ev != XmlPullParser.END_DOCUMENT; ev = p.next()) {
            if (ev == XmlPullParser.START_TAG && p.getName().equals("Relationship"))
                rel.put(p.getAttributeValue(null, "Id"), p.getAttributeValue(null, "Target"));
        }
        ArrayList<String[]> out = new ArrayList<>();
        XmlPullParser q = Xml.newPullParser();
        q.setInput(zf.getInputStream(zf.getEntry("xl/workbook.xml")), null);
        for (int ev = q.getEventType(); ev != XmlPullParser.END_DOCUMENT; ev = q.next()) {
            if (ev == XmlPullParser.START_TAG && q.getName().equals("sheet")) {
                String name = q.getAttributeValue(null, "name");
                String rid = null;
                for (int i = 0; i < q.getAttributeCount(); i++) {
                    String an = q.getAttributeName(i);
                    if (an.equals("r:id") || an.equals("id")) rid = q.getAttributeValue(i);
                }
                String target = rid == null ? null : rel.get(rid);
                if (target == null) continue;
                out.add(new String[]{name == null ? "" : name, target.startsWith("/") ? target.substring(1) : "xl/" + target});
            }
        }
        return out;
    }

    static String readInline(XmlPullParser p) throws Exception {
        StringBuilder sb = new StringBuilder();
        int ev = p.next();
        while (!(ev == XmlPullParser.END_TAG && p.getName().equals("is"))) {
            if (ev == XmlPullParser.START_TAG && p.getName().equals("t")) sb.append(p.nextText());
            ev = p.next();
        }
        return sb.toString();
    }

    void readSheet(ZipFile zf, String path, ArrayList<String> shared, RowSink sink) throws Exception {
        ZipEntry ze = zf.getEntry(path);
        if (ze == null) return;
        XmlPullParser p = Xml.newPullParser();
        p.setInput(zf.getInputStream(ze), null);
        ArrayList<String> row = new ArrayList<>();
        int col = -1, blankStreak = 0;
        String t = null, val = "";
        int ev = p.getEventType();
        while (ev != XmlPullParser.END_DOCUMENT) {
            if (ev == XmlPullParser.START_TAG) {
                String n = p.getName();
                if (n.equals("row")) { row = new ArrayList<>(); col = -1; }
                else if (n.equals("c")) {
                    String ref = p.getAttributeValue(null, "r");
                    col = ref != null ? colIndex(ref) : col + 1;
                    t = p.getAttributeValue(null, "t");
                    val = "";
                } else if (n.equals("v")) val = p.nextText();
                else if (n.equals("is")) val = readInline(p);
            } else if (ev == XmlPullParser.END_TAG) {
                String n = p.getName();
                if (n.equals("c")) {
                    String v = val;
                    if ("s".equals(t)) {
                        try {
                            int i = Integer.parseInt(v.trim());
                            v = i < shared.size() ? shared.get(i) : "";
                        } catch (Exception e) { v = ""; }
                    } else if (t == null || "n".equals(t)) v = normNum(v);
                    while (row.size() <= col) row.add("");
                    if (col >= 0) row.set(col, v);
                } else if (n.equals("row")) {
                    boolean blank = true;
                    for (String s : row) if (!s.trim().isEmpty()) { blank = false; break; }
                    if (blank) { if (++blankStreak >= 200) return; }
                    else { blankStreak = 0; if (!sink.row(row)) return; }
                }
            }
            ev = p.next();
        }
    }

    // ---------- View / Edit: बिना टाइटल, बिना बटन; बैक दबाते ही अपने-आप सेव ----------
    private Runnable editCommit = null;

    private int dpx(float v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }

    private static GradientDrawable roundBg(int color, float radiusPx) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(radiusPx);
        return g;
    }

    // RSN के 4-5वें अक्षर से डिवाइस पहचानो: HG = IDU, OD = ODU (C6 भी ODU), SB = STB
    static String kindOf(String rsn) {
        String s = rsn == null ? "" : rsn.trim().toUpperCase(Locale.ROOT);
        if (s.length() >= 5) {
            String k = s.substring(3, 5);
            if (k.equals("HG")) return "IDU";
            if (k.equals("OD")) return s.length() > 5 && s.charAt(5) == '3' ? "C6" : "ODU";
            if (k.equals("SB")) return "STB";
        }
        return "";
    }

    // ODU वाले खाने का नाम: नंबर से पहचान (C6 या ODU), न हो सके तो टाइप से
    static String oduLabel(String num, String type) {
        String k = kindOf(num);
        if (k.equals("C6") || k.equals("ODU")) return k;
        return "C6".equalsIgnoreCase(type) ? "C6" : "ODU";
    }

    // सभी कस्टमर का टाइप RSN से ठीक करो (पहले C6 को भी ODU लिखा रहता था)
    void fixTypes() {
        boolean ch = false;
        for (Customer c : all) {
            String k = kindOf(c.rsn);
            if (!k.isEmpty() && !k.equals(c.type)) { c.type = k; ch = true; }
        }
        if (ch) saveData();
    }

    static String kindOfType(String t) {
        String s = t == null ? "" : t.trim().toUpperCase(Locale.ROOT);
        if (s.equals("C6") || s.equals("ODU")) return "ODU";
        if (s.equals("IDU") || s.equals("STB")) return s;
        return "";
    }

    private EditText editField(LinearLayout parent, String label, String value, int inputType) {
        TextView t = new TextView(this);
        t.setText(label);
        t.setTextColor(0xFF9AA0B8);
        t.setTextSize(12);
        t.setPadding(dpx(4), dpx(12), 0, dpx(4));
        parent.addView(t);
        EditText e = new EditText(this);
        e.setInputType(inputType);
        e.setText(value);
        e.setTextColor(Color.WHITE);
        e.setTextSize(17);
        e.setSingleLine(true);
        e.setBackground(roundBg(0xFF2A2C3A, dpx(12)));
        e.setPadding(dpx(14), dpx(12), dpx(14), dpx(12));
        parent.addView(e, new LinearLayout.LayoutParams(-1, -2));
        return e;
    }

    // डिवाइस की लाइन: रंगीन नाम (ODU / IDU / STB) और उसका नंबर
    private EditText deviceRow(LinearLayout parent, String label, int color, String value) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackground(roundBg(0xFF2A2C3A, dpx(12)));
        TextView t = new TextView(this);
        t.setText(label);
        t.setTextColor(color);
        t.setTextSize(14);
        t.setTypeface(null, android.graphics.Typeface.BOLD);
        t.setGravity(Gravity.CENTER);
        row.addView(t, new LinearLayout.LayoutParams(dpx(58), -2));
        EditText e = new EditText(this);
        e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS);
        e.setText(value);
        e.setTextColor(Color.WHITE);
        e.setTextSize(17);
        e.setSingleLine(true);
        e.setBackground(null);
        e.setPadding(0, dpx(12), dpx(14), dpx(12));
        row.addView(e, new LinearLayout.LayoutParams(0, -2, 1f));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dpx(8);
        parent.addView(row, lp);
        return e;
    }

    private static String up(EditText e) {
        return e.getText().toString().trim().replace(" ", "").toUpperCase(Locale.ROOT);
    }

    void showEdit(final Customer c, final boolean isNew) {
        final Dialog dlg = new Dialog(this);
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);

        final ScrollView sv = new ScrollView(this);
        sv.setBackground(roundBg(0xFF1C1D27, dpx(26)));
        sv.setClipToOutline(true);
        sv.setOutlineProvider(android.view.ViewOutlineProvider.BACKGROUND);
        final LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dpx(20), dpx(10), dpx(20), dpx(24));
        sv.addView(root);

        final EditText eWo = editField(root, "Work Order No.", c.id, InputType.TYPE_CLASS_TEXT);
        final EditText eName = editField(root, "Customer Name", c.name, InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        final EditText eFather = editField(root, "Father Name", c.father, InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        final EditText eLoc = editField(root, "Village / Location", c.village, InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        final EditText eNear = editField(root, "Near By / Full address", c.near, InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        final EditText eMob = editField(root, "Mobile Number", c.mobile, InputType.TYPE_CLASS_PHONE);

        // डिवाइस: जो हैं सिर्फ़ वही दिखते हैं (ODU अकेला, या IDU + STB, या तीनों)
        TextView dh = new TextView(this);
        dh.setText("Devices");
        dh.setTextColor(0xFF9AA0B8);
        dh.setTextSize(12);
        dh.setPadding(dpx(4), dpx(16), 0, 0);
        root.addView(dh);

        String vOdu = c.odu, vIdu = "", vStb = c.stb, vOther = "";
        String kind = kindOf(c.rsn);
        if (kind.isEmpty()) kind = kindOfType(c.type);
        if (!c.rsn.isEmpty()) {
            if (kind.equals("ODU") || kind.equals("C6")) { if (vOdu.isEmpty()) vOdu = c.rsn; else vOther = c.rsn; }
            else if (kind.equals("IDU")) vIdu = c.rsn;
            else if (kind.equals("STB")) { if (vStb.isEmpty()) vStb = c.rsn; else vOther = c.rsn; }
            else vOther = c.rsn;
        }
        final boolean wasC6 = c.type.equalsIgnoreCase("C6");
        final String origRsn = c.rsn;
        final String oduName = oduLabel(vOdu, c.type);
        final EditText eOdu = vOdu.isEmpty() ? null
                : deviceRow(root, oduName, oduName.equals("C6") ? 0xFFF58AB5 : 0xFF45C4D6, vOdu);
        final EditText eIdu = vIdu.isEmpty() ? null : deviceRow(root, "IDU", 0xFF8B7CFF, vIdu);
        final EditText eStb = vStb.isEmpty() ? null : deviceRow(root, "STB", 0xFFF59E5B, vStb);
        final ArrayList<EditText> eOthers = new ArrayList<>();
        if (!vOther.isEmpty()) eOthers.add(deviceRow(root, "RSN", 0xFF9AA0B8, vOther));
        if (eOdu == null && eIdu == null && eStb == null && eOthers.isEmpty()) {
            eOthers.add(deviceRow(root, "RSN", 0xFF9AA0B8, ""));      // कुछ नहीं है: एक खाली खाना, टाइप करने पर अपने-आप पहचान
        }
        final TextView addDev = new TextView(this);
        addDev.setText("+ Add another RSN");
        addDev.setTextColor(0xFF8B7CFF);
        addDev.setTextSize(14);
        addDev.setPadding(dpx(4), dpx(12), dpx(4), dpx(4));
        addDev.setOnClickListener(x -> {
            EditText ne = deviceRow(root, "RSN", 0xFF9AA0B8, "");
            eOthers.add(ne);
            root.removeView(addDev);                    // लाइन के नीचे ही रहे
            root.addView(addDev);
            ne.requestFocus();
        });
        root.addView(addDev);

        // स्टेटस: Select से Done / Yes / Call Not Picked / Not Returning
        TextView sh = new TextView(this);
        sh.setText("Status");
        sh.setTextColor(0xFF9AA0B8);
        sh.setTextSize(12);
        sh.setPadding(dpx(4), dpx(12), 0, dpx(4));
        root.addView(sh);
        LinearLayout srow = new LinearLayout(this);
        srow.setOrientation(LinearLayout.HORIZONTAL);
        srow.setGravity(Gravity.CENTER_VERTICAL);
        final EditText eSt = new EditText(this);
        eSt.setText(c.status);
        eSt.setHint("Not set");
        eSt.setHintTextColor(0xFF6E7390);
        eSt.setTextColor(Color.WHITE);
        eSt.setTextSize(17);
        eSt.setSingleLine(true);
        eSt.setFocusable(false);
        eSt.setBackground(roundBg(0xFF2A2C3A, dpx(12)));
        eSt.setPadding(dpx(14), dpx(12), dpx(14), dpx(12));
        srow.addView(eSt, new LinearLayout.LayoutParams(0, -2, 1f));
        TextView pick = new TextView(this);
        pick.setText("▼ Select");
        pick.setTextColor(Color.WHITE);
        pick.setTextSize(15);
        pick.setGravity(Gravity.CENTER);
        pick.setBackground(roundBg(0xFF6B5CE7, dpx(12)));
        pick.setPadding(dpx(16), dpx(12), dpx(16), dpx(12));
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(-2, -2);
        plp.leftMargin = dpx(8);
        srow.addView(pick, plp);
        root.addView(srow, new LinearLayout.LayoutParams(-1, -2));
        View.OnClickListener choose = x -> showPresets(eSt);
        eSt.setOnClickListener(choose);
        pick.setOnClickListener(choose);

        // ---- सेव: बैक दबाने, बाहर दबाने या ऐप से निकलने पर ----
        final boolean[] added = {false};
        final Runnable commit = () -> {
            String vo = eOdu == null ? "" : up(eOdu);
            String vi = eIdu == null ? "" : up(eIdu);
            String vs = eStb == null ? "" : up(eStb);
            String unk = "";
            for (EditText e : eOthers) {
                String v = up(e);
                if (v.isEmpty()) continue;
                String k = kindOf(v);
                if ((k.equals("ODU") || k.equals("C6")) && vo.isEmpty()) vo = v;
                else if (k.equals("IDU") && vi.isEmpty()) vi = v;
                else if (k.equals("STB") && vs.isEmpty()) vs = v;
                else unk = unk.isEmpty() ? v : unk + " " + v;
            }
            String newRsn = "", newType = "", newStb = "", newOdu = "";
            if (!vo.isEmpty() && vi.isEmpty() && vs.isEmpty() && unk.isEmpty()) {
                newRsn = vo;                                         // ODU / C6 अकेला
                newType = oduLabel(vo, (wasC6 && vo.equals(origRsn)) ? "C6" : "ODU");
            } else {
                newOdu = vo;
                if (!vi.isEmpty()) { newRsn = vi; newType = "IDU"; newStb = vs; }
                else if (!vs.isEmpty()) { newRsn = vs; newType = "STB"; }
                if (!unk.isEmpty()) {
                    if (newRsn.isEmpty()) newRsn = unk;
                    else if (newStb.isEmpty()) newStb = unk;
                    else newRsn = newRsn + " " + unk;
                }
            }
            String wo = eWo.getText().toString().trim();
            String name = eName.getText().toString().trim();
            String mob = eMob.getText().toString().trim();
            String father = eFather.getText().toString().trim();
            String loc = eLoc.getText().toString().trim();
            String near = eNear.getText().toString().trim();
            boolean empty = wo.isEmpty() && name.isEmpty() && mob.isEmpty() && father.isEmpty() && loc.isEmpty()
                    && near.isEmpty() && newRsn.isEmpty() && newStb.isEmpty() && newOdu.isEmpty();
            if (isNew && !added[0] && empty) return;                  // नया और खाली: कुछ नहीं जोड़ना
            c.id = wo; c.name = name; c.mobile = mob; c.father = father; c.village = loc; c.near = near;
            c.rsn = newRsn; c.type = newType; c.stb = newStb; c.odu = newOdu;
            c.status = eSt.getText().toString().trim();
            if (isNew && !added[0]) { all.add(0, c); added[0] = true; }
            saveData();
            applyFilter();
        };
        editCommit = commit;
        dlg.setOnDismissListener(x -> {
            commit.run();
            editCommit = null;
        });

        dlg.setContentView(sv);
        Window w = dlg.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.setLayout((int) (getResources().getDisplayMetrics().widthPixels * 0.92f), ViewGroup.LayoutParams.WRAP_CONTENT);
            w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                    | (isNew ? WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE : WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN));
        }
        dlg.show();
        if (isNew) eWo.requestFocus();
    }

    static final String[] PRESETS = {"Done", "Yes", "Call Not Picked", "Not Returning"};
    static final String[] TYPES = {"ODU", "IDU", "STB", "C6"};

    void showTypes(final EditText target) {
        new AlertDialog.Builder(this).setTitle("Select type")
                .setItems(TYPES, (d, w) -> target.setText(TYPES[w]))
                .setNeutralButton("Clear", (d, w) -> target.setText(""))
                .setNegativeButton("Cancel", null)
                .show();
    }

    void showPresets(final EditText target) {
        new AlertDialog.Builder(this).setTitle("Select status")
                .setItems(PRESETS, (d, w) -> target.setText(PRESETS[w]))
                .setNeutralButton("Clear", (d, w) -> target.setText(""))
                .show();
    }

    // ---------- Export ----------
    static final int REQ_SAVE = 303;
    byte[] pendingExport = null;

    void showExportDialog() {
        new AlertDialog.Builder(this)
                .setTitle("Export as")
                .setItems(new String[]{"📊 Excel file (.xlsx)", "🌐 HTML page (search + call + edit)"},
                        (d, w) -> startExport(w == 0))
                .setNegativeButton("Cancel", null)
                .show();
    }

    void startExport(boolean excel) {
        try {
            String stamp = new SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(new Date());
            String mime, name;
            if (excel) {
                pendingExport = buildXlsx();
                mime = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
                name = "customer_list_" + stamp + ".xlsx";
            } else {
                pendingExport = buildHtml().getBytes("UTF-8");
                mime = "text/html";
                name = "customer_list_" + stamp + ".html";
            }
            Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType(mime);
            i.putExtra(Intent.EXTRA_TITLE, name);
            startActivityForResult(i, REQ_SAVE);
        } catch (Exception e) {
            Toast.makeText(this, "Export failed: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    String buildHtml() throws Exception {
        String json = toJson().toString().replace("<", "\\u003c");
        return HtmlTemplate.HTML.replace("__DATA__", json)
                .replace("__STAMP__", String.valueOf(System.currentTimeMillis()));
    }

    static String x(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    static void put(ZipOutputStream z, String name, String content) throws Exception {
        z.putNextEntry(new ZipEntry(name));
        z.write(content.getBytes("UTF-8"));
        z.closeEntry();
    }

    byte[] buildXlsx() throws Exception {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        ZipOutputStream z = new ZipOutputStream(bos);
        String xml = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>";
        put(z, "[Content_Types].xml", xml
            + "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">"
            + "<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>"
            + "<Default Extension=\"xml\" ContentType=\"application/xml\"/>"
            + "<Override PartName=\"/xl/workbook.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml\"/>"
            + "<Override PartName=\"/xl/worksheets/sheet1.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml\"/>"
            + "</Types>");
        put(z, "_rels/.rels", xml
            + "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">"
            + "<Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument\" Target=\"xl/workbook.xml\"/>"
            + "</Relationships>");
        put(z, "xl/workbook.xml", xml
            + "<workbook xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\" "
            + "xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\">"
            + "<sheets><sheet name=\"Customers\" sheetId=\"1\" r:id=\"rId1\"/></sheets></workbook>");
        put(z, "xl/_rels/workbook.xml.rels", xml
            + "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">"
            + "<Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet\" Target=\"worksheets/sheet1.xml\"/>"
            + "</Relationships>");

        StringBuilder sb = new StringBuilder(xml);
        sb.append("<worksheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\"><sheetData>");
        String[] head = {"No.", "Work Order", "Name", "Village / Location", "Mobile", "RSN", "Type", "Status", "STB", "Father Name", "Near By", "WA Sent", "ODU"};
        addRow(sb, 1, head);
        int r = 2;
        for (Customer c : all) {
            addRow(sb, r, new String[]{String.valueOf(r - 1), c.id, c.name, c.village, c.mobile, c.rsn, c.type, c.status, c.stb, c.father, c.near, c.waSent, c.odu});
            r++;
        }
        sb.append("</sheetData></worksheet>");
        put(z, "xl/worksheets/sheet1.xml", sb.toString());
        z.close();
        return bos.toByteArray();
    }

    void addRow(StringBuilder sb, int row, String[] cells) {
        sb.append("<row r=\"").append(row).append("\">");
        for (int i = 0; i < cells.length; i++) {
            sb.append("<c r=\"").append((char) ('A' + i)).append(row).append("\" t=\"inlineStr\"><is><t>")
              .append(x(cells[i])).append("</t></is></c>");
        }
        sb.append("</row>");
    }

    // ---------- Search ----------
    void applyFilter() {
        String q = search.getText().toString().trim().toLowerCase(Locale.ROOT);
        String[] words = q.isEmpty() ? new String[0] : q.split("\\s+");
        shown.clear();
        for (Customer c : all) {
            String hay = c.all();
            boolean ok = true;
            for (String w : words) { if (!hay.contains(w)) { ok = false; break; } }
            if (ok) shown.add(c);
        }
        count.setText(shown.size() + " / " + all.size());
        sendAll.setText("📨 Send all (" + eligible().size() + ")");
        adapter.notifyDataSetChanged();
    }

    void deleteCustomer(Customer c) {
        all.remove(c);
        saveData();
        list.resetOpen();
        applyFilter();
        Toast.makeText(this, "Deleted", Toast.LENGTH_SHORT).show();
    }

    // ---------- WhatsApp ----------
    // Message sent to customers (editable from the "Message" link on the main screen).
    // {NAME} {WO} {RSN} {MOBILE} {VILLAGE} are filled in for each customer.
    static final String DEFAULT_MSG =
        "नमस्ते {NAME} जी,\n\n" +
        "आपके नाम पर Jio AirFiber (वाईफाई) का कनेक्शन था। वह काफ़ी समय से बंद होने के कारण कंपनी ने उसे सस्पेंड कर दिया है और कनेक्शन बंद हो चुका है।\n\n" +
        "आपकी जानकारी:\n" +
        "नाम: {NAME}\n" +
        "वर्क ऑर्डर: {WO}\n" +
        "सीरियल नंबर (RSN): {RSN}\n\n" +
        "हम आपका डिवाइस पिकअप करके कंपनी में जमा करवाना चाहते हैं। कृपया अपना एड्रेस और मोबाइल नंबर हमें कन्फर्म करवा दें, ताकि हम आकर डिवाइस ले जाएँ।\n\n" +
        "आप चाहें तो खुद डिवाइस यहाँ जमा करवा सकते हैं:\n" +
        "मन्नत कम्युनिकेशन, वाटर बक्स वाली गली, Moonak\n\n" +
        "या तरसेम जी को इस नंबर पर कॉल करें: 9988863580\n" +
        "वे आकर आपका डिवाइस पिकअप करके कंपनी में जमा कर देंगे।\n\n" +
        "धन्यवाद\n" +
        "मन्नत कम्युनिकेशन";

    ArrayList<Customer> waQueue = new ArrayList<>();
    int waIndex = 0;
    boolean waActive = false, waOpened = false;

    String template() {
        return getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("wa_msg", DEFAULT_MSG);
    }

    // fills the template; a line whose value is empty (e.g. no RSN) is left out
    static String fillTemplate(String tpl, Customer c) {
        StringBuilder sb = new StringBuilder();
        for (String line : tpl.split("\n", -1)) {
            if ((line.contains("{WO}") && c.id.isEmpty()) || (line.contains("{RSN}") && c.rsn.isEmpty())
                    || (line.contains("{MOBILE}") && c.mobile.isEmpty())
                    || (line.contains("{VILLAGE}") && c.village.isEmpty())) continue;
            sb.append(line.replace("{NAME}", c.name).replace("{WO}", c.id).replace("{RSN}", c.rsn)
                    .replace("{MOBILE}", c.mobile).replace("{VILLAGE}", c.village)).append('\n');
        }
        return sb.toString().trim();
    }

    // 10-digit Indian mobile -> 91XXXXXXXXXX, or null if the number is not valid
    static String waNumber(String raw) {
        String d = raw.replaceAll("\\D", "");
        if (d.length() > 10) d = d.substring(d.length() - 10);
        return d.length() == 10 ? "91" + d : null;
    }

    boolean openWhatsApp(Customer c) {
        String num = waNumber(c.mobile);
        if (num == null) {
            Toast.makeText(this, "Invalid mobile number", Toast.LENGTH_SHORT).show();
            return false;
        }
        try {
            Uri u = Uri.parse("https://wa.me/" + num + "?text=" + Uri.encode(fillTemplate(template(), c)));
            startActivity(new Intent(Intent.ACTION_VIEW, u));
            return true;
        } catch (Exception e) {
            Toast.makeText(this, "Could not open WhatsApp", Toast.LENGTH_LONG).show();
            return false;
        }
    }

    // customers in the current list who need a reminder and have a valid number
    ArrayList<Customer> eligible() {
        ArrayList<Customer> out = new ArrayList<>();
        for (Customer c : shown)
            if (c.needsWhatsApp() && waNumber(c.mobile) != null && c.waSent.isEmpty()) out.add(c);   // जिन्हें भेज चुके, वे छूटेंगे
        return out;
    }

    // इस लिस्ट के वे कस्टमर जिन्हें मैसेज जा चुका है
    ArrayList<Customer> sentOnes() {
        ArrayList<Customer> out = new ArrayList<>();
        for (Customer c : shown)
            if (c.needsWhatsApp() && waNumber(c.mobile) != null && !c.waSent.isEmpty()) out.add(c);
        return out;
    }

    void markSent(Customer c) {
        c.waSent = new SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.US).format(new Date());
        saveData();
        applyFilter();
    }

    boolean waAuto = false;
    final Handler uiHandler = new Handler(Looper.getMainLooper());

    int waDelay() {
        int d = getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt("wa_delay", 30);
        return Math.max(10, Math.min(600, d));
    }

    long waEndMs = 0;                             // 0 = जब तक सब न हो जाएँ; वरना इस समय पर रुक जाओ

    static int num(EditText e, int def) {
        try { return Integer.parseInt(e.getText().toString().trim()); } catch (Exception x) { return def; }
    }

    static String fmt(long s) {
        long h = s / 3600, m = (s % 3600) / 60, sc = s % 60;
        return h > 0 ? String.format(Locale.US, "%d:%02d:%02d", h, m, sc) : String.format(Locale.US, "%d:%02d", m, sc);
    }

    TextView label(String s) {
        TextView t = new TextView(this);
        t.setTextSize(13);
        t.setText(s);
        t.setPadding(0, 18, 0, 0);
        return t;
    }

    void startQueue() {
        final ArrayList<Customer> q = eligible();
        final ArrayList<Customer> sent = sentOnes();
        if (q.isEmpty()) {
            if (sent.isEmpty()) {
                Toast.makeText(this, "No Call Not Picked / Not Returning customers in this list", Toast.LENGTH_LONG).show();
                return;
            }
            new AlertDialog.Builder(this)
                    .setTitle("Everyone is already done")
                    .setMessage(sent.size() + " customers in this list were already handled (message sent, or number not on WhatsApp).\n\n"
                            + "Start a new round? This clears those marks so the message can go to all of them again (for example 2-4 days later).")
                    .setPositiveButton("New round", (d, w) -> {
                        for (Customer c : sent) c.waSent = "";
                        saveData();
                        applyFilter();
                        startQueue();
                    })
                    .setNegativeButton("Cancel", null)
                    .show();
            return;
        }
        final boolean auto = WaAutoService.isEnabled();
        final SharedPreferences sp = getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(50, 20, 50, 0);
        TextView info = new TextView(this);
        info.setTextSize(14);
        final EditText sec = new EditText(this);
        sec.setInputType(InputType.TYPE_CLASS_NUMBER);
        sec.setText(String.valueOf(waDelay()));
        final EditText mins = new EditText(this);
        mins.setInputType(InputType.TYPE_CLASS_NUMBER);
        mins.setText(String.valueOf(sp.getInt("wa_minutes", 30)));
        String skipNote = sent.isEmpty() ? "" : sent.size() + " customers were already handled earlier and are skipped.\n\n";
        if (auto) {
            info.setText(skipNote + "Auto mode: the app opens WhatsApp for each customer, taps Send, comes back and waits before the next one. "
                    + "Numbers that are not on WhatsApp are skipped automatically. Keep the screen on and don't use the phone meanwhile.\n\n"
                    + "WhatsApp's rules discourage automated bulk messages and your number can get restricted. "
                    + "Start with a few customers.");
            box.addView(info);
            box.addView(label("Seconds between messages (10 - 600):"));
            box.addView(sec);
            box.addView(label("Stop after how many minutes (0 = until all are done):"));
            box.addView(mins);
        } else {
            info.setText(skipNote + "Manual mode: WhatsApp opens for each customer with the message ready. Tap Send, then come back here for the next one.\n\n"
                    + "For automatic sending, turn on \"Red Data - WhatsApp Auto Send\" in Accessibility settings.");
            box.addView(info);
        }
        ScrollView sv = new ScrollView(this);
        sv.addView(box);
        AlertDialog.Builder b = new AlertDialog.Builder(this)
                .setTitle("Send WhatsApp to " + q.size() + " customers?")
                .setView(sv)
                .setPositiveButton("Start", (d, w) -> {
                    waEndMs = 0;
                    if (auto) {
                        int v = Math.max(10, Math.min(600, num(sec, 30)));
                        int m = Math.max(0, Math.min(600, num(mins, 30)));
                        sp.edit().putInt("wa_delay", v).putInt("wa_minutes", m).apply();
                        if (m > 0) waEndMs = System.currentTimeMillis() + m * 60000L;
                    }
                    waQueue = q;
                    waIndex = 0;
                    waActive = true;
                    waAuto = auto;
                    getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                    openQueued();
                })
                .setNegativeButton("Cancel", null);
        if (!auto) {
            b.setNeutralButton("Enable auto", (d, w) -> startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));
        }
        b.show();
    }

    void finishQueue() {
        waActive = false;
        waAuto = false;
        waOpened = false;
        waEndMs = 0;
        uiHandler.removeCallbacksAndMessages(null);
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }

    void openQueued() {
        Customer c = waQueue.get(waIndex);
        waIndex++;
        waOpened = true;
        if (waAuto) WaAutoService.begin();
        if (!openWhatsApp(c)) {                 // WhatsApp खुला ही नहीं: onResume कभी नहीं आएगा, इसलिए यहीं रोको
            if (waAuto) WaAutoService.cancel();
            finishQueue();
            Toast.makeText(this, "WhatsApp could not be opened - sending stopped", Toast.LENGTH_LONG).show();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        WaAutoService.appVisible = true;
        if (waActive && waOpened) {
            waOpened = false;
            if (waAuto) autoNext();
            else { markSent(waQueue.get(waIndex - 1)); showNext(); }
        }
    }

    @Override
    protected void onPause() {
        if (editCommit != null) editCommit.run();     // एडिट खुला हो तो अभी तक का सब सेव
        WaAutoService.appVisible = false;
        if (linkDirty) { saveHandler.removeCallbacks(linkWriter); linkWriter.run(); }
        super.onPause();
    }

    // manual mode: ask before opening the next chat
    void showNext() {
        if (waIndex >= waQueue.size()) {
            finishQueue();
            Toast.makeText(this, "All messages done ✅", Toast.LENGTH_LONG).show();
            return;
        }
        Customer c = waQueue.get(waIndex);
        new AlertDialog.Builder(this)
                .setTitle("Next: " + (waIndex + 1) + " of " + waQueue.size())
                .setMessage(c.name + "\n" + c.mobile)
                .setCancelable(false)
                .setPositiveButton("Open WhatsApp", (d, w) -> openQueued())
                .setNeutralButton("Skip", (d, w) -> { waIndex++; showNext(); })
                .setNegativeButton("Stop", (d, w) -> finishQueue())
                .show();
    }

    // auto mode: back in the app after a send attempt
    void autoNext() {
        Customer c = waQueue.get(waIndex - 1);
        int r = WaAutoService.result;
        if (r == 1) {                                    // भेजें दब गया: याद रखो कि इसे भेज दिया
            markSent(c);
        } else if (r == 3) {                             // नंबर WhatsApp पर नहीं है: Cancel दब चुका, इसे याद रखो और आगे बढ़ो
            c.waSent = "Not on WhatsApp";
            saveData();
            applyFilter();
            Toast.makeText(this, c.name + ": not on WhatsApp, skipped", Toast.LENGTH_SHORT).show();
        } else {                                         // Send नहीं मिला: रुके बिना अगला (इसे अगली बार फिर मौका मिलेगा)
            Toast.makeText(this, c.name + ": Send not found, skipped", Toast.LENGTH_SHORT).show();
        }
        showCountdown();
    }

    void showCountdown() {
        if (waIndex >= waQueue.size()) {
            finishQueue();
            Toast.makeText(this, "All messages done ✅", Toast.LENGTH_LONG).show();
            return;
        }
        final Customer next = waQueue.get(waIndex);
        long now = System.currentTimeMillis();
        long gap = waDelay() * 1000L;
        if (waEndMs > 0 && now + gap > waEndMs) {                // तय समय पूरा: बाक़ी अगली बार वहीं से
            int rest = waQueue.size() - waIndex;
            finishQueue();
            new AlertDialog.Builder(this)
                    .setTitle("Time is up")
                    .setMessage(rest + " customers are still pending. Press Send all again later - it continues from the next one.")
                    .setPositiveButton("OK", null).show();
            return;
        }
        countdown("Done " + waIndex + " of " + waQueue.size(), "Next: " + next.name, now + gap, this::openQueued);
    }

    // target समय तक गिनती दिखाओ, फिर काम चलाओ (Stop दबाने पर कतार बंद)
    void countdown(String title, final String what, final long targetMs, final Runnable then) {
        final AlertDialog d = new AlertDialog.Builder(this)
                .setTitle(title)
                .setMessage(" ")
                .setCancelable(false)
                .setNegativeButton("Stop", (x, w) -> finishQueue())
                .create();
        d.show();
        uiHandler.post(new Runnable() {
            @Override public void run() {
                long left = targetMs - System.currentTimeMillis();
                if (left <= 0) {
                    d.dismiss();
                    then.run();
                    return;
                }
                d.setMessage(what + " in " + fmt((left + 999) / 1000) + "\nKeep the screen on.");
                uiHandler.postDelayed(this, 1000);
            }
        });
    }

    void editMessage() {
        final EditText et = new EditText(this);
        et.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        et.setMinLines(8);
        et.setGravity(Gravity.TOP);
        et.setText(template());
        ScrollView sv = new ScrollView(this);
        sv.addView(et);
        new AlertDialog.Builder(this)
                .setTitle("WhatsApp message")
                .setMessage("Use {NAME}, {WO}, {RSN}, {MOBILE}, {VILLAGE}. A line with an empty value is skipped.")
                .setView(sv)
                .setPositiveButton("Save", (d, w) -> getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                        .edit().putString("wa_msg", et.getText().toString()).apply())
                .setNeutralButton("Reset", (d, w) -> getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                        .edit().remove("wa_msg").apply())
                .setNegativeButton("Cancel", null)
                .show();
    }

    // ---------- Call ----------
    void callNumber(String raw) {
        String digits = raw.replaceAll("\\D", "");
        if (digits.length() > 10) digits = digits.substring(digits.length() - 10);
        if (digits.length() != 10) {
            Toast.makeText(this, "Invalid mobile number", Toast.LENGTH_SHORT).show();
            return;
        }
        pendingNumber = digits;
        if (checkSelfPermission(Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED) {
            startActivity(new Intent(Intent.ACTION_CALL, Uri.parse("tel:+91" + digits)));
        } else {
            requestPermissions(new String[]{Manifest.permission.CALL_PHONE}, REQ_CALL);
        }
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] res) {
        super.onRequestPermissionsResult(code, perms, res);
        if (code == REQ_CALL && pendingNumber != null) {
            boolean ok = res.length > 0 && res[0] == PackageManager.PERMISSION_GRANTED;
            startActivity(new Intent(ok ? Intent.ACTION_CALL : Intent.ACTION_DIAL,
                    Uri.parse("tel:+91" + pendingNumber)));
            pendingNumber = null;
        }
    }

    // ---------- List adapter ----------
    class Adapter extends BaseAdapter {
        public int getCount() { return shown.size(); }
        public Object getItem(int i) { return shown.get(i); }
        public long getItemId(int i) { return i; }
        public View getView(int i, View v, ViewGroup parent) {
            if (v == null) v = LayoutInflater.from(MainActivity.this).inflate(R.layout.item_customer, parent, false);
            final Customer c = shown.get(i);
            TextView nm = v.findViewById(R.id.tvName);
            TextView tf = v.findViewById(R.id.tvFather);
            TextView s1 = v.findViewById(R.id.tvSub1);
            TextView tn = v.findViewById(R.id.tvNear);
            TextView s2 = v.findViewById(R.id.tvSub2);
            nm.setText(c.name + (c.status.isEmpty() ? "" : "  [" + c.status + "]"));
            tf.setText("👤 Father: " + c.father);
            s1.setText("📍 " + c.village + "  ·  📱 " + c.mobile);
            tn.setText("🏠 Near by: " + c.near);
            s2.setText(c.type + " · RSN: " + c.rsn + " · WO: " + c.id + (c.stb.isEmpty() ? "" : " · STB: " + c.stb) + (c.odu.isEmpty() ? "" : " · ODU: " + c.odu));
            tf.setVisibility(c.father.isEmpty() ? View.GONE : View.VISIBLE);
            tn.setVisibility(c.near.isEmpty() ? View.GONE : View.VISIBLE);
            // whole card text takes the status colour
            int sc = c.statusColor();
            if (sc != 0) {
                int soft = (sc & 0x00FFFFFF) | 0xE0000000;
                nm.setTextColor(sc);
                tf.setTextColor(soft);
                s1.setTextColor(soft);
                tn.setTextColor(soft);
                s2.setTextColor(soft);
            } else {
                nm.setTextColor(Color.parseColor("#FFFFFF"));
                tf.setTextColor(Color.parseColor("#C9C9D2"));
                s1.setTextColor(Color.parseColor("#A0A0AA"));
                tn.setTextColor(Color.parseColor("#A0A0AA"));
                s2.setTextColor(Color.parseColor("#8A8A94"));
            }
            v.findViewById(R.id.btnCall).setOnClickListener(x -> callNumber(c.mobile));
            Button wa = v.findViewById(R.id.btnWa);
            wa.setVisibility(c.needsWhatsApp() && waNumber(c.mobile) != null ? View.VISIBLE : View.GONE);
            wa.setOnClickListener(x -> {
                if (WaAutoService.isEnabled()) WaAutoService.begin();
                openWhatsApp(c);
            });
            // reset swipe state and connect the recycle bin to delete
            v.findViewById(R.id.card).setTranslationX(0f);
            v.findViewById(R.id.binLayer).setVisibility(View.INVISIBLE);
            View.OnClickListener del = x -> deleteCustomer(c);
            v.findViewById(R.id.binLeft).setOnClickListener(del);
            v.findViewById(R.id.binRight).setOnClickListener(del);
            return v;
        }
    }

    // ---------- प्रोफ़ाइल फ़ोटो: दबाए रखो / डबल टैप = 4 विकल्प ----------
    @SuppressLint("ClickableViewAccessibility")
    void attachProfileMenu() {
        View p = findViewById(R.id.imgProfile);
        p.setOnLongClickListener(v -> { showProfileMenu(); return true; });
        GestureDetector gd = new GestureDetector(this, new GestureDetector.SimpleOnGestureListener() {
            @Override public boolean onDoubleTap(MotionEvent e) { showProfileMenu(); return true; }
        });
        p.setOnTouchListener((v, ev) -> { gd.onTouchEvent(ev); return false; });
    }

    void showProfileMenu() {
        final boolean linked = linkUri() != null;
        ArrayList<String> items = new ArrayList<>();
        items.add("📊 Save as Excel (.xlsx)");
        items.add("🌐 Save as HTML");
        items.add("📤 Share (WhatsApp / Facebook / ...)");
        items.add("📥 Import");
        if (linked) items.add("🔗 Unlink file");
        new AlertDialog.Builder(this)
                .setTitle(linked ? "File options - linked: " + linkName() : "File options")
                .setItems(items.toArray(new String[0]), (d, w) -> {
                    if (w == 0) startExport(true);
                    else if (w == 1) startExport(false);
                    else if (w == 2) showShareChoice();
                    else if (w == 3) pickExcel();
                    else {
                        getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove("link_uri").apply();
                        Toast.makeText(this, "File unlinked", Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    void showShareChoice() {
        new AlertDialog.Builder(this)
                .setTitle("Share as")
                .setItems(new String[]{"📊 Excel file (.xlsx)", "🌐 HTML page"}, (d, w) -> shareFile(w == 0))
                .setNegativeButton("Cancel", null)
                .show();
    }

    void shareFile(boolean excel) {
        try {
            String stamp = new SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(new Date());
            byte[] data;
            String mime, name;
            if (excel) {
                data = buildXlsx();
                mime = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
                name = "customer_list_" + stamp + ".xlsx";
            } else {
                data = buildHtml().getBytes("UTF-8");
                mime = "text/html";
                name = "customer_list_" + stamp + ".html";
            }
            File dir = new File(getCacheDir(), "share");
            dir.mkdirs();
            File f = new File(dir, name);
            FileOutputStream fo = new FileOutputStream(f);
            fo.write(data);
            fo.close();
            Uri uri = FileProvider.getUriForFile(this, getPackageName() + ".fileprovider", f);
            Intent s = new Intent(Intent.ACTION_SEND);
            s.setType(mime);
            s.putExtra(Intent.EXTRA_STREAM, uri);
            s.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(Intent.createChooser(s, "Share via"));
        } catch (Exception e) {
            Toast.makeText(this, "Share failed: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    // ---------- सर्च बॉक्स में डबल टैप = स्कैनर (RSN / सीरियल नंबर) ----------
    @SuppressLint("ClickableViewAccessibility")
    void attachDoubleTapScan(EditText field) {
        GestureDetector gd = new GestureDetector(this, new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onDoubleTap(MotionEvent e) {
                InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
                if (imm != null) imm.hideSoftInputFromWindow(field.getWindowToken(), 0);
                scanSerial();
                return true;
            }
        });
        // false लौटाने से एक टैप पर सामान्य टाइपिंग चलती रहती है
        field.setOnTouchListener((v, ev) -> {
            gd.onTouchEvent(ev);
            return false;
        });
    }

    void scanSerial() {
        GmsBarcodeScannerOptions options = new GmsBarcodeScannerOptions.Builder()
                .enableAutoZoom()
                .build();
        GmsBarcodeScanner scanner = GmsBarcodeScanning.getClient(this, options);
        scanner.startScan()
                .addOnSuccessListener(barcode -> {
                    String raw = barcode.getRawValue();
                    String serial = extractSerial(raw);
                    if (serial.isEmpty()) {
                        Toast.makeText(this, "कोई सीरियल नंबर नहीं मिला - दोबारा स्कैन करें",
                                Toast.LENGTH_SHORT).show();
                        return;
                    }
                    search.setText(serial);          // लिस्ट अपने आप फ़िल्टर हो जाएगी
                    search.setSelection(search.getText().length());
                    Toast.makeText(this, "स्कैन हुआ: " + serial, Toast.LENGTH_SHORT).show();
                })
                .addOnFailureListener(e -> Toast.makeText(this,
                        "स्कैनर नहीं खुल सका: " + e.getMessage(), Toast.LENGTH_LONG).show());
    }

    // हर तरह का सीरियल: पहले R से शुरू होने वाला RSN (अंक के साथ); न मिले तो ODU/IDU/STB शब्द
    // छोड़कर पहला ऐसा शब्द जिसमें अंक हों और 5+ अक्षर हों; वह भी न मिले तो पूरा स्कैन किया टेक्स्ट
    static String extractSerial(String text) {
        if (text == null) return "";
        String[] parts = text.toUpperCase(Locale.ROOT).split("[^A-Z0-9]+");
        for (String part : parts) {
            if (part.startsWith("R") && part.matches(".*\\d.*")) return part;
        }
        for (String part : parts) {
            if (part.length() >= 5 && part.matches(".*\\d.*")) return part;
        }
        return text.trim();
    }
}
