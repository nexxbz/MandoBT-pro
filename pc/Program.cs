using System.Diagnostics;
using System.Net.Sockets;
using System.Runtime.InteropServices;
using System.Text;
using Nefarius.ViGEm.Client;
using Nefarius.ViGEm.Client.Targets;
using Nefarius.ViGEm.Client.Targets.Xbox360;

namespace MandoBTPro;

static class Program
{
    [STAThread]
    static void Main()
    {
        ApplicationConfiguration.Initialize();
        Application.Run(new MainForm());
    }
}

/// <summary>Inyección de teclado y mouse en Windows con SendInput.</summary>
static class Win
{
    [StructLayout(LayoutKind.Sequential)]
    struct MOUSEINPUT { public int dx; public int dy; public uint mouseData; public uint dwFlags; public uint time; public IntPtr dwExtraInfo; }

    [StructLayout(LayoutKind.Sequential)]
    struct KEYBDINPUT { public ushort wVk; public ushort wScan; public uint dwFlags; public uint time; public IntPtr dwExtraInfo; }

    [StructLayout(LayoutKind.Explicit)]
    struct InputUnion
    {
        [FieldOffset(0)] public MOUSEINPUT mi;
        [FieldOffset(0)] public KEYBDINPUT ki;
    }

    [StructLayout(LayoutKind.Sequential)]
    struct INPUT { public uint type; public InputUnion u; }

    [DllImport("user32.dll", SetLastError = true)]
    static extern uint SendInput(uint n, INPUT[] inputs, int size);

    [DllImport("user32.dll")]
    static extern uint MapVirtualKey(uint code, uint type);

    const uint KEYEVENTF_EXTENDEDKEY = 1, KEYEVENTF_KEYUP = 2, KEYEVENTF_SCANCODE = 8;
    const uint MOUSEEVENTF_MOVE = 1, LEFTDOWN = 2, LEFTUP = 4, RIGHTDOWN = 8, RIGHTUP = 0x10,
               MIDDLEDOWN = 0x20, MIDDLEUP = 0x40, WHEEL = 0x800;

    public static void Key(int vk, bool down)
    {
        uint scan = MapVirtualKey((uint)vk, 0);
        uint flags = KEYEVENTF_SCANCODE | (down ? 0u : KEYEVENTF_KEYUP);
        if (vk == 0x25 || vk == 0x26 || vk == 0x27 || vk == 0x28 || vk == 0x2E || vk == 0x5B ||
            vk == 0x21 || vk == 0x22 || vk == 0x23 || vk == 0x24 || vk == 0x2D)
            flags |= KEYEVENTF_EXTENDEDKEY;
        var i = new INPUT { type = 1 };
        i.u.ki = new KEYBDINPUT { wVk = 0, wScan = (ushort)scan, dwFlags = flags };
        SendInput(1, new[] { i }, Marshal.SizeOf<INPUT>());
    }

    static void Mouse(uint flags, int dx, int dy, uint data)
    {
        var i = new INPUT { type = 0 };
        i.u.mi = new MOUSEINPUT { dx = dx, dy = dy, mouseData = data, dwFlags = flags };
        SendInput(1, new[] { i }, Marshal.SizeOf<INPUT>());
    }

    public static void Move(int dx, int dy) => Mouse(MOUSEEVENTF_MOVE, dx, dy, 0);

    public static void Wheel(int notches) => Mouse(WHEEL, 0, 0, unchecked((uint)(notches * 120)));

    public static void Button(int bit, bool down)
    {
        switch (bit)
        {
            case 0: Mouse(down ? LEFTDOWN : LEFTUP, 0, 0, 0); break;
            case 1: Mouse(down ? RIGHTDOWN : RIGHTUP, 0, 0, 0); break;
            case 2: Mouse(down ? MIDDLEDOWN : MIDDLEUP, 0, 0, 0); break;
        }
    }

