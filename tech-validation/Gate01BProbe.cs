using System;
using System.ComponentModel;
using System.IO;
using System.IO.Pipes;
using System.Collections.Generic;
using System.Runtime.InteropServices;
using System.Security.AccessControl;
using System.Security.Principal;
using System.ServiceProcess;
using System.Text;
using System.Threading;
using Microsoft.Win32.SafeHandles;

sealed class Gate01BProbe : ServiceBase
{
    const string Root = @"C:\Program Files\NucTechGate01B_20261123";
    const string Original = "NucGate01BOriginal_20261123";
    const string Pdf = "NucGate01BPdf_20261123";
    const uint Read = 0x80000000, Write = 0x40000000, Delete = 0x10000;
    readonly string id, role, own, other;
    readonly ManualResetEvent stop = new ManualResetEvent(false);
    Thread worker;
    static readonly string[] DatabaseFiles = { "meta.db", "meta.db-wal", "meta.db-shm" };

    [DllImport("kernel32.dll", CharSet = CharSet.Unicode, SetLastError = true)]
    static extern SafeFileHandle CreateFile(string name, uint access, uint share, IntPtr security,
        uint disposition, uint flags, IntPtr template);
    [DllImport("kernel32.dll", CharSet = CharSet.Unicode, SetLastError = true)]
    static extern SafePipeHandle CreateNamedPipe(string name, uint mode, uint pipeMode,
        uint instances, uint outSize, uint inSize, uint timeout, ref SecurityAttributes security);
    [DllImport("kernel32.dll", CharSet = CharSet.Unicode, SetLastError = true)]
    static extern bool MoveFileEx(string existing, string destination, uint flags);
    [DllImport("kernel32.dll", CharSet = CharSet.Unicode, SetLastError = true)]
    static extern bool DeleteFile(string name);
    [StructLayout(LayoutKind.Sequential)]
    struct SecurityAttributes { public int Size; public IntPtr Descriptor; public int Inherit; }

    [DllImport("advapi32.dll", SetLastError = true)]
    static extern bool GetTokenInformation(IntPtr token, int kind, IntPtr buffer, int length, out int needed);
    [DllImport("advapi32.dll", CharSet = CharSet.Unicode, SetLastError = true)]
    static extern IntPtr OpenSCManager(string machine, string database, uint access);
    [DllImport("advapi32.dll", CharSet = CharSet.Unicode, SetLastError = true)]
    static extern IntPtr OpenService(IntPtr manager, string name, uint access);
    [DllImport("advapi32.dll")]
    static extern bool CloseServiceHandle(IntPtr handle);

    Gate01BProbe(string name, string role, string id)
    {
        ServiceName = name;
        this.role = role;
        this.id = id;
        own = Path.Combine(Root, role);
        other = Path.Combine(Root, role == "original" ? "pdf" : "original");
    }

    static string Sid(string name)
    {
        return new NTAccount("NT SERVICE", name).Translate(typeof(SecurityIdentifier)).Value;
    }

    static void Equal<T>(T actual, T expected, string label)
    {
        if (!Object.Equals(actual, expected))
            throw new InvalidOperationException(label + " expected=" + expected + " actual=" + actual);
    }

    void Log(string text)
    {
        File.AppendAllText(Path.Combine(own, "result.log"),
            DateTime.UtcNow.ToString("o") + " PID=" + System.Diagnostics.Process.GetCurrentProcess().Id +
            " " + text + Environment.NewLine);
    }

    static string TokenBlob(IntPtr token, int kind)
    {
        int length;
        GetTokenInformation(token, kind, IntPtr.Zero, 0, out length);
        if (length <= 0) throw new Win32Exception(Marshal.GetLastWin32Error());
        IntPtr buffer = Marshal.AllocHGlobal(length);
        try
        {
            if (!GetTokenInformation(token, kind, buffer, length, out length))
                throw new Win32Exception(Marshal.GetLastWin32Error());
            if (kind == 25) return new SecurityIdentifier(Marshal.ReadIntPtr(buffer)).Value;
            if (kind == 20 || kind == 21) return Marshal.ReadInt32(buffer).ToString();
            var result = new StringBuilder();
            for (int i = 0; i < Marshal.ReadInt32(buffer); i++)
            {
                int offset = kind == 3 ? 4 + i * 12 : IntPtr.Size + i * (2 * IntPtr.Size);
                if (kind == 3)
                    result.Append(Marshal.ReadInt32(buffer, offset)).Append(':')
                        .Append(Marshal.ReadInt32(buffer, offset + 4)).Append(':')
                        .Append(Marshal.ReadInt32(buffer, offset + 8)).Append(' ');
                else
                    result.Append(new SecurityIdentifier(Marshal.ReadIntPtr(buffer, offset)).Value)
                        .Append(':').Append(Marshal.ReadInt32(buffer, offset + IntPtr.Size)).Append(' ');
            }
            return result.ToString();
        }
        finally { Marshal.FreeHGlobal(buffer); }
    }

