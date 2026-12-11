using System.Net;
using System.Net.Sockets;
using System.Security.Cryptography;
using System.Text;
using System.Threading.Channels;
using NAudio.CoreAudioApi;
using NAudio.Wave;

namespace SoundFunnel;

sealed class AudioServer : IDisposable
{
    public string Code { get; }
    public Exception? Failure { get; private set; }
    readonly SpeakerMuteLease? speakers;
    public int PlayingCount { get { lock (gate) return peers.Count(p => p.Playing && Environment.TickCount64 - p.LastReport < 3500); } }
    readonly TcpListener listener = new(IPAddress.Any, 45781);
    readonly CancellationTokenSource stop = new();
    readonly ProcessLoopback capture;
    readonly DiscoveryServer discovery;
    readonly object gate = new();
    readonly List<Peer> peers = [];
    readonly System.Threading.Timer heartbeat;
    int pending;
    bool disposed;
    public AudioServer(string? code = null, SpeakerMuteLease? muteLease = null)
    {
        Code = code ?? Convert.ToHexString(RandomNumberGenerator.GetBytes(4)); speakers = muteLease;
        discovery = new DiscoveryServer(Code);
        capture = new ProcessLoopback();
        capture.Data += bytes => {
            // Send captured data immediately in at most 5 ms chunks (48 kHz stereo PCM16).
            for (int offset = 0; offset < bytes.Length; offset += 960)
                Publish(bytes.AsSpan(offset, Math.Min(960, bytes.Length - offset)).ToArray());
        };
        capture.Failed += ex => { Failure = ex; lock (gate) foreach (var p in peers) p.Client.Close(); };
        heartbeat = new(_ => { Publish([]); RefreshSpeakers(); }, null, Timeout.Infinite, Timeout.Infinite);
    }
    public void Start() { listener.Start(); capture.Start(); discovery.Start(); heartbeat.Change(1000, 1000); _ = Accept(); }
    void RefreshSpeakers()
    {
        lock (gate) {
            if (disposed) return;
            try { speakers?.Update(peers.Any(p => p.Playing && Environment.TickCount64 - p.LastReport < 3500)); }
            catch (Exception ex) { Failure = ex; foreach (var p in peers) p.Client.Close(); }
        }
    }
    void Publish(byte[] bytes)
    {
        lock (gate) foreach (var p in peers)
            p.Queue.Writer.TryWrite(new AudioPacket(bytes, Environment.TickCount64));
    }
    async Task Accept()
    {
        try { while (!stop.IsCancellationRequested) {
            var client = await listener.AcceptTcpClientAsync(stop.Token);
            if (Interlocked.Increment(ref pending) > 8) { Interlocked.Decrement(ref pending); client.Dispose(); continue; }
            _ = Serve(client);
        } } catch (Exception) when (stop.IsCancellationRequested) { }
    }
    async Task Serve(TcpClient client)
    {
        var peer = new Peer(client);
        try
        {
            client.NoDelay = true; client.SendBufferSize = 16384;
            using var handshake = CancellationTokenSource.CreateLinkedTokenSource(stop.Token);
            handshake.CancelAfter(3000);
            var stream = client.GetStream(); var request = new byte[13];
            await stream.ReadExactlyAsync(request, handshake.Token);
            if (!CryptographicOperations.FixedTimeEquals(request.AsSpan(4), Encoding.ASCII.GetBytes(Code + "\n"))) return;
            string command = Encoding.ASCII.GetString(request, 0, 4);
            if (command is "SFU1" or "SFD1") {
                using var transfer = CancellationTokenSource.CreateLinkedTokenSource(stop.Token);
                transfer.CancelAfter(TimeSpan.FromMinutes(3));
                await UpdatePackage.Send(stream, Path.Combine(AppContext.BaseDirectory, "updates"), command == "SFD1", transfer.Token);
                return;
            }
            if (command != "SF01" && command != "SF02") return;
            await stream.WriteAsync(Encoding.ASCII.GetBytes(command), handshake.Token);
            lock (gate) peers.Add(peer);
            if (command == "SF02") _ = ReadPlayback(peer, stream);
            await foreach (var packet in peer.Queue.Reader.ReadAllAsync(stop.Token))
            {
                if (Environment.TickCount64 - packet.Created > 100) continue;
                var bytes = packet.Bytes;
                using var timeout = CancellationTokenSource.CreateLinkedTokenSource(stop.Token);
                timeout.CancelAfter(2000);
                byte[] framed = new byte[bytes.Length + 2];
                framed[0] = (byte)(bytes.Length >> 8); framed[1] = (byte)bytes.Length;
                bytes.CopyTo(framed, 2);
                // One write avoids sending a tiny header separately from its audio.
                await stream.WriteAsync(framed, timeout.Token);
            }
        }
        catch (Exception ex) when (ex is IOException or SocketException or OperationCanceledException or ObjectDisposedException or System.Text.Json.JsonException or KeyNotFoundException or InvalidOperationException or FormatException) { }
        finally { lock (gate) peers.Remove(peer); peer.Queue.Writer.TryComplete(); client.Dispose(); RefreshSpeakers(); Interlocked.Decrement(ref pending); }
    }
    async Task ReadPlayback(Peer peer, NetworkStream stream)
    {
        try {
            byte[] state = new byte[1];
            while (!stop.IsCancellationRequested) {
                using var timeout = CancellationTokenSource.CreateLinkedTokenSource(stop.Token); timeout.CancelAfter(3500);
                await stream.ReadExactlyAsync(state, timeout.Token);
                if (state[0] > 1) break;
                lock (gate) { peer.Playing = state[0] == 1; peer.LastReport = Environment.TickCount64; }
                RefreshSpeakers();
            }
        } catch (Exception ex) when (ex is IOException or SocketException or OperationCanceledException or ObjectDisposedException) { }
        finally {
            lock (gate) peer.Playing = false;
            peer.Queue.Writer.TryComplete(); peer.Client.Close(); RefreshSpeakers();
        }
    }
    public void Dispose()
    {
        lock (gate) { if (disposed) return; disposed = true; }
        stop.Cancel(); listener.Stop(); discovery.Dispose(); heartbeat.Dispose(); capture.Dispose();
        lock (gate) foreach (var p in peers) p.Client.Close();
        speakers?.Update(false);
    }
    internal readonly record struct AudioPacket(byte[] Bytes, long Created);
    internal static Channel<AudioPacket> CreateAudioQueue() => Channel.CreateBounded<AudioPacket>(new BoundedChannelOptions(16) {
        FullMode = BoundedChannelFullMode.DropOldest, SingleReader = true
    });
    sealed class Peer(TcpClient client)
    {
        public TcpClient Client { get; } = client;
        public Channel<AudioPacket> Queue { get; } = CreateAudioQueue();
        public bool Playing;
        public long LastReport;
    }
}
