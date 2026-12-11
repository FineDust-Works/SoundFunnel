
using System.Net;
using System.Net.Sockets;
using System.Security.Principal;

namespace SoundFunnel;

static class Program
{
    [STAThread] static void Main(string[] args)
    {
        if (InstalledLocation.Redirect(args)) return;
        string name = "Local\\SoundFunnel-" + WindowsIdentity.GetCurrent().User?.Value;
        using var mutex = new Mutex(true, name, out bool first);
        using var show = new EventWaitHandle(false, EventResetMode.AutoReset, name + "-show");
        using var shutdown = new EventWaitHandle(false, EventResetMode.AutoReset, name + "-exit");
        if (!first) { if (!args.Contains("--background")) show.Set(); return; }
        ApplicationConfiguration.Initialize();
        Application.Run(new SenderForm(args.Contains("--background"), show, shutdown));
        mutex.ReleaseMutex();
    }
}

sealed class SenderForm : Form
{
    readonly Button toggle = new() { Text = "전송 중지", Width = 420, Height = 50, ForeColor = Color.FromArgb(21,30,41), BackColor = Color.FromArgb(255,121,0), UseVisualStyleBackColor = false, FlatStyle = FlatStyle.Flat, Cursor = Cursors.Hand };
    readonly Label state = new() { Text = "시작 중…", AutoSize = true, MaximumSize = new(500, 0) };
    readonly Label address = new() { AutoSize = true, MaximumSize = new(500, 0) };
    readonly Button updateButton = new() { Text = "업데이트 확인", AutoSize = true, MinimumSize = new(160, 36), FlatStyle = FlatStyle.Flat, Cursor = Cursors.Hand, Margin = new(0, 0, 0, 10) };
    readonly Label updateState = new() { AutoSize = true, MaximumSize = new(420, 0), Margin = new(0, 0, 0, 10) };
    WindowsRelease? available;
    bool updating;
    DateTime nextUpdateCheck = DateTime.UtcNow.AddSeconds(15);
    readonly NotifyIcon tray;
    readonly Icon brandIcon;
    readonly Bitmap brandImage;
    readonly System.Windows.Forms.Timer timer = new() { Interval = 1000 };
    readonly DesktopSettings settings;
    readonly SpeakerMuteLease speakers;
    readonly EventWaitHandle show;
    readonly EventWaitHandle shutdown;
    readonly PictureBox qr = new() { Width = 244, Height = 244, SizeMode = PictureBoxSizeMode.Zoom, BackColor = Color.White };
    readonly ComboBox qrAddress = new() { Width = 244, DropDownStyle = ComboBoxStyle.DropDownList, ForeColor = Color.Black };
    string addressKey = "";
    int networkTick;
    AudioServer? server;
    bool hidden, exiting, shouldRun = true, starting;
    int retry;
    public SenderForm(bool background, EventWaitHandle showEvent, EventWaitHandle shutdownEvent)
    {
        hidden = background; show = showEvent; shutdown = shutdownEvent;
        using var iconStream = typeof(SenderForm).Assembly.GetManifestResourceStream("SoundFunnel.SoundFunnel.ico")!;
        brandIcon = new Icon(iconStream); Icon = brandIcon;
        using var imageStream = typeof(SenderForm).Assembly.GetManifestResourceStream("SoundFunnel.symbol.png")!;
        using var sourceImage = Image.FromStream(imageStream);
        brandImage = new Bitmap(sourceImage);
        settings = DesktopSettings.Load(); settings.Save(); speakers = new SpeakerMuteLease();
        Text = "SoundFunnel · PC 송신기"; ClientSize = new(960, 800);
        BackColor = Color.FromArgb(255, 249, 242); ForeColor = Color.FromArgb(21, 30, 41);
        Font = new("Segoe UI", 10); MinimumSize = new(920, 820);
        var muted = Color.FromArgb(112, 100, 90);
        var ink = Color.FromArgb(168, 71, 0);
        var layout = new TableLayoutPanel { Dock = DockStyle.Fill, Padding = new(28), ColumnCount = 2, RowCount = 3 };
        layout.ColumnStyles.Add(new(SizeType.Percent, 100)); layout.ColumnStyles.Add(new(SizeType.Absolute, 330));
        layout.RowStyles.Add(new(SizeType.Absolute, 110)); layout.RowStyles.Add(new(SizeType.Percent, 100)); layout.RowStyles.Add(new(SizeType.Absolute, 44));
        Controls.Add(layout);
        var header = new FlowLayoutPanel { Dock = DockStyle.Fill, FlowDirection = FlowDirection.TopDown, WrapContents = false };
        var brandRow = new FlowLayoutPanel { AutoSize = true, AutoSizeMode = AutoSizeMode.GrowAndShrink, FlowDirection = FlowDirection.LeftToRight, WrapContents = false, Margin = new(0) };
        brandRow.Controls.Add(new PictureBox { Image = brandImage, Width = 40, Height = 46, SizeMode = PictureBoxSizeMode.Zoom, Margin = new(0) });
        brandRow.Controls.Add(new Label { Text = "SoundFunnel", AutoSize = true, TextAlign = ContentAlignment.MiddleLeft, Font = new Font(Font.FontFamily, 21, FontStyle.Bold), Margin = new(12, 4, 0, 0) });
        header.Controls.Add(brandRow);
        header.Controls.Add(new Label { Text = "ALL YOUR SOUND. ONE PLACE.", AutoSize = true, ForeColor = muted, Margin = new(4, 8, 0, 0) });
        layout.Controls.Add(header, 0, 0); layout.SetColumnSpan(header, 2);
        var panel = new BrandCard { Dock = DockStyle.Fill, BackColor = Color.White, Margin = new(0, 0, 16, 0) };
        layout.Controls.Add(panel, 0, 1);
        void Label(string text, float size = 10, Color? color = null, bool bold = false) => panel.Controls.Add(new Label {
            Text = text, AutoSize = true, MaximumSize = new(420, 0), ForeColor = color ?? ForeColor,
            Font = new Font(Font.FontFamily, size, bold ? FontStyle.Bold : FontStyle.Regular), Margin = new(0, 0, 0, 16) });
        Label("SENDER  /  PC 송신기", 10, ink, true);
        Label("이 PC의 소리를,\n한곳으로.", 26, null, true);
        Label("같은 네트워크의 수신 기기로 소리를 보냅니다.", 11, muted);
        state.ForeColor = ink; state.Font = new Font(Font, FontStyle.Bold); state.Margin = new(0, 4, 0, 18);
        panel.Controls.Add(state);
        toggle.FlatAppearance.BorderSize = 0; toggle.FlatAppearance.MouseOverBackColor = Color.FromArgb(255, 148, 51);
        toggle.Font = new Font(Font, FontStyle.Bold); toggle.Margin = new(0, 0, 0, 20);
        panel.Controls.Add(toggle);
        Label("재생과 백그라운드", 12, null, true);
        Label("수신 기기에서 재생하면 PC 스피커를 자동 음소거합니다. 연결을 끊으면 이전 상태로 복원합니다.", 10, muted);
        var auto = new CheckBox { Text = "Windows 로그인 시 자동 시작", AutoSize = true, Checked = settings.AutoStart, Margin = new(0, 0, 0, 16), Cursor = Cursors.Hand };
        panel.Controls.Add(auto);
        Label("업데이트", 12, null, true);
        updateState.Text = $"현재 버전 v{AppUpdater.Current}"; updateState.ForeColor = muted; panel.Controls.Add(updateState);
        updateButton.FlatAppearance.BorderColor = Color.FromArgb(234, 223, 210); updateButton.BackColor = Color.FromArgb(255, 249, 242);
        panel.Controls.Add(updateButton);
        var autoUpdate = new CheckBox { Text = "새 버전 자동 확인", AutoSize = true, Checked = settings.AutoUpdateCheck, Margin = new(0, 0, 0, 16), Cursor = Cursors.Hand };
        panel.Controls.Add(autoUpdate);
        autoUpdate.CheckedChanged += (_, _) => { settings.AutoUpdateCheck = autoUpdate.Checked; settings.Save(); };
        updateButton.Click += async (_, _) => { if (available != null) await InstallUpdate(); else await CheckForUpdate(manual: true); };
        var pairing = new BrandCard { Dock = DockStyle.Fill, BackColor = Color.White, Margin = new(0) };
        layout.Controls.Add(pairing, 1, 1);
        pairing.Controls.Add(new Label { Text = "수신 기기 연결", AutoSize = true, Font = new Font(Font.FontFamily, 16, FontStyle.Bold), Margin = new(0, 0, 0, 12) });
        pairing.Controls.Add(new Label { Text = "수신 앱에서 QR을 스캔하세요.", AutoSize = true, ForeColor = muted, Margin = new(0, 0, 0, 12) });
        qr.Margin = new(10, 0, 0, 14); pairing.Controls.Add(qr);
        pairing.Controls.Add(new Label { Text = "같은 Wi-Fi의 PC 주소", AutoSize = true, ForeColor = muted, Margin = new(0, 0, 0, 6) });
        qrAddress.Width = 264; qrAddress.BackColor = Color.FromArgb(255,249,242); pairing.Controls.Add(qrAddress);
        pairing.Controls.Add(new Label { Text = "연결 코드  " + settings.Code, AutoSize = true, ForeColor = ink, Font = new Font(Font, FontStyle.Bold), Margin = new(0, 16, 0, 10) });
        address.MaximumSize = new(264,0); address.ForeColor = muted; address.Font = new Font(Font.FontFamily, 9); pairing.Controls.Add(address);
        var footer = new Label { Text = "창을 닫아도 전송은 계속됩니다. 종료하려면 트레이 메뉴를 사용하세요.", Dock = DockStyle.Fill, TextAlign = ContentAlignment.BottomLeft, ForeColor = muted };
        layout.Controls.Add(footer, 0, 2); layout.SetColumnSpan(footer, 2);
        qrAddress.SelectedIndexChanged += (_, _) => {
            var previous = qr.Image;
            qr.Image = qrAddress.SelectedItem is string ip ? PairingQr.Image(ip, settings.Code) : null;
            previous?.Dispose();
        };
        auto.CheckedChanged += (_, _) => {
            try { DesktopSettings.SetAutoStart(auto.Checked); settings.AutoStart = auto.Checked; settings.Save(); }
            catch (Exception ex) { state.Text = "자동 시작 설정 실패: " + ex.Message; }
        };
        try { DesktopSettings.SetAutoStart(settings.AutoStart); }
        catch (Exception ex) { state.Text = "자동 시작 등록 실패: " + ex.Message; }
        var menu = new ContextMenuStrip();
        menu.Items.Add("송신기 열기", null, (_, _) => Open());
        menu.Items.Add("업데이트 확인", null, async (_, _) => { Open(); if (available != null) RefreshUpdateButton(); else await CheckForUpdate(manual: true); });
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
            if (shutdown.WaitOne(0)) { exiting = true; Close(); return; }
            if (show.WaitOne(0)) Open();
            if (networkTick++ % 5 == 0) RefreshAddresses();
            if (settings.AutoUpdateCheck && DateTime.UtcNow >= nextUpdateCheck) {
                nextUpdateCheck = DateTime.UtcNow.AddHours(12); _ = CheckForUpdate(manual: false);
            }
            if (server != null && server.Failure != null) {
                state.Text = "오디오 복구 중: " + server.Failure.Message;
                server.Dispose(); server = null; speakers.Update(false); retry = 3;
            }
            if (shouldRun && server == null && !starting && retry-- <= 0) await StartSender();
            if (server != null) state.Text = server.PlayingCount > 0
                ? $"●  수신 기기 {server.PlayingCount}대 재생 중" : "●  전송 준비 · 수신 기기 연결 대기";
        };
        timer.Start();
    }
    async Task CheckForUpdate(bool manual)
    {
        if (updating) return;
        updating = true; updateButton.Enabled = false;
        if (manual) updateState.Text = "업데이트 확인 중…";
        try {
            available = await AppUpdater.Check(CancellationToken.None);
            if (IsDisposed) return;
            if (available == null) updateState.Text = $"최신 버전입니다 · v{AppUpdater.Current}";
            else {
                updateState.Text = $"새 버전 v{available.Version}을 설치할 수 있습니다 · 현재 v{AppUpdater.Current}";
                if (!manual) tray.ShowBalloonTip(8000, "SoundFunnel 업데이트", $"새 버전 v{available.Version}이 있습니다. 송신기 창에서 설치하세요.", ToolTipIcon.Info);
            }
        } catch (Exception) {
            if (manual && !IsDisposed) updateState.Text = "업데이트 확인 실패 · 인터넷 연결을 확인하세요.";
        } finally {
            updating = false;
            if (!IsDisposed) { updateButton.Enabled = true; RefreshUpdateButton(); }
        }
    }
    void RefreshUpdateButton() =>
        updateButton.Text = available == null ? "업데이트 확인" : AppUpdater.IsInstalled ? $"v{available.Version} 설치" : "다운로드 페이지 열기";
    async Task InstallUpdate()
    {
        if (available == null || updating) return;
        // ZIP and developer copies are not owned by setup; send them to the release page instead.
        if (!AppUpdater.IsInstalled) { AppUpdater.OpenReleasePage(); return; }
        updating = true; updateButton.Enabled = false;
        try {
            string setup = await AppUpdater.Download(available, new Progress<int>(p => updateState.Text = $"다운로드 중… {p}%"), CancellationToken.None);
            updateState.Text = "설치를 시작합니다. 송신기가 잠시 종료된 뒤 다시 열립니다.";
            // Stop streaming and restore the PC speakers before setup replaces the files.
            shouldRun = false; server?.Dispose(); server = null; speakers.Update(false);
            AppUpdater.LaunchInstaller(setup);
            exiting = true; Close();
        } catch (Exception) {
            shouldRun = true; retry = 0;
            updateState.Text = "업데이트 다운로드 또는 설치 시작 실패 · 다시 시도하세요.";
            updating = false; updateButton.Enabled = true; RefreshUpdateButton();
        }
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

sealed class BrandCard : FlowLayoutPanel
{
    public BrandCard()
    {
        FlowDirection = FlowDirection.TopDown; WrapContents = false; AutoScroll = true;
        Padding = new(24); DoubleBuffered = true;
    }
    System.Drawing.Drawing2D.GraphicsPath Outline()
    {
        var path = new System.Drawing.Drawing2D.GraphicsPath();
        int d = Math.Min(32, Math.Min(ClientSize.Width - 1, ClientSize.Height - 1));
        if (d <= 0) return path;
        path.AddArc(0, 0, d, d, 180, 90);
        path.AddArc(ClientSize.Width - d - 1, 0, d, d, 270, 90);
        path.AddArc(ClientSize.Width - d - 1, ClientSize.Height - d - 1, d, d, 0, 90);
        path.AddArc(0, ClientSize.Height - d - 1, d, d, 90, 90);
        path.CloseFigure(); return path;
    }
    protected override void OnSizeChanged(EventArgs e)
    {
        base.OnSizeChanged(e);
        using var path = Outline();
        var previous = Region; Region = new Region(path); previous?.Dispose();
    }
    protected override void OnPaint(PaintEventArgs e)
    {
        base.OnPaint(e);
        e.Graphics.SmoothingMode = System.Drawing.Drawing2D.SmoothingMode.AntiAlias;
        using var pen = new Pen(Color.FromArgb(234, 223, 210));
        using var path = Outline();
        e.Graphics.DrawPath(pen, path);
    }
}
