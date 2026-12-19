using System;
using System.IO;
using System.Runtime.InteropServices;
using System.Text;

sealed class Gate01BDatabase : IDisposable
{
    const string Library = "winsqlite3.dll";
    [UnmanagedFunctionPointer(CallingConvention.Cdecl)]
    delegate int Row(IntPtr state, int count, IntPtr values, IntPtr fields);

    [DllImport(Library, CallingConvention = CallingConvention.Cdecl)]
    [DefaultDllImportSearchPaths(DllImportSearchPath.System32)]
    static extern int sqlite3_open_v2(byte[] path, out IntPtr db, int flags, IntPtr vfs);
    [DllImport(Library, CallingConvention = CallingConvention.Cdecl)]
    [DefaultDllImportSearchPaths(DllImportSearchPath.System32)]
    static extern int sqlite3_exec(IntPtr db, byte[] sql, Row callback, IntPtr state, IntPtr error);
    [DllImport(Library, CallingConvention = CallingConvention.Cdecl)]
    [DefaultDllImportSearchPaths(DllImportSearchPath.System32)]
    static extern IntPtr sqlite3_errmsg(IntPtr db);
    [DllImport(Library, CallingConvention = CallingConvention.Cdecl)]
    [DefaultDllImportSearchPaths(DllImportSearchPath.System32)]
    static extern int sqlite3_close(IntPtr db);
    [DllImport(Library, CallingConvention = CallingConvention.Cdecl)]
    [DefaultDllImportSearchPaths(DllImportSearchPath.System32)]
    static extern IntPtr sqlite3_libversion();

    readonly string path;
    IntPtr writer, reader;

    public Gate01BDatabase(string path)
    {
        this.path = path;
        Console.WriteLine("SQLite=" + Marshal.PtrToStringAnsi(sqlite3_libversion()));
        try
        {
            Check(sqlite3_open_v2(Utf8(path), out writer, 6, IntPtr.Zero), writer);
            if (Run(writer, "PRAGMA journal_mode=WAL;") != "wal")
                throw new IOException("SQLite WAL unavailable");
        }
        catch { Dispose(); throw; }
    }

    static byte[] Utf8(string value) { return Encoding.UTF8.GetBytes(value + "\0"); }

    static void Check(int result, IntPtr db)
    {
        if (result != 0)
            throw new IOException("SQLite " + result + " " + (db == IntPtr.Zero ? "" : Marshal.PtrToStringAnsi(sqlite3_errmsg(db))));
    }

    static string Run(IntPtr db, string sql)
    {
        string value = null;
        Row callback = delegate(IntPtr s, int n, IntPtr v, IntPtr f)
        {
            if (n > 0) value = Marshal.PtrToStringAnsi(Marshal.ReadIntPtr(v));
            return 0;
        };
        Check(sqlite3_exec(db, Utf8(sql), callback, IntPtr.Zero, IntPtr.Zero), db);
        return value;
    }

    public int Seed()
    {
        Run(writer, "CREATE TABLE IF NOT EXISTS fixture(value INTEGER NOT NULL);");
        Check(sqlite3_open_v2(Utf8(path), out reader, 2, IntPtr.Zero), reader);
        Run(reader, "BEGIN;");
        int before = Int32.Parse(Run(reader, "SELECT count(*) FROM fixture;"));
        Run(writer, "BEGIN IMMEDIATE; INSERT INTO fixture VALUES (42); COMMIT;");
        if (Int32.Parse(Run(reader, "SELECT count(*) FROM fixture;")) != before)
            throw new IOException("WAL reader snapshot changed");
        return Int32.Parse(Run(writer, "SELECT count(*) FROM fixture;"));
    }

    public void Dispose()
    {
        if (reader != IntPtr.Zero) { Check(sqlite3_close(reader), reader); reader = IntPtr.Zero; }
        if (writer != IntPtr.Zero) { Check(sqlite3_close(writer), writer); writer = IntPtr.Zero; }
    }
}
