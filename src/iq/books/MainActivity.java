package iq.books;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.DownloadManager;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * IQBooks home: clean cards, big explicit buttons, instant offline-first catalog.
 * Tapping a card or its "فتح الكتاب" button opens the reader — no ListView,
 * every card is a plain View with its own click listener (predictable taps).
 */
public class MainActivity extends Activity {
    private static final String TAG = "IQBooks";
    private static final int TAB_FIFTH = 0;
    private static final int TAB_SIXTH = 1;
    private static final int TAB_FAV = 2;
    private static final int TAB_RECENT = 3;

    private Store store;
    private boolean dark;
    private int tab = TAB_FIFTH;
    private String query = "";

    private List<Book> all = new ArrayList<Book>();
    private final List<Book> shown = new ArrayList<Book>();

    private int bg, panel, text, sub, acc, accSoft;

    private TextView status;
    private TextView footer;
    private LinearLayout cards;      // books container
    private Button[] tabs;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        store = new Store(this);
        dark = store.isDark();
        setTheme(dark ? R.style.AppTheme : R.style.AppTheme_Light);
        super.onCreate(savedInstanceState);
        setContentView(buildUi());
        load();
    }

    private int dp(int v) { return Math.round(getResources().getDisplayMetrics().density * v); }

    private View buildUi() {
        bg = dark ? 0xFF12171F : 0xFFF4F6FA;
        panel = dark ? 0xFF1E2735 : 0xFFFFFFFF;
        text = dark ? 0xFFECEFF1 : 0xFF1B1B1B;
        sub = dark ? 0xFF93A1B5 : 0xFF5F6B7A;
        acc = 0xFF1565C0;
        accSoft = dark ? 0xFF2A3B52 : 0xFFE3ECF7;

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(bg);
        root.setPadding(dp(14), dp(14), dp(14), dp(10));
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);

        TextView title = new TextView(this);
        title.setText("IQBooks");
        title.setTextSize(26);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setTextColor(text);
        root.addView(title);

        TextView subTitle = new TextView(this);
        subTitle.setText("كتب الخامس والسادس العلمي — العراق");
        subTitle.setTextSize(13);
        subTitle.setTextColor(sub);
        subTitle.setPadding(0, 0, 0, dp(10));
        root.addView(subTitle);

        // ---- search + tools ----
        LinearLayout toolRow = new LinearLayout(this);
        toolRow.setOrientation(LinearLayout.HORIZONTAL);
        toolRow.setGravity(Gravity.CENTER_VERTICAL);

        final EditText searchField = new EditText(this);
        searchField.setHint("ابحث عن كتاب…");
        searchField.setTextSize(15);
        searchField.setSingleLine(true);
        searchField.setTextColor(text);
        searchField.setHintTextColor(sub);
        searchField.setBackgroundColor(panel);
        searchField.setPadding(dp(12), dp(10), dp(12), dp(10));
        searchField.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {
                query = s.toString().trim();
                rebuildCards();
            }
            @Override public void afterTextChanged(Editable s) {}
        });
        toolRow.addView(searchField, new LinearLayout.LayoutParams(0, dp(48), 1f));

        Button darkBtn = plainBtn(dark ? "☀️" : "🌙", 16);
        darkBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                dark = !dark;
                store.setDark(dark);
                recreate();
            }
        });
        toolRow.addView(darkBtn, new LinearLayout.LayoutParams(dp(52), dp(48)));

        Button refreshBtn = plainBtn("↻", 18);
        refreshBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { load(); }
        });
        toolRow.addView(refreshBtn, new LinearLayout.LayoutParams(dp(52), dp(48)));
        root.addView(toolRow);

        // ---- tabs ----
        LinearLayout tabRow = new LinearLayout(this);
        tabRow.setOrientation(LinearLayout.HORIZONTAL);
        tabRow.setPadding(0, dp(12), 0, dp(4));
        String[] labels = {"الخامس العلمي", "السادس العلمي", "المفضلة", "الأخيرة"};
        tabs = new Button[4];
        for (int i = 0; i < 4; i++) {
            final int idx = i;
            tabs[i] = plainBtn(labels[i], 14);
            tabs[i].setMaxLines(1);
            tabs[i].setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    tab = idx;
                    paintTabs();
                    rebuildCards();
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(46), 1f);
            lp.setMargins(dp(2), 0, dp(2), 0);
            tabRow.addView(tabs[i], lp);
        }
        root.addView(tabRow);

        status = new TextView(this);
        status.setTextSize(13);
        status.setTextColor(sub);
        status.setPadding(dp(4), dp(10), dp(4), dp(6));
        root.addView(status);

        // ---- scrollable cards (no ListView: direct, reliable taps) ----
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(false);
        cards = new LinearLayout(this);
        cards.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(cards);
        root.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        footer = new TextView(this);
        footer.setTextSize(11);
        footer.setTextColor(sub);
        footer.setGravity(Gravity.CENTER);
        footer.setPadding(0, dp(8), 0, 0);
        root.addView(footer);

        paintTabs();
        return root;
    }

    private Button plainBtn(String text, float sp) {
        Button b = new Button(this);
        b.setText(text);
        b.setTextSize(sp);
        b.setAllCaps(false);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        return b;
    }

    private void paintTabs() {
        if (tabs == null) return;
        for (int i = 0; i < tabs.length; i++) {
            boolean sel = i == tab;
            tabs[i].setBackgroundColor(sel ? acc : panel);
            tabs[i].setTextColor(sel ? 0xFFFFFFFF : sub);
        }
    }

    private void load() {
        status.setText("جاري تجهيز الفهرس…");
        Catalog.fetch(this, new Catalog.Listener() {
            @Override public void onResult(List<Book> books, boolean updated) {
                all = books;
                android.util.Log.i(TAG, "catalog -> " + books.size() + " books, updated=" + updated);
                rebuildCards();
                updateFooter();
                if (updated) {
                    status.setText(books.size() + " كتاب • الفهرس محدّث من GitHub");
                }
            }
            @Override public void onError(String message) {
                android.util.Log.e(TAG, "refresh failed: " + message);
                if (all.isEmpty()) {
                    status.setText("تعذّر التحديث: " + message + " — نعرض الفهرس المدمج");
                } else {
                    status.setText(all.size() + " كتاب • تعذّر التحديث، نعرض المحفوظ");
                }
            }
        });
    }

    private List<Book> filter() {
        List<Book> out = new ArrayList<Book>();
        for (Book b : all) {
            boolean match;
            if (!query.isEmpty()) {
                match = b.title().contains(query) || b.name.contains(query) || b.grade.contains(query);
            } else {
                switch (tab) {
                    case TAB_FIFTH: match = "الخامس العلمي".equals(b.grade); break;
                    case TAB_SIXTH: match = "السادس العلمي".equals(b.grade); break;
                    case TAB_FAV: match = store.isFav(b.key()); break;
                    case TAB_RECENT: match = recentPage(b) >= 0; break;
                    default: match = false;
                }
            }
            if (match) out.add(b);
        }
        return out;
    }

    private int recentPage(Book b) {
        for (String r : store.recents()) {
            int sep = r.indexOf('|');
            if (sep > 0 && r.substring(0, sep).equals(b.key())) {
                try { return Integer.parseInt(r.substring(sep + 1)); } catch (Exception e) { return 0; }
            }
        }
        return -1;
    }

    private void rebuildCards() {
        cards.removeAllViews();
        shown.clear();
        shown.addAll(filter());
        for (Book b : shown) cards.addView(makeCard(b));

        if (shown.isEmpty()) {
            if (!query.isEmpty()) status.setText("لا توجد نتائج مطابقة لـ «" + query + "»");
            else if (tab == TAB_FAV) status.setText("لا توجد كتب مفضلة بعد — اضغط ☆ لإضافة كتاب");
            else if (tab == TAB_RECENT) status.setText("لا توجد كتب مقروءة مؤخراً");
            else if (all.isEmpty()) status.setText("لا توجد كتب…");
            else status.setText("لا توجد كتب");
        } else {
            long total = 0;
            for (Book b : shown) total += b.size;
            status.setText(shown.size() + " كتاب • " + Book.fmtSize(total));
        }
    }

    private View makeCard(final Book b) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackgroundColor(panel);
        card.setPadding(dp(14), dp(12), dp(14), dp(12));
        card.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        card.setClickable(true);
        card.setFocusable(true);
        card.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { openBook(b); }
        });
        card.setOnLongClickListener(new View.OnLongClickListener() {
            @Override public boolean onLongClick(View v) { showActions(b); return true; }
        });

        // row 1: star + title + size
        LinearLayout row1 = new LinearLayout(this);
        row1.setOrientation(LinearLayout.HORIZONTAL);
        row1.setGravity(Gravity.CENTER_VERTICAL);

        Button star = plainBtn(store.isFav(b.key()) ? "★" : "☆", 20);
        star.setBackgroundColor(0x00000000);
        star.setTextColor(0xFFF9A825);
        star.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                boolean f = !store.isFav(b.key());
                store.setFav(b.key(), f);
                v.setSelected(f);
                ((Button) v).setText(f ? "★" : "☆");
                if (tab == TAB_FAV) rebuildCards();
                else updateFooter();
            }
        });
        row1.addView(star, new LinearLayout.LayoutParams(dp(44), dp(44)));

        TextView name = new TextView(this);
        name.setText(b.title());
        name.setTextSize(16);
        name.setTextColor(text);
        name.setTypeface(Typeface.DEFAULT_BOLD);
        name.setMaxLines(2);
        row1.addView(name, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView size = new TextView(this);
        size.setText(Book.fmtSize(b.size));
        size.setTextSize(12);
        size.setTextColor(sub);
        size.setPadding(dp(6), dp(6), dp(6), dp(6));
        size.setBackgroundColor(accSoft);
        row1.addView(size);
        card.addView(row1);

        // row 2: meta
        boolean cached = cachedFile(b).exists();
        StringBuilder meta = new StringBuilder();
        if (cached) meta.append("✓ محفوظ للقراءة دون إنترنت");
        int rp = recentPage(b);
        if (tab == TAB_RECENT && rp >= 0) meta.append("  •  تابع من الصفحة ").append(rp + 1);
        TextView metaText = new TextView(this);
        metaText.setText(meta.length() > 0 ? meta.toString() : b.grade);
        metaText.setTextSize(12);
        metaText.setTextColor(sub);
        metaText.setPadding(dp(4), dp(4), dp(4), dp(2));
        card.addView(metaText);

        // row 3: clear action buttons
        LinearLayout row3 = new LinearLayout(this);
        row3.setOrientation(LinearLayout.HORIZONTAL);
        row3.setGravity(Gravity.CENTER_VERTICAL);
        row3.setPadding(0, dp(8), 0, 0);

        Button openBtn = plainBtn("📖 فتح الكتاب", 15);
        openBtn.setBackgroundColor(acc);
        openBtn.setTextColor(0xFFFFFFFF);
        openBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                android.util.Log.i(TAG, "فتح button: " + b.key());
                openBook(b);
            }
        });
        row3.addView(openBtn, new LinearLayout.LayoutParams(0, dp(48), 1f));

        Button saveBtn = plainBtn("⬇", 16);
        saveBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { saveToDownloads(b); }
        });
        LinearLayout.LayoutParams lpSave = new LinearLayout.LayoutParams(dp(52), dp(48));
        lpSave.setMargins(dp(6), 0, dp(6), 0);
        row3.addView(saveBtn, lpSave);

        Button shareBtn = plainBtn("↗", 16);
        shareBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { shareBook(b); }
        });
        row3.addView(shareBtn, new LinearLayout.LayoutParams(dp(52), dp(48)));
        card.addView(row3);

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, 0, 0, dp(10));
        card.setLayoutParams(lp);
        return card;
    }

    private File cachedFile(Book b) {
        return new File(getCacheDir(), "books/" + b.cacheName());
    }

    private void openBook(Book b) {
        if (b == null) {
            android.util.Log.w(TAG, "openBook(null)");
            return;
        }
        android.util.Log.i(TAG, "openBook: " + b.key() + " | " + b.path);
        Intent i = new Intent(this, ReaderActivity.class);
        i.putExtra(ReaderActivity.EXTRA_KEY, b.key());
        i.putExtra(ReaderActivity.EXTRA_GRADE, b.grade);
        i.putExtra(ReaderActivity.EXTRA_TITLE, b.title());
        i.putExtra(ReaderActivity.EXTRA_PATH, b.path);
        try {
            startActivity(i);
            android.util.Log.i(TAG, "startActivity(ReaderActivity) OK");
        } catch (Exception e) {
            android.util.Log.e(TAG, "startActivity failed", e);
            Toast.makeText(this, "تعذّر الفتح: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private void showActions(final Book b) {
        final String[] items = {"فتح الكتاب", "حفظ نسخة إلى التحميلات", "مشاركة الرابط", "حذف النسخة المحفوظة", "إلغاء"};
        new AlertDialog.Builder(this)
            .setTitle(b.title())
            .setItems(items, new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int which) {
                    if (which == 0) openBook(b);
                    else if (which == 1) saveToDownloads(b);
                    else if (which == 2) shareBook(b);
                    else if (which == 3) deleteCached(b);
                }
            })
            .show();
    }

    private void saveToDownloads(Book b) {
        try {
            DownloadManager dm = (DownloadManager) getSystemService(Context.DOWNLOAD_SERVICE);
            DownloadManager.Request r = new DownloadManager.Request(Uri.parse(Catalog.downloadUrls(b)[0]));
            r.setTitle(b.title());
            r.setDescription(b.grade);
            r.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
            dm.enqueue(r);
            Toast.makeText(this, "جاري التنزيل — ستجد الكتاب في تطبيق الملفات", Toast.LENGTH_LONG).show();
        } catch (Exception e) {
            Toast.makeText(this, "تعذّر بدء التنزيل", Toast.LENGTH_SHORT).show();
        }
    }

    private void shareBook(Book b) {
        Intent s = new Intent(Intent.ACTION_SEND);
        s.setType("text/plain");
        s.putExtra(Intent.EXTRA_SUBJECT, b.title());
        s.putExtra(Intent.EXTRA_TEXT, b.title() + " — " + b.grade + "\n" + Catalog.downloadUrls(b)[0]);
        startActivity(Intent.createChooser(s, "مشاركة"));
    }

    private void deleteCached(Book b) {
        File f = cachedFile(b);
        if (f.exists() && f.delete()) {
            Toast.makeText(this, "حُذفت النسخة المحفوظة", Toast.LENGTH_SHORT).show();
        }
        rebuildCards();
        updateFooter();
    }

    private void updateFooter() {
        long sum = 0;
        int n = 0;
        for (Book b : all) {
            File f = cachedFile(b);
            if (f.exists() && f.isFile()) { sum += f.length(); n++; }
        }
        footer.setText("المصدر: مكتبة MySchool العراقية — وزارة التربية\n" +
                (n > 0 ? "محفوظ للقراءة دون إنترنت: " + n + " كتب (" + Book.fmtSize(sum) + ")"
                       : "لم تُحفظ كتب للقراءة دون إنترنت بعد"));
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (!all.isEmpty()) {
            rebuildCards();
            updateFooter();
        }
    }
}
