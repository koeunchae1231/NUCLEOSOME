using System;
using System.ComponentModel;
using System.IO;
using System.Runtime.InteropServices;
using System.Security.AccessControl;
using System.Security.Principal;
using System.Collections.Generic;
using System.Text;
using Microsoft.Win32.SafeHandles;

public static class Gate01BPaths
{
    [StructLayout(LayoutKind.Sequential)]
    struct Attributes { public int Size; public IntPtr Descriptor; public int Inherit; }

    [StructLayout(LayoutKind.Sequential)]
    struct FileInfo
    {
        public uint Flags, CreationLow, CreationHigh, AccessLow, AccessHigh, WriteLow, WriteHigh;
        public uint Volume, SizeHigh, SizeLow, Links, IdHigh, IdLow;
    }

    [DllImport("kernel32.dll", CharSet = CharSet.Unicode, SetLastError = true)]
    static extern bool CreateDirectory(string path, ref Attributes security);

    [DllImport("kernel32.dll", CharSet = CharSet.Unicode, SetLastError = true)]
    static extern SafeFileHandle CreateFile(string path, uint access, uint share, IntPtr security,
        uint disposition, uint flags, IntPtr template);

    [DllImport("kernel32.dll", SetLastError = true)]
    static extern bool GetFileInformationByHandle(SafeFileHandle handle, out FileInfo info);

    [DllImport("kernel32.dll", SetLastError = true)]
    static extern bool SetFileInformationByHandle(SafeFileHandle handle, int type, ref byte disposition, uint size);

    [DllImport("advapi32.dll")]
    static extern uint GetSecurityInfo(SafeFileHandle handle, uint objectType, uint flags,
        out IntPtr owner, IntPtr group, IntPtr dacl, IntPtr sacl, out IntPtr descriptor);

    [DllImport("kernel32.dll")]
    static extern IntPtr LocalFree(IntPtr memory);

    public static string ReadEvidence(string directory, string runId, string expectedOwner)
    {
        Guid id;
        if (!Guid.TryParseExact(runId, "N", out id)) throw new ArgumentException("Invalid evidence run ID");
        string full = Path.GetFullPath(directory);
        string volume = Path.GetPathRoot(full);
        if (volume.Length != 3 || volume[1] != ':' || new DriveInfo(volume).DriveType != DriveType.Fixed ||
            !String.Equals(new DriveInfo(volume).DriveFormat, "NTFS", StringComparison.OrdinalIgnoreCase))
            throw new IOException("Evidence requires a local fixed NTFS volume");

        var pins = new List<SafeFileHandle>();
        string current = volume;
        try
        {
            pins.Add(Pin(current, false));
            foreach (string segment in full.Substring(volume.Length).Split(new[] { '\\' }, StringSplitOptions.RemoveEmptyEntries))
            {
                current = Path.Combine(current, segment);
                var pin = Pin(current, false);
                pins.Add(pin);
                if ((Inspect(pin).Flags & 16) == 0) throw new IOException("Evidence ancestor is not a directory");
            }

            string path = Path.Combine(full, "standard-" + id.ToString("N") + ".txt");
            using (var handle = CreateFile(path, 0x80000000, 1, IntPtr.Zero, 3, 0x00200000, IntPtr.Zero))
            {
                if (handle.IsInvalid) throw new Win32Exception();
                var info = Inspect(handle);
                if ((info.Flags & 16) != 0 || info.SizeHigh != 0 || info.SizeLow == 0 || info.SizeLow > 4096)
                    throw new IOException("Invalid evidence file type or size");
                IntPtr owner, descriptor;
                uint status = GetSecurityInfo(handle, 1, 1, out owner, IntPtr.Zero, IntPtr.Zero, IntPtr.Zero, out descriptor);
                if (status != 0) throw new Win32Exception((int)status);
                try
                {
                    if (owner == IntPtr.Zero || new SecurityIdentifier(owner).Value != expectedOwner)
                        throw new IOException("Evidence file owner does not match the standard user");
                }
                finally { LocalFree(descriptor); }
                using (var stream = new FileStream(handle, FileAccess.Read))
                {
                    var bytes = new byte[info.SizeLow];
                    int offset = 0;
                    while (offset < bytes.Length)
                    {
                        int read = stream.Read(bytes, offset, bytes.Length - offset);
                        if (read == 0) throw new IOException("Incomplete evidence file");
                        offset += read;
                    }
                    if (stream.ReadByte() != -1) throw new IOException("Evidence size changed");
                    foreach (byte b in bytes)
                        if (b < 32 || b > 126) throw new IOException("Evidence must be one printable ASCII line");
                    return Encoding.ASCII.GetString(bytes);
                }
            }
        }
        finally
        {
            for (int index = pins.Count - 1; index >= 0; index--) pins[index].Dispose();
        }
    }

    static FileInfo Inspect(SafeFileHandle handle)
    {
        FileInfo info;
        if (!GetFileInformationByHandle(handle, out info)) throw new Win32Exception();
        if ((info.Flags & 0x400) != 0 || ((info.Flags & 16) == 0 && info.Links != 1))
            throw new IOException("Reparse point or hardlinked file");
        return info;
    }

    public static SafeFileHandle Pin(string path, bool delete)
    {
        SafeFileHandle handle = CreateFile(path, delete ? 0x10080u : 0x80u, 3, IntPtr.Zero,
            3, 0x02200000, IntPtr.Zero);
        if (handle.IsInvalid)
        {
            var error = new Win32Exception();
            handle.Dispose();
            throw error;
        }
        try { Inspect(handle); return handle; }
        catch { handle.Dispose(); throw; }
    }

    public static string Id(SafeFileHandle handle)
    {
        var info = Inspect(handle);
        return String.Format("{0:X8}:{1:X8}{2:X8}", info.Volume, info.IdHigh, info.IdLow);
    }

    public static void Make(string path, string sddl)
    {
        var sd = new RawSecurityDescriptor(sddl);
        var bytes = new byte[sd.BinaryLength];
        sd.GetBinaryForm(bytes, 0);
        var pinned = GCHandle.Alloc(bytes, GCHandleType.Pinned);
        try
        {
            var attributes = new Attributes { Size = Marshal.SizeOf(typeof(Attributes)), Descriptor = pinned.AddrOfPinnedObject() };
            if (!CreateDirectory(path, ref attributes)) throw new Win32Exception();
        }
        finally { pinned.Free(); }
    }

    public static void Prune(string path, SafeFileHandle handle, int depth)
    {
        FileInfo info = Inspect(handle);
        if (depth > 4) throw new IOException("Unexpected depth");
        if ((info.Flags & 16) != 0)
        {
            string control = null;
            foreach (string item in Directory.EnumerateFileSystemEntries(path))
            {
                if (depth == 0 && String.Equals(Path.GetFileName(item), "control", StringComparison.OrdinalIgnoreCase))
                {
                    control = item;
                    continue;
                }
                using (var child = Pin(item, true)) Prune(item, child, depth + 1);
            }
            if (control != null)
                using (var child = Pin(control, true)) Prune(control, child, depth + 1);
        }
        byte delete = 1;
        if (!SetFileInformationByHandle(handle, 4, ref delete, 1)) throw new Win32Exception();
    }
}