    /// <summary>Código de uso HID (teclado) a tecla virtual de Windows.</summary>
    public static int HidToVk(int u)
    {
        if (u >= 0x04 && u <= 0x1D) return 0x41 + (u - 0x04);
        if (u >= 0x1E && u <= 0x26) return 0x31 + (u - 0x1E);
        if (u == 0x27) return 0x30;
        if (u >= 0x3A && u <= 0x45) return 0x70 + (u - 0x3A);
        switch (u)
        {
            case 0x28: return 0x0D;
            case 0x29: return 0x1B;
            case 0x2A: return 0x08;
            case 0x2B: return 0x09;
            case 0x2C: return 0x20;
            case 0x2D: return 0xBD;
            case 0x2E: return 0xBB;
            case 0x2F: return 0xDB;
            case 0x30: return 0xDD;
            case 0x31: return 0xDC;
            case 0x33: return 0xBA;
            case 0x34: return 0xDE;
            case 0x35: return 0xC0;
            case 0x36: return 0xBC;
            case 0x37: return 0xBE;
            case 0x38: return 0xBF;
            case 0x39: return 0x14;
            case 0x4C: return 0x2E;
            case 0x4F: return 0x27;
            case 0x50: return 0x25;
            case 0x51: return 0x28;
            case 0x52: return 0x26;
            default: return 0;
        }
    }
}

class KbState
{
    HashSet<int> cur = new();

    public void Apply(byte[] p)
    {
        var next = new HashSet<int>();
        int mods = p[0];
        if ((mods & 1) != 0) next.Add(0xA2);
        if ((mods & 2) != 0) next.Add(0xA0);
        if ((mods & 4) != 0) next.Add(0xA4);
        if ((mods & 8) != 0) next.Add(0x5B);
        for (int i = 2; i < 8; i++)
        {
            int vk = Win.HidToVk(p[i]);
            if (vk != 0) next.Add(vk);
        }
        foreach (var k in cur.Where(k => !next.Contains(k)).ToList()) Win.Key(k, false);
        foreach (var k in next.Where(k => !cur.Contains(k)).ToList()) Win.Key(k, true);
        cur = next;
    }

    public void ReleaseAll()
    {
        foreach (var k in cur) Win.Key(k, false);
        cur.Clear();
    }
}

class MouseState
{
    int btn;

    public void Apply(byte[] p)
    {
        int b = p[0] & 7;
        int dx = (sbyte)p[1], dy = (sbyte)p[2], w = (sbyte)p[3];
        for (int bit = 0; bit < 3; bit++)
        {
            bool was = ((btn >> bit) & 1) != 0, now = ((b >> bit) & 1) != 0;
            if (was != now) Win.Button(bit, now);
        }
        btn = b;
        if (dx != 0 || dy != 0) Win.Move(dx, dy);
        if (w != 0) Win.Wheel(w);
    }

    public void ReleaseAll()
    {
        for (int bit = 0; bit < 3; bit++)
            if (((btn >> bit) & 1) != 0) Win.Button(bit, false);
        btn = 0;
    }
}

/// <summary>Mando virtual Xbox 360 (necesita el driver ViGEmBus).</summary>
class PadState : IDisposable
{
    ViGEmClient client;
    IXbox360Controller pad;
    public string Error;
    public int Map;
    static readonly int[] SEQ = { 0, 1, -1, 2, 3, -1, 4, 5, 11, 12, 6, 7, 10, 8, 9 };

    public void Start()
    {
        try
        {
            client = new ViGEmClient();
            pad = client.CreateXbox360Controller();
            pad.AutoSubmitReport = false;
            pad.Connect();
        }
        catch (Exception ex)
        {
            Error = ex.Message;
            pad = null;
        }
    }

    bool B(int buttons, int idx)
    {
        int bit = Map == 1 ? SEQ[idx] : idx;
        return bit >= 0 && ((buttons >> bit) & 1) != 0;
    }

    static short Ax(byte b, bool invert)
    {
        int v = (sbyte)b * 258;
        if (invert) v = -v;
        return (short)Math.Clamp(v, -32767, 32767);
    }

