using System;
using System.IO;
using System.Runtime.InteropServices;
using System.Security.Principal;

// SCM checks acquire and immediately close handles. They never invoke control or mutation APIs.
static class G01ReadOnlyProbe
{
    [DllImport("advapi32.dll", CharSet = CharSet.Unicode, SetLastError = true)]
    static extern IntPtr OpenSCManager(string machine, string database, uint desiredAccess);
    [DllImport("advapi32.dll", CharSet = CharSet.Unicode, SetLastError = true)]
    static extern IntPtr OpenService(IntPtr manager, string name, uint desiredAccess);
    [DllImport("advapi32.dll")]
    static extern bool CloseServiceHandle(IntPtr handle);

    static void Report(string label, IntPtr handle)
    {
        if (handle == IntPtr.Zero)
        {
            Console.WriteLine("{0}: win32={1}", label, Marshal.GetLastWin32Error());
            return;
        }
        CloseServiceHandle(handle);
        Console.WriteLine("{0}: ALLOWED", label);
    }

    static void Main(string[] args)
    {
        if (args.Length != 1 || !Directory.Exists(args[0]))
            throw new ArgumentException("Specify a dedicated existing fixture directory");
        using (var identity = WindowsIdentity.GetCurrent())
        {
            var principal = new WindowsPrincipal(identity);
            if (principal.IsInRole(WindowsBuiltInRole.Administrator))
                throw new InvalidOperationException("Non-elevated observation required");
            Console.WriteLine("Administrator role active: False");
        }
        Report("SC_MANAGER_CREATE_SERVICE", OpenSCManager(null, null, 2));
        var manager = OpenSCManager(null, null, 1);
        if (manager == IntPtr.Zero) throw new System.ComponentModel.Win32Exception();
        try
        {
            Report("EventLog SERVICE_QUERY_CONFIG", OpenService(manager, "EventLog", 1));
            Report("EventLog SERVICE_CHANGE_CONFIG", OpenService(manager, "EventLog", 2));
            Report("EventLog SERVICE_START", OpenService(manager, "EventLog", 16));
            Report("EventLog SERVICE_STOP", OpenService(manager, "EventLog", 32));
            Report("EventLog WRITE_DAC", OpenService(manager, "EventLog", 0x40000));
        }
        finally { CloseServiceHandle(manager); }

        string fixture = Path.Combine(Path.GetFullPath(args[0]), "g01-" + Guid.NewGuid().ToString("N") + ".txt");
        bool created = false;
        try
        {
            using (var stream = File.Open(fixture, FileMode.CreateNew, FileAccess.Write))
            {
                created = true;
                stream.WriteByte(17);
            }
            Console.WriteLine("Own synthetic file CREATE confirmed");
            using (var stream = File.Open(fixture, FileMode.Open, FileAccess.Read))
                if (stream.ReadByte() != 17) throw new IOException("Unexpected fixture");
            Console.WriteLine("Own synthetic file READ confirmed");
            using (var stream = File.Open(fixture, FileMode.Open, FileAccess.Write))
                stream.WriteByte(29);
            using (var stream = File.Open(fixture, FileMode.Open, FileAccess.Read))
                if (stream.ReadByte() != 29) throw new IOException("Write not observed");
            Console.WriteLine("Own synthetic file WRITE confirmed");
            File.Delete(fixture);
            try
            {
                using (File.Open(fixture, FileMode.Open, FileAccess.Read)) {}
                throw new IOException("Deleted file unexpectedly exists");
            }
            catch (FileNotFoundException error)
            {
                Console.WriteLine("Own synthetic file DELETE confirmed; reopen HRESULT=0x{0:X8}", error.HResult);
            }
        }
        finally
        {
            if (created && File.Exists(fixture)) File.Delete(fixture);
        }
    }
}
