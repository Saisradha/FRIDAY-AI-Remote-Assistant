using System;
using System.Diagnostics;
using System.Drawing;
using System.Drawing.Imaging;
using System.Globalization;
using System.IO;
using System.Runtime.InteropServices;
using System.Text;
using System.Windows.Forms;

static class Desktop {
    [DllImport("user32.dll")] static extern IntPtr OpenInputDesktop(uint flags, bool inherit, uint access);
    [DllImport("user32.dll")] static extern bool CloseDesktop(IntPtr d);
    [DllImport("user32.dll", CharSet=CharSet.Unicode)] static extern bool GetUserObjectInformation(IntPtr d, int kind, StringBuilder value, int size, out int needed);
    [DllImport("user32.dll")] static extern bool SetProcessDPIAware();
    [DllImport("user32.dll")] static extern bool SetCursorPos(int x, int y);
    [DllImport("user32.dll")] static extern void mouse_event(uint flags, uint x, uint y, int data, UIntPtr extra);
    [StructLayout(LayoutKind.Sequential)] struct Keyboard { public ushort vk, scan; public uint flags, time; public UIntPtr extra; }
    [StructLayout(LayoutKind.Sequential)] struct Mouse { public int x,y; public uint data, flags, time; public UIntPtr extra; }
    [StructLayout(LayoutKind.Explicit)] struct Data { [FieldOffset(0)] public Keyboard k; [FieldOffset(0)] public Mouse m; }
    [StructLayout(LayoutKind.Sequential)] struct Input { public uint type; public Data data; }
    [DllImport("user32.dll")] static extern uint SendInput(uint n, Input[] input, int size);
    static Input Key(ushort value, bool unicode, bool up) {
        return new Input {type=1,data=new Data {k=new Keyboard { vk=unicode?(ushort)0:value,scan=unicode?value:(ushort)0,flags=(unicode?4U:0U)|(up?2U:0U)}}};
    }
    static void Keys(Input[] keys) {
        if (SendInput((uint)keys.Length,keys,Marshal.SizeOf(typeof(Input))) != keys.Length) throw new InvalidOperationException();
    }
    static bool OrdinaryDesktop() {
        IntPtr d=OpenInputDesktop(0,false,1);
        if(d==IntPtr.Zero) return false;
        try { int n; var name=new StringBuilder(128); return GetUserObjectInformation(d,2,name,256,out n) && name.ToString().Equals("Default",StringComparison.OrdinalIgnoreCase); }
        finally {CloseDesktop(d);}
    }
    static string Capture(Rectangle b) {
        double scale=Math.Min(1.0,1200.0/Math.Max(b.Width,b.Height));
        using (var original=new Bitmap(b.Width,b.Height,PixelFormat.Format24bppRgb))
        using (var small=new Bitmap(Math.Max(1,(int)(b.Width*scale)),Math.Max(1,(int)(b.Height*scale))))
        using (var buffer=new MemoryStream()) {
            using (var g=Graphics.FromImage(original)) g.CopyFromScreen(b.Location,Point.Empty,b.Size);
            using (var g=Graphics.FromImage(small)) g.DrawImage(original,0,0,small.Width,small.Height);
            small.Save(buffer,ImageFormat.Jpeg);
            return "JPEG "+Convert.ToBase64String(buffer.ToArray());
        }
    }
    static int Coord(string s) { int v=int.Parse(s,CultureInfo.InvariantCulture); if(v<0||v>10000) throw new ArgumentException(); return v; }
    static void PointAt(Rectangle bounds,int x,int y) {
        if(!SetCursorPos(bounds.Left+(int)((bounds.Width-1L)*x/10000),bounds.Top+(int)((bounds.Height-1L)*y/10000)))
            throw new InvalidOperationException();
    }
    static void Drag(Rectangle bounds,int x,int y,int targetX,int targetY) {
        if(x==targetX && y==targetY) throw new ArgumentException();
        PointAt(bounds,x,y);
        if(!OrdinaryDesktop()) throw new InvalidOperationException();
        try {
            mouse_event(2,0,0,0,UIntPtr.Zero);
            const int steps=8;
            for(int i=1;i<=steps;i++) {
                System.Threading.Thread.Sleep(20);
                if(!OrdinaryDesktop()) throw new InvalidOperationException();
                PointAt(bounds,x+(targetX-x)*i/steps,y+(targetY-y)*i/steps);
            }
        } finally { mouse_event(4,0,0,0,UIntPtr.Zero); }
    }
    static void Chord(string name) {
        ushort key, modifier=0;
        switch(name) {
            case "enter":key=13;break;case "escape":key=27;break;case "tab":key=9;break;
            case "backspace":key=8;break;case "left":key=37;break;case "up":key=38;break;
            case "right":key=39;break;case "down":key=40;break;case "home":key=36;break;
            case "end":key=35;break;case "pageup":key=33;break;case "pagedown":key=34;break;
            case "selectall":modifier=17;key=65;break;case "copy":modifier=17;key=67;break;
            case "paste":modifier=17;key=86;break;case "find":modifier=17;key=70;break;
            case "address":modifier=17;key=76;break;case "back":modifier=18;key=37;break;
            case "forward":modifier=18;key=39;break;case "parent":modifier=18;key=38;break;
            case "switch":modifier=18;key=9;break;case "explorer":modifier=91;key=69;break;
            default:throw new ArgumentException();
        }
        if(modifier==0){ Keys(new[]{Key(key,false,false),Key(key,false,true)});return; }
        try { Keys(new[]{Key(modifier,false,false),Key(key,false,false),Key(key,false,true),Key(modifier,false,true)}); }
        catch { Keys(new[]{Key(key,false,true),Key(modifier,false,true)}); throw; }
    }
    static string Run(string line) {
        if(!OrdinaryDesktop()) return "LOCKED";
        var p=line.Split(' ');
        Rectangle b=Screen.PrimaryScreen.Bounds;
        if(p.Length==1 && p[0]=="view") return Capture(b);
        if(p.Length==5 && p[0]=="drag") { Drag(b,Coord(p[1]),Coord(p[2]),Coord(p[3]),Coord(p[4])); return "OK"; }
        if(p.Length==4 && (p[0]=="tap" || p[0]=="right" || p[0]=="double" || p[0]=="scroll")) {
            int x=Coord(p[1]), y=Coord(p[2]), d=int.Parse(p[3],CultureInfo.InvariantCulture);
            if(p[0]=="scroll" ? (d!=1&&d!=-1) : d!=0) throw new ArgumentException();
            if(!SetCursorPos(b.Left+(int)((b.Width-1L)*x/10000),b.Top+(int)((b.Height-1L)*y/10000))) throw new InvalidOperationException();
            if(p[0]=="scroll") mouse_event(0x800,0,0,120*d,UIntPtr.Zero);
            else {
                uint down=p[0]=="right"?8U:2U, up=down*2;
                for(int i=0;i<(p[0]=="double"?2:1);i++){ mouse_event(down,0,0,0,UIntPtr.Zero);mouse_event(up,0,0,0,UIntPtr.Zero); }
            }
            return "OK";
        }
        if(p.Length==2 && p[0]=="key") { Chord(p[1]); return "OK"; }
        if(p.Length==2 && p[0]=="text") {
            string t=new UTF8Encoding(false,true).GetString(Convert.FromBase64String(p[1]));
            if(t.Length<1||t.Length>120)throw new ArgumentException();
            var events=new Input[t.Length*2];
            for(int i=0;i<t.Length;i++){ if(char.IsControl(t[i]))throw new ArgumentException();events[2*i]=Key(t[i],true,false);events[2*i+1]=Key(t[i],true,true); }
            Keys(events);return "OK";
        }
        throw new ArgumentException();
    }
    static void Main() {
        SetProcessDPIAware();
        string line;
        while((line=Console.ReadLine())!=null) {
            try { Console.WriteLine(Run(line)); } catch { Console.WriteLine("ERROR"); }
        }
    }
}
