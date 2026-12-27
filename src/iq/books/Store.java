package iq.books;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.LinkedHashSet;
import java.util.Set;

public class Store {
    private static final String K_FAV = "fav";
    private static final String K_RECENT = "recent";
    private static final String K_PAGE = "page_";
    private static final String K_DARK = "dark";

    private final SharedPreferences p;

    public Store(Context c) {
        p = c.getSharedPreferences("iqbooks", Context.MODE_PRIVATE);
    }

    public boolean isDark() { return p.getBoolean(K_DARK, false); }

    public void setDark(boolean d) { p.edit().putBoolean(K_DARK, d).apply(); }

    public boolean isFav(String key) { return favorites().contains(key); }

    public void setFav(String key, boolean fav) {
        Set<String> s = new LinkedHashSet<String>(favorites());
        if (fav) s.add(key); else s.remove(key);
        p.edit().putStringSet(K_FAV, s).apply();
    }

    public Set<String> favorites() {
        return new LinkedHashSet<String>(p.getStringSet(K_FAV, new LinkedHashSet<String>()));
    }

    public void pushRecent(String key, int page) {
        Set<String> s = new LinkedHashSet<String>();
        s.add(key + "|" + page);
        for (String o : p.getStringSet(K_RECENT, new LinkedHashSet<String>())) {
            if (!o.startsWith(key + "|")) {
                s.add(o);
                if (s.size() >= 12) break;
            }
        }
        p.edit().putStringSet(K_RECENT, s).apply();
    }

    public Set<String> recents() {
        return new LinkedHashSet<String>(p.getStringSet(K_RECENT, new LinkedHashSet<String>()));
    }

    public void setPage(String key, int page) { p.edit().putInt(K_PAGE + key, page).apply(); }

    public int getPage(String key) { return p.getInt(K_PAGE + key, 0); }
}
