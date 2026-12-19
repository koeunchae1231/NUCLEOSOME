using System;
using System.IO;
using System.Security.Principal;
using System.ServiceProcess;
using System.Text;

sealed class ServiceProbe : ServiceBase
{
    readonly string root;
    readonly string own;

    ServiceProbe(string name, string directory, string role)
    {
        ServiceName = name;
        root = directory;
        own = role;
    }

    static string ReadWrite(string path)
    {
        try
        {
            using (var stream = File.Open(path, FileMode.Open, FileAccess.ReadWrite))
                return stream.ReadByte() == -1 ? "EMPTY" : "ALLOWED";
        }
        catch (UnauthorizedAccessException) { return "DENIED"; }
        catch (IOException error) { return "IO " + error.HResult.ToString("X8"); }
    }

    protected override void OnStart(string[] args)
    {
        var result = new StringBuilder();
        using (var identity = WindowsIdentity.GetCurrent())
        {
            result.AppendLine("Account: " + identity.Name + " " + identity.User.Value);
            foreach (var group in identity.Groups)
                result.AppendLine("Group SID: " + group.Value);
        }
        foreach (var directory in new[] { "original", "pdf" })
        {
            foreach (var item in new[] { "store.txt", "meta.db" })
                result.AppendLine(directory + "/" + item + " " + ReadWrite(Path.Combine(root, directory, item)));
        }
        result.AppendLine("original/key.txt " + ReadWrite(Path.Combine(root, "original", "key.txt")));
        File.AppendAllText(Path.Combine(root, own, "result.log"), result.ToString());
    }

    static void Main(string[] args)
    {
        if (args.Length != 3 || (args[2] != "original" && args[2] != "pdf"))
            throw new ArgumentException("service-name directory original|pdf");
        ServiceBase.Run(new ServiceProbe(args[0], args[1], args[2]));
    }
}
