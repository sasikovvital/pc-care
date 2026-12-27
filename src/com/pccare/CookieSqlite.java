package com.pccare;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Доступ к SQLite-базам браузеров через встроенную в Windows библиотеку winsqlite3.dll.
 * Не требует Python и сторонних библиотек: PowerShell + P/Invoke.
 */
final class CookieSqlite {
    private CookieSqlite() {}

    static final class Cell {
        final boolean isNull;
        final boolean isBlob;
        final String text;
        final byte[] blob;
        final long integer;

        private Cell(boolean isNull, boolean isBlob, String text, byte[] blob, long integer) {
            this.isNull = isNull; this.isBlob = isBlob; this.text = text; this.blob = blob; this.integer = integer;
        }
        String asText() {
            if (isNull) return "";
            if (isBlob) return blob == null ? "" : new String(blob, StandardCharsets.UTF_8);
            return text == null ? "" : text;
        }
        byte[] asBytes() {
            if (isBlob) return blob == null ? new byte[0] : blob;
            return new byte[0];
        }
        long asLong() {
            if (isNull) return 0;
            if (isBlob) return 0;
            try { return Long.parseLong(text == null ? "0" : text.trim()); } catch (Exception e) { return integer; }
        }
    }

    static final class Rows {
        final List<String> columns = new ArrayList<>();
        final List<Map<String, Cell>> rows = new ArrayList<>();
        String error = "";
        boolean ok() { return error == null || error.isEmpty(); }
    }

