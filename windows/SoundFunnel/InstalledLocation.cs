using System.Diagnostics;
using Microsoft.Win32;

namespace SoundFunnel;

static class InstalledLocation
{
    public static string Executable {
        get {
            using var key = Registry.CurrentUser.OpenSubKey(@"Software\SoundFunnel");
            return key?.GetValue("ExecutablePath") as string ?? Environment.ProcessPath!;
        }
    }
    // Staged builds must never open listeners or replace the installed startup path.
    public static bool Redirect(string[] args)
    {
        string installed = Executable;
        if (string.Equals(Path.GetFullPath(installed), Path.GetFullPath(Environment.ProcessPath!), StringComparison.OrdinalIgnoreCase)) return false;
        if (!File.Exists(installed)) {
            MessageBox.Show("고정된 송신기 파일을 찾을 수 없습니다. tools/deploy-windows.ps1로 다시 배포하세요.", "SoundFunnel");
            return true;
        }
        var start = new ProcessStartInfo(installed) { UseShellExecute = false, CreateNoWindow = true };
        foreach (string arg in args) start.ArgumentList.Add(arg);
        Process.Start(start);
        return true;
    }
}
