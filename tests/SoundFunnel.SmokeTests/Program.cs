using System.Net.Sockets;
using System.Text;
using NAudio.CoreAudioApi;
using SoundFunnel;

if (args.Length == 2 && args[0] == "--qr-fixture") {
    using var qr = PairingQr.Image("192.168.1.20", "A1B2C3D4");
    qr.Save(args[1], System.Drawing.Imaging.ImageFormat.Png);
    Console.WriteLine("Generated PC pairing QR fixture"); return;
}

string sha = new string('a', 64);
var update = WindowsRelease.Parse($$"""{"version":"9.8.7","file":"SoundFunnel-Setup-9.8.7-windows-x64.exe","size":123,"sha256":"{{sha}}"}""");
if (update.DownloadUrl != "https://github.com/FineDust-Works/SoundFunnel/releases/download/v9.8.7/SoundFunnel-Setup-9.8.7-windows-x64.exe")
    throw new Exception("Update URL");
foreach (string bad in new[] {
    $$"""{"version":"9.8.7","file":"evil.exe","size":123,"sha256":"{{sha}}"}""",
    $$"""{"version":"9.8.7","file":"SoundFunnel-Setup-9.8.7-windows-x64.exe","size":0,"sha256":"{{sha}}"}""",
    """{"version":"9.8.7","file":"SoundFunnel-Setup-9.8.7-windows-x64.exe","size":123,"sha256":"XYZ"}""" })
    try { WindowsRelease.Parse(bad); throw new Exception("Accepted bad update metadata: " + bad); } catch (FormatException) { }
if (!(update.Version > AppUpdater.Current) || AppUpdater.Current.Revision != -1) throw new Exception("Version comparison");
Console.WriteLine($"PASS: update metadata validation (current v{AppUpdater.Current})");

var queue = AudioServer.CreateAudioQueue();
for (int i = 0; i < 40; i++) queue.Writer.TryWrite(new AudioServer.AudioPacket([(byte)i], i));
for (int i = 24; i < 40; i++)
    if (!queue.Reader.TryRead(out var packet) || packet.Bytes[0] != i) throw new Exception("Live queue retained stale audio");
if (queue.Reader.TryRead(out _)) throw new Exception("Live queue exceeded budget");
Console.WriteLine("PASS: congested sender queue keeps only latest sixteen packets");

