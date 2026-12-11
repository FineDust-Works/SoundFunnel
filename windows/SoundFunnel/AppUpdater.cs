using System.Diagnostics;
using System.Security.Cryptography;
using System.Text.Json;
using System.Text.RegularExpressions;
using Microsoft.Win32;

namespace SoundFunnel;

/// <summary>The Windows half of a GitHub release's windows-update.json.</summary>
sealed record WindowsRelease(Version Version, string File, long Size, string Sha256)
{
    public static WindowsRelease Parse(string json)
    {
        using var document = JsonDocument.Parse(json);
        var root = document.RootElement;
        var version = Version.Parse(root.GetProperty("version").GetString()!);
        string file = root.GetProperty("file").GetString()!;
        long size = root.GetProperty("size").GetInt64();
        string sha256 = root.GetProperty("sha256").GetString()!;
        if (version.Revision != -1 || version.Build < 0
            || file != $"SoundFunnel-Setup-{version}-windows-x64.exe"
            || size is <= 0 or > 300L * 1024 * 1024 || !Regex.IsMatch(sha256, "^[0-9a-f]{64}$"))
            throw new FormatException("Invalid Windows update metadata");
        return new(version, file, size, sha256);
    }
    public string DownloadUrl => $"{AppUpdater.Releases}/download/v{Version}/{File}";
}

static class AppUpdater
{
    public const string Releases = "https://github.com/FineDust-Works/SoundFunnel/releases";
    const string UninstallKey = @"Software\Microsoft\Windows\CurrentVersion\Uninstall\{4CB926E9-AAD3-461B-929C-F71E968C3DF9}_is1";
    static readonly HttpClient http = CreateClient();
    static HttpClient CreateClient()
    {
        var client = new HttpClient { Timeout = TimeSpan.FromMinutes(10) };
        client.DefaultRequestHeaders.UserAgent.ParseAdd("SoundFunnel-Windows");
        return client;
    }

    public static Version Current
    {
        get { var v = typeof(AppUpdater).Assembly.GetName().Version!; return new(v.Major, v.Minor, Math.Max(0, v.Build)); }
    }

    /// <summary>Only a copy placed by the setup program can update itself by running a newer setup.</summary>
    public static bool IsInstalled
    {
        get {
            try {
                using var key = Registry.CurrentUser.OpenSubKey(UninstallKey);
                if (key?.GetValue("InstallLocation") is not string location || location.Length == 0) return false;
                return string.Equals(Path.GetFullPath(location).TrimEnd('\\'), Path.GetFullPath(AppContext.BaseDirectory).TrimEnd('\\'),
                    StringComparison.OrdinalIgnoreCase);
            } catch (Exception ex) when (ex is IOException or UnauthorizedAccessException or System.Security.SecurityException or ArgumentException) {
                return false;
            }
        }
    }

    /// <summary>Returns the latest release when it is newer than this build, otherwise null.</summary>
    public static async Task<WindowsRelease?> Check(CancellationToken cancellation)
    {
        using var response = await http.GetAsync($"{Releases}/latest/download/windows-update.json",
            HttpCompletionOption.ResponseHeadersRead, cancellation);
        response.EnsureSuccessStatusCode();
        if (response.Content.Headers.ContentLength > 8192) throw new IOException("Update metadata too large");
        string json = await response.Content.ReadAsStringAsync(cancellation);
        if (json.Length > 8192) throw new IOException("Update metadata too large");
        var release = WindowsRelease.Parse(json);
        return release.Version > Current ? release : null;
    }

    /// <summary>Downloads the setup program and accepts it only if size and SHA-256 match the metadata.</summary>
    public static async Task<string> Download(WindowsRelease release, IProgress<int> progress, CancellationToken cancellation)
    {
        string directory = Path.Combine(Path.GetTempPath(), "SoundFunnel-update");
        Directory.CreateDirectory(directory);
        string target = Path.Combine(directory, release.File), part = target + ".part";
        try {
            using (var response = await http.GetAsync(release.DownloadUrl, HttpCompletionOption.ResponseHeadersRead, cancellation)) {
                response.EnsureSuccessStatusCode();
                if (response.Content.Headers.ContentLength is long length && length != release.Size) throw new IOException("Unexpected setup size");
                await using var input = await response.Content.ReadAsStreamAsync(cancellation);
                await using var output = new FileStream(part, FileMode.Create, FileAccess.Write, FileShare.None);
                using var hash = IncrementalHash.CreateHash(HashAlgorithmName.SHA256);
                byte[] buffer = new byte[81920]; long total = 0; int lastPercent = -1;
                while (true) {
                    int n = await input.ReadAsync(buffer, cancellation);
                    if (n == 0) break;
                    total += n;
                    if (total > release.Size) throw new IOException("Setup larger than expected");
                    hash.AppendData(buffer, 0, n); await output.WriteAsync(buffer.AsMemory(0, n), cancellation);
                    int percent = (int)(total * 100 / release.Size);
                    if (percent != lastPercent) { lastPercent = percent; progress.Report(percent); }
                }
                if (total != release.Size || Convert.ToHexStringLower(hash.GetHashAndReset()) != release.Sha256)
                    throw new IOException("Setup failed verification");
            }
            File.Move(part, target, true);
            return target;
        } catch { try { File.Delete(part); } catch (IOException) { } throw; }
    }

    /// <summary>Silent setup closes nothing of ours (we exit first) and relaunches the sender when done.</summary>
    public static void LaunchInstaller(string setup) =>
        Process.Start(new ProcessStartInfo(setup, "/SILENT /SUPPRESSMSGBOXES /NORESTART /RESTARTSENDER=1") { UseShellExecute = true });

    public static void OpenReleasePage() =>
        Process.Start(new ProcessStartInfo(Releases + "/latest") { UseShellExecute = true });
}
