// realDeX Remote: use this PC's keyboard and mouse on the realDeX desktop (phone + TV).
//
// Press Win+0 to send the keyboard and mouse to the phone. Press Win+0 again to get them back.
// The phone side is realDeX > Settings > Laptop control (needs Stellar). Build: build-remote.ps1
//
// Open source, MIT licence. https://github.com/yassincarla0009-wq/realDeX

using System;
using System.Collections.Generic;
using System.Diagnostics;
using System.Drawing;
using System.IO;
using System.Net.Sockets;
using System.Runtime.InteropServices;
using System.Text;
using System.Threading;
using System.Windows.Forms;

[assembly: System.Reflection.AssemblyTitle("realDeX Remote")]
[assembly: System.Reflection.AssemblyProduct("realDeX Remote")]
[assembly: System.Reflection.AssemblyVersion("1.0.0.0")]

namespace RealDexRemote
{
    static class Program
    {
        [STAThread]
        static void Main()
        {
            bool first;
            using (var single = new Mutex(true, "realDeX Remote", out first))
            {
                if (!first) { MessageBox.Show("realDeX Remote is already running (see the tray)."); return; }
                Native.SetProcessDPIAware();
                Application.EnableVisualStyles();
                Application.SetCompatibleTextRenderingDefault(false);
                Application.Run(new MainForm());
            }
        }
    }

    // ------------------------------------------------------------------ the window

    sealed class MainForm : Form
    {
        readonly TextBox address = new TextBox();
        readonly TextBox code = new TextBox();
        readonly Button connect = new Button();
        readonly Label status = new Label();
        readonly NotifyIcon tray = new NotifyIcon();
        readonly Overlay overlay = new Overlay();
        readonly Link link = new Link();
        readonly Capture capture;
        readonly string settingsFile = Path.Combine(
            Environment.GetFolderPath(Environment.SpecialFolder.ApplicationData), "realDeX Remote", "settings.txt");

        static readonly Color Bg = Color.FromArgb(30, 27, 36), Card = Color.FromArgb(43, 41, 48),
            Accent = Color.FromArgb(208, 188, 255), Ink = Color.FromArgb(230, 224, 233), Dim = Color.FromArgb(202, 196, 208);

        public MainForm()
        {
            Text = "realDeX Remote";
            FormBorderStyle = FormBorderStyle.FixedSingle;
            MaximizeBox = false;
            BackColor = Bg;
            ForeColor = Ink;
            Font = new Font("Segoe UI", 10f);
            ClientSize = new Size(440, 340);
            StartPosition = FormStartPosition.CenterScreen;
            Icon = MakeIcon();

            var title = new Label { Text = "realDeX Remote", Font = new Font("Segoe UI Light", 22f), AutoSize = true, Location = new Point(22, 16) };
            var sub = new Label { Text = "This PC's keyboard and mouse on your TV desktop", ForeColor = Dim, AutoSize = true, Location = new Point(25, 60) };
            Controls.Add(title);
            Controls.Add(sub);

            AddField("Phone address", address, 100);
            AddField("Code", code, 160);
            code.MaxLength = 6;

            connect.Text = "Connect";
            connect.FlatStyle = FlatStyle.Flat;
            connect.FlatAppearance.BorderSize = 0;
            connect.BackColor = Accent;
            connect.ForeColor = Color.FromArgb(56, 30, 114);
            connect.Font = new Font("Segoe UI Semibold", 11f);
            connect.SetBounds(25, 222, 390, 42);
            connect.Click += delegate { if (link.Connected) link.Close(); else Connect(); };
            Controls.Add(connect);

            status.SetBounds(25, 274, 400, 56);
            status.ForeColor = Dim;
            Controls.Add(status);

            tray.Icon = Icon;
            tray.Text = "realDeX Remote (Win+0)";
            tray.Visible = true;
            var menu = new ContextMenuStrip();
            menu.Items.Add("Open", null, delegate { ShowWindow(); });
            menu.Items.Add("Control the TV (Win+0)", null, delegate { Toggle(); });
            menu.Items.Add("Quit", null, delegate { tray.Visible = false; Application.Exit(); });
            tray.ContextMenuStrip = menu;
            tray.DoubleClick += delegate { ShowWindow(); };

            capture = new Capture(link, Toggle);
            link.Changed += delegate { BeginInvoke((Action)UpdateStatus); };
            link.Lost += delegate { BeginInvoke((Action)delegate { if (capture.Active) SetActive(false); }); };

            LoadSettings();
            UpdateStatus();
            if (address.Text.Length > 0 && code.Text.Length == 6) Connect();
        }

