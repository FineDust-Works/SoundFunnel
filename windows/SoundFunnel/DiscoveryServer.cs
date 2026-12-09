using System.Net;
using System.Net.Sockets;
using System.Security.Cryptography;
using System.Text;

namespace SoundFunnel;

// A nonce prevents accepting cached replies; the pairing code is never broadcast.
sealed class DiscoveryServer(string code) : IDisposable
{
    readonly CancellationTokenSource stop = new();
    UdpClient? socket;
    public void Start() { socket = new UdpClient(new IPEndPoint(IPAddress.Any, 45782)); _ = Run(); }
    internal static byte[]? Reply(byte[] query, string code)
    {
        if (query.Length != 20 || !query.AsSpan(0, 4).SequenceEqual("SFX1"u8)) return null;
        return [.. query, .. HMACSHA256.HashData(Encoding.ASCII.GetBytes(code), query)];
    }
    async Task Run()
    {
        while (!stop.IsCancellationRequested) {
            try {
                var packet = await socket!.ReceiveAsync(stop.Token);
                byte[]? reply = Reply(packet.Buffer, code);
                if (reply != null) await socket.SendAsync(reply, packet.RemoteEndPoint, stop.Token);
                // Bound response rate even on a busy/untrusted LAN.
                await Task.Delay(20, stop.Token);
            } catch (OperationCanceledException) { break; }
            catch (ObjectDisposedException) { break; }
            catch (SocketException) {
                try { await Task.Delay(250, stop.Token); } catch (OperationCanceledException) { break; }
            }
        }
    }
    public void Dispose() { stop.Cancel(); socket?.Dispose(); }
}
