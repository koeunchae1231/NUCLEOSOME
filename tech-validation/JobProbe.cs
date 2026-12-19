using System;
using System.ComponentModel;
using System.Diagnostics;
using System.IO;
using System.Reflection;
using System.Runtime.InteropServices;
using System.Threading;

class JobProbe
{
    [DllImport("kernel32.dll", SetLastError = true)]
    static extern IntPtr CreateJobObject(IntPtr attributes, string name);
    [DllImport("kernel32.dll", SetLastError = true)]
    static extern bool AssignProcessToJobObject(IntPtr job, IntPtr process);
    [DllImport("kernel32.dll", SetLastError = true)]
    static extern bool TerminateJobObject(IntPtr job, uint exitCode);
    [DllImport("kernel32.dll", SetLastError = true)]
    static extern bool CloseHandle(IntPtr handle);

    static Process Start(string mode)
    {
        return Process.Start(new ProcessStartInfo(Assembly.GetExecutingAssembly().Location, mode)
        {
            UseShellExecute = false,
            RedirectStandardInput = true,
            RedirectStandardOutput = true,
            CreateNoWindow = true
        });
    }

    static void Check(bool success)
    {
        if (!success) throw new Win32Exception(Marshal.GetLastWin32Error());
    }

    static void Main(string[] args)
    {
        if (args.Length != 0 && args[0] == "grandchild")
        {
            Thread.Sleep(10000);
            return;
        }
        if (args.Length != 0 && args[0] == "child")
        {
            if (Console.ReadLine() != "spawn") return;
            using (var grandchild = Start("grandchild"))
            {
                Console.WriteLine(grandchild.Id);
                Console.Out.Flush();
                grandchild.WaitForExit(10000);
            }
            return;
        }

        IntPtr job = CreateJobObject(IntPtr.Zero, null);
        Check(job != IntPtr.Zero);
        try
        {
            using (var child = Start("child"))
            {
                Check(AssignProcessToJobObject(job, child.Handle));
                child.StandardInput.WriteLine("spawn");
                var response = child.StandardOutput.ReadLineAsync();
                if (!response.Wait(4000)) throw new TimeoutException("Child did not start grandchild");
                using (var grandchild = Process.GetProcessById(int.Parse(response.Result)))
                {
                    var grandchildHandle = grandchild.Handle;
                    if (child.HasExited || grandchild.HasExited) throw new Exception("Invalid precondition");
                    Check(TerminateJobObject(job, 77));
                    if (!child.WaitForExit(4000) || !grandchild.WaitForExit(4000) ||
                        child.ExitCode != 77 || grandchild.ExitCode != 77)
                        throw new Exception("Job termination was not observed for both processes");
                    Console.WriteLine("TerminateJobObject stopped child and grandchild, exit code 77 OK");
                }
            }
        }
        finally
        {
            TerminateJobObject(job, 78);
            CloseHandle(job);
        }
    }
}