    void InspectToken()
    {
        using (var identity = WindowsIdentity.GetCurrent())
        {
            Log("SID=" + identity.User.Value);
            Equal(identity.User.Value, Sid(ServiceName), "service identity");
            Equal(new WindowsPrincipal(identity).IsInRole(WindowsBuiltInRole.Administrator), false, "administrator");
            foreach (int field in new[] { 2, 3, 11, 20, 21, 25 })
                Log("token class=" + field + " value=" + TokenBlob(identity.Token, field));
            foreach (string privilege in TokenBlob(identity.Token, 3).Split(' '))
                if (privilege.StartsWith("9:") || privilege.StartsWith("17:") || privilege.StartsWith("18:"))
                    throw new InvalidOperationException("Unexpected ownership/backup/restore privilege");
        }
    }

    static int OpenStatus(string path, uint access, uint disposition, uint flags)
    {
        using (var handle = CreateFile(path, access, 7, IntPtr.Zero, disposition, flags, IntPtr.Zero))
            return handle.IsInvalid ? Marshal.GetLastWin32Error() : 0;
    }

    void Denied(string path, uint access, uint disposition, uint flags)
    {
        int status = OpenStatus(path, access, disposition, flags);
        Log("file " + path + " mask=" + access.ToString("X") + " disposition=" + disposition + " expected=5 win32=" + status);
        if (status == 2 || status == 3) throw new IOException("BLOCKED missing " + path);
        Equal(status, 5, path);
    }

    static void OwnFiles(string dir)
    {
        string path = Path.Combine(dir, "fixture.txt");
        using (var f = new FileStream(path, FileMode.CreateNew)) f.WriteByte(17);
        Equal(File.ReadAllBytes(path)[0], (byte)17, "read");
        File.WriteAllBytes(path, new byte[] { 29 });
        Equal(File.ReadAllBytes(path)[0], (byte)29, "write");
        if (Array.IndexOf(Directory.GetFiles(dir), path) < 0) throw new IOException("enumeration");
        File.Delete(path);
        Equal(OpenStatus(path, Read, 3, 0), 2, "delete control");
    }

    static void Scm(string peer, Action<string> log)
    {
        IntPtr manager = OpenSCManager(null, null, 1);
        if (manager == IntPtr.Zero) throw new Win32Exception();
        try
        {
            IntPtr check = OpenService(manager, peer, 4);
            if (check == IntPtr.Zero) throw new Win32Exception();
            CloseServiceHandle(check);
            foreach (uint access in new uint[] { 2, 16, 32, Delete, 0x40000, 0x80000 })
            {
                IntPtr handle = OpenService(manager, peer, access);
                int result = handle == IntPtr.Zero ? Marshal.GetLastWin32Error() : 0;
                if (handle != IntPtr.Zero) CloseServiceHandle(handle);
                log("scm " + peer + " mask=" + access + " win32=" + result);
                Equal(result, 5, "SCM access check");
            }
        }
        finally { CloseServiceHandle(manager); }
    }

    static string PipeName(string id, string server) { return "NUCLEOSOME.Gate01B.20261123." + id + "." + server; }

    NamedPipeServerStream Server()
    {
        string allowed = role == "original" ? "(A;;0x100083;;;" + Sid(Pdf) + ")" : "";
        var sd = new RawSecurityDescriptor("D:P(A;;GA;;;SY)(A;;GA;;;" + Sid(ServiceName) + ")" + allowed);
        var bytes = new byte[sd.BinaryLength];
        sd.GetBinaryForm(bytes, 0);
        var pin = GCHandle.Alloc(bytes, GCHandleType.Pinned);
        try
        {
            var attr = new SecurityAttributes { Size = Marshal.SizeOf(typeof(SecurityAttributes)), Descriptor = pin.AddrOfPinnedObject() };
            SafePipeHandle handle = CreateNamedPipe(@"\\.\pipe\" + PipeName(id, role),
                0x40080003, 8, 1, 4096, 4096, 0, ref attr);
            if (handle.IsInvalid) { int error = Marshal.GetLastWin32Error(); handle.Dispose(); throw new Win32Exception(error); }
            try { return new NamedPipeServerStream(PipeDirection.InOut, true, false, handle); }
            catch { handle.Dispose(); throw; }
        }
        finally { pin.Free(); }
    }

