
using System.Net;
using System.Net.Sockets;
using System.Security.Principal;

namespace SoundFunnel;

static class Program
{
    [STAThread] static void Main(string[] args)
    {
        string name = "Local\\SoundFunnel-" + WindowsIdentity.GetCurrent().User?.Value;
        using var mutex = new Mutex(true, name, out bool first);
        using var show = new EventWaitHandle(false, EventResetMode.AutoReset, name + "-show");
        if (!first) { if (!args.Contains("--background")) show.Set(); return; }
        ApplicationConfiguration.Initialize();
        Application.Run(new SenderForm(args.Contains("--background"), show));
        mutex.ReleaseMutex();
    }
}

sealed class SenderForm : Form
{
    readonly Button toggle = new() { Text = "전송 중지", AutoSize = true, ForeColor = Color.Black, BackColor = Color.FromArgb(255, 121, 0), UseVisualStyleBackColor = false, FlatStyle = FlatStyle.Flat };
    readonly Label state = new() { Text = "시작 중…", AutoSize = true, MaximumSize = new(500, 0) };
    readonly Label address = new() { AutoSize = true, MaximumSize = new(500, 0) };
    readonly NotifyIcon tray;
    readonly Icon brandIcon;
    readonly Bitmap brandImage;
    readonly System.Windows.Forms.Timer timer = new() { Interval = 1000 };
    readonly DesktopSettings settings;
    readonly SpeakerMuteLease speakers;
    readonly EventWaitHandle show;
    readonly PictureBox qr = new() { Width = 244, Height = 244, SizeMode = PictureBoxSizeMode.Zoom, BackColor = Color.White };
    readonly ComboBox qrAddress = new() { Width = 244, DropDownStyle = ComboBoxStyle.DropDownList, ForeColor = Color.Black };
    string addressKey = "";
    int networkTick;
    AudioServer? server;
    bool hidden, exiting, shouldRun = true, starting;
    int retry;
    public SenderForm(bool background, EventWaitHandle showEvent)
    {
        hidden = background; show = showEvent;
        using var iconStream = typeof(SenderForm).Assembly.GetManifestResourceStream("SoundFunnel.SoundFunnel.ico")!;
        brandIcon = new Icon(iconStream); Icon = brandIcon;
        using var imageStream = typeof(SenderForm).Assembly.GetManifestResourceStream("SoundFunnel.symbol.png")!;
        using var sourceImage = Image.FromStream(imageStream);
        brandImage = new Bitmap(sourceImage, 36, 36);
        settings = DesktopSettings.Load(); settings.Save(); speakers = new SpeakerMuteLease();
        Text = "SoundFunnel · PC 송신기"; ClientSize = new(850, 470);
        BackColor = Color.FromArgb(18, 25, 39); ForeColor = Color.White; Font = new("Segoe UI", 11); MinimumSize = Size;
        var panel = new FlowLayoutPanel { Dock = DockStyle.Fill, FlowDirection = FlowDirection.TopDown, Padding = new(24), WrapContents = false };
        Controls.Add(panel);
        var pairing = new FlowLayoutPanel { Dock = DockStyle.Right, Width = 290, FlowDirection = FlowDirection.TopDown, WrapContents = false, Padding = new(20, 28, 20, 16), BackColor = Color.FromArgb(26, 37, 51) };
        pairing.Controls.Add(new Label { Text = "휴대폰으로 QR 스캔", AutoSize = true, Font = new Font(Font, FontStyle.Bold), Margin = new(0, 0, 0, 14) });
        pairing.Controls.Add(qr);
        pairing.Controls.Add(new Label { Text = "휴대폰과 같은 Wi-Fi의 PC 주소", AutoSize = true, Margin = new(0, 14, 0, 6) });
        pairing.Controls.Add(qrAddress);
        pairing.Controls.Add(new Label { Text = "SoundFunnel 앱에서\n‘QR 스캔으로 바로 연결’을 누르세요.", AutoSize = true, Margin = new(0, 14, 0, 0) });
        Controls.Add(pairing);
        qrAddress.SelectedIndexChanged += (_, _) => {
            var previous = qr.Image;
            qr.Image = qrAddress.SelectedItem is string ip ? PairingQr.Image(ip, settings.Code) : null;
            previous?.Dispose();
        };
        void Label(string text) => panel.Controls.Add(new Label { Text = text, AutoSize = true, MaximumSize = new(500, 0), Margin = new(0, 0, 0, 16) });
        panel.Controls.Add(new Label { Text = "SoundFunnel", Image = brandImage, ImageAlign = ContentAlignment.MiddleLeft, TextAlign = ContentAlignment.MiddleRight, AutoSize = false, Width = 270, Height = 44, Font = new Font(Font.FontFamily, 20, FontStyle.Bold), Margin = new(0, 0, 0, 16) }); Label("휴대폰 재생 중에는 PC 스피커를 자동 음소거합니다.");
        Label("PC 전체 앱 소리 · Windows 11 프로세스 루프백 캡처"); panel.Controls.Add(address);
        Label("연결 코드: " + settings.Code + " · 재시작 후에도 유지됩니다.");
        var auto = new CheckBox { Text = "Windows 로그인 시 백그라운드 자동 시작", AutoSize = true, Checked = settings.AutoStart };
        panel.Controls.Add(auto);
        auto.CheckedChanged += (_, _) => {
            try { DesktopSettings.SetAutoStart(auto.Checked); settings.AutoStart = auto.Checked; settings.Save(); }
            catch (Exception ex) { state.Text = "자동 시작 설정 실패: " + ex.Message; }
        };
        try { DesktopSettings.SetAutoStart(settings.AutoStart); }
        catch (Exception ex) { state.Text = "자동 시작 등록 실패: " + ex.Message; }
        panel.Controls.Add(toggle); panel.Controls.Add(state);
        Label("창을 닫아도 계속 실행됩니다. 종료는 트레이 메뉴를 사용하세요.");
        var menu = new ContextMenuStrip();
        menu.Items.Add("송신기 열기", null, (_, _) => Open());
        menu.Items.Add("종료 · PC 음소거 복원", null, (_, _) => { exiting = true; Close(); });
        tray = new NotifyIcon { Icon = brandIcon, Text = "SoundFunnel", Visible = true, ContextMenuStrip = menu };
        tray.DoubleClick += (_, _) => Open();
        toggle.Click += (_, _) => {
            shouldRun = !shouldRun;
            if (!shouldRun) { server?.Dispose(); server = null; speakers.Update(false); state.Text = "전송 중지됨"; }
            else retry = 0;
            toggle.Text = shouldRun ? "전송 중지" : "전송 시작";
        };
        FormClosing += (_, e) => { if (!exiting && e.CloseReason == CloseReason.UserClosing) { e.Cancel = true; hidden = true; Hide(); } };
        FormClosed += (_, _) => { timer.Stop(); server?.Dispose(); speakers.Dispose(); tray.Visible = false; tray.Dispose(); timer.Dispose(); qr.Image?.Dispose(); brandImage.Dispose(); brandIcon.Dispose(); };
        AutoScaleDimensions = new SizeF(96, 96);
        AutoScaleMode = AutoScaleMode.Dpi;
        _ = Handle;
        timer.Tick += async (_, _) => {
            if (show.WaitOne(0)) Open();
            if (networkTick++ % 5 == 0) RefreshAddresses();
            if (server != null && server.Failure != null) {
                state.Text = "오디오 복구 중: " + server.Failure.Message;
                server.Dispose(); server = null; speakers.Update(false); retry = 3;
            }
            if (shouldRun && server == null && !starting && retry-- <= 0) await StartSender();
            if (server != null) state.Text = server.PlayingCount > 0
                ? $"휴대폰 {server.PlayingCount}대 재생 중 · PC 스피커 음소거" : "연결 대기 · PC 스피커는 기존 설정 유지";
        };
        timer.Start();
    }
    void RefreshAddresses()
    {
        try {
            var addresses = PairingQr.Addresses(); string key = string.Join("|", addresses);
            address.Text = "PC 주소: " + string.Join(" / ", addresses) + " · 포트 45781";
            if (addressKey == key) return;
            addressKey = key; string? selected = qrAddress.SelectedItem as string;
            qrAddress.Items.Clear(); qrAddress.Items.AddRange(addresses);
            if (addresses.Length > 0) qrAddress.SelectedIndex = Math.Max(0, Array.IndexOf(addresses, selected));
            else { qr.Image?.Dispose(); qr.Image = null; }
        } catch { address.Text = "네트워크 연결 대기"; }
    }
    async Task StartSender()
    {
        starting = true; AudioServer? next = null;
        try {
            next = new AudioServer(settings.Code, speakers); await Task.Run(next.Start);
            if (IsDisposed || !shouldRun) next.Dispose(); else server = next;
        } catch (Exception ex) { next?.Dispose(); if (!IsDisposed) state.Text = "시작 재시도 대기: " + ex.Message; retry = 5; }
        finally { starting = false; }
    }
    static string Addresses()
    {
        try { return string.Join(" / ", System.Net.NetworkInformation.NetworkInterface.GetAllNetworkInterfaces()
            .Where(n => n.OperationalStatus == System.Net.NetworkInformation.OperationalStatus.Up)
            .SelectMany(n => n.GetIPProperties().UnicastAddresses)
            .Where(a => a.Address.AddressFamily == AddressFamily.InterNetwork && !IPAddress.IsLoopback(a.Address))
            .Select(a => a.Address.ToString())); } catch { return "네트워크 연결 대기"; }
    }
    void Open() { hidden = false; Show(); WindowState = FormWindowState.Normal; Activate(); }
    protected override void SetVisibleCore(bool value) { base.SetVisibleCore(value && !hidden); }
}