        void AddField(string label, TextBox box, int top)
        {
            Controls.Add(new Label { Text = label, ForeColor = Dim, AutoSize = true, Location = new Point(25, top) });
            box.SetBounds(25, top + 22, 390, 28);
            box.BackColor = Card;
            box.ForeColor = Ink;
            box.BorderStyle = BorderStyle.FixedSingle;
            box.Font = new Font("Segoe UI", 12f);
            Controls.Add(box);
        }

        void ShowWindow() { Show(); WindowState = FormWindowState.Normal; Activate(); }

        protected override void OnFormClosing(FormClosingEventArgs e)
        {
            // closing the window keeps it running in the tray, ready for Win+0
            if (e.CloseReason == CloseReason.UserClosing && tray.Visible)
            {
                e.Cancel = true;
                Hide();
                tray.ShowBalloonTip(2500, "realDeX Remote", "Still running. Press Win+0 to control the TV.", ToolTipIcon.Info);
                return;
            }
            capture.Dispose();
            link.Close();
            base.OnFormClosing(e);
        }

        void Connect()
        {
            Save();
            status.Text = "Connecting to " + address.Text.Trim() + "...";
            string host = address.Text.Trim(), pin = code.Text.Trim();
            // people often paste "address:port" (e.g. the Wi-Fi debugging port); realDeX Remote always uses 7878
            int colon = host.LastIndexOf(':');
            if (colon > 0 && host.IndexOf(':') == colon) host = host.Substring(0, colon);
            ThreadPool.QueueUserWorkItem(delegate
            {
                string error = link.Open(host, 7878, pin);
                BeginInvoke((Action)delegate { if (error != null) status.Text = error; else UpdateStatus(); });
            });
        }

        void UpdateStatus()
        {
            connect.Text = link.Connected ? "Disconnect" : "Connect";
            if (link.Connected)
                status.Text = capture.Active ? "Controlling the TV. Press Win+0 to come back."
                                             : "Connected. Press Win+0 to control the TV desktop.";
            else if (status.Text.Length == 0 || status.Text.StartsWith("Connected") || status.Text.StartsWith("Controlling"))
                status.Text = "Turn on realDeX > Settings > Laptop control on the phone, then type its address and code.";
        }

        /** Win+0: hand the keyboard and mouse to the phone, or take them back. */
        void Toggle()
        {
            if (capture.Active) { SetActive(false); return; }
            if (!link.Connected)
            {
                tray.ShowBalloonTip(2500, "realDeX Remote", "Not connected to the phone yet.", ToolTipIcon.Warning);
                ShowWindow();
                return;
            }
            SetActive(true);
        }

        void SetActive(bool on)
        {
            capture.Active = on;
            if (on) overlay.ShowMessage("Keyboard and mouse are on the TV  ·  Win+0 to come back");
            else overlay.HideMessage();
            UpdateStatus();
        }

        void LoadSettings()
        {
            try
            {
                if (!File.Exists(settingsFile)) return;
                var lines = File.ReadAllLines(settingsFile);
                if (lines.Length > 0) address.Text = lines[0];
                if (lines.Length > 1) code.Text = lines[1];
            }
            catch { }
        }

        void Save()
        {
            try
            {
                Directory.CreateDirectory(Path.GetDirectoryName(settingsFile));
                File.WriteAllLines(settingsFile, new[] { address.Text.Trim(), code.Text.Trim() });
            }
            catch { }
        }

