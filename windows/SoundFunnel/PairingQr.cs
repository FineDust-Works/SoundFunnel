using System.Net;
using System.Net.NetworkInformation;
using System.Net.Sockets;
using QRCoder;

namespace SoundFunnel;

static class PairingQr
{
    public static string Payload(string host, string code)
    {
        if (!IPAddress.TryParse(host, out var address) || address.AddressFamily != AddressFamily.InterNetwork
            || !System.Text.RegularExpressions.Regex.IsMatch(code, "^[0-9A-F]{8}$")) throw new ArgumentException("Invalid connection information");
        return $"soundfunnel://connect?v=1&host={address}&port=45781&code={code}";
    }
    public static Bitmap Image(string host, string code)
    {
        using var data = QRCodeGenerator.GenerateQrCode(Payload(host, code), QRCodeGenerator.ECCLevel.M);
        using var qr = new QRCode(data);
        return qr.GetGraphic(6, Color.Black, Color.White, true);
    }
    public static string[] Addresses() => NetworkInterface.GetAllNetworkInterfaces()
        .Where(n => n.OperationalStatus == OperationalStatus.Up && n.NetworkInterfaceType != NetworkInterfaceType.Loopback)
        .SelectMany(n => n.GetIPProperties().UnicastAddresses
            .Where(a => a.Address.AddressFamily == AddressFamily.InterNetwork && !IPAddress.IsLoopback(a.Address))
            .Select(a => new { Address = a.Address, Score = Score(n, a.Address) }))
        .OrderByDescending(a => a.Score).Select(a => a.Address.ToString()).Distinct().ToArray();
    static int Score(NetworkInterface network, IPAddress address)
    {
        var bytes = address.GetAddressBytes();
        bool privateAddress = bytes[0] == 10 || (bytes[0] == 172 && bytes[1] >= 16 && bytes[1] <= 31) || (bytes[0] == 192 && bytes[1] == 168);
        bool virtualAdapter = System.Text.RegularExpressions.Regex.IsMatch(network.Name + " " + network.Description,
            "virtual|vpn|hamachi|tailscale|wireguard|hyper-v|vmware|vethernet", System.Text.RegularExpressions.RegexOptions.IgnoreCase);
        return (network.NetworkInterfaceType == NetworkInterfaceType.Wireless80211 ? 100 : 0)
            + (privateAddress ? 50 : 0) + (network.GetIPProperties().GatewayAddresses.Any(g => !g.Address.Equals(IPAddress.Any)) ? 20 : 0)
            - (virtualAdapter ? 200 : 0);
    }
}
