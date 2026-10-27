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
        foreach (var gone in cur.Where(a => !next.Contains(a)).ToList()) Win.Key(gone, false);
        foreach (var added in next.Where(b => !cur.Contains(b)).ToList()) Win.Key(added, true);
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

/// <summary>Convierte el mando en teclado y mouse (no necesita ningún driver). Se configura en mapeo.txt.</summary>
class PadKm : IDisposable
{
    public int Map;
    static readonly int[] SEQ = { 0, 1, -1, 2, 3, -1, 4, 5, 11, 12, 6, 7, 10, 8, 9 };
    readonly Dictionary<string, string> map = new();
    HashSet<string> cur = new();
    volatile float rsx;
    volatile float rsy;
    bool rightMouse = true;
    float sens = 12f;
    float accX, accY;
    readonly System.Threading.Timer timer;

    const string DEFAULTS = """
# MandoBT-Pro: mapeo del mando a teclado y mouse (modo sin driver)
# Formato:  ENTRADA=TECLA
# TECLA puede ser: una letra, un numero, SPACE, ENTER, ESC, TAB, SHIFT, CTRL, ALT,
# UP, DOWN, LEFT, RIGHT, BACKSPACE, DELETE, F1 a F12, MOUSE1 (clic izq), MOUSE2 (clic der), MOUSE3 (medio)
# Despues de cambiar este archivo, cierra y vuelve a abrir MandoBT-Pro.exe

A=SPACE
B=C
X=R
Y=E
LB=Q
RB=F
LT=MOUSE2
RT=MOUSE1
BACK=TAB
START=ESC
HOME=M
L3=SHIFT
R3=V
DPAD_UP=UP
DPAD_DOWN=DOWN
DPAD_LEFT=LEFT
DPAD_RIGHT=RIGHT
LSTICK_UP=W
LSTICK_DOWN=S
LSTICK_LEFT=A
LSTICK_RIGHT=D

# Palanca derecha: MOUSE (mueve el cursor / la mira) u OFF
RSTICK=MOUSE
# Velocidad de la mira con la palanca derecha (numero, por ejemplo 6 a 25)
MOUSE_SENS=12
""";

    public PadKm()
    {
        LoadConfig();
        timer = new System.Threading.Timer(_ => Tick(), null, 0, 8);
    }

    void LoadConfig()
    {
        string path = Path.Combine(Path.GetDirectoryName(Environment.ProcessPath) ?? ".", "mapeo.txt");
        string text = null;
        try
        {
            if (!File.Exists(path)) File.WriteAllText(path, DEFAULTS.Replace("\r\n", "\n").Replace("\n", "\r\n"));
            text = File.ReadAllText(path);
        }
        catch { }
        if (text == null) text = DEFAULTS;
        foreach (var raw in text.Split('\n'))
        {
            var line = raw.Trim();
            if (line.Length == 0 || line[0] == '#') continue;
            int i = line.IndexOf('=');
            if (i <= 0) continue;
            string name = line.Substring(0, i).Trim().ToUpperInvariant();
            string val = line.Substring(i + 1).Trim();
            if (name == "RSTICK") rightMouse = val.ToUpperInvariant() == "MOUSE";
            else if (name == "MOUSE_SENS")
            {
                if (float.TryParse(val, System.Globalization.NumberStyles.Float, System.Globalization.CultureInfo.InvariantCulture, out float sv)) sens = sv;
            }
            else map[name] = val;
        }
    }

    static int ParseKey(string k)
    {
        k = k.Trim().ToUpperInvariant();
        if (k.Length == 1 && k[0] >= 'A' && k[0] <= 'Z') return k[0];
        if (k.Length == 1 && k[0] >= '0' && k[0] <= '9') return k[0];
        if (k.Length >= 2 && k[0] == 'F' && int.TryParse(k.Substring(1), out int f) && f >= 1 && f <= 12) return 0x6F + f;
        switch (k)
        {
            case "SPACE": return 0x20;
            case "ENTER": return 0x0D;
            case "ESC": return 0x1B;
            case "TAB": return 0x09;
            case "SHIFT": return 0xA0;
            case "CTRL": return 0xA2;
            case "ALT": return 0xA4;
            case "UP": return 0x26;
            case "DOWN": return 0x28;
            case "LEFT": return 0x25;
            case "RIGHT": return 0x27;
            case "BACKSPACE": return 0x08;
            case "DELETE": return 0x2E;
            default: return 0;
        }
    }