        /** A small lavender circle with 3x3 dots, like realDeX's Start button. */
        static Icon MakeIcon()
        {
            var bmp = new Bitmap(64, 64);
            using (var g = Graphics.FromImage(bmp))
            {
                g.SmoothingMode = System.Drawing.Drawing2D.SmoothingMode.AntiAlias;
                g.FillEllipse(new SolidBrush(Accent), 2, 2, 60, 60);
                var dot = new SolidBrush(Color.FromArgb(56, 30, 114));
                for (int i = -1; i <= 1; i++)
                    for (int j = -1; j <= 1; j++)
                        g.FillEllipse(dot, 32 + i * 12 - 4, 32 + j * 12 - 4, 8, 8);
            }
            return Icon.FromHandle(bmp.GetHicon());
        }
    }

    // ------------------------------------------------------------------ "you're controlling the TV" banner

    sealed class Overlay : Form
    {
        readonly Label label = new Label();

        public Overlay()
        {
            FormBorderStyle = FormBorderStyle.None;
            ShowInTaskbar = false;
            TopMost = true;
            BackColor = Color.FromArgb(43, 41, 48);
            Opacity = 0.92;
            label.ForeColor = Color.FromArgb(230, 224, 233);
            label.Font = new Font("Segoe UI", 11f);
            label.TextAlign = ContentAlignment.MiddleCenter;
            label.Dock = DockStyle.Fill;
            Controls.Add(label);
        }

        protected override bool ShowWithoutActivation { get { return true; } }

        protected override CreateParams CreateParams
        {
            get
            {
                var cp = base.CreateParams;
                cp.ExStyle |= 0x80 | 0x20 | 0x08000000;   // toolwindow, click-through, no-activate
                return cp;
            }
        }

        public void ShowMessage(string text)
        {
            label.Text = text;
            var screen = Screen.PrimaryScreen.WorkingArea;
            Size = new Size(520, 44);
            Location = new Point(screen.Left + (screen.Width - Width) / 2, screen.Top + 16);
            Region = Region.FromHrgn(Native.CreateRoundRectRgn(0, 0, Width + 1, Height + 1, 22, 22));
            Show();
        }

        public void HideMessage() { Hide(); }
    }

    // ------------------------------------------------------------------ connection to the phone

    /** TCP link to RemoteServer on the phone. Input is coalesced and sent from a background thread. */
    sealed class Link
    {
        TcpClient client;
        NetworkStream stream;
        Thread sender;
        readonly object gate = new object();
        readonly AutoResetEvent wake = new AutoResetEvent(false);
        int dx, dy, wheel, hwheel, buttons;
        bool mouseDirty;
        readonly Queue<byte[]> keyReports = new Queue<byte[]>();
        // every button change gets its own frame, in order, so a quick click (press + release) is never merged away
        readonly Queue<byte[]> mouseFrames = new Queue<byte[]>();
        volatile bool connected;

        public event EventHandler Changed;
        public event EventHandler Lost;
        public bool Connected { get { return connected; } }

        /** Returns null when connected, otherwise a message for the user. */
        public string Open(string host, int port, string code)
        {
            Close();
            try
            {
                var c = new TcpClient();
                c.NoDelay = true;
                var ar = c.BeginConnect(host, port, null, null);
                if (!ar.AsyncWaitHandle.WaitOne(4000)) { c.Close(); return "Can't reach " + host + ". Same Wi-Fi? Laptop control on?"; }
                c.EndConnect(ar);
                var s = c.GetStream();
                var hello = Encoding.ASCII.GetBytes(code + "\n");
                s.Write(hello, 0, hello.Length);
                s.ReadTimeout = 4000;
                var reply = new StringBuilder();
                int b;
                while ((b = s.ReadByte()) >= 0 && b != '\n') reply.Append((char)b);
                if (reply.ToString() != "OK") { c.Close(); return "The phone said the code is wrong."; }
                s.ReadTimeout = Timeout.Infinite;
                client = c;
                stream = s;
                connected = true;
                sender = new Thread(SendLoop) { IsBackground = true, Name = "realDeX sender" };
                sender.Start();
                Raise(Changed);
                return null;
            }
            catch (Exception e) { return "Couldn't connect: " + e.Message; }
        }

