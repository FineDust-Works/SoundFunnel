using System.Buffers.Binary;
using System.Security.Cryptography;
using System.Text.Json;

namespace SoundFunnel;

// Files are read once per request; clients validate the APK's installed signing identity.
static class UpdatePackage
{
    public static async Task Send(Stream stream, string directory, bool download, CancellationToken cancellation)
    {
        byte[] apk = await File.ReadAllBytesAsync(Path.Combine(directory, "SoundFunnel-android.apk"), cancellation);
        if (apk.Length is <= 0 or > 50 * 1024 * 1024) throw new IOException("Invalid APK size");
        byte[] metadata = await File.ReadAllBytesAsync(Path.Combine(directory, "app-update.json"), cancellation);
        if (metadata.Length > 8192) throw new IOException("Invalid metadata size");
        using var document = JsonDocument.Parse(metadata);
        var root = document.RootElement;
        if (root.GetProperty("size").GetInt64() != apk.Length
            || root.GetProperty("sha256").GetString() != Convert.ToHexStringLower(SHA256.HashData(apk)))
            throw new IOException("Update package and metadata do not match");
        byte[] body = download ? apk : metadata;
        await stream.WriteAsync(System.Text.Encoding.ASCII.GetBytes(download ? "SFD1" : "SFU1"), cancellation);
        byte[] size = new byte[4]; BinaryPrimitives.WriteInt32BigEndian(size, body.Length);
        await stream.WriteAsync(size, cancellation); await stream.WriteAsync(body, cancellation);
    }
}