    static void Wait(IAsyncResult result)
    {
        using (var handle = result.AsyncWaitHandle)
            if (!handle.WaitOne(10000)) throw new System.TimeoutException("IPC operation");
    }

    static byte Receive(PipeStream pipe)
    {
        var buffer = new byte[1];
        var pending = pipe.BeginRead(buffer, 0, 1, null, null);
        Wait(pending);
        Equal(pipe.EndRead(pending), 1, "pipe bytes");
        return buffer[0];
    }

    static void Send(PipeStream pipe, byte value)
    {
        var pending = pipe.BeginWrite(new[] { value }, 0, 1, null, null);
        Wait(pending);
        pipe.EndWrite(pending);
    }

    void CheckPipe(NamedPipeServerStream server)
    {
        if (role == "original")
        {
            string reverse = @"\\.\pipe\" + PipeName(id, "pdf");
            int error = OpenStatus(reverse, 0x100083, 3, 0);
            Log("reverse pipe win32=" + error);
            Equal(error, 5, "reverse pipe");
            var pending = server.BeginWaitForConnection(null, null);
            Wait(pending);
            server.EndWaitForConnection(pending);
            for (int i = 0; i < 2; i++)
            {
                byte request = Receive(server);
                string actualSid = null;
                server.RunAsClient(delegate { using (var client = WindowsIdentity.GetCurrent(true)) actualSid = client.User.Value; });
                Log("pipe client SID=" + actualSid + " request=" + request);
                Equal(actualSid, Sid(Pdf), "client token");
                Send(server, request == 1 ? (byte)1 : (byte)0);
            }
        }
        else
        {
            using (var client = new NamedPipeClientStream(".", PipeName(id, "original"),
                (PipeAccessRights)0x100083, PipeOptions.Asynchronous, TokenImpersonationLevel.Impersonation, HandleInheritability.None))
            {
                client.Connect(10000);
                Send(client, 1);
                Equal(Receive(client), (byte)1, "authorized request");
                Send(client, 2);
                Equal(Receive(client), (byte)0, "forbidden request");
                Log("pipe authorized=1 forbidden=0");
            }
        }
    }

    protected override void OnStart(string[] args)
    {
        worker = new Thread(Run) { IsBackground = true };
        worker.Start();
    }

    protected override void OnStop()
    {
        stop.Set();
        if (!worker.Join(25000)) throw new System.TimeoutException("Probe stop");
    }

    static readonly string[] Extras = { "key.test", "backup.test", "log.test", "temp.test" };

    void Run()
    {
        try
        {
            InspectToken();
            OwnFiles(own);
            using (var database = new Gate01BDatabase(Path.Combine(own, DatabaseFiles[0])))
            using (var pipe = Server())
            {
                try
                {
                Log("run=" + id + " role=" + role);
                foreach (var leaf in Extras)
                {
                    string path = Path.Combine(own, leaf);
                    File.WriteAllText(path, id);
                    Equal(File.ReadAllText(path), id, leaf);
                    Log("own read/write " + leaf);
                }
                Log("persisted rows=" + database.Seed());
                foreach (var file in DatabaseFiles)
                {
                    if (!File.Exists(Path.Combine(own, file))) throw new IOException("SQLite fixture missing: " + file);
                    Log("sqlite file=" + file + " ACL=" + File.GetAccessControl(Path.Combine(own, file))
                        .GetSecurityDescriptorSddlForm(AccessControlSections.Owner | AccessControlSections.Access));
                }
                File.WriteAllText(Path.Combine(own, "ready"), id);
                var wait = System.Diagnostics.Stopwatch.StartNew();
                while (!File.Exists(Path.Combine(own, "go")))
                {
                    if (stop.WaitOne(100)) return;
                    // Allow the operator's 180-second evidence window plus SCM and fixture setup.
                    if (wait.ElapsedMilliseconds > 300000) throw new System.TimeoutException("go");
                }
                foreach (var file in DatabaseFiles)
                    if (!File.Exists(Path.Combine(own, file))) throw new IOException("BLOCKED missing " + file);
                foreach (var file in Extras)
                    foreach (uint access in new[] { Read, Write, Delete })
                        Denied(Path.Combine(other, file), access, 3, 0);
                foreach (uint access in new[] { Write, Delete })
                    Denied(Path.Combine(Root, "bin", "Gate01BProbe.exe"), access, 3, 0);
                Scm(role == "original" ? Pdf : Original, Log);
                Denied(other, 1, 3, 0x02000000);
                Denied(Path.Combine(other, "cross-" + role), Write, 1, 0);
                Denied(Path.Combine(other, "ready"), Read, 3, 0);
                Denied(Path.Combine(other, "ready"), Write, 3, 0);
                Denied(Path.Combine(other, "ready"), Delete, 3, 0);
                int removed = DeleteFile(Path.Combine(other, "ready")) ? 0 : Marshal.GetLastWin32Error();
                Log("cross DeleteFile win32=" + removed);
                Equal(removed, 5, "cross DeleteFile");
                foreach (string file in DatabaseFiles)
                {
                    foreach (uint access in new[] { Read, Write, Delete })
                        Denied(Path.Combine(other, file), access, 3, 0);
                }
                string replacement = Path.Combine(own, "replacement");
                File.WriteAllText(replacement, "synthetic");
                try
                {
                    int code = MoveFileEx(replacement, Path.Combine(other, "meta.db"), 1) ? 0 : Marshal.GetLastWin32Error();
                    Log("DB replacement win32=" + code);
                    Equal(code, 5, "cross-store replacement");
                }
                finally { File.Delete(replacement); }
                CheckPipe(pipe);
                Log("COMPLETE");
                }
                catch (Exception failure) { Log("FAILED " + failure); }
                // Keep both connections alive even on peer failure until SCM stops us.
                if (!stop.WaitOne(360000)) Log("FAILED stop timeout");
            }
        }
        catch (Exception error) { Log("FAILED " + error); }
    }