        public void Close()
        {
            bool was = connected;
            connected = false;
            wake.Set();
            try { if (client != null) client.Close(); } catch { }
            client = null;
            if (was) Raise(Changed);
        }

        void Raise(EventHandler h) { if (h != null) h(this, EventArgs.Empty); }

        public void Mouse(int moveX, int moveY, int wheelSteps, int panSteps, int newButtons)
        {
            lock (gate)
            {
                dx += moveX; dy += moveY; wheel += wheelSteps; hwheel += panSteps;
                if (newButtons != buttons)
                {
                    // send the movement so far with the old buttons, then the change itself
                    FlushMovement(mouseFrames);
                    buttons = newButtons;
                    mouseFrames.Enqueue(Frame(buttons, 0, 0, 0, 0));
                }
                else mouseDirty = true;
            }
            wake.Set();
        }

        public void Keyboard(byte[] report)
        {
            lock (gate) keyReports.Enqueue((byte[])report.Clone());
            wake.Set();
        }

        void SendLoop()
        {
            var lastPing = Stopwatch.StartNew();
            try
            {
                while (connected)
                {
                    wake.WaitOne(5000);
                    var frames = new MemoryStream();
                    lock (gate)
                    {
                        while (keyReports.Count > 0) { frames.WriteByte(2); var r = keyReports.Dequeue(); frames.Write(r, 0, 8); }
                        while (mouseFrames.Count > 0) { var f = mouseFrames.Dequeue(); frames.Write(f, 0, f.Length); }
                        if (mouseDirty)
                        {
                            var pending = new Queue<byte[]>();
                            FlushMovement(pending);
                            while (pending.Count > 0) { var f = pending.Dequeue(); frames.Write(f, 0, f.Length); }
                            mouseDirty = false;
                        }
                    }
                    if (frames.Length == 0 && lastPing.ElapsedMilliseconds > 4000) frames.WriteByte(3);
                    if (frames.Length > 0)
                    {
                        stream.Write(frames.GetBuffer(), 0, (int)frames.Length);
                        lastPing.Restart();
                    }
                }
            }
            catch
            {
                if (connected) { Close(); Raise(Lost); }
            }
        }

        static int Clamp(int v, int max) { return v > max ? max : v < -max ? -max : v; }

        /** Turn the movement collected so far into frames (big moves split to fit a report). Call inside the lock. */
        void FlushMovement(Queue<byte[]> into)
        {
            while (dx != 0 || dy != 0 || wheel != 0 || hwheel != 0)
            {
                int sx = Clamp(dx, 32767), sy = Clamp(dy, 32767), sw = Clamp(wheel, 127), sh = Clamp(hwheel, 127);
                dx -= sx; dy -= sy; wheel -= sw; hwheel -= sh;
                into.Enqueue(Frame(buttons, sx, sy, sw, sh));
            }
        }

        static byte[] Frame(int buttons, int x, int y, int w, int h)
        {
            return new byte[] { 1, (byte)buttons, (byte)(x & 0xFF), (byte)((x >> 8) & 0xFF),
                (byte)(y & 0xFF), (byte)((y >> 8) & 0xFF), (byte)(sbyte)w, (byte)(sbyte)h };
        }
    }

    // ------------------------------------------------------------------ grabbing the keyboard and mouse

    /**
     * Low-level hooks see every key and mouse event first. While active they forward them to the phone and
     * swallow them, so the PC doesn't react. Win+0 is watched all the time to switch on and off.
     */
    sealed class Capture : IDisposable
    {
        const int WH_KEYBOARD_LL = 13, WH_MOUSE_LL = 14;
        const int WM_KEYDOWN = 0x100, WM_KEYUP = 0x101, WM_SYSKEYDOWN = 0x104, WM_SYSKEYUP = 0x105;
        const int WM_MOUSEMOVE = 0x200, WM_LBUTTONDOWN = 0x201, WM_LBUTTONUP = 0x202, WM_RBUTTONDOWN = 0x204,
            WM_RBUTTONUP = 0x205, WM_MBUTTONDOWN = 0x207, WM_MBUTTONUP = 0x208, WM_MOUSEWHEEL = 0x20A,
            WM_XBUTTONDOWN = 0x20B, WM_XBUTTONUP = 0x20C, WM_MOUSEHWHEEL = 0x20E;
        const int VK_LWIN = 0x5B, VK_RWIN = 0x5C, VK_0 = 0x30;

