using System;
using System.IO;
using System.Security.AccessControl;
using System.Security.Principal;
using System.ServiceProcess;
using System.Text;

sealed class GateServiceProbe : ServiceBase
{
    readonly string root;
    readonly string role;

    GateServiceProbe(string name, string root, string role)
    {
        ServiceName = name;
        this.root = root;
        this.role = role;
    }

    static string Probe(string path, FileAccess access)
    {
        try
        {
            using (File.Open(path, FileMode.Open, access)) return "ALLOWED";
        }
        catch (UnauthorizedAccessException error)
        {
            return error.HResult == unchecked((int)0x80070005) && !Directory.Exists(path)
                ? "DENIED" : "ERROR_0x" + error.HResult.ToString("X8");
        }
        catch (IOException error) { return "IO_ERROR_0x" + error.HResult.ToString("X8"); }
    }

    protected override void OnStart(string[] args)
    {
        var result = new StringBuilder();
        result.AppendLine("Start UTC " + DateTime.UtcNow.ToString("o"));
        using (var identity = WindowsIdentity.GetCurrent())
        {
            result.AppendLine("User SID " + identity.User.Value);
            result.AppendLine("Account " + identity.Name);
            foreach (var group in identity.Groups) result.AppendLine("Group SID " + group.Value);
        }
        foreach (var directory in new[] { "original", "pdf" })
        {
            foreach (var item in new[] { "store.txt", "meta.db", "meta.db-wal", "meta.db-shm", "audit.txt", "temp.txt", "backup.bin", "key.bin" })
            {
                string path = Path.Combine(root, directory, item);
                result.AppendLine(directory + "/" + item + " READ=" + Probe(path, FileAccess.Read) +
                    " WRITE=" + Probe(path, FileAccess.Write));
            }
        }
        using (var stream = new FileStream(Path.Combine(root, role, "result.log"), FileMode.Append,
            FileSystemRights.AppendData, FileShare.Read, 4096, FileOptions.None))
        using (var writer = new StreamWriter(stream))
            writer.Write(result.ToString());
    }

    static void Main(string[] args)
    {
        if (args.Length >= 1 && args[0] == "--argv")
        {
            foreach (string arg in args) Console.WriteLine(Convert.ToBase64String(Encoding.UTF8.GetBytes(arg)));
            return;
        }
        if (args.Length == 2 && args[0] == "--classify")
        {
            Console.WriteLine("READ=" + Probe(args[1], FileAccess.Read));
            Console.WriteLine("WRITE=" + Probe(args[1], FileAccess.Write));
            return;
        }
        if (args.Length != 3 ||
            (args[2] != "original" && args[2] != "pdf") ||
            args[0] != (args[2] == "original" ? "NucGateOriginal_20261120" : "NucGatePdf_20261120") ||
            args[1] != @"C:\Program Files\NucTechGateValidation")
            throw new ArgumentException("service-name root original|pdf");
        ServiceBase.Run(new GateServiceProbe(args[0], args[1], args[2]));
    }
}