    private static final String CS = """
using System;
using System.Text;
using System.Runtime.InteropServices;
public static class PcSq {
    const string DLL = "winsqlite3.dll";
    [DllImport(DLL, CallingConvention = CallingConvention.Cdecl)]
    static extern int sqlite3_open_v2([MarshalAs(UnmanagedType.LPUTF8Str)] string filename, out IntPtr db, int flags, IntPtr vfs);
    [DllImport(DLL, CallingConvention = CallingConvention.Cdecl)]
    static extern int sqlite3_close(IntPtr db);
    [DllImport(DLL, CallingConvention = CallingConvention.Cdecl)]
    static extern int sqlite3_busy_timeout(IntPtr db, int ms);
    [DllImport(DLL, CallingConvention = CallingConvention.Cdecl)]
    static extern int sqlite3_prepare_v2(IntPtr db, [MarshalAs(UnmanagedType.LPUTF8Str)] string sql, int nByte, out IntPtr stmt, IntPtr tail);
    [DllImport(DLL, CallingConvention = CallingConvention.Cdecl)]
    static extern int sqlite3_step(IntPtr stmt);
    [DllImport(DLL, CallingConvention = CallingConvention.Cdecl)]
    static extern int sqlite3_finalize(IntPtr stmt);
    [DllImport(DLL, CallingConvention = CallingConvention.Cdecl)]
    static extern int sqlite3_column_count(IntPtr stmt);
    [DllImport(DLL, CallingConvention = CallingConvention.Cdecl)]
    static extern int sqlite3_column_type(IntPtr stmt, int col);
    [DllImport(DLL, CallingConvention = CallingConvention.Cdecl)]
    static extern IntPtr sqlite3_column_name(IntPtr stmt, int col);
    [DllImport(DLL, CallingConvention = CallingConvention.Cdecl)]
    static extern IntPtr sqlite3_column_text(IntPtr stmt, int col);
    [DllImport(DLL, CallingConvention = CallingConvention.Cdecl)]
    static extern IntPtr sqlite3_column_blob(IntPtr stmt, int col);
    [DllImport(DLL, CallingConvention = CallingConvention.Cdecl)]
    static extern int sqlite3_column_bytes(IntPtr stmt, int col);
    [DllImport(DLL, CallingConvention = CallingConvention.Cdecl)]
    static extern long sqlite3_column_int64(IntPtr stmt, int col);
    [DllImport(DLL, CallingConvention = CallingConvention.Cdecl)]
    static extern IntPtr sqlite3_errmsg(IntPtr db);
    [DllImport(DLL, CallingConvention = CallingConvention.Cdecl)]
    static extern int sqlite3_exec(IntPtr db, [MarshalAs(UnmanagedType.LPUTF8Str)] string sql, IntPtr cb, IntPtr arg, out IntPtr errmsg);
    [DllImport(DLL, CallingConvention = CallingConvention.Cdecl)]
    static extern int sqlite3_changes(IntPtr db);

    static string PtrStr(IntPtr p) {
        if (p == IntPtr.Zero) return "";
        int len = 0;
        while (Marshal.ReadByte(p, len) != 0) len++;
        byte[] buf = new byte[len];
        if (len > 0) Marshal.Copy(p, buf, 0, len);
        return Encoding.UTF8.GetString(buf);
    }
    static string B64(string s) { return Convert.ToBase64String(Encoding.UTF8.GetBytes(s == null ? "" : s)); }
    public static string Query(string dbPath, string sql) {
        return QueryFlags(dbPath, sql, 1);
    }
    public static string QueryFlags(string dbPath, string sql, int flags) {
        IntPtr db;
        int rc = sqlite3_open_v2(dbPath, out db, flags, IntPtr.Zero);
        if (rc != 0) { string e = PtrStr(sqlite3_errmsg(db)); if (db != IntPtr.Zero) sqlite3_close(db); return "ERR\\t" + e; }
        try {
            sqlite3_busy_timeout(db, 3000);
            IntPtr stmt;
            rc = sqlite3_prepare_v2(db, sql, -1, out stmt, IntPtr.Zero);
            if (rc != 0) return "ERR\\t" + PtrStr(sqlite3_errmsg(db));
            try {
                int n = sqlite3_column_count(stmt);
                StringBuilder sb = new StringBuilder();
                sb.Append("COLS");
                for (int i = 0; i < n; i++) sb.Append('\\t').Append("s:").Append(B64(PtrStr(sqlite3_column_name(stmt, i))));
                sb.Append('\\n');
                while ((rc = sqlite3_step(stmt)) == 100) {
                    sb.Append("ROW");
                    for (int i = 0; i < n; i++) {
                        sb.Append('\\t');
                        int t = sqlite3_column_type(stmt, i);
                        if (t == 5) sb.Append("n:");
                        else if (t == 1) sb.Append("i:").Append(sqlite3_column_int64(stmt, i));
                        else if (t == 4) {
                            IntPtr p = sqlite3_column_blob(stmt, i); int len = sqlite3_column_bytes(stmt, i);
                            byte[] buf = new byte[len]; if (len > 0) Marshal.Copy(p, buf, 0, len);
                            sb.Append("b:").Append(Convert.ToBase64String(buf));
                        } else {
                            IntPtr p = sqlite3_column_text(stmt, i); int len = sqlite3_column_bytes(stmt, i);
                            byte[] buf = new byte[len]; if (len > 0) Marshal.Copy(p, buf, 0, len);
                            sb.Append("s:").Append(Convert.ToBase64String(buf));
                        }
                    }
                    sb.Append('\\n');
                }
                if (rc != 101) return "ERR\\t" + PtrStr(sqlite3_errmsg(db));
                sb.Append("END\\n");
                return sb.ToString();
            } finally { sqlite3_finalize(stmt); }
        } finally { sqlite3_close(db); }
    }
    public static string Exec(string dbPath, string sql) {
        IntPtr db;
        int rc = sqlite3_open_v2(dbPath, out db, 2 | 0x10000, IntPtr.Zero);
        if (rc != 0) { string e = PtrStr(sqlite3_errmsg(db)); if (db != IntPtr.Zero) sqlite3_close(db); return "ERR\\t" + e; }
        try {
            sqlite3_busy_timeout(db, 5000);
            IntPtr errmsg;
            rc = sqlite3_exec(db, sql, IntPtr.Zero, IntPtr.Zero, out errmsg);
            if (rc != 0) return "ERR\\t" + PtrStr(errmsg);
            return "OK\\t" + sqlite3_changes(db) + "\\n";
        } finally { sqlite3_close(db); }
    }
}
""";

    private static String b64(String s) {
        return Base64.getEncoder().encodeToString((s == null ? "" : s).getBytes(StandardCharsets.UTF_8));
    }

    static Rows query(Path db, String sql) {
        return queryFlags(db, sql, 1, false);
    }

    /** Прямое чтение без блокировок (SQLite URI mode=ro&immutable=1): для занятой WAL-базы без копирования. */
    static Rows queryImmutable(Path db, String sql) {
        return queryFlags(db, sql, 1 | 0x40, true);
    }

