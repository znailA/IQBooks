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
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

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
    private List<Book> shown = new ArrayList<Book>();

    private int bg, panel, text, sub, acc;

    private TextView status;
    private TextView footer;
    private ListView list;
    private Button[] tabs;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        store = new Store(this);
        dark = store.isDark();
        setTheme(dark ? R.style.AppTheme : R.style.AppTheme_Light);
        super.onCreate(savedInstanceState);
        setContentView(buildUi());
        load(false);
    }

    private int dp(int v) { return Math.round(getResources().getDisplayMetrics().density * v); }

    private View buildUi() {
        bg = dark ? 0xFF12171F : 0xFFF4F6FA;
        panel = dark ? 0xFF1E2735 : 0xFFFFFFFF;
        text = dark ? 0xFFECEFF1 : 0xFF1B1B1B;
        sub = dark ? 0xFF93A1B5 : 0xFF5F6B7A;
        acc = 0xFF1565C0;

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(bg);
        root.setPadding(dp(14), dp(16), dp(14), dp(10));
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);

        TextView title = new TextView(this);
        title.setText("IQBooks");
        title.setTextSize(26);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setTextColor(text);
        root.addView(title);

        TextView subTitle = new TextView(this);
        subTitle.setText("مكتبة كتب الخامس والسادس العلمي — العراق");
        subTitle.setTextSize(13);
        subTitle.setTextColor(sub);
        subTitle.setPadding(0, 0, 0, dp(10));
        root.addView(subTitle);

        LinearLayout toolRow = new LinearLayout(this);
        toolRow.setOrientation(LinearLayout.HORIZONTAL);
        toolRow.setGravity(Gravity.CENTER_VERTICAL);

        EditText searchField = new EditText(this);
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
                refreshList();
            }
            @Override public void afterTextChanged(Editable s) {}
        });
        toolRow.addView(searchField, new LinearLayout.LayoutParams(0, dp(46), 1f));

        Button darkBtn = new Button(this);
        darkBtn.setText(dark ? "☀️" : "🌙");
        darkBtn.setTextSize(16);
        darkBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                dark = !dark;
                store.setDark(dark);
                recreate();
            }
        });
        toolRow.addView(darkBtn, new LinearLayout.LayoutParams(dp(50), dp(46)));

        Button refreshBtn = new Button(this);
        refreshBtn.setText("↻");
        refreshBtn.setTextSize(18);
        refreshBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { load(true); }
        });
        toolRow.addView(refreshBtn, new LinearLayout.LayoutParams(dp(50), dp(46)));
        root.addView(toolRow);

        LinearLayout tabRow = new LinearLayout(this);
        tabRow.setOrientation(LinearLayout.HORIZONTAL);
        tabRow.setPadding(0, dp(10), 0, dp(4));
        String[] labels = {"الخامس العلمي", "السادس العلمي", "المفضلة", "الأخيرة"};
        tabs = new Button[4];
        for (int i = 0; i < 4; i++) {
            final int idx = i;
            tabs[i] = new Button(this);
            tabs[i].setText(labels[i]);
            tabs[i].setTextSize(13);
            tabs[i].setMaxLines(1);
            tabs[i].setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    tab = idx;
                    paintTabs();
                    refreshList();
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(44), 1f);
            lp.setMargins(dp(2), 0, dp(2), 0);
            tabRow.addView(tabs[i], lp);
        }
        root.addView(tabRow);

        status = new TextView(this);
        status.setTextSize(13);
        status.setTextColor(sub);
        status.setPadding(dp(4), dp(8), dp(4), dp(4));
        root.addView(status);

        list = new ListView(this);
        list.setDivider(null);
        list.setAdapter(new BookAdapter());
        list.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                openBook((Book) parent.getItemAtPosition(position));
            }
        });
        list.setOnItemLongClickListener(new AdapterView.OnItemLongClickListener() {
            @Override public boolean onItemLongClick(AdapterView<?> parent, View view, int position, long id) {
                showActions((Book) parent.getItemAtPosition(position));
                return true;
            }
        });
        root.addView(list, new LinearLayout.LayoutParams(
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

    private void paintTabs() {
        for (int i = 0; i < tabs.length; i++) {
            boolean sel = i == tab;
            tabs[i].setBackgroundColor(sel ? acc : panel);
            tabs[i].setTextColor(sel ? 0xFFFFFFFF : sub);
        }
    }

    private void load(boolean force) {
        status.setText("جاري تحميل الفهرس من GitHub…");
        Catalog.fetch(this, force, new Catalog.Listener() {
            @Override public void onResult(List<Book> books) {
                all = books;
                android.util.Log.i(TAG, "catalog loaded: " + books.size() + " books");
                refreshList();
                updateFooter();
            }
            @Override public void onError(String message) {
                android.util.Log.e(TAG, "catalog error: " + message);
                if (all.isEmpty()) {
                    status.setText("تعذّر جلب الفهرس: " + message + "\nتحقق من الاتصال ثم اضغط ↻");
                } else {
                    refreshList();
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

    private void refreshList() {
        shown = filter();
        BookAdapter a = (BookAdapter) list.getAdapter();
        if (a != null) a.notifyDataSetChanged();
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

    private File cachedFile(Book b) {
        return new File(getCacheDir(), "books/" + b.cacheName());
    }

    private void openBook(Book b) {
        if (b == null) {
            android.util.Log.w(TAG, "openBook: book is NULL");
            return;
        }
        android.util.Log.i(TAG, "openBook: " + b.key() + " | " + b.url);
        Intent i = new Intent(this, ReaderActivity.class);
        i.putExtra(ReaderActivity.EXTRA_KEY, b.key());
        i.putExtra(ReaderActivity.EXTRA_GRADE, b.grade);
        i.putExtra(ReaderActivity.EXTRA_TITLE, b.title());
        i.putExtra(ReaderActivity.EXTRA_URL, b.url);
        try {
            startActivity(i);
            android.util.Log.i(TAG, "startActivity(ReaderActivity) OK");
        } catch (Exception e) {
            android.util.Log.e(TAG, "startActivity failed", e);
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
            DownloadManager.Request r = new DownloadManager.Request(Uri.parse(b.url));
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
        s.putExtra(Intent.EXTRA_TEXT, b.title() + " — " + b.grade + "\n" + b.url);
        startActivity(Intent.createChooser(s, "مشاركة"));
    }

    private void deleteCached(Book b) {
        File f = cachedFile(b);
        if (f.exists() && f.delete()) {
            Toast.makeText(this, "حُذفت النسخة المحفوظة", Toast.LENGTH_SHORT).show();
        }
        refreshList();
        updateFooter();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (all != null && !all.isEmpty()) {
            refreshList();
            updateFooter();
        }
    }

    private class BookAdapter extends BaseAdapter {
        @Override public int getCount() { return shown.size(); }
        @Override public Object getItem(int position) { return shown.get(position); }
        @Override public long getItemId(int position) { return position; }

        @Override public View getView(final int position, View convertView, ViewGroup parent) {
            final Book b = shown.get(position);
            int pad = dp(10);
            LinearLayout row = new LinearLayout(MainActivity.this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setBackgroundColor(panel);
            row.setPadding(pad, pad, pad, pad);
            row.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);

            final Button star = new Button(MainActivity.this);
            star.setText(store.isFav(b.key()) ? "★" : "☆");
            star.setTextSize(20);
            star.setTextColor(0xFFF9A825);
            star.setBackgroundColor(0x00000000);
            star.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    boolean f = !store.isFav(b.key());
                    store.setFav(b.key(), f);
                    star.setText(f ? "★" : "☆");
                    refreshList();
                }
            });
            row.addView(star, new LinearLayout.LayoutParams(dp(46), dp(46)));

            LinearLayout cols = new LinearLayout(MainActivity.this);
            cols.setOrientation(LinearLayout.VERTICAL);
            cols.setPadding(pad, 0, 0, 0);

            TextView name = new TextView(MainActivity.this);
            name.setText(b.title());
            name.setTextSize(15);
            name.setTextColor(text);
            name.setTypeface(Typeface.DEFAULT_BOLD);
            name.setMaxLines(2);
            cols.addView(name);

            boolean cached = cachedFile(b).exists();
            String metaText = Book.fmtSize(b.size) + (cached ? "  •  ✓ محفوظ للقراءة دون إنترنت" : "");
            int rp = recentPage(b);
            if (tab == TAB_RECENT && rp >= 0) {
                metaText += "  •  تابع من الصفحة " + (rp + 1);
            }
            TextView meta = new TextView(MainActivity.this);
            meta.setText(metaText);
            meta.setTextSize(12);
            meta.setTextColor(sub);
            cols.addView(meta);

            row.addView(cols, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            return row;
        }
    }
}