        readonly Link link;
        readonly Action toggle;
        readonly Native.HookProc keyProc, mouseProc;
        readonly IntPtr keyHook, mouseHook;
        bool active, lwin, rwin, winUpPassThrough;
        Point anchor;
        int buttons;
        readonly byte[] report = new byte[8];
        readonly List<byte> pressed = new List<byte>();
        int wheelRemainder, panRemainder;

        public Capture(Link link, Action toggle)
        {
            this.link = link;
            this.toggle = toggle;
            keyProc = OnKey;
            mouseProc = OnMouse;
            IntPtr module = Native.GetModuleHandle(null);
            keyHook = Native.SetWindowsHookEx(WH_KEYBOARD_LL, keyProc, module, 0);
            mouseHook = Native.SetWindowsHookEx(WH_MOUSE_LL, mouseProc, module, 0);
        }

        public bool Active
        {
            get { return active; }
            set
            {
                if (active == value) return;
                active = value;
                pressed.Clear();
                Array.Clear(report, 0, 8);
                buttons = 0;
                if (active)
                {
                    // park the PC's pointer in the middle; its movement becomes the TV pointer's movement
                    var s = Screen.PrimaryScreen.Bounds;
                    anchor = new Point(s.Left + s.Width / 2, s.Top + s.Height / 2);
                    Native.SetCursorPos(anchor.X, anchor.Y);
                    // the Win key that started this is still held on the PC: let its release through to Windows
                    winUpPassThrough = lwin || rwin;
                }
                else
                {
                    // let go of everything on the phone
                    link.Keyboard(report);
                    link.Mouse(0, 0, 0, 0, 0);
                }
            }
        }

        IntPtr OnKey(int code, IntPtr wParam, IntPtr lParam)
        {
            if (code < 0) return Native.CallNextHookEx(IntPtr.Zero, code, wParam, lParam);
            var k = (Native.KBDLLHOOKSTRUCT)Marshal.PtrToStructure(lParam, typeof(Native.KBDLLHOOKSTRUCT));
            if ((k.flags & 0x10) != 0) return Native.CallNextHookEx(IntPtr.Zero, code, wParam, lParam);   // injected by us
            int msg = wParam.ToInt32();
            bool down = msg == WM_KEYDOWN || msg == WM_SYSKEYDOWN;
            int vk = (int)k.vkCode;

            if (vk == VK_LWIN) lwin = down;
            if (vk == VK_RWIN) rwin = down;

            // Win+0 switches on/off, always, and never reaches anything else
            if (vk == VK_0 && (lwin || rwin))
            {
                if (down)
                {
                    // stop Windows from opening Start when Win is let go (a harmless "mask" key, like AutoHotkey does)
                    Native.keybd_event(0xE8, 0, 0, UIntPtr.Zero);
                    Native.keybd_event(0xE8, 0, 2, UIntPtr.Zero);
                    toggle();
                }
                return (IntPtr)1;
            }

            if (!active) return Native.CallNextHookEx(IntPtr.Zero, code, wParam, lParam);

            if (!down && (vk == VK_LWIN || vk == VK_RWIN) && winUpPassThrough)
            {
                winUpPassThrough = false;
                return Native.CallNextHookEx(IntPtr.Zero, code, wParam, lParam);
            }

            int mod = Keys.Modifier(vk);
            if (mod != 0)
            {
                if (down) report[0] |= (byte)mod; else report[0] &= (byte)~mod;
            }
            else
            {
                byte usage = Keys.Usage(vk, (k.flags & 1) != 0);
                if (usage != 0)
                {
                    if (down) { if (!pressed.Contains(usage)) pressed.Add(usage); }
                    else pressed.Remove(usage);
                    for (int i = 0; i < 6; i++) report[2 + i] = i < pressed.Count ? pressed[i] : (byte)0;
                }
            }
            link.Keyboard(report);
            return (IntPtr)1;   // the PC doesn't see it
        }

