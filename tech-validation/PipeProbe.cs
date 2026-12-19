using System;
using System.IO;
using System.IO.Pipes;
using System.Security.AccessControl;
using System.Security.Principal;
using System.Threading.Tasks;

class PipeProbe
{
    static void Check(bool value, string label)
    {
        if (!value) throw new Exception(label);
        Console.WriteLine(label + " OK");
    }

    static NamedPipeServerStream Server(string name, SecurityIdentifier sid, bool allow)
    {
        var security = new PipeSecurity();
        security.SetAccessRuleProtection(true, false);
        security.AddAccessRule(new PipeAccessRule(sid,
            allow ? PipeAccessRights.ReadWrite | PipeAccessRights.CreateNewInstance : PipeAccessRights.CreateNewInstance,
            AccessControlType.Allow));
        if (!allow)
            security.AddAccessRule(new PipeAccessRule(sid, PipeAccessRights.ReadData | PipeAccessRights.WriteData,
                AccessControlType.Deny));
        return new NamedPipeServerStream(name, PipeDirection.InOut, 1, PipeTransmissionMode.Byte,
            PipeOptions.None, 0, 0, security);
    }

    static NamedPipeClientStream Client(string name)
    {
        return new NamedPipeClientStream(".", name, PipeDirection.InOut, PipeOptions.None,
            TokenImpersonationLevel.Identification);
    }

    static void Main()
    {
        using (var identity = WindowsIdentity.GetCurrent())
        {
            var name = "nucleosome-test-" + Guid.NewGuid().ToString("N");
            using (var server = Server(name, identity.User, true))
            {
                var client = Task.Run(() =>
                {
                    using (var connection = Client(name))
                    {
                        connection.Connect(2000);
                        connection.WriteByte(42);
                        return connection.ReadByte();
                    }
                });
                server.WaitForConnection();
                Check(server.ReadByte() == 42, "IPC request delivered");
                try
                {
                    var account = new NTAccount(server.GetImpersonationUserName());
                    var clientSid = (SecurityIdentifier)account.Translate(typeof(SecurityIdentifier));
                    Console.WriteLine("OS-derived client SID matches expected: {0}", clientSid.Equals(identity.User));
                }
                catch (Exception error)
                {
                    Console.WriteLine("OS-derived client account unavailable: {0} 0x{1:X8} {2}",
                        error.GetType().FullName, error.HResult, error.Message);
                }
                server.WriteByte(43);
                Check(client.Result == 43, "IPC response delivered");
                Check(server.ReadByte() == -1, "closed client produces EOF");
            }
            using (var denied = Server(name, identity.User, false))
            using (var client = Client(name))
            {
                try
                {
                    client.Connect(2000);
                    throw new Exception("DACL unexpectedly allowed client");
                }
                catch (UnauthorizedAccessException)
                {
                    Console.WriteLine("pipe DACL rejects current SID when denied OK");
                }
            }
        }
    }
}