    private static Rows queryFlags(Path db, String sql, int flags, boolean immutableUri) {
        Rows out = new Rows();
        String dbArg = db.toString();
        if (immutableUri) {
            try { dbArg = db.toUri().toString() + "?mode=ro&immutable=1"; }
            catch (Exception ignored) { dbArg = "file:" + db.toAbsolutePath().toString().replace('\\', '/') + "?mode=ro&immutable=1"; }
        }
        String script = "Add-Type -TypeDefinition @'\n" + CS + "\n'@\n"
                + "$db=[Text.Encoding]::UTF8.GetString([Convert]::FromBase64String('" + b64(dbArg) + "'))\n"
                + "$sql=[Text.Encoding]::UTF8.GetString([Convert]::FromBase64String('" + b64(sql) + "'))\n"
                + "$r=[PcSq]::QueryFlags($db,$sql," + flags + ")\n"
                + "$r -split \"`n\" | ForEach-Object { $_.TrimEnd(\"`r\") }\n";
        Utils.Proc pr = Utils.ps(script, 45);
        if (pr.code() != 0) { out.error = "SQLite helper exit=" + pr.code() + ": " + shorten(pr.out(), 300); return out; }
        List<String> lines = new ArrayList<>();
        for (String l : pr.out().replace("\r", "").split("\n")) if (!l.isBlank()) lines.add(l);
        boolean end = false;
        for (String line : lines) {
            if (line.startsWith("ERR\t")) { out.error = line.substring(4).trim(); return out; }
            if (line.startsWith("COLS\t")) {
                out.columns.clear();
                for (String p : line.substring(5).split("\t")) {
                    if (p.startsWith("s:")) out.columns.add(new String(Base64.getDecoder().decode(p.substring(2)), StandardCharsets.UTF_8));
                }
            } else if (line.startsWith("ROW\t")) {
                String[] cells = line.substring(4).split("\t", -1);
                Map<String, Cell> row = new LinkedHashMap<>();
                for (int i = 0; i < out.columns.size(); i++) {
                    String c = i < cells.length ? cells[i] : "n:";
                    Cell cell;
                    if (c.startsWith("n:")) cell = new Cell(true, false, null, null, 0);
                    else if (c.startsWith("i:")) {
                        long n = 0; try { n = Long.parseLong(c.substring(2)); } catch (Exception ignored) {}
                        cell = new Cell(false, false, Long.toString(n), null, n);
                    } else if (c.startsWith("b:")) {
                        byte[] b = new byte[0];
                        try { b = Base64.getDecoder().decode(c.substring(2)); } catch (Exception ignored) {}
                        cell = new Cell(false, true, null, b, 0);
                    } else if (c.startsWith("s:")) {
                        String s = "";
                        try { s = new String(Base64.getDecoder().decode(c.substring(2)), StandardCharsets.UTF_8); } catch (Exception ignored) {}
                        cell = new Cell(false, false, s, null, 0);
                    } else cell = new Cell(true, false, null, null, 0);
                    row.put(out.columns.get(i), cell);
                }
                out.rows.add(row);
            } else if (line.trim().equals("END")) { end = true; }
        }
        if (!end) out.error = "SQLite helper не завершил запрос: " + shorten(pr.out(), 300);
        return out;
    }

    /** Выполняет один или несколько SQL-операторов (через sqlite3_exec). Возвращает текст OK/ERR. */
    static String exec(Path db, String sql) {
        String script = "Add-Type -TypeDefinition @'\n" + CS + "\n'@\n"
                + "$db=[Text.Encoding]::UTF8.GetString([Convert]::FromBase64String('" + b64(db.toString()) + "'))\n"
                + "$sql=[Text.Encoding]::UTF8.GetString([Convert]::FromBase64String('" + b64(sql) + "'))\n"
                + "$r=[PcSq]::Exec($db,$sql)\n"
                + "Write-Output $r\n";
        Utils.Proc pr = Utils.ps(script, 60);
        if (pr.code() != 0) return "ERR\tSQLite helper exit=" + pr.code() + ": " + shorten(pr.out(), 300);
        String res = "";
        for (String l : pr.out().replace("\r", "").split("\n")) {
            String t = l.trim();
            if (t.startsWith("OK\t") || t.startsWith("ERR\t")) { res = t; break; }
        }
        return res.isEmpty() ? "ERR\t" + shorten(pr.out(), 300) : res;
    }

    static String lit(String s) {
        return "'" + (s == null ? "" : s.replace("'", "''")) + "'";
    }

    private static String shorten(String s, int max) {
        if (s == null) return "";
        String t = s.replace("\r", " ").replace("\n", " ").trim();
        return t.length() > max ? t.substring(0, max - 1) + "…" : t;
    }
}
