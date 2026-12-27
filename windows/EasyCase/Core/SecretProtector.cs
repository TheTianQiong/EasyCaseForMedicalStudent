using System.Runtime.InteropServices;
using System.Text;

namespace EasyCase.Core;

/// <summary>
/// DPAPI (current user) wrapper for the AI API key. Uses crypt32 directly so the unpackaged
/// client needs no extra NuGet dependency. Ciphertext is bound to the current Windows user.
/// </summary>
public static class SecretProtector
{
    [StructLayout(LayoutKind.Sequential)]
    private struct DataBlob
    {
        public int Size;
        public IntPtr Data;
    }

    private const int CryptProtectUiForbidden = 0x1;

    [DllImport("crypt32.dll", SetLastError = true, CharSet = CharSet.Unicode)]
    [return: MarshalAs(UnmanagedType.Bool)]
    private static extern bool CryptProtectData(
        ref DataBlob dataIn, string? description, IntPtr optionalEntropy, IntPtr reserved,
        IntPtr prompt, int flags, ref DataBlob dataOut);

    [DllImport("crypt32.dll", SetLastError = true, CharSet = CharSet.Unicode)]
    [return: MarshalAs(UnmanagedType.Bool)]
    private static extern bool CryptUnprotectData(
        ref DataBlob dataIn, IntPtr description, IntPtr optionalEntropy, IntPtr reserved,
        IntPtr prompt, int flags, ref DataBlob dataOut);

    [DllImport("kernel32.dll")]
    private static extern IntPtr LocalFree(IntPtr handle);

    public static byte[]? Protect(byte[] plain)
    {
        var input = new DataBlob { Size = plain.Length, Data = Marshal.AllocHGlobal(plain.Length) };
        var output = new DataBlob();
        try
        {
            Marshal.Copy(plain, 0, input.Data, plain.Length);
            if (!CryptProtectData(ref input, "EasyCase", IntPtr.Zero, IntPtr.Zero, IntPtr.Zero, CryptProtectUiForbidden, ref output))
                return null;
            var result = new byte[output.Size];
            Marshal.Copy(output.Data, result, 0, output.Size);
            return result;
        }
        finally
        {
            if (input.Data != IntPtr.Zero) Marshal.FreeHGlobal(input.Data);
            if (output.Data != IntPtr.Zero) LocalFree(output.Data);
        }
    }

    public static byte[]? Unprotect(byte[] protectedBytes)
    {
        var input = new DataBlob { Size = protectedBytes.Length, Data = Marshal.AllocHGlobal(protectedBytes.Length) };
        var output = new DataBlob();
        try
        {
            Marshal.Copy(protectedBytes, 0, input.Data, protectedBytes.Length);
            if (!CryptUnprotectData(ref input, IntPtr.Zero, IntPtr.Zero, IntPtr.Zero, IntPtr.Zero, CryptProtectUiForbidden, ref output))
                return null;
            var result = new byte[output.Size];
            Marshal.Copy(output.Data, result, 0, output.Size);
            return result;
        }
        finally
        {
            if (input.Data != IntPtr.Zero) Marshal.FreeHGlobal(input.Data);
            if (output.Data != IntPtr.Zero) LocalFree(output.Data);
        }
    }

    public static string ProtectString(string value)
    {
        if (string.IsNullOrEmpty(value)) return "";
        var protectedBytes = Protect(Encoding.UTF8.GetBytes(value));
        return protectedBytes is null ? "" : Convert.ToBase64String(protectedBytes);
    }

    public static string UnprotectString(string value)
    {
        if (string.IsNullOrWhiteSpace(value)) return "";
        try
        {
            var plain = Unprotect(Convert.FromBase64String(value.Trim()));
            return plain is null ? "" : Encoding.UTF8.GetString(plain);
        }
        catch
        {
            return "";
        }
    }
}
