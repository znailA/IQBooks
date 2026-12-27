package iq.books;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.DownloadManager;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.Typeface;
import android.graphics.pdf.PdfRenderer;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AbsListView;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Book reader: every PDF page is one list row, so flipping through the book is a
 * plain vertical scroll (up/down). Pages are rendered on demand and cached (10 max).
 * Downloading shows an in-layout progress bar and tries 3 mirrors automatically.
 */
public class ReaderActivity extends Activity {
    public static final String EXTRA_KEY = "key";
    public static final String EXTRA_GRADE = "grade";
    public static final String EXTRA_TITLE = "title";
    public static final String EXTRA_PATH = "path";

    private static final String TAG = "IQBooks";
    private static final int MAX_CACHE = 10;

    private Store store;
    private boolean dark;
    private String key = "";
    private String grade = "";
    private String title = "كتاب";
    private String path = "";

    private File pdfFile;
    private PdfRenderer renderer;
    private ParcelFileDescriptor pfd;
    private int pageCount;
    private float zoom = 1f;
    private boolean night = false;
    private volatile boolean cancelled = false;

    private ListView pageList;
    private LinearLayout loadingView;
    private TextView loadingMsg;
    private TextView loadingPct;
    private ProgressBar progressBar;
    private TextView pageInfo;
    private TextView zoomLabel;
    private Button nightBtn;
    private final Map<Integer, Bitmap> pageCache = new LinkedHashMap<Integer, Bitmap>(16);

    private final Handler H = new Handler(Looper.getMainLooper());
    private final ColorMatrixColorFilter invertFilter = new ColorMatrixColorFilter(
            new ColorMatrix(new float[]{
                    -1f, 0, 0, 0, 255f,
                    0, -1f, 0, 0, 255f,
                    0, 0, -1f, 0, 255f,
                    0, 0, 0, 1f, 0
            }));

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        store = new Store(this);
        dark = store.isDark();
        setTheme(dark ? R.style.AppTheme : R.style.AppTheme_Light);
        super.onCreate(savedInstanceState);

        Intent in = getIntent();
        if (in != null) {
            key = nz(in.getStringExtra(EXTRA_KEY), "");
            grade = nz(in.getStringExtra(EXTRA_GRADE), "");
            title = nz(in.getStringExtra(EXTRA_TITLE), "كتاب");
            path = nz(in.getStringExtra(EXTRA_PATH), "");
        }

        android.util.Log.i(TAG, "Reader onCreate: title=" + title + " key=" + key + " path=" + path);

        setContentView(buildUi());

        Book book = findBook(key);
        if (book != null) path = book.path;
        if (grade.length() == 0 && book != null) grade = book.grade;
        if (path.length() == 0) {
            fatal("رابط الكتاب غير متوفر");
            return;
        }

        File dir = new File(getCacheDir(), "books");
        if (!dir.exists()) dir.mkdirs();
        String fname = book != null ? book.cacheName() : key.replaceAll("[^\\p{L}\\p{N}._-]", "_");
        pdfFile = new File(dir, fname + ".pdf");
        android.util.Log.i(TAG, "pdfFile=" + pdfFile.getAbsolutePath() + " exists=" + pdfFile.exists());

