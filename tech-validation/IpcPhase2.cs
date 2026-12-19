using System;
using System.Collections.Generic;
using System.Diagnostics;
using System.IO;
using System.IO.Pipes;
using System.Reflection;
using System.Security.AccessControl;
using System.Security.Principal;
using System.Text;

class IpcPhase2
{
    static void Demand(bool condition, string message)
    {
        if (!condition) throw new InvalidOperationException(message);
        Console.WriteLine(message + " OK");
    }

    static void Serve(string name)
    {
        using (var identity = WindowsIdentity.GetCurrent())
        {
            var sid = identity.User;
            var acl = new PipeSecurity();
            acl.SetAccessRuleProtection(true, false);
            acl.AddAccessRule(new PipeAccessRule(sid,
                PipeAccessRights.ReadWrite | PipeAccessRights.CreateNewInstance, AccessControlType.Allow));
            using (var pipe = new NamedPipeServerStream(name, PipeDirection.InOut, 1, PipeTransmissionMode.Byte, PipeOptions.None, 0, 0, acl))
            using (var input = new StreamReader(pipe))
            using (var output = new StreamWriter(pipe))
            {
                pipe.WaitForConnection();
                output.AutoFlush = true;
                var seen = new HashSet<string>();
                bool permitted = true, verifierAvailable = true;
                string message;
                while ((message = input.ReadLine()) != null)
                {
                    var account = new NTAccount(pipe.GetImpersonationUserName());
                    var peer = (SecurityIdentifier)account.Translate(typeof(SecurityIdentifier));
                    if (!peer.Equals(sid)) throw new UnauthorizedAccessException();
                    // Synthetic fixture controls simulate an independent policy source.
                    if (message == "fixture-revoke") { permitted = false; output.WriteLine("fixture-ready"); continue; }
                    if (message == "fixture-unavailable") { verifierAvailable = false; output.WriteLine("fixture-ready"); continue; }
                    if (!verifierAvailable) output.WriteLine("fail-closed");
                    else if (!permitted) output.WriteLine("denied");
                    else if (!seen.Add(message)) output.WriteLine("duplicate");
                    else output.WriteLine("allowed");
                }
            }
        }
    }

    static string Read(StreamReader stream)
    {
        var pending = stream.ReadLineAsync();
        if (!pending.Wait(4000)) throw new TimeoutException("Pipe reply timeout");
        return pending.Result;
    }

    static void Main(string[] args)
    {
        try { Run(args); }
        catch (Exception error)
        {
            Console.Error.WriteLine("{0}: {1} 0x{2:X8}", error.GetType().Name, error.Message, error.HResult);
            Environment.ExitCode = 1;
        }
    }

    static void Run(string[] args)
    {
        if (args.Length == 1) { Serve(args[0]); return; }
        string name = "nuctech-phase2-" + Guid.NewGuid().ToString("N");
        using (var child = Process.Start(new ProcessStartInfo(Assembly.GetExecutingAssembly().Location, name)
               { UseShellExecute = false, CreateNoWindow = true }))
        {
            try
            {
                using (var pipe = new NamedPipeClientStream(".", name, PipeDirection.InOut, PipeOptions.None, TokenImpersonationLevel.Identification))
                using (var input = new StreamReader(pipe))
                {
                    pipe.Connect(4000);
                    using (var output = new StreamWriter(pipe, new UTF8Encoding(false), 1024, true))
                    {
                        output.AutoFlush = true;
                        output.WriteLine("request-a");
                        Demand(Read(input) == "allowed", "separate process derives expected caller SID and allows valid fixture request");
                        output.WriteLine("request-a");
                        Demand(Read(input) == "duplicate", "duplicate request ID rejected within connection");
                        output.WriteLine("fixture-revoke");
                        if (Read(input) != "fixture-ready") throw new InvalidOperationException("Fixture revocation failed");
                        output.WriteLine("request-b");
                        Demand(Read(input) == "denied", "new request rejected after simulated revocation");
                        output.WriteLine("fixture-unavailable");
                        if (Read(input) != "fixture-ready") throw new InvalidOperationException("Fixture outage failed");
                        output.WriteLine("request-c");
                        Demand(Read(input) == "fail-closed", "request withheld with simulated verifier outage");
                    }
                    child.Kill();
                    if (!child.WaitForExit(4000)) throw new TimeoutException("Server termination timeout");
                    Demand(Read(input) == null, "client observes pipe EOF after server process kill");
                }
            }
            finally
            {
                if (!child.HasExited) { child.Kill(); child.WaitForExit(4000); }
            }
        }
    }
}