        IntPtr OnMouse(int code, IntPtr wParam, IntPtr lParam)
        {
            if (code < 0 || !active) return Native.CallNextHookEx(IntPtr.Zero, code, wParam, lParam);
            var m = (Native.MSLLHOOKSTRUCT)Marshal.PtrToStructure(lParam, typeof(Native.MSLLHOOKSTRUCT));
            if ((m.flags & 1) != 0) return Native.CallNextHookEx(IntPtr.Zero, code, wParam, lParam);   // injected
            int msg = wParam.ToInt32();
            int hi = (short)((m.mouseData >> 16) & 0xFFFF);
            switch (msg)
            {
                case WM_MOUSEMOVE:
                    // the pointer is held still, so the asked-for position minus the anchor is the movement
                    link.Mouse(m.pt.X - anchor.X, m.pt.Y - anchor.Y, 0, 0, buttons);
                    break;
                case WM_LBUTTONDOWN: buttons |= 1; link.Mouse(0, 0, 0, 0, buttons); break;
                case WM_LBUTTONUP: buttons &= ~1; link.Mouse(0, 0, 0, 0, buttons); break;
                case WM_RBUTTONDOWN: buttons |= 2; link.Mouse(0, 0, 0, 0, buttons); break;
                case WM_RBUTTONUP: buttons &= ~2; link.Mouse(0, 0, 0, 0, buttons); break;
                case WM_MBUTTONDOWN: buttons |= 4; link.Mouse(0, 0, 0, 0, buttons); break;
                case WM_MBUTTONUP: buttons &= ~4; link.Mouse(0, 0, 0, 0, buttons); break;
                case WM_XBUTTONDOWN: buttons |= hi == 1 ? 8 : 16; link.Mouse(0, 0, 0, 0, buttons); break;
                case WM_XBUTTONUP: buttons &= ~(hi == 1 ? 8 : 16); link.Mouse(0, 0, 0, 0, buttons); break;
                case WM_MOUSEWHEEL:
                    wheelRemainder += hi;
                    int steps = wheelRemainder / 120;
                    wheelRemainder -= steps * 120;
                    if (steps != 0) link.Mouse(0, 0, steps, 0, buttons);
                    break;
                case WM_MOUSEHWHEEL:
                    panRemainder += hi;
                    int pan = panRemainder / 120;
                    panRemainder -= pan * 120;
                    if (pan != 0) link.Mouse(0, 0, 0, pan, buttons);
                    break;
            }
            return (IntPtr)1;
        }

        public void Dispose()
        {
            Native.UnhookWindowsHookEx(keyHook);
            Native.UnhookWindowsHookEx(mouseHook);
        }
    }

    /** Windows virtual-key codes to USB HID keyboard usages. */
    static class Keys
    {
        public static int Modifier(int vk)
        {
            switch (vk)
            {
                case 0xA2: return 0x01;   // left Ctrl
                case 0xA0: return 0x02;   // left Shift
                case 0xA4: return 0x04;   // left Alt
                case 0x5B: return 0x08;   // left Win -> Meta
                case 0xA3: return 0x10;   // right Ctrl
                case 0xA1: return 0x20;   // right Shift
                case 0xA5: return 0x40;   // right Alt (AltGr)
                case 0x5C: return 0x80;   // right Win
                default: return 0;
            }
        }

