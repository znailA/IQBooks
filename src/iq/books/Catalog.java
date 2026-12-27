package iq.books;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/**
 * Fetches the Iraqi school-books catalog from the MySchool GitHub library:
 * https://github.com/Digital-Link-IQ/SchoolBooks
 *
 * Primary: GitHub contents API (exact names + download URLs).
 * Fallback 1: cached catalog on disk (from a previous successful fetch).
 * Fallback 2: catalog embedded in assets/catalog.json.
 */
public class Catalog {
    public interface Listener {
        void onResult(List<Book> books);
        void onError(String message);
    }

    private static final String API_BASE = "https://api.github.com/repos/Digital-Link-IQ/SchoolBooks/contents/";
    private static final String RAW_BASE = "https://raw.githubusercontent.com/Digital-Link-IQ/SchoolBooks/main/";
    private static final String[][] GRADES = {
            {"الخامس العلمي", "الإعدادية/الخامس العلمي"},
            {"السادس العلمي", "الإعدادية/السادس العلمي"}
    };

    private static final Handler H = new Handler(Looper.getMainLooper());
    private static volatile List<Book> CACHE = null;

    public static List<Book> cache() { return CACHE; }

    public static void fetch(final Context ctx, final boolean force, final Listener listener) {
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    if (!force) {
                        List<Book> disk = loadJson(new File(ctx.getFilesDir(), "catalog.json"));
                        if (disk != null && !disk.isEmpty()) {
                            CACHE = disk;
                            final List<Book> f = disk;
                            H.post(new Runnable() { public void run() { listener.onResult(f); } });
                            return;
                        }
                    }
                    List<Book> fromNet = new ArrayList<Book>();
                    for (String[] g : GRADES) {
                        String[] segments = g[1].split("/");
                        StringBuilder sb = new StringBuilder(API_BASE);
                        for (int i = 0; i < segments.length; i++) {
                            if (i > 0) sb.append('/');
                            sb.append(enc(segments[i]));
                        }
                        String json = httpGet(sb.toString());
                        JSONArray arr = new JSONArray(json);
                        for (int i = 0; i < arr.length(); i++) {
                            JSONObject o = arr.getJSONObject(i);
                            if (!"file".equals(o.optString("type"))) continue;
                            String name = o.getString("name");
                            long size = o.optLong("size");
                            String download = o.optString("download_url", "");
                            if (download.length() == 0) download = rawUrl(g[1] + "/" + name);
                            fromNet.add(new Book(g[0], name, size, download));
                        }
                    }
                    if (fromNet.isEmpty()) throw new IOException("empty catalog");
                    try { saveJson(ctx, fromNet); } catch (Exception ignored) {}
                    CACHE = fromNet;
                    final List<Book> f2 = fromNet;
                    H.post(new Runnable() { public void run() { listener.onResult(f2); } });
                } catch (final Exception e) {
                    try {
                        final List<Book> emb = loadAssets(ctx);
                        if (emb != null && !emb.isEmpty()) {
                            CACHE = emb;
                            H.post(new Runnable() { public void run() { listener.onResult(emb); } });
                            return;
                        }
                    } catch (Exception ignored) {}
                    H.post(new Runnable() {
                        public void run() {
                            listener.onError(e.getMessage() != null ? e.getMessage() : e.toString());
                        }
                    });
                }
            }
        }).start();
    }

    private static List<Book> loadAssets(Context ctx) throws IOException {
        InputStream in = ctx.getAssets().open("catalog.json");
        String json = readAll(in);
        return parseJson(json);
    }

    private static List<Book> loadJson(File f) {
        try {
            FileInputStream in = new FileInputStream(f);
            return parseJson(readAll(in));
        } catch (Exception e) { return null; }
    }

    private static void saveJson(Context ctx, List<Book> books) throws IOException {
        StringBuilder sb = new StringBuilder("{\"grades\":[");
        for (String[] g : GRADES) {
            sb.append("{\"grade\":\"").append(g[0]).append("\",\"folder\":\"").append(g[1]).append("\",\"books\":[");
            boolean first = true;
            for (Book b : books) {
                if (!b.grade.equals(g[0])) continue;
                if (!first) sb.append(',');
                first = false;
                sb.append("{\"name\":\"").append(esc(b.name)).append("\",\"size\":").append(b.size).append("}");
            }
            sb.append("]}");
        }
        sb.append("]}");
        OutputStream out = new FileOutputStream(new File(ctx.getFilesDir(), "catalog.json"));
        out.write(sb.toString().getBytes("UTF-8"));
        out.close();
    }

    private static List<Book> parseJson(String json) throws Exception {
        List<Book> out = new ArrayList<Book>();
        JSONObject root = new JSONObject(json);
        JSONArray grades = root.getJSONArray("grades");
        for (int g = 0; g < grades.length(); g++) {
            JSONObject go = grades.getJSONObject(g);
            String grade = go.getString("grade");
            String folder = go.optString("folder");
            JSONArray arr = go.getJSONArray("books");
            for (int i = 0; i < arr.length(); i++) {
                JSONObject bo = arr.getJSONObject(i);
                String name = bo.getString("name");
                long size = bo.optLong("size");
                out.add(new Book(grade, name, size, rawUrl(folder + "/" + name)));
            }
        }
        Collections.sort(out, new Comparator<Book>() {
            @Override public int compare(Book a, Book b) {
                int c = a.grade.compareTo(b.grade);
                return c != 0 ? c : a.name.compareTo(b.name);
            }
        });
        return out;
    }

    static String rawUrl(String path) {
        String[] seg = path.split("/");
        StringBuilder sb = new StringBuilder(RAW_BASE);
        for (int i = 0; i < seg.length; i++) {
            if (i > 0) sb.append('/');
            sb.append(enc(seg[i]));
        }
        return sb.toString();
    }

    static String enc(String s) {
        try { return URLEncoder.encode(s, "UTF-8").replace("+", "%20"); }
        catch (Exception e) { return s; }
    }

    private static String esc(String s) {
        return s.replace("\\", "\\\\").replace("\"", "\\\"");
    }

    private static String httpGet(String urlStr) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(urlStr).openConnection();
        c.setConnectTimeout(15000);
        c.setReadTimeout(25000);
        c.setRequestProperty("User-Agent", "IQBooks/1.0");
        c.setRequestProperty("Accept", "application/vnd.github+json");
        int code = c.getResponseCode();
        if (code != 200) {
            c.disconnect();
            throw new IOException("HTTP " + code);
        }
        String body = readAll(c.getInputStream());
        c.disconnect();
        return body;
    }

    private static String readAll(InputStream in) throws IOException {
        BufferedReader r = new BufferedReader(new InputStreamReader(in, "UTF-8"));
        StringBuilder sb = new StringBuilder();
        char[] buf = new char[8192];
        int n;
        while ((n = r.read(buf)) > 0) sb.append(buf, 0, n);
        r.close();
        return sb.toString();
    }
}