    void Press(string input, bool down)
    {
        if (!map.TryGetValue(input, out var target)) return;
        string t = target.ToUpperInvariant();
        if (t.StartsWith("MOUSE"))
        {
            int n = t == "MOUSE1" ? 0 : t == "MOUSE2" ? 1 : t == "MOUSE3" ? 2 : -1;
            if (n >= 0) Win.Button(n, down);
        }
        else
        {
            int vk = ParseKey(t);
            if (vk != 0) Win.Key(vk, down);
        }
    }

    void Tick()
    {
        if (!rightMouse) return;
        float x = rsx, y = rsy;
        float m = (float)Math.Sqrt(x * x + y * y);
        if (m < 0.15f) { accX = 0; accY = 0; return; }
        accX += x * sens;
        accY += y * sens;
        int ix = (int)accX, iy = (int)accY;
        if (ix != 0 || iy != 0)
        {
            accX -= ix;
            accY -= iy;
            Win.Move(ix, iy);
        }
    }

    bool B(int buttons, int idx)
    {
        int bit = Map == 1 ? SEQ[idx] : idx;
        return bit >= 0 && ((buttons >> bit) & 1) != 0;
    }

    public void Apply(byte[] p)
    {
        int buttons = p[0] | (p[1] << 8);
        int hat = p[2] & 0x0F;
        var act = new HashSet<string>();
        if (B(buttons, 0)) act.Add("A");
        if (B(buttons, 1)) act.Add("B");
        if (B(buttons, 3)) act.Add("X");
        if (B(buttons, 4)) act.Add("Y");
        if (B(buttons, 6)) act.Add("LB");
        if (B(buttons, 7)) act.Add("RB");
        if (B(buttons, 10)) act.Add("BACK");
        if (B(buttons, 11)) act.Add("START");
        if (B(buttons, 12)) act.Add("HOME");
        if (B(buttons, 13)) act.Add("L3");
        if (B(buttons, 14)) act.Add("R3");
        if (hat == 7 || hat == 0 || hat == 1) act.Add("DPAD_UP");
        if (hat == 1 || hat == 2 || hat == 3) act.Add("DPAD_RIGHT");
        if (hat == 3 || hat == 4 || hat == 5) act.Add("DPAD_DOWN");
        if (hat == 5 || hat == 6 || hat == 7) act.Add("DPAD_LEFT");
        float lx = ((sbyte)p[3]) / 127f;
        float ly = ((sbyte)p[4]) / 127f;
        if (ly < -0.45f) act.Add("LSTICK_UP");
        if (ly > 0.45f) act.Add("LSTICK_DOWN");
        if (lx < -0.45f) act.Add("LSTICK_LEFT");
        if (lx > 0.45f) act.Add("LSTICK_RIGHT");
        if (p[7] > 100 || B(buttons, 9)) act.Add("RT");
        if (p[8] > 100 || B(buttons, 8)) act.Add("LT");
        rsx = ((sbyte)p[5]) / 127f;
        rsy = ((sbyte)p[6]) / 127f;
        foreach (var gone in cur.Where(a => !act.Contains(a)).ToList()) Press(gone, false);
        foreach (var added in act.Where(b => !cur.Contains(b)).ToList()) Press(added, true);
        cur = act;
    }

    public void ReleaseAll()
    {
        foreach (var n in cur.ToList()) Press(n, false);
        cur.Clear();
        rsx = 0;
        rsy = 0;
    }

    public void Dispose() { timer.Dispose(); }
}

