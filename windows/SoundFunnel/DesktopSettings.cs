using System.Security.Cryptography;
using System.Text.Json;
using Microsoft.Win32;

namespace SoundFunnel;

sealed class DesktopSettings
{
    public static string DirectoryPath => Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "SoundFunnel");
    static string FilePath => Path.Combine(DirectoryPath, "settings.json");
    public string Code { get; set; } = Convert.ToHexString(RandomNumberGenerator.GetBytes(4));
    public bool AutoStart { get; set; } = true;
    public bool AutoUpdateCheck { get; set; } = true;
    public static DesktopSettings Load()
    {
        try { return JsonSerializer.Deserialize<DesktopSettings>(File.ReadAllText(FilePath)) ?? new(); }
        catch (Exception ex) when (ex is IOException or JsonException) { return new(); }
    }
    public void Save()
    {
        Directory.CreateDirectory(DirectoryPath);
        File.WriteAllText(FilePath + ".tmp", JsonSerializer.Serialize(this));
        File.Move(FilePath + ".tmp", FilePath, true);
    }
    public static void SetAutoStart(bool enabled)
    {
        using var key = Registry.CurrentUser.CreateSubKey(@"Software\Microsoft\Windows\CurrentVersion\Run");
        if (enabled) key.SetValue("SoundFunnel", $"\"{InstalledLocation.Executable}\" --background");
        else key.DeleteValue("SoundFunnel", false);
    }
}