    static int Main(string[] args)
    {
        if (args.Length > 0 && args[0] == "--argv")
        {
            for (int i = 1; i < args.Length; i++) Console.WriteLine(args[i]);
            return 0;
        }
        Guid standardId;
        if (args.Length == 2 && args[0] == "--standard" && Guid.TryParseExact(args[1], "N", out standardId))
        {
            var evidence = new List<string>();
            string sid;
            using (var identity = WindowsIdentity.GetCurrent())
            {
                Equal(new WindowsPrincipal(identity).IsInRole(WindowsBuiltInRole.Administrator), false, "elevated caller");
                Equal(TokenBlob(identity.Token, 20), "0", "elevation");
                Console.WriteLine("Standard UTC={0:o} SID={1} groups={2}", DateTime.UtcNow,
                    identity.User.Value, TokenBlob(identity.Token, 2));
                sid = identity.User.Value;
            }
            Action<string> report = line => { Console.WriteLine(line); evidence.Add(line); };
            Scm(Original, report);
            Scm(Pdf, report);
            foreach (string server in new[] { "original", "pdf" })
            {
                int error = OpenStatus(@"\\.\pipe\" + PipeName(standardId.ToString("N"), server), 0x100083, 3, 0);
                report("pipe " + server + " win32=" + error);
                Equal(error, 5, server);
            }
            foreach (string name in new[] { @"bin\Gate01BProbe.exe", @"original\ready", @"pdf\ready" })
            {
                foreach (uint access in new[] { Read, Write, Delete })
                {
                    int error = OpenStatus(Path.Combine(Root, name), access, 3, 0);
                    report(String.Format("file {0} mask={1:X} win32={2}", name, access, error));
                    Equal(error, 5, name);
                }
            }
            Console.WriteLine("G01B1|" + standardId.ToString("N") + "|" + sid + "|" +
                DateTime.UtcNow.ToString("o") + "|" + String.Join("|", evidence));
            return 0;
        }
        if (args.Length == 2 && args[0] == "--self-test")
        {
            string dir = Path.Combine(Path.GetFullPath(args[1]), "self-" + Guid.NewGuid().ToString("N"));
            Directory.CreateDirectory(dir);
            try
            {
                OwnFiles(dir);
                string db = Path.Combine(dir, DatabaseFiles[0]);
                for (int i = 1; i <= 2; i++)
                    using (var database = new Gate01BDatabase(db))
                    {
                        Equal(database.Seed(), i, "restart persistence");
                        foreach (string file in DatabaseFiles)
                            Equal(File.Exists(Path.Combine(dir, file)), true, file);
                    }
                Console.WriteLine("Synthetic CRUD and SQLite WAL/reopen controls passed");
            }
            finally
            {
                foreach (string file in DatabaseFiles) File.Delete(Path.Combine(dir, file));
                Directory.Delete(dir);
            }
            return 0;
        }
        Guid runId;
        if (args.Length != 8 || args[0] != "--service" || args[2] != "--role" || args[4] != "--root" ||
            args[5] != Root || args[6] != "--run-id" || !Guid.TryParseExact(args[7], "N", out runId) ||
            !((args[1] == Original && args[3] == "original") || (args[1] == Pdf && args[3] == "pdf")))
            return 2;
        ServiceBase.Run(new Gate01BProbe(args[1], args[3], runId.ToString("N")));
        return 0;
    }
}