/// <summary>Joystick genérico virtual con vJoy (funciona en Windows 7 con vJoy 2.1.8).</summary>
class PadVJoy : IDisposable
{
    [DllImport("vJoyInterface.dll", CallingConvention = CallingConvention.Cdecl)]
    static extern bool vJoyEnabled();
    [DllImport("vJoyInterface.dll", CallingConvention = CallingConvention.Cdecl)]
    static extern int GetVJDStatus(uint rID);
    [DllImport("vJoyInterface.dll", CallingConvention = CallingConvention.Cdecl)]
    static extern bool AcquireVJD(uint rID);
    [DllImport("vJoyInterface.dll", CallingConvention = CallingConvention.Cdecl)]
    static extern void RelinquishVJD(uint rID);
    [DllImport("vJoyInterface.dll", CallingConvention = CallingConvention.Cdecl)]
    static extern bool ResetVJD(uint rID);
    [DllImport("vJoyInterface.dll", CallingConvention = CallingConvention.Cdecl)]
    static extern bool SetAxis(int value, uint rID, uint axis);
    [DllImport("vJoyInterface.dll", CallingConvention = CallingConvention.Cdecl)]
    static extern bool SetBtn(bool value, uint rID, byte nBtn);
    [DllImport("vJoyInterface.dll", CallingConvention = CallingConvention.Cdecl)]
    static extern bool SetContPov(int value, uint rID, byte nPov);

    const uint ID = 1;
    public bool Ok;
    public string Error;
    public int Map;
    static readonly int[] SEQ = { 0, 1, -1, 2, 3, -1, 4, 5, 11, 12, 6, 7, 10, 8, 9 };
    readonly bool[] btn = new bool[16];
    readonly int[] ax = new int[6];
    int lastPov = -2;

    public void Start()
    {
        try
        {
            foreach (var d in new[] { @"C:\Program Files\vJoy\x64", @"C:\Program Files\vJoy\x86", @"C:\Program Files (x86)\vJoy\x86" })
            {
                string f = Path.Combine(d, "vJoyInterface.dll");
                if (File.Exists(f) && NativeLibrary.TryLoad(f, out _)) break;
            }
            if (!vJoyEnabled()) { Error = "vJoy no está instalado o no está activado"; return; }
            int st = GetVJDStatus(ID);
            if (st == 3) { Error = "no existe el dispositivo vJoy 1 (ábrelo en «Configure vJoy»)"; return; }
            if (st == 2) { Error = "el dispositivo vJoy 1 está ocupado por otro programa"; return; }
            if (st != 0 && !AcquireVJD(ID)) { Error = "no se pudo tomar el dispositivo vJoy 1"; return; }
            ResetVJD(ID);
            Array.Fill(ax, -1);
            Ok = true;
        }
        catch (DllNotFoundException) { Error = "no se encontró vJoyInterface.dll (instala vJoy)"; }
        catch (BadImageFormatException) { Error = "vJoy es de otra arquitectura (32 o 64 bits)"; }
        catch (Exception ex) { Error = ex.Message; }
    }

    bool B(int buttons, int idx)
    {
        int bit = Map == 1 ? SEQ[idx] : idx;
        return bit >= 0 && ((buttons >> bit) & 1) != 0;
    }

    static int St(byte b) => (((sbyte)b) + 127) * 32767 / 254;
    static int Tr(int v) => v * 32767 / 255;

    void Btn(int n, bool on)
    {
        if (btn[n] != on) { btn[n] = on; SetBtn(on, ID, (byte)n); }
    }

    void Axis(int i, uint usage, int v)
    {
        if (ax[i] != v) { ax[i] = v; SetAxis(v, ID, usage); }
    }

    public void Apply(byte[] p)
    {
        if (!Ok) return;
        int buttons = p[0] | (p[1] << 8);
        int hat = p[2] & 0x0F;
        Btn(1, B(buttons, 0));
        Btn(2, B(buttons, 1));
        Btn(3, B(buttons, 3));
        Btn(4, B(buttons, 4));
        Btn(5, B(buttons, 6));
        Btn(6, B(buttons, 7));
        Btn(7, B(buttons, 10));
        Btn(8, B(buttons, 11));
        Btn(9, B(buttons, 13));
        Btn(10, B(buttons, 14));
        Btn(11, B(buttons, 12));
        int lt = p[8] > 0 ? p[8] : (B(buttons, 8) ? 255 : 0);
        int rt = p[7] > 0 ? p[7] : (B(buttons, 9) ? 255 : 0);
        Btn(12, lt > 100);
        Btn(13, rt > 100);
        int pov = hat <= 7 ? hat * 4500 : -1;
        if (pov != lastPov) { lastPov = pov; SetContPov(pov, ID, 1); }
        Axis(0, 0x30, St(p[3]));
        Axis(1, 0x31, St(p[4]));
        Axis(2, 0x33, St(p[5]));
        Axis(3, 0x34, St(p[6]));
        Axis(4, 0x32, Tr(lt));
        Axis(5, 0x35, Tr(rt));
    }