    public void Apply(byte[] p)
    {
        if (pad == null) return;
        int buttons = p[0] | (p[1] << 8);
        int hat = p[2] & 0x0F;

        pad.SetButtonState(Xbox360Button.A, B(buttons, 0));
        pad.SetButtonState(Xbox360Button.B, B(buttons, 1));
        pad.SetButtonState(Xbox360Button.X, B(buttons, 3));
        pad.SetButtonState(Xbox360Button.Y, B(buttons, 4));
        pad.SetButtonState(Xbox360Button.LeftShoulder, B(buttons, 6));
        pad.SetButtonState(Xbox360Button.RightShoulder, B(buttons, 7));
        pad.SetButtonState(Xbox360Button.Back, B(buttons, 10));
        pad.SetButtonState(Xbox360Button.Start, B(buttons, 11));
        pad.SetButtonState(Xbox360Button.Guide, B(buttons, 12));
        pad.SetButtonState(Xbox360Button.LeftThumb, B(buttons, 13));
        pad.SetButtonState(Xbox360Button.RightThumb, B(buttons, 14));

        pad.SetButtonState(Xbox360Button.Up, hat == 7 || hat == 0 || hat == 1);
        pad.SetButtonState(Xbox360Button.Right, hat == 1 || hat == 2 || hat == 3);
        pad.SetButtonState(Xbox360Button.Down, hat == 3 || hat == 4 || hat == 5);
        pad.SetButtonState(Xbox360Button.Left, hat == 5 || hat == 6 || hat == 7);

        pad.SetAxisValue(Xbox360Axis.LeftThumbX, Ax(p[3], false));
        pad.SetAxisValue(Xbox360Axis.LeftThumbY, Ax(p[4], true));
        pad.SetAxisValue(Xbox360Axis.RightThumbX, Ax(p[5], false));
        pad.SetAxisValue(Xbox360Axis.RightThumbY, Ax(p[6], true));

        byte rt = p[7] > 0 ? p[7] : (B(buttons, 9) ? (byte)255 : (byte)0);
        byte lt = p[8] > 0 ? p[8] : (B(buttons, 8) ? (byte)255 : (byte)0);
        pad.SetSliderValue(Xbox360Slider.LeftTrigger, lt);
        pad.SetSliderValue(Xbox360Slider.RightTrigger, rt);
        pad.SubmitReport();
    }

    public void Reset() => Apply(new byte[] { 0, 0, 8, 0, 0, 0, 0, 0, 0 });

    public void Dispose()
    {
        try { pad?.Disconnect(); } catch { }
        try { client?.Dispose(); } catch { }
    }
}

class MainForm : Form
{
    const int PORT = 38400;

    readonly Label lblStatus;
    readonly TextBox log;
    readonly CheckBox chkKm, chkPad;
    readonly ComboBox cmbMap;
    readonly Thread worker;
    readonly KbState kb = new();
    readonly MouseState ms = new();
    readonly PadState pad = new();
    volatile bool stop;
    volatile bool useKm = true;
    volatile bool usePad = true;
    volatile int map;
    TcpClient cur;

    public MainForm()
    {
        Text = "MandoBT-Pro";
        Width = 600;
        Height = 440;
        StartPosition = FormStartPosition.CenterScreen;

        lblStatus = new Label
        {
            Text = "Iniciando…",
            Dock = DockStyle.Top,
            Height = 44,
            Font = new Font("Segoe UI", 13f, FontStyle.Bold),
            Padding = new Padding(8, 10, 0, 0)
        };
        var opts = new FlowLayoutPanel { Dock = DockStyle.Top, Height = 44, Padding = new Padding(6) };
        chkKm = new CheckBox { Text = "Teclado y mouse", Checked = true, AutoSize = true };
        chkPad = new CheckBox { Text = "Mando virtual (Xbox 360)", Checked = true, AutoSize = true };
        cmbMap = new ComboBox { DropDownStyle = ComboBoxStyle.DropDownList, Width = 230 };
        cmbMap.Items.AddRange(new object[] { "Botones: numeración Android", "Botones: numeración secuencial" });
        cmbMap.SelectedIndex = 0;
        chkKm.CheckedChanged += (s, e) => useKm = chkKm.Checked;
        chkPad.CheckedChanged += (s, e) => usePad = chkPad.Checked;
        cmbMap.SelectedIndexChanged += (s, e) => map = cmbMap.SelectedIndex;
        opts.Controls.AddRange(new Control[] { chkKm, chkPad, cmbMap });

        log = new TextBox
        {
            Multiline = true,
            ReadOnly = true,
            ScrollBars = ScrollBars.Vertical,
            Dock = DockStyle.Fill,
            Font = new Font("Consolas", 9f)
        };
        Controls.Add(log);
        Controls.Add(opts);
        Controls.Add(lblStatus);

        pad.Start();
        if (pad.Error != null)
            Log("Mando virtual no disponible. Instala ViGEmBus para usarlo (" + pad.Error + "). Teclado y mouse sí funcionan.");

        worker = new Thread(Run) { IsBackground = true };
        Shown += (s, e) => worker.Start();
        FormClosing += (s, e) =>
        {
            stop = true;
            try { cur?.Close(); } catch { }
            kb.ReleaseAll();
            ms.ReleaseAll();
            pad.Dispose();
        };
    }

