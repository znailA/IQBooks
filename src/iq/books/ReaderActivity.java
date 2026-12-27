package iq.books;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.DownloadManager;
import android.app.ProgressDialog;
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
import android.widget.Button;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.List;

public class ReaderActivity extends Activity {
    public static final String EXTRA_KEY = "key";
    public static final String EXTRA_GRADE = "grade";
    public static final String EXTRA_TITLE = "title";
    public static final String EXTRA_URL = "url";

    private static final String TAG = "IQBooks";

    private Store store;
    private boolean dark;
    private String key = "";
    private String grade = "";
    private String title = "كتاب";
    private String url = "";

    private File pdfFile;
    private PdfRenderer renderer;
    private ParcelFileDescriptor pfd;
    private int pageCount;
    private int current;
    private float zoom = 1f;
    private boolean night = false;
    private volatile boolean cancelled = false;

    private ImageView pageView;
    private TextView pageInfo;
    private TextView zoomLabel;
    private Button nightBtn;
    private SeekBar seek;
    private Bitmap currentBitmap;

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
            url = nz(in.getStringExtra(EXTRA_URL), "");
        }

        setContentView(buildUi());

        android.util.Log.i(TAG, "Reader onCreate: title=" + title + " key=" + key + " url=" + url);

        if (url.length() == 0) {
            fatal("رابط الكتاب غير متوفر");
            return;
        }

        File dir = new File(getCacheDir(), "books");
        if (!dir.exists()) dir.mkdirs();
        Book b = findBook(key);
        String fname = b != null ? b.cacheName() : key.replaceAll("[^\\p{L}\\p{N}._-]", "_");
        pdfFile = new File(dir, fname + ".pdf");
        android.util.Log.i(TAG, "pdfFile=" + pdfFile.getAbsolutePath() + " exists=" + pdfFile.exists());

        if (pdfFile.exists()) openPdf();
        else downloadPdf();
    }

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

    private static String nz(String s, String d) { return s == null ? d : s; }

    private Book findBook(String k) {
        List<Book> list = Catalog.cache();
        if (list == null) return null;
        for (Book b : list) if (b.key().equals(k)) return b;
        return null;
    }

    private int dp(int v) { return Math.round(getResources().getDisplayMetrics().density * v); }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }

    private View buildUi() {
        int bg = dark ? 0xFF12171F : 0xFFF4F6FA;
        int panel = dark ? 0xFF1E2735 : 0xFFFFFFFF;
        int tcol = dark ? 0xFFECEFF1 : 0xFF1B1B1B;
        int scol = dark ? 0xFF93A1B5 : 0xFF5F6B7A;

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(bg);
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);

        // ---- top bar ----
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setBackgroundColor(panel);
        top.setPadding(dp(4), dp(4), dp(4), dp(4));

        Button back = new Button(this);
        back.setText("← رجوع");
        back.setTextSize(13);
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

        Button saveBtn = new Button(this);
        saveBtn.setText("⬇ حفظ");
        saveBtn.setTextSize(12);
        saveBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { saveToDownloads(); }
        });
        top.addView(saveBtn);
        root.addView(top);

        // ---- page area ----
        ScrollView vScroll = new ScrollView(this);
        HorizontalScrollView hScroll = new HorizontalScrollView(this);
        pageView = new ImageView(this);
        pageView.setBackgroundColor(0xFFFFFFFF);
        hScroll.addView(pageView);
        vScroll.addView(hScroll);
        root.addView(vScroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // ---- bottom: navigation ----
        LinearLayout nav = new LinearLayout(this);
        nav.setOrientation(LinearLayout.HORIZONTAL);
        nav.setGravity(Gravity.CENTER_VERTICAL);
        nav.setBackgroundColor(panel);
        nav.setPadding(dp(4), dp(4), dp(4), dp(4));

        Button prev = new Button(this);
        prev.setText("‹");
        prev.setTextSize(20);
        prev.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { goTo(current - 1); }
        });
        nav.addView(prev, new LinearLayout.LayoutParams(dp(52), dp(44)));

        seek = new SeekBar(this);
        nav.addView(seek, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int progress, boolean fromUser) {
                if (fromUser && renderer != null) goTo(progress);
            }
            @Override public void onStartTrackingTouch(SeekBar s) {}
            @Override public void onStopTrackingTouch(SeekBar s) {}
        });

        Button next = new Button(this);
        next.setText("›");
        next.setTextSize(20);
        next.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { goTo(current + 1); }
        });
        nav.addView(next, new LinearLayout.LayoutParams(dp(52), dp(44)));
        root.addView(nav);

        // ---- bottom: zoom + tools ----
        LinearLayout tools = new LinearLayout(this);
        tools.setOrientation(LinearLayout.HORIZONTAL);
        tools.setGravity(Gravity.CENTER_VERTICAL);
        tools.setBackgroundColor(panel);
        tools.setPadding(dp(4), dp(4), dp(4), dp(4));

        Button zo = new Button(this);
        zo.setText("−");
        zo.setTextSize(20);
        zo.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { setZoom(zoom / 1.25f); }
        });
        tools.addView(zo, new LinearLayout.LayoutParams(dp(52), dp(44)));

        zoomLabel = new TextView(this);
        zoomLabel.setText("100%");
        zoomLabel.setTextSize(13);
        zoomLabel.setTextColor(scol);
        zoomLabel.setGravity(Gravity.CENTER);
        tools.addView(zoomLabel, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        Button zi = new Button(this);
        zi.setText("+");
        zi.setTextSize(20);
        zi.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { setZoom(zoom * 1.25f); }
        });
        tools.addView(zi, new LinearLayout.LayoutParams(dp(52), dp(44)));

        nightBtn = new Button(this);
        nightBtn.setText("🌙");
        nightBtn.setTextSize(16);
        nightBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                night = !night;
                nightBtn.setText(night ? "☀️" : "🌙");
                applyNight();
            }
        });
        tools.addView(nightBtn, new LinearLayout.LayoutParams(dp(52), dp(44)));

        pageInfo = new TextView(this);
        pageInfo.setTextSize(13);
        pageInfo.setTextColor(scol);
        pageInfo.setGravity(Gravity.CENTER);
        tools.addView(pageInfo, new LinearLayout.LayoutParams(dp(86), ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(tools);

        return root;
    }

    private void applyNight() {
        if (pageView != null) pageView.setColorFilter(night ? invertFilter : null);
    }

    private void setZoom(float z) {
        zoom = Math.max(0.6f, Math.min(4f, z));
        zoomLabel.setText(Math.round(zoom * 100) + "%");
        renderPage();
    }

    private void goTo(int page) {
        if (renderer == null) return;
        if (page < 0) page = 0;
        if (page >= pageCount) page = pageCount - 1;
        if (page == current) return;
        current = page;
        store.setPage(key, current);
        renderPage();
    }

    private void renderPage() {
        if (renderer == null) return;
        try {
            PdfRenderer.Page p = renderer.openPage(current);
            int w = p.getWidth();
            int h = p.getHeight();
            int avail = Math.max(320, getResources().getDisplayMetrics().widthPixels - dp(20));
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

            Bitmap old = currentBitmap;
            currentBitmap = bmp;
            if (old != null && old != bmp) old.recycle();
            pageView.setImageBitmap(bmp);
            ViewGroup.LayoutParams lp = pageView.getLayoutParams();
            lp.width = bw;
            lp.height = bh;
            pageView.setLayoutParams(lp);
            pageInfo.setText((current + 1) + " / " + pageCount);
            seek.setProgress(current);
        } catch (Exception e) {
            android.util.Log.e(TAG, "renderPage failed", e);
            toast("تعذّر عرض الصفحة: " + e.getMessage());
        }
    }

    private void refreshSeek() {
        seek.setMax(Math.max(0, pageCount - 1));
        seek.setProgress(current);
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
            int saved = store.getPage(key);
            current = Math.max(0, Math.min(saved, pageCount - 1));
            pageInfo.setText((current + 1) + " / " + pageCount);
            refreshSeek();
            applyNight();
            renderPage();
            store.pushRecent(key, current);
        } catch (Exception e) {
            android.util.Log.e(TAG, "openPdf failed", e);
            fatal("تعذّر فتح الملف: " + e.getMessage());
        }
    }

    private void downloadPdf() {
        final ProgressDialog pd = new ProgressDialog(this);
        pd.setTitle("تحميل الكتاب");
        pd.setMessage(title + "\n" + grade);
        pd.setProgressStyle(ProgressDialog.STYLE_HORIZONTAL);
        pd.setMax(100);
        pd.setCancelable(true);
        pd.setButton(DialogInterface.BUTTON_NEGATIVE, "إلغاء", new DialogInterface.OnClickListener() {
            @Override public void onClick(DialogInterface d, int w) { cancelled = true; }
        });
        pd.setCanceledOnTouchOutside(false);
        pd.setOnCancelListener(new DialogInterface.OnCancelListener() {
            @Override public void onCancel(DialogInterface d) { cancelled = true; }
        });
        pd.show();

        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    downloadTo(pdfFile, url, pd);
                    H.post(new Runnable() {
                        @Override public void run() {
                            if (pd.isShowing()) pd.dismiss();
                            if (cancelled) finish();
                            else openPdf();
                        }
                    });
                } catch (final Exception e) {
                    H.post(new Runnable() {
                        @Override public void run() {
                            if (pd.isShowing()) pd.dismiss();
                            android.util.Log.e(TAG, "download failed", e);
                            if (pdfFile.exists()) pdfFile.delete();
                            fatal("فشل التحميل: " + e.getMessage());
                        }
                    });
                }
            }
        }).start();
    }

    private void downloadTo(File dest, String urlStr, final ProgressDialog pd) throws IOException {
        android.util.Log.i(TAG, "downloading: " + urlStr);
        HttpURLConnection c = (HttpURLConnection) new URL(urlStr).openConnection();
        c.setConnectTimeout(20000);
        c.setReadTimeout(30000);
        c.setInstanceFollowRedirects(true);
        c.setRequestProperty("User-Agent", "IQBooks/1.0");
        int code = c.getResponseCode();
        android.util.Log.i(TAG, "download HTTP " + code + " len=" + c.getContentLengthLong());
        if (code != 200) {
            c.disconnect();
            throw new IOException("HTTP " + code);
        }
        long total = c.getContentLengthLong();
        InputStream in = c.getInputStream();
        FileOutputStream out = new FileOutputStream(dest);
        byte[] buf = new byte[65536];
        long done = 0;
        int n;
        try {
            while ((n = in.read(buf)) > 0) {
                if (cancelled) {
                    dest.delete();
                    return;
                }
                out.write(buf, 0, n);
                done += n;
                if (total > 0) {
                    final int pct = (int) Math.min(100, done * 100 / total);
                    H.post(new Runnable() {
                        @Override public void run() { pd.setProgress(pct); }
                    });
                }
            }
        } finally {
            out.flush();
            out.close();
            in.close();
            c.disconnect();
        }
    }

    private void saveToDownloads() {
        try {
            DownloadManager dm = (DownloadManager) getSystemService(Context.DOWNLOAD_SERVICE);
            DownloadManager.Request r = new DownloadManager.Request(Uri.parse(url));
            r.setTitle(title);
            r.setDescription(grade);
            r.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
            dm.enqueue(r);
            toast("جاري التنزيل — ستجد الكتاب في تطبيق الملفات");
        } catch (Exception e) {
            toast("تعذّر بدء التنزيل");
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (renderer != null) store.setPage(key, current);
    }

    @Override
    protected void onDestroy() {
        android.util.Log.i(TAG, "Reader onDestroy, renderer=" + (renderer != null));
        if (renderer != null) {
            try { renderer.close(); } catch (Exception ignored) {}
            renderer = null;
        }
        if (pfd != null) {
            try { pfd.close(); } catch (Exception ignored) {}
            pfd = null;
        }
        if (currentBitmap != null && !currentBitmap.isRecycled()) {
            currentBitmap.recycle();
            currentBitmap = null;
        }
        super.onDestroy();
    }

    @Override
    public void onConfigurationChanged(android.content.res.Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        if (renderer != null) renderPage();
    }
}