using var timeout = new CancellationTokenSource(TimeSpan.FromSeconds(15));
using var devices = new MMDeviceEnumerator();
using var output = devices.GetDefaultAudioEndpoint(DataFlow.Render, Role.Multimedia);
using var muteLease = new SpeakerMuteLease(Path.Combine(Path.GetTempPath(), "SoundFunnel-mute-test-" + Guid.NewGuid().ToString("N") + ".json"));
using var server = new AudioServer(muteLease: muteLease);
bool originalMute = output.AudioEndpointVolume.Mute;
server.Start();
using (var discovery = new UdpClient()) {
    byte[] query = new byte[20]; Encoding.ASCII.GetBytes("SFX1").CopyTo(query, 0);
    byte[] expected = Convert.FromHexString("0a075debc186f139312d9e27fabc95043b82206a431d174ab92bb917f8e9e827");
    if (!DiscoveryServer.Reply(query, "A1B2C3D4")!.AsSpan(20).SequenceEqual(expected)) throw new Exception("Discovery HMAC vector");
    if (DiscoveryServer.Reply(new byte[20], server.Code) != null || DiscoveryServer.Reply(new byte[21], server.Code) != null)
        throw new Exception("Malformed discovery accepted");
    await discovery.SendAsync(query, new System.Net.IPEndPoint(System.Net.IPAddress.Loopback, 45782), timeout.Token);
    var response = await discovery.ReceiveAsync(timeout.Token);
    if (!response.Buffer.SequenceEqual(DiscoveryServer.Reply(query, server.Code)!)) throw new Exception("Discovery identity mismatch");
    Console.WriteLine("PASS: UDP discovery, pairing identity proof, malformed request rejection");
}
foreach (string command in new[] { "SF01", "SF02", "SFU1", "SFD1" })
{
    using var invalid = new TcpClient();
    await invalid.ConnectAsync("127.0.0.1", 45781, timeout.Token);
    await invalid.GetStream().WriteAsync(Encoding.ASCII.GetBytes(command + "XXXXXXXX\n"), timeout.Token);
    var bytes = new byte[4];
    if (await invalid.GetStream().ReadAsync(bytes, timeout.Token) != 0) throw new Exception("Invalid code accepted");
    Console.WriteLine("PASS: invalid code rejected for " + command);
}
using (var valid = new TcpClient())
{
    await valid.ConnectAsync("127.0.0.1", 45781, timeout.Token);
    var stream = valid.GetStream();
    await stream.WriteAsync(Encoding.ASCII.GetBytes("SF01" + server.Code + "\n"), timeout.Token);
    var reply = new byte[4]; await stream.ReadExactlyAsync(reply, timeout.Token);
    if (Encoding.ASCII.GetString(reply) != "SF01") throw new Exception("Handshake failed");
    Console.WriteLine("PASS: valid code accepted");
    for (int i = 0; i < 3; i++) {
        byte[] header = new byte[2]; await stream.ReadExactlyAsync(header, timeout.Token);
        int count = (header[0] << 8) | header[1];
        if (count > 960 || count % 4 != 0) throw new Exception("Malformed low-latency PCM frame");
        await stream.ReadExactlyAsync(new byte[count], timeout.Token);
    }
    Console.WriteLine("PASS: bounded aligned PCM/heartbeat frames");
}
using (var phone = new TcpClient())
{
    await phone.ConnectAsync("127.0.0.1", 45781, timeout.Token);
    var stream = phone.GetStream();
    await stream.WriteAsync(Encoding.ASCII.GetBytes("SF02" + server.Code + "\n"), timeout.Token);
    byte[] magic = new byte[4]; await stream.ReadExactlyAsync(magic, timeout.Token);
    if (Encoding.ASCII.GetString(magic) != "SF02") throw new Exception("Playback protocol handshake");
    var drain = Task.Run(async () => { try { byte[] bytes = new byte[8192]; while (await stream.ReadAsync(bytes, timeout.Token) > 0) { } } catch (Exception) { } });
    if (output.AudioEndpointVolume.Mute != originalMute) throw new Exception("Muted before playback readiness");
    await stream.WriteAsync(new byte[]{1}, timeout.Token); await Task.Delay(150);
    if (!output.AudioEndpointVolume.Mute || server.PlayingCount != 1) throw new Exception("Playback did not mute speakers");
    using (var processCapture = new ProcessLoopback(includeCurrentProcess: true))
    using (var render = new NAudio.Wave.WasapiOut(output, AudioClientShareMode.Shared, false, 30))
    {
        int peak = 0;
        processCapture.Data += bytes => { for (int i = 0; i + 1 < bytes.Length; i += 2) {
            int value = Math.Abs((int)BitConverter.ToInt16(bytes, i)); if (value > peak) Interlocked.Exchange(ref peak, value);
        } };
        processCapture.Start();
        var tone = new NAudio.Wave.SampleProviders.SignalGenerator(48000, 2) { Gain = 0.02, Frequency = 440 };
        render.Init(new NAudio.Wave.SampleProviders.SampleToWaveProvider(tone)); render.Play();
        await Task.Delay(500); render.Stop();
        if (peak < 100) throw new Exception("Endpoint mute silenced process capture");
        Console.WriteLine("PASS: nonzero PCM captured while physical output is muted (peak " + peak + ")");
    }
    await stream.WriteAsync(new byte[]{0}, timeout.Token); await Task.Delay(150);
    if (output.AudioEndpointVolume.Mute != originalMute || server.PlayingCount != 0) throw new Exception("Paused playback did not restore speakers");
    await stream.WriteAsync(new byte[]{1}, timeout.Token); await Task.Delay(150);
    if (!output.AudioEndpointVolume.Mute) throw new Exception("Resume did not mute speakers");
    // A stalled phone must lose its mute lease even if TCP has not disconnected.
    await Task.Delay(3900);
    if (output.AudioEndpointVolume.Mute != originalMute || server.PlayingCount != 0) throw new Exception("Stale playback report retained mute");
    phone.Close(); await drain;
    Console.WriteLine("PASS: playback readiness, pause/resume, stale-phone mute restoration");
}
server.Dispose();
Console.WriteLine("PASS: WASAPI capture start and shutdown");

// File-serving framing and integrity are tested independently from the installed APK version.
string directory = Path.Combine(Path.GetTempPath(), "SoundFunnel-test-" + Guid.NewGuid().ToString("N"));
Directory.CreateDirectory(directory);
try {
    byte[] apk = [1, 2, 3, 4];
    await File.WriteAllBytesAsync(Path.Combine(directory, "SoundFunnel-android.apk"), apk);
    await File.WriteAllTextAsync(Path.Combine(directory, "app-update.json"), System.Text.Json.JsonSerializer.Serialize(new {
        versionCode = 3, versionName = "0.3.0", size = apk.Length,
        sha256 = Convert.ToHexStringLower(System.Security.Cryptography.SHA256.HashData(apk))
    }));
    foreach (bool download in new[] { false, true }) {
        using var response = new MemoryStream();
        await UpdatePackage.Send(response, directory, download, timeout.Token);
        byte[] result = response.ToArray();
        if (Encoding.ASCII.GetString(result, 0, 4) != (download ? "SFD1" : "SFU1")) throw new Exception("Update response magic");
        if (System.Buffers.Binary.BinaryPrimitives.ReadInt32BigEndian(result.AsSpan(4,4)) != result.Length - 8) throw new Exception("Update size framing");
        if (download && !result.AsSpan(8).SequenceEqual(apk)) throw new Exception("APK bytes");
    }
    await File.WriteAllBytesAsync(Path.Combine(directory, "SoundFunnel-android.apk"), [4,3,2,1]);
    try { await UpdatePackage.Send(new MemoryStream(), directory, true, timeout.Token); throw new Exception("Corrupt update accepted"); }
    catch (IOException) { }
    Console.WriteLine("PASS: update metadata, APK framing, mismatched hash rejection");
} finally {
    File.Delete(Path.Combine(directory, "SoundFunnel-android.apk"));
    File.Delete(Path.Combine(directory, "app-update.json"));
    Directory.Delete(directory);
}