    void Log(string m)
    {
        void Add() { log.AppendText(DateTime.Now.ToString("HH:mm:ss") + "  " + m + "\r\n"); }
        if (IsHandleCreated && InvokeRequired) BeginInvoke((Action)Add); else Add();
    }

    void SetStatus(string s)
    {
        if (IsHandleCreated) BeginInvoke((Action)(() => lblStatus.Text = s));
    }

    static string FindAdb()
    {
        string dir = Path.GetDirectoryName(Environment.ProcessPath) ?? ".";
        string a = Path.Combine(dir, "platform-tools", "adb.exe");
        if (File.Exists(a)) return a;
        a = Path.Combine(dir, "adb.exe");
        if (File.Exists(a)) return a;
        return "adb";
    }

    static string AdbForward()
    {
        try
        {
            var psi = new ProcessStartInfo(FindAdb(), "forward tcp:" + PORT + " tcp:" + PORT)
            {
                CreateNoWindow = true,
                UseShellExecute = false,
                RedirectStandardOutput = true,
                RedirectStandardError = true
            };
            using var pr = Process.Start(psi);
            string o = pr.StandardOutput.ReadToEnd() + pr.StandardError.ReadToEnd();
            if (!pr.WaitForExit(8000))
            {
                try { pr.Kill(); } catch { }
                return "adb no responde";
            }
            if (pr.ExitCode != 0) return o.Trim().Length > 0 ? o.Trim() : "error de adb";
            return null;
        }
        catch (Exception ex)
        {
            return "no se pudo ejecutar adb (" + ex.Message + ")";
        }
    }

    static void ReadExact(Stream s, byte[] buf, int n)
    {
        int o = 0;
        while (o < n)
        {
            int r = s.Read(buf, o, n - o);
            if (r <= 0) throw new EndOfStreamException();
            o += r;
        }
    }

    void ReleaseAll()
    {
        kb.ReleaseAll();
        ms.ReleaseAll();
        pad.Reset();
    }

    void Dispatch(byte id, byte[] p)
    {
        if (id == 1 && p.Length >= 8 && useKm) kb.Apply(p);
        else if (id == 2 && p.Length >= 4 && useKm) ms.Apply(p);
        else if (id == 3 && p.Length >= 9 && usePad) { pad.Map = map; pad.Apply(p); }
    }

    void Run()
    {
        string lastMsg = "";
        while (!stop)
        {
            try
            {
                SetStatus("Buscando teléfono por USB…");
                string err = AdbForward();
                if (err != null)
                {
                    SetStatus("Sin teléfono USB");
                    if (err != lastMsg) { Log(err); lastMsg = err; }
                    Thread.Sleep(2000);
                    continue;
                }
                using var tcp = new TcpClient();
                tcp.NoDelay = true;
                tcp.Connect("127.0.0.1", PORT);
                cur = tcp;
                var ns = tcp.GetStream();
                ns.Write(Encoding.ASCII.GetBytes("MBT1"));
                var hdr = new byte[2];
                ReadExact(ns, hdr, 2);
                SetStatus("Conectado por USB ✔");
                Log("Conectado al teléfono");
                lastMsg = "";
                while (!stop)
                {
                    var payload = new byte[hdr[1]];
                    ReadExact(ns, payload, payload.Length);
                    Dispatch(hdr[0], payload);
                    ReadExact(ns, hdr, 2);
                }
            }
            catch (Exception)
            {
                if (!stop)
                {
                    SetStatus("Abre MandoBT-Pro en el teléfono…");
                    if (lastMsg != "esperando") { Log("Esperando a la app del teléfono (ábrela y deja la pantalla encendida)"); lastMsg = "esperando"; }
                }
            }
            ReleaseAll();
            Thread.Sleep(1500);
        }
    }
}