        public static byte Usage(int vk, bool extended)
        {
            if (vk >= 0x41 && vk <= 0x5A) return (byte)(0x04 + vk - 0x41);   // A-Z
            if (vk >= 0x31 && vk <= 0x39) return (byte)(0x1E + vk - 0x31);   // 1-9
            if (vk == 0x30) return 0x27;                                      // 0
            if (vk >= 0x70 && vk <= 0x7B) return (byte)(0x3A + vk - 0x70);   // F1-F12
            if (vk >= 0x61 && vk <= 0x69) return (byte)(0x59 + vk - 0x61);   // numpad 1-9
            switch (vk)
            {
                case 0x0D: return (byte)(extended ? 0x58 : 0x28);   // Enter / numpad Enter
                case 0x1B: return 0x29;   // Esc
                case 0x08: return 0x2A;   // Backspace
                case 0x09: return 0x2B;   // Tab
                case 0x20: return 0x2C;   // Space
                case 0xBD: return 0x2D;   // -
                case 0xBB: return 0x2E;   // =
                case 0xDB: return 0x2F;   // [
                case 0xDD: return 0x30;   // ]
                case 0xDC: return 0x31;   // backslash
                case 0xBA: return 0x33;   // ;
                case 0xDE: return 0x34;   // '
                case 0xC0: return 0x35;   // `
                case 0xBC: return 0x36;   // ,
                case 0xBE: return 0x37;   // .
                case 0xBF: return 0x38;   // /
                case 0x14: return 0x39;   // Caps Lock
                case 0x2C: return 0x46;   // Print Screen
                case 0x91: return 0x47;   // Scroll Lock
                case 0x13: return 0x48;   // Pause
                case 0x2D: return 0x49;   // Insert
                case 0x24: return 0x4A;   // Home
                case 0x21: return 0x4B;   // Page Up
                case 0x2E: return 0x4C;   // Delete
                case 0x23: return 0x4D;   // End
                case 0x22: return 0x4E;   // Page Down
                case 0x27: return 0x4F;   // Right
                case 0x25: return 0x50;   // Left
                case 0x28: return 0x51;   // Down
                case 0x26: return 0x52;   // Up
                case 0x90: return 0x53;   // Num Lock
                case 0x6F: return 0x54;   // numpad /
                case 0x6A: return 0x55;   // numpad *
                case 0x6D: return 0x56;   // numpad -
                case 0x6B: return 0x57;   // numpad +
                case 0x60: return 0x62;   // numpad 0
                case 0x6E: return 0x63;   // numpad .
                case 0xE2: return 0x64;   // the extra \ key on some layouts
                case 0x5D: return 0x65;   // Menu
                case 0xAD: return 0x7F;   // Mute
                case 0xAF: return 0x80;   // Volume up
                case 0xAE: return 0x81;   // Volume down
                default: return 0;
            }
        }
    }

    static class Native
    {
        public delegate IntPtr HookProc(int code, IntPtr wParam, IntPtr lParam);

        [StructLayout(LayoutKind.Sequential)]
        public struct KBDLLHOOKSTRUCT { public uint vkCode, scanCode, flags, time; public IntPtr extra; }

        [StructLayout(LayoutKind.Sequential)]
        public struct POINT { public int X, Y; }

        [StructLayout(LayoutKind.Sequential)]
        public struct MSLLHOOKSTRUCT { public POINT pt; public uint mouseData, flags, time; public IntPtr extra; }

        [DllImport("user32.dll", SetLastError = true)]
        public static extern IntPtr SetWindowsHookEx(int id, HookProc proc, IntPtr module, uint thread);
        [DllImport("user32.dll")] public static extern bool UnhookWindowsHookEx(IntPtr hook);
        [DllImport("user32.dll")] public static extern IntPtr CallNextHookEx(IntPtr hook, int code, IntPtr w, IntPtr l);
        [DllImport("kernel32.dll")] public static extern IntPtr GetModuleHandle(string name);
        [DllImport("user32.dll")] public static extern bool SetCursorPos(int x, int y);
        [DllImport("user32.dll")] public static extern void keybd_event(byte vk, byte scan, uint flags, UIntPtr extra);
        [DllImport("user32.dll")] public static extern bool SetProcessDPIAware();
        [DllImport("gdi32.dll")] public static extern IntPtr CreateRoundRectRgn(int l, int t, int r, int b, int w, int h);
    }
}