        if (pdfFile.exists()) openPdf();
        else downloadPdf();
    }

    private static String nz(String s, String d) { return s == null ? d : s; }

    private Book findBook(String k) {
        java.util.List<Book> list = Catalog.cache();
        if (list == null) return null;
        for (Book b : list) if (b.key().equals(k)) return b;
        return null;
    }

    private int dp(int v) { return Math.round(getResources().getDisplayMetrics().density * v); }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }

    private void fatal(String msg) {
        android.util.Log.e(TAG, "FATAL: " + msg);
        new AlertDialog.Builder(this)
                .setTitle("تعذّر فتح الكتاب")
                .setMessage(msg)
                .setPositiveButton("حسناً", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) { finish(); }
                })
                .setCancelable(false)
                .show();
    }

    private Button plainBtn(String text, float sp) {
        Button b = new Button(this);
        b.setText(text);
        b.setTextSize(sp);
        b.setAllCaps(false);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        return b;
    }

    private View buildUi() {
        int tcol = dark ? 0xFFECEFF1 : 0xFF1B1B1B;
        int scol = dark ? 0xFF93A1B5 : 0xFF5F6B7A;

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(dark ? 0xFF12171F : 0xFFF4F6FA);
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);

        // ---- top bar ----
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setBackgroundColor(dark ? 0xFF1E2735 : 0xFFFFFFFF);
        top.setPadding(dp(4), dp(4), dp(4), dp(4));

        Button back = plainBtn("← رجوع", 13);
        back.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { finish(); }
        });
        top.addView(back);

        TextView t = new TextView(this);
        t.setText(title);
        t.setTextSize(14);
        t.setTextColor(tcol);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        t.setPadding(dp(8), 0, dp(8), 0);
        top.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        Button saveBtn = plainBtn("⬇", 15);
        saveBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { saveToDownloads(); }
        });
        top.addView(saveBtn);
        root.addView(top);

        // ---- center: pages list + loading overlay ----
        FrameLayout center = new FrameLayout(this);

        pageList = new ListView(this);
        pageList.setDivider(null);
        pageList.setBackgroundColor(0xFF404A56);
        pageList.setPadding(dp(10), dp(6), dp(10), dp(6));
        pageList.setClipToPadding(false);
        center.addView(pageList, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        loadingView = new LinearLayout(this);
        loadingView.setOrientation(LinearLayout.VERTICAL);
        loadingView.setGravity(Gravity.CENTER);
        loadingView.setBackgroundColor(0xFF12171F);
        loadingView.setPadding(dp(24), 0, dp(24), 0);

        TextView l1 = new TextView(this);
        l1.setText("جاري تحميل الكتاب…");
        l1.setTextSize(17);
        l1.setTextColor(0xFFECEFF1);
        l1.setTypeface(Typeface.DEFAULT_BOLD);
        l1.setGravity(Gravity.CENTER);
        loadingView.addView(l1);

        loadingMsg = new TextView(this);
        loadingMsg.setTextSize(12);
        loadingMsg.setTextColor(0xFF93A1B5);
        loadingMsg.setGravity(Gravity.CENTER);
        loadingMsg.setPadding(0, dp(8), 0, 0);
        loadingView.addView(loadingMsg);

        progressBar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progressBar.setMax(100);
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(6));
        plp.setMargins(0, dp(16), 0, 0);
        loadingView.addView(progressBar, plp);

        loadingPct = new TextView(this);
        loadingPct.setTextSize(13);
        loadingPct.setTextColor(0xFFECEFF1);
        loadingPct.setGravity(Gravity.CENTER);
        loadingPct.setPadding(0, dp(8), 0, 0);
        loadingView.addView(loadingPct);

        Button cancelBtn = plainBtn("إلغاء", 14);
        cancelBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { cancelled = true; }
        });
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(dp(140), dp(48));
        clp.setMargins(0, dp(20), 0, 0);
        loadingView.addView(cancelBtn, clp);
        loadingView.setVisibility(View.GONE);

        center.addView(loadingView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        root.addView(center, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // ---- bottom bar ----
        LinearLayout bottom = new LinearLayout(this);
        bottom.setOrientation(LinearLayout.HORIZONTAL);
        bottom.setGravity(Gravity.CENTER_VERTICAL);
        bottom.setBackgroundColor(dark ? 0xFF1E2735 : 0xFFFFFFFF);
        bottom.setPadding(dp(4), dp(4), dp(4), dp(4));

        Button zo = plainBtn("−", 20);
        zo.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { setZoom(zoom / 1.25f); }
        });
        bottom.addView(zo, new LinearLayout.LayoutParams(dp(52), dp(44)));

        zoomLabel = new TextView(this);
        zoomLabel.setText("100%");
        zoomLabel.setTextSize(13);
        zoomLabel.setTextColor(scol);
        zoomLabel.setGravity(Gravity.CENTER);
        bottom.addView(zoomLabel, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        Button zi = plainBtn("+", 20);
        zi.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { setZoom(zoom * 1.25f); }
        });
        bottom.addView(zi, new LinearLayout.LayoutParams(dp(52), dp(44)));

        nightBtn = plainBtn("🌙", 15);
        nightBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                night = !night;
                nightBtn.setText(night ? "☀️" : "🌙");
                applyNightToVisible();
            }
        });
        bottom.addView(nightBtn, new LinearLayout.LayoutParams(dp(52), dp(44)));

        pageInfo = new TextView(this);
        pageInfo.setTextSize(13);
        pageInfo.setTextColor(scol);
        pageInfo.setGravity(Gravity.CENTER);
        bottom.addView(pageInfo, new LinearLayout.LayoutParams(dp(96), ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(bottom);

        return root;
    }

    private void applyNightToVisible() {
        if (pageList == null) return;
        for (int i = 0; i < pageList.getChildCount(); i++) {
            View v = pageList.getChildAt(i);
            if (v instanceof ImageView) {
                ((ImageView) v).setColorFilter(night ? invertFilter : null);
            }
        }
    }

    private void setZoom(float z) {
        zoom = Math.max(0.6f, Math.min(4f, z));
        zoomLabel.setText(Math.round(zoom * 100) + "%");
        clearCache();
        if (pageList.getAdapter() != null) ((BaseAdapter) pageList.getAdapter()).notifyDataSetChanged();
    }

    private void clearCache() {
        for (Bitmap bmp : pageCache.values()) {
            if (bmp != null && !bmp.isRecycled()) bmp.recycle();
        }
        pageCache.clear();
    }

    private void openPdf() {
        try {
            pfd = ParcelFileDescriptor.open(pdfFile, ParcelFileDescriptor.MODE_READ_ONLY);
            renderer = new PdfRenderer(pfd);
            pageCount = renderer.getPageCount();
            android.util.Log.i(TAG, "PdfRenderer opened, pages=" + pageCount);
            if (pageCount <= 0) {
                fatal("الكتاب فارغ (0 صفحة)");
                return;
            }
            loadingView.setVisibility(View.GONE);
            pageList.setVisibility(View.VISIBLE);
            pageList.setAdapter(new PageAdapter());
            pageList.setOnScrollListener(new AbsListView.OnScrollListener() {
                @Override public void onScrollStateChanged(AbsListView view, int scrollState) {
                    if (scrollState == AbsListView.OnScrollListener.SCROLL_STATE_IDLE) {
                        int p = view.getFirstVisiblePosition();
                        if (p >= 0 && p < pageCount) {
                            store.setPage(key, p);
                            pageInfo.setText((p + 1) + " / " + pageCount);
                        }
                    }
                }
                @Override public void onScroll(AbsListView view, int first, int visible, int total) {
                    if (first >= 0) pageInfo.setText((first + 1) + " / " + pageCount);
                }
            });
            final int saved = Math.max(0, Math.min(store.getPage(key), pageCount - 1));
            pageList.post(new Runnable() {
                @Override public void run() { pageList.setSelection(saved); }
            });
            store.pushRecent(key, saved);
            android.util.Log.i(TAG, "saved page to resume: " + saved);
        } catch (Exception e) {
            android.util.Log.e(TAG, "openPdf failed", e);
            fatal("تعذّر فتح الملف: " + e.getMessage());
        }
    }

    private void downloadPdf() {
        loadingView.setVisibility(View.VISIBLE);
        pageList.setVisibility(View.GONE);
        cancelled = false;
        loadingMsg.setText(title + " — " + grade);

        final String[] urls = Catalog.downloadUrls(new Book(grade, pdfFile.getName(), 0, path));
        new Thread(new Runnable() {
            @Override public void run() {
                boolean ok = false;
                String lastError = "";
                for (int m = 0; m < urls.length && !cancelled; m++) {
                    try {
                        lastError = downloadFrom(urls[m], m + 1, urls.length);
                        if (lastError == null) { ok = true; break; }
                    } catch (Exception e) {
                        lastError = e.getMessage() != null ? e.getMessage() : e.toString();
                    }
                }
                final String err = lastError;
                final boolean success = ok;
                H.post(new Runnable() {
                    @Override public void run() {
                        if (cancelled) {
                            loadingView.setVisibility(View.GONE);
                            finish();
                            return;
                        }
                        if (success) {
                            openPdf();
                        } else {
                            android.util.Log.e(TAG, "download failed: " + err);
                            if (pdfFile.exists()) pdfFile.delete();
                            fatal("فشل التحميل: " + err + "\n\nتحقق من اتصالك بالإنترنت ثم أعد المحاولة.");
                        }
                    }
                });
            }
        }).start();
    }

    /** Returns null on success, or an error message on failure. */
    private String downloadFrom(final String urlStr, final int mirror, final int totalMirrors) {
        android.util.Log.i(TAG, "downloading (mirror " + mirror + "/" + totalMirrors + "): " + urlStr);
        H.post(new Runnable() {
            @Override public void run() {
                loadingMsg.setText(title + " — مصدر " + mirror + " من " + totalMirrors);
            }
        });
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(urlStr).openConnection();
            c.setConnectTimeout(15000);
            c.setReadTimeout(30000);
            c.setInstanceFollowRedirects(true);
            c.setRequestProperty("User-Agent", "IQBooks/1.1");
            int code = c.getResponseCode();
            android.util.Log.i(TAG, "HTTP " + code + " len=" + c.getContentLengthLong());
            if (code != 200) return "HTTP " + code;
            long total = c.getContentLengthLong();
            InputStream in = c.getInputStream();
            FileOutputStream out = new FileOutputStream(pdfFile);
            byte[] buf = new byte[65536];
            long done = 0;
            int n;
            try {
                while ((n = in.read(buf)) > 0) {
                    if (cancelled) {
                        out.close();
                        in.close();
                        pdfFile.delete();
                        return "ملغى";
                    }
                    out.write(buf, 0, n);
                    done += n;
                    if (total > 0) {
                        final int pct = (int) Math.min(100, done * 100 / total);
                        final long d = done;
                        H.post(new Runnable() {
                            @Override public void run() {
                                progressBar.setProgress(pct);
                                loadingPct.setText(pct + "%  (" + Book.fmtSize(d) + ")");
                            }
                        });
                    } else {
                        final long d2 = done;
                        H.post(new Runnable() {
                            @Override public void run() {
                                loadingPct.setText(Book.fmtSize(d2));
                            }
                        });
                    }
                }
            } finally {
                try { out.flush(); } catch (Exception ignored) {}
                try { out.close(); } catch (Exception ignored) {}
                try { in.close(); } catch (Exception ignored) {}
            }
            if (c != null) c.disconnect();
            android.util.Log.i(TAG, "download done: " + done + " bytes");
            return null;
        } catch (Exception e) {
            if (c != null) { try { c.disconnect(); } catch (Exception ignored) {} }
            if (pdfFile.exists()) pdfFile.delete();
            return e.getMessage() != null ? e.getMessage() : e.toString();
        }
    }

    private void saveToDownloads() {
        try {
            DownloadManager dm = (DownloadManager) getSystemService(Context.DOWNLOAD_SERVICE);
            DownloadManager.Request r = new DownloadManager.Request(Uri.parse(Catalog.downloadUrls(new Book(grade, pdfFile.getName(), 0, path))[0]));
            r.setTitle(title);
            r.setDescription(grade);
            r.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
            dm.enqueue(r);
            toast("جاري التنزيل — ستجد الكتاب في تطبيق الملفات");
        } catch (Exception e) {
            toast("تعذّر بدء التنزيل");
        }
    }

    private Bitmap render(int position) {
        if (renderer == null) return null;
        try {
            PdfRenderer.Page p = renderer.openPage(position);
            int w = p.getWidth();
            int h = p.getHeight();
            int avail = getResources().getDisplayMetrics().widthPixels - dp(24);
            float scale = zoom * (avail / (float) w);
            int bw = (int) (w * scale);
            int bh = (int) (h * scale);
            float lim = Math.max(bw, bh);
            if (lim > 2600) {
                float k = 2600f / lim;
                bw = (int) (bw * k);
                bh = (int) (bh * k);
            }
            bw = Math.max(1, bw);
            bh = Math.max(1, bh);
            Bitmap bmp = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888);
            bmp.eraseColor(0xFFFFFFFF);
            p.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
            p.close();
            return bmp;
        } catch (Exception e) {
            android.util.Log.e(TAG, "render page " + position + " failed", e);
            return null;
        }
    }

    private class PageAdapter extends BaseAdapter {
        @Override public int getCount() { return pageCount; }
        @Override public Object getItem(int position) { return position; }
        @Override public long getItemId(int position) { return position; }

        @Override public View getView(int position, View convertView, ViewGroup parent) {
            Bitmap bmp = pageCache.get(position);
            if (bmp == null) {
                bmp = render(position);
                if (bmp == null) {
                    TextView err = new TextView(ReaderActivity.this);
                    err.setText("تعذّر عرض الصفحة " + (position + 1));
                    err.setTextColor(0xFFFFFFFF);
                    err.setGravity(Gravity.CENTER);
                    err.setLayoutParams(new AbsListView.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, dp(200)));
                    return err;
                }
                // simple FIFO cache with hard cap
                if (pageCache.size() >= MAX_CACHE) {
                    Integer oldest = pageCache.keySet().iterator().next();
                    Bitmap old = pageCache.remove(oldest);
                    if (old != null && !old.isRecycled()) old.recycle();
                }
                pageCache.put(position, bmp);
            }
            ImageView iv = new ImageView(ReaderActivity.this);
            iv.setImageBitmap(bmp);
            iv.setLayoutParams(new AbsListView.LayoutParams(bmp.getWidth(), bmp.getHeight()));
            iv.setColorFilter(night ? invertFilter : null);
            return iv;
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (renderer != null && pageList != null) {
            int p = pageList.getFirstVisiblePosition();
            if (p >= 0) store.setPage(key, p);
        }
    }

    @Override
    protected void onDestroy() {
        android.util.Log.i(TAG, "Reader onDestroy, renderer=" + (renderer != null));
        clearCache();
        if (renderer != null) {
            try { renderer.close(); } catch (Exception ignored) {}
            renderer = null;
        }
        if (pfd != null) {
            try { pfd.close(); } catch (Exception ignored) {}
            pfd = null;
        }
        super.onDestroy();
    }

    @Override
    public void onConfigurationChanged(android.content.res.Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        if (renderer != null) setZoom(zoom);
    }
}
