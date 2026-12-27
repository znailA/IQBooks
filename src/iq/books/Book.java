package iq.books;

public class Book {
    public final String grade;
    public final String name;
    public final long size;
    public final String path; // e.g. "الإعدادية/الخامس العلمي/الفيزياء 2025 - الخامس العلمي.pdf"

    public Book(String grade, String name, long size, String path) {
        this.grade = grade;
        this.name = name;
        this.size = size;
        this.path = path;
    }

    public String title() {
        return name.endsWith(".pdf") ? name.substring(0, name.length() - 4) : name;
    }

    public String key() {
        return grade + '\u0001' + name;
    }

    public String cacheName() {
        return (grade + "__" + name).replaceAll("[^\\p{L}\\p{N}._-]", "_");
    }

    public static String fmtSize(long bytes) {
        if (bytes <= 0) return "?";
        double mb = bytes / 1048576.0;
        if (mb < 0.01) return "0 MB";
        if (mb < 100) return String.format(java.util.Locale.US, "%.1f MB", mb);
        return Math.round(mb) + " MB";
    }
}
