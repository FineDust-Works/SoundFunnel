using System.Text.Json;
using NAudio.CoreAudioApi;

namespace SoundFunnel;

// Persist original states before muting, so the next launch can recover after a crash/power loss.
sealed class SpeakerMuteLease : IDisposable
{
    readonly string journal;
    readonly Dictionary<string, bool> originals = [];
    readonly object gate = new();
    bool disposed;
    public SpeakerMuteLease(string? journalPath = null)
    {
        journal = journalPath ?? Path.Combine(DesktopSettings.DirectoryPath, "speaker-restore.json");
        if (File.Exists(journal)) {
            var previous = JsonSerializer.Deserialize<Dictionary<string, bool>>(File.ReadAllText(journal));
            if (previous != null) foreach (var pair in previous) originals.Add(pair.Key, pair.Value);
            Restore();
        }
    }
    public void Update(bool playing)
    {
        lock (gate)
        {
            if (disposed) return;
            if (!playing) { Restore(); return; }
            using var enumerator = new MMDeviceEnumerator();
            foreach (var device in enumerator.EnumerateAudioEndPoints(DataFlow.Render, DeviceState.Active))
            using (device)
            {
                if (!originals.ContainsKey(device.ID)) {
                    originals.Add(device.ID, device.AudioEndpointVolume.Mute); Save();
                }
                device.AudioEndpointVolume.Mute = true;
            }
        }
    }
    void Save()
    {
        Directory.CreateDirectory(Path.GetDirectoryName(journal)!);
        File.WriteAllText(journal + ".tmp", JsonSerializer.Serialize(originals));
        File.Move(journal + ".tmp", journal, true);
    }
    void Restore()
    {
        using var enumerator = new MMDeviceEnumerator();
        foreach (var pair in originals.ToArray())
        {
            try { using var device = enumerator.GetDevice(pair.Key); device.AudioEndpointVolume.Mute = pair.Value; originals.Remove(pair.Key); }
            catch (System.Runtime.InteropServices.COMException) { /* Retry when a disconnected device returns. */ }
        }
        if (originals.Count == 0) { if (File.Exists(journal)) File.Delete(journal); }
        else Save();
    }
    public void Dispose() { lock (gate) { if (disposed) return; Restore(); disposed = true; } }
}