    public void Reset()
    {
        if (!Ok) return;
        Apply(new byte[] { 0, 0, 8, 0, 0, 0, 0, 0, 0 });
    }

    public void Dispose()
    {
        if (Ok)
        {
            try { RelinquishVJD(ID); } catch { }
            Ok = false;
        }
    }
}

class MainForm : Form
{
    const int PORT = 38400;

    readonly Label lblStatus;
    readonly TextBox log;
    readonly CheckBox chkKm, chkPad, chkPadKm, chkVJoy;
    readonly ComboBox cmbMap;
    readonly Thread worker;
    readonly KbState kb = new();
    readonly MouseState ms = new();
    readonly PadState pad = new();
    readonly PadKm padKm = new();
    readonly PadVJoy vjoy = new();
    volatile bool padAsKm;
    volatile bool useVJoy;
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
        var opts = new FlowLayoutPanel { Dock = DockStyle.Top, Height = 104, Padding = new Padding(6) };
        chkKm = new CheckBox { Text = "Teclado y mouse", Checked = true, AutoSize = true };
        chkPad = new CheckBox { Text = "Mando virtual (Xbox 360)", Checked = true, AutoSize = true };
        chkPadKm = new CheckBox { Text = "Mando como teclado y mouse (sin driver)", AutoSize = true };
        chkVJoy = new CheckBox { Text = "Mando genérico (vJoy, Windows 7)", AutoSize = true };
        cmbMap = new ComboBox { DropDownStyle = ComboBoxStyle.DropDownList, Width = 230 };
        cmbMap.Items.AddRange(new object[] { "Botones: numeración Android", "Botones: numeración secuencial" });
        cmbMap.SelectedIndex = 0;
        chkKm.CheckedChanged += (s, e) => useKm = chkKm.Checked;
        chkPad.CheckedChanged += (s, e) => usePad = chkPad.Checked;
        chkPadKm.CheckedChanged += (s, e) => { padAsKm = chkPadKm.Checked; if (!padAsKm) padKm.ReleaseAll(); };
        chkVJoy.CheckedChanged += (s, e) =>
        {
            if (chkVJoy.Checked && !vjoy.Ok)
            {
                vjoy.Start();
                if (!vjoy.Ok)
                {
                    Log("vJoy no disponible: " + vjoy.Error);
                    chkVJoy.Checked = false;
                    return;
                }
            }
            useVJoy = chkVJoy.Checked;
            if (!useVJoy) vjoy.Reset();
        };
        cmbMap.SelectedIndexChanged += (s, e) => map = cmbMap.SelectedIndex;
        opts.Controls.AddRange(new Control[] { chkKm, chkPad, chkPadKm, chkVJoy, cmbMap });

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
        {
            Log("No hay mando Xbox virtual (falta el driver ViGEmBus o Windows no lo soporta): " + pad.Error);
            vjoy.Start();
            if (vjoy.Ok)
            {
                chkVJoy.Checked = true;
                Log("Usando mando genérico vJoy (dispositivo 1).");
            }
            else
            {
                chkPadKm.Checked = true;
                Log("vJoy no disponible: " + vjoy.Error);
                Log("Se activó «Mando como teclado y mouse». Edita mapeo.txt (junto al .exe) para cambiar las teclas.");
            }
        }

        worker = new Thread(Run) { IsBackground = true };
        Shown += (s, e) => worker.Start();
        FormClosing += (s, e) =>
        {
            stop = true;
            try { cur?.Close(); } catch { }
            kb.ReleaseAll();
            ms.ReleaseAll();
            padKm.ReleaseAll();
            padKm.Dispose();
            vjoy.Dispose();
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
        vjoy.Reset();
        padKm.ReleaseAll();
    }

    void Dispatch(byte id, byte[] p)
    {
        if (id == 1 && p.Length >= 8 && useKm) kb.Apply(p);
        else if (id == 2 && p.Length >= 4 && useKm) ms.Apply(p);
        else if (id == 3 && p.Length >= 9)
        {
            if (padAsKm) { padKm.Map = map; padKm.Apply(p); }
            else if (useVJoy) { vjoy.Map = map; vjoy.Apply(p); }
            else if (usePad) { pad.Map = map; pad.Apply(p); }
        }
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
