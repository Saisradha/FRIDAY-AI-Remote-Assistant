using System;
using System.Collections.Generic;
using System.Diagnostics;
using System.Drawing;
using System.Drawing.Drawing2D;
using System.IO;
using System.Net;
using System.Net.NetworkInformation;
using System.Net.Sockets;
using System.Text.RegularExpressions;
using System.Threading;
using System.Windows.Forms;
using System.Runtime.InteropServices;
using Microsoft.Win32;

namespace JarvisLink
{
    internal sealed partial class ControlWindow : Form
    {
        private static readonly Color Ink = Color.FromArgb(12, 35, 54);
        private static readonly Color PanelColor = Color.FromArgb(250, 253, 255);
        private static readonly Color Muted = Color.FromArgb(53, 81, 103);
        private static readonly Color Mint = Color.FromArgb(0, 113, 137);

        private readonly ComboBox networks = new ComboBox();
        private readonly CheckBox desktop = new CheckBox();
        private readonly CheckBox filesAccess = new CheckBox();
        private readonly Label laptopState=new Label(), phoneState=new Label(), transferState=new Label();
        private readonly ListBox transferList=new ListBox();
        private bool paired;
        private readonly Label status = new Label();
        private readonly PictureBox qr = new PictureBox();
        private readonly TextBox shortCode = new TextBox();
        private readonly TableLayoutPanel panel = new TableLayoutPanel();
        private readonly Label checkLabel = new Label();
        private readonly Button allow = new RoundedActionButton(), deny = new RoundedActionButton();
        private TableLayoutPanel content;
        private string pending;
        private readonly Button start = new RoundedActionButton();
        private readonly Button stop = new RoundedActionButton();
        private readonly Button refresh = new RoundedActionButton();
        private readonly NotifyIcon tray = new NotifyIcon();
        private readonly ContextMenuStrip trayMenu = new ContextMenuStrip();
        private readonly ToolStripMenuItem trayStop = new ToolStripMenuItem("Stop connection");
        private readonly System.Windows.Forms.Timer deadline = new System.Windows.Forms.Timer();
        private readonly string home = AppDomain.CurrentDomain.BaseDirectory;

        private Process session;
        private bool sessionMesh;
        private string meshFailure;
        private readonly Button internet=new RoundedActionButton();
        private bool exiting, receivedQr, receivedCode;

        private sealed class NetworkChoice
        {
            public string Display, Address;
            public bool Wifi;
            public override string ToString() { return Display; }
        }

        private sealed class Banner : Panel
        {
            protected override void OnPaintBackground(PaintEventArgs e)
            {
                if (ClientSize.Width < 1 || ClientSize.Height < 1) return;
                using (LinearGradientBrush b = new LinearGradientBrush(ClientRectangle,
                    Color.FromArgb(17, 31, 55), Color.FromArgb(13, 56, 72), 16f))
                    e.Graphics.FillRectangle(b, ClientRectangle);
            }
        }

        private static readonly Color Canvas=Color.FromArgb(240,247,252);
        private static readonly Color Rail=Color.FromArgb(232,243,250);
        private sealed class RoundedCard:TableLayoutPanel
        {
            public RoundedCard(){DoubleBuffered=true;ResizeRedraw=true;}
            protected override void OnPaintBackground(PaintEventArgs e)
            {
                if(Width<5||Height<5)return;
                var g=e.Graphics;g.SmoothingMode=SmoothingMode.AntiAlias;
                int radius=Math.Max(8,(int)Math.Round(17*g.DpiX/96f));
                g.Clear(Shade(Canvas));
                using(var p=Curve(new Rectangle(1,1,Width-3,Height-3),radius))
                using(var fill=new SolidBrush(Shade(PanelColor)))
                using(var pen=new Pen(Shade(Edge))){
                    g.FillPath(fill,p);g.DrawPath(pen,p);
                }
            }
        }
        private sealed class RoundedActionButton:Button
        {
            internal bool Primary;
            private bool hovered,pressed;
            public RoundedActionButton(){
                SetStyle(ControlStyles.UserPaint|ControlStyles.AllPaintingInWmPaint|
                    ControlStyles.OptimizedDoubleBuffer|ControlStyles.ResizeRedraw|
                    ControlStyles.SupportsTransparentBackColor,true);
                UseVisualStyleBackColor=false;
                BackColor=Color.Transparent;
            }
            protected override void OnMouseEnter(EventArgs e){base.OnMouseEnter(e);hovered=true;Invalidate();}
            protected override void OnMouseLeave(EventArgs e){base.OnMouseLeave(e);hovered=false;pressed=false;Invalidate();}
            protected override void OnMouseDown(MouseEventArgs e){base.OnMouseDown(e);pressed=e.Button==MouseButtons.Left;Invalidate();}
            protected override void OnMouseUp(MouseEventArgs e){base.OnMouseUp(e);pressed=false;Invalidate();}
            protected override void OnMouseCaptureChanged(EventArgs e){base.OnMouseCaptureChanged(e);if(!Capture&&pressed){pressed=false;Invalidate();}}
            protected override void OnGotFocus(EventArgs e){base.OnGotFocus(e);Invalidate();}
            protected override void OnLostFocus(EventArgs e){base.OnLostFocus(e);Invalidate();}
            protected override void OnPaint(PaintEventArgs e){
                if(Width<5||Height<5)return;
                var g=e.Graphics;g.SmoothingMode=SmoothingMode.AntiAlias;
                float dpi=g.DpiX/96f;
                var area=new Rectangle(1,1,Width-3,Height-3);
                Color tint=Shade(Accent);
                Color fill=Primary&&Enabled?(darkPalette?DarkPrimary:Accent):Shade(PanelColor);
                if(Enabled&&(hovered||pressed))fill=Mix(fill,tint,pressed?.25f:.13f);
                Color edge=Enabled&&hovered&&!Primary?Mix(Shade(Edge),tint,.48f):Shade(Edge);
                if(Primary&&Enabled)edge=Mix(fill,tint,.32f);
                int radius=Math.Max(6,(int)Math.Round(10*dpi));
                using(var shape=Curve(area,radius))
                using(var bg=new SolidBrush(fill))
                using(var border=new Pen(edge)){
                    g.FillPath(bg,shape);g.DrawPath(border,shape);
                }
                if(Focused&&ShowFocusCues){
                    var inner=area;inner.Inflate(-3,-3);
                    if(inner.Width>4&&inner.Height>4)
                        using(var ring=Curve(inner,Math.Max(3,radius-3)))
                        using(var focus=new Pen(Primary&&Enabled?Color.White:tint){DashStyle=DashStyle.Dot})
                            g.DrawPath(focus,ring);
                }
                var textArea=area;textArea.Inflate(-7,0);
                Color text=Enabled?(Primary?Color.White:Shade(Ink)):Shade(Muted);
                if(textArea.Width>0)
                    TextRenderer.DrawText(g,Text,Font,textArea,text,TextFormatFlags.HorizontalCenter|
                        TextFormatFlags.VerticalCenter|TextFormatFlags.SingleLine|TextFormatFlags.EndEllipsis|
                        TextFormatFlags.NoPrefix|TextFormatFlags.NoPadding);
            }
            private static Color Mix(Color a,Color b,float f){
                return Color.FromArgb((int)(a.R+(b.R-a.R)*f),(int)(a.G+(b.G-a.G)*f),(int)(a.B+(b.B-a.B)*f));
            }
        }

        private static TableLayoutPanel Stack(TableLayoutPanel t,params int[] heights)
        {
            t.ColumnCount=1;t.RowCount=heights.Length;t.Dock=DockStyle.Fill;t.Margin=new Padding(0);
            t.ColumnStyles.Add(new ColumnStyle(SizeType.Percent,100));
            foreach(int h in heights)t.RowStyles.Add(new RowStyle(h==0?SizeType.Percent:SizeType.Absolute,h==0?100:h));
            return t;
        }
        private static TableLayoutPanel Card(params int[] heights)
        {
            var c=Stack(new RoundedCard(),heights);c.Padding=new Padding(15,11,15,10);c.Margin=new Padding(0,0,10,10);return c;
        }
        private static Label Caption(string text,float size,Color color,bool bold=false)
        {
            return new Label { Text=text, Dock=DockStyle.Fill, BackColor=Color.Transparent, ForeColor=color,
                Font=new Font("Segoe UI",size,bold?FontStyle.Bold:FontStyle.Regular),TextAlign=ContentAlignment.MiddleLeft };
        }
        private static void State(TableLayoutPanel parent,Label label,int row,string value)
        {
            label.Text=value;label.Dock=DockStyle.Fill;label.BackColor=Color.Transparent;label.ForeColor=Muted;
            label.TextAlign=ContentAlignment.MiddleLeft;parent.Controls.Add(label,0,row);
        }
        private static TableLayoutPanel Twin(int a,int b)
        {
            var t=new TableLayoutPanel{Dock=DockStyle.Fill,ColumnCount=2,RowCount=1,Margin=new Padding(0)};
            t.ColumnStyles.Add(new ColumnStyle(SizeType.Percent,a));t.ColumnStyles.Add(new ColumnStyle(SizeType.Percent,b));return t;
        }
        private enum Appearance { System, Light, Dark }
        private Appearance appearance=Appearance.Dark;
        private static bool darkPalette;
        private readonly List<ToolStripMenuItem> appearanceItems=new List<ToolStripMenuItem>();
        private EventHandler darkHandle;
        private const string AppearanceKey=@"Software\FRIDAY\Preferences";
        private const string SystemAppearanceKey=@"Software\Microsoft\Windows\CurrentVersion\Themes\Personalize";

        [DllImport("dwmapi.dll",CharSet=CharSet.Unicode)]
        private static extern int DwmSetWindowAttribute(IntPtr hwnd,int attribute,ref int value,int size);
        private static readonly Color DarkPrimary=Color.FromArgb(12,86,110);
        private static Color Shade(Color c){return ThemeColor(c,false,darkPalette,false);}
        private static Color ThemeColor(Color c,bool wasDark,bool isDark,bool background)
        {
            if(wasDark==isDark||c.A!=255)return c;
            if(background){
                if(isDark&&c.ToArgb()==Accent.ToArgb())return DarkPrimary;
                if(wasDark&&c.ToArgb()==DarkPrimary.ToArgb())return Accent;
            }
            int source=wasDark?1:0,destination=isDark?1:0;
            for(int idx=0;idx<ThemeColors.GetLength(0);idx++)
                if(c.ToArgb()==ThemeColors[idx,source].ToArgb())return ThemeColors[idx,destination];
            return c;
        }
        private static bool WindowsDark()
        {
            try{using(var key=Registry.CurrentUser.OpenSubKey(SystemAppearanceKey)){
                return key!=null&&Convert.ToInt32(key.GetValue("AppsUseLightTheme",1))==0;
            }}catch(Exception){return false;}
        }
        private void ReadAppearance()
        {
            try{using(var key=Registry.CurrentUser.OpenSubKey(AppearanceKey)){
                Appearance value;
                if(key!=null&&Enum.TryParse<Appearance>(key.GetValue("Appearance","Dark").ToString(),true,out value)&&Enum.IsDefined(typeof(Appearance),value))
                    appearance=value;
            }}catch(Exception){}
        }
        private void ChangeAppearance(Appearance value)
        {
            appearance=value;
            try{using(var key=Registry.CurrentUser.CreateSubKey(AppearanceKey)){if(key!=null)key.SetValue("Appearance",value.ToString(),RegistryValueKind.String);}}
            catch(Exception){}
            ApplyAppearance();
        }
        private void AddAppearanceChoices(ToolStripItemCollection items)
        {
            foreach(Appearance option in new[]{Appearance.System,Appearance.Light,Appearance.Dark}){
                var selected=option;
                var item=new ToolStripMenuItem(option.ToString()){Tag=option};
                item.Click+=delegate{ChangeAppearance(selected);};
                appearanceItems.Add(item);items.Add(item);
            }
        }
        private static void Recolor(Control c,bool before,bool after)
        {
            foreach(Control child in c.Controls)Recolor(child,before,after);
            Color background=ThemeColor(c.BackColor,before,after,true), foreground=ThemeColor(c.ForeColor,before,after,false);
            if(c.BackColor.ToArgb()!=background.ToArgb())c.BackColor=background;
            if(c.ForeColor.ToArgb()!=foreground.ToArgb())c.ForeColor=foreground;
            var button=c as Button;
            if(button!=null){
                bool primary=button.ForeColor.ToArgb()==Color.White.ToArgb();
                button.FlatAppearance.BorderColor=Shade(primary?Accent:Edge);
                button.FlatAppearance.MouseOverBackColor=primary?(darkPalette?DarkPrimary:Accent):Shade(Pale);
            }
            c.Invalidate();
        }
        private static void TitleBar(Form form)
        {
            if(form==null||!form.IsHandleCreated||form.IsDisposed)return;
            try{
                int flag=darkPalette?1:0;
                if(DwmSetWindowAttribute(form.Handle,20,ref flag,4)!=0)DwmSetWindowAttribute(form.Handle,19,ref flag,4);
            }catch(DllNotFoundException){}catch(EntryPointNotFoundException){}
        }
        private sealed class NightMenuColors:ProfessionalColorTable
        {
            public override Color ToolStripDropDownBackground{get{return Shade(PanelColor);}}
            public override Color MenuBorder{get{return Shade(Edge);}}
            public override Color MenuItemBorder{get{return Shade(Edge);}}
            public override Color MenuItemSelected{get{return Shade(Pale);}}
            public override Color MenuItemSelectedGradientBegin{get{return Shade(Pale);}}
            public override Color MenuItemSelectedGradientEnd{get{return Shade(Pale);}}
            public override Color ImageMarginGradientBegin{get{return Shade(PanelColor);}}
            public override Color ImageMarginGradientMiddle{get{return Shade(PanelColor);}}
            public override Color ImageMarginGradientEnd{get{return Shade(PanelColor);}}
        }
        private static void StyleMenu(ToolStrip menu,ToolStripRenderer renderer)
        {
            menu.Renderer=renderer;
            foreach(ToolStripItem item in menu.Items){
                item.ForeColor=darkPalette?Shade(Ink):SystemColors.ControlText;
                var sub=item as ToolStripMenuItem;
                if(sub!=null&&sub.HasDropDownItems)StyleMenu(sub.DropDown,renderer);
            }
        }
        private void ApplyAppearance()
        {
            bool pick=appearance==Appearance.Dark||(appearance==Appearance.System&&WindowsDark());
            bool before=darkPalette;darkPalette=pick;
            if(before!=pick){Recolor(this,before,pick);if(pairWindow!=null)Recolor(pairWindow,before,pick);foreach(CachedPage page in pageCache.Values)if(page.View.Parent==null)Recolor(page.View,before,pick);}
            foreach(ToolStripMenuItem item in appearanceItems)item.Checked=(Appearance)item.Tag==appearance;
            ToolStripRenderer renderer=pick?new ToolStripProfessionalRenderer(new NightMenuColors()):new ToolStripProfessionalRenderer();
            StyleMenu(trayMenu,renderer);FinishNavigation();RefreshPage();
            TitleBar(this);TitleBar(pairWindow);
        }
        private void OnWindowsAppearanceChanged(object sender,UserPreferenceChangedEventArgs e)
        {
            if(e.Category==UserPreferenceCategory.General||e.Category==UserPreferenceCategory.Color||
               e.Category==UserPreferenceCategory.VisualStyle||e.Category==UserPreferenceCategory.Window)
                Later(()=>{if(appearance==Appearance.System)ApplyAppearance();});
        }
        private Form pairWindow;
        private static readonly Color Accent=Color.FromArgb(0,104,138);
        private static readonly Color Pale=Color.FromArgb(224,240,248);
        private static readonly Color Edge=Color.FromArgb(197,223,234);

        private static GraphicsPath Curve(Rectangle area,int radius)
        {
            int d=Math.Min(radius*2,Math.Min(area.Width,area.Height));
            var p=new GraphicsPath();
            if(d<2){p.AddRectangle(area);return p;}
            float x=area.X,y=area.Y,w=area.Width,h=area.Height;
            p.AddArc(x,y,d,d,180,90);p.AddArc(x+w-d,y,d,d,270,90);
            p.AddArc(x+w-d,y+h-d,d,d,0,90);p.AddArc(x,y+h-d,d,d,90,90);p.CloseFigure();
            return p;
        }

        private sealed class HeroCanvas : Panel
        {
            public bool Decorated;
            public HeroCanvas(){DoubleBuffered=true;ResizeRedraw=true;}
            protected override void OnPaintBackground(PaintEventArgs e)
            {
                if(Width<4||Height<4)return;
                var g=e.Graphics;g.SmoothingMode=SmoothingMode.AntiAlias;
                var rect=new Rectangle(0,0,Width-1,Height-1);
                Color hot=darkPalette?Color.FromArgb(95,205,229):Color.FromArgb(12,109,138);
                Color a=Shade(PanelColor);
                Color b=Decorated?(darkPalette?Color.FromArgb(20,45,62):Color.FromArgb(228,242,248)):a;
                using(var bounds=Curve(rect,16))
                using(var blend=new LinearGradientBrush(rect,a,b,10f))
                using(var outline=new Pen(Shade(Edge))){
                    g.Clear(Shade(Canvas));g.FillPath(blend,bounds);
                    if(Decorated){
                        var state=g.Save();g.SetClip(bounds);
                        using(var ring=new Pen(Color.FromArgb(darkPalette?20:23,hot))){
                            int centerX=Width-106, centerY=Height/2;
                            for(int r=90;r<=210;r+=30)g.DrawEllipse(ring,centerX-r,centerY-r,r*2,r*2);
                        }
                        g.Restore(state);
                    }
                    g.DrawPath(outline,bounds);
                }
            }
        }

        private sealed class SignalCore : Control
        {
            public SignalCore(){
                Dock=DockStyle.Fill;Margin=new Padding(0);
                SetStyle(ControlStyles.UserPaint|ControlStyles.AllPaintingInWmPaint|ControlStyles.OptimizedDoubleBuffer|ControlStyles.SupportsTransparentBackColor,true);
                BackColor=Color.Transparent;TabStop=false;AccessibleName="Ice Signal emblem";
            }
            protected override void OnPaint(PaintEventArgs e)
            {
                var g=e.Graphics;g.SmoothingMode=SmoothingMode.AntiAlias;
                float scale=Math.Min(Width,Height)/132f;if(scale<=0)return;
                g.TranslateTransform(Width/2f,Height/2f);g.ScaleTransform(scale,scale);
                Color hot=darkPalette?Color.FromArgb(104,236,255):Color.FromArgb(4,132,159);
                using(var halo=new Pen(Color.FromArgb(28,hot),7))g.DrawEllipse(halo,-55,-55,110,110);
                using(var faint=new Pen(Color.FromArgb(62,hot),1)){
                    foreach(int r in new[]{59,49,36,30})g.DrawEllipse(faint,-r,-r,r*2,r*2);
                    g.DrawLine(faint,-64,0,-49,0);g.DrawLine(faint,49,0,64,0);g.DrawLine(faint,0,-64,0,-49);g.DrawLine(faint,0,49,0,64);
                    for(int k=0;k<48;k++){
                        double angle=k*Math.PI/24;float a=k%6==0?52:54,b=57;
                        float x=(float)Math.Cos(angle),y=(float)Math.Sin(angle);g.DrawLine(faint,x*a,y*a,x*b,y*b);
                    }
                }
                using(var bright=new Pen(Color.FromArgb(226,hot),2.5f)){
                    g.DrawArc(bright,-55,-55,110,110,197,141);g.DrawArc(bright,-55,-55,110,110,21,108);
                    g.DrawArc(bright,-42,-42,84,84,96,77);g.DrawArc(bright,-42,-42,84,84,281,104);
                }
                g.DrawIcon(FridayIcon,new Rectangle(-24,-24,48,48));
            }
        }

        private static readonly Icon FridayIcon = new Icon(typeof(Glyph).Assembly.GetManifestResourceStream("Friday.ico"),48,48);

        private sealed class Glyph:Control
        {
            private readonly string type;
            public Glyph(string name){type=name;Dock=DockStyle.Fill;Margin=new Padding(0);SetStyle(ControlStyles.UserPaint|ControlStyles.AllPaintingInWmPaint|ControlStyles.OptimizedDoubleBuffer|ControlStyles.SupportsTransparentBackColor,true);BackColor=Color.Transparent;}
            protected override void OnPaint(PaintEventArgs e){
                Graphics g=e.Graphics;g.SmoothingMode=SmoothingMode.AntiAlias;
                if(type=="logo"){
                    int size=Math.Min(Width,Height)*3/4;
                    if(size>0)g.DrawIcon(FridayIcon,new Rectangle((Width-size)/2,(Height-size)/2,size,size));
                    return;
                }
                float k=Math.Min(Width/144f,Height/106f);if(k<=0)return;
                g.TranslateTransform((Width-144*k)/2f,(Height-106*k)/2f);g.ScaleTransform(k,k);
                if(type=="laptop"||type=="phone"){
                    bool phone=type=="phone";var edge=phone?new Rectangle(47,6,50,92):new Rectangle(12,13,120,70);
                    using(var frameBrush=new SolidBrush(darkPalette?Color.FromArgb(24,52,74):Color.FromArgb(24,59,82)))using(var rim=Curve(edge,phone?9:6))g.FillPath(frameBrush,rim);
                    var screen=Rectangle.Inflate(edge,-5,-5);
                    using(var inner=Curve(screen,phone?6:3))
                    using(var grad=new LinearGradientBrush(screen,darkPalette?Color.FromArgb(28,132,158):Color.FromArgb(176,227,240),darkPalette?Color.FromArgb(6,34,57):Color.FromArgb(37,132,163),147f)){
                        g.FillPath(grad,inner);
                        using(var wave=new GraphicsPath())
                        using(var paint=new SolidBrush(Color.FromArgb(104,36,188,215))){
                            wave.AddBezier(screen.Left,screen.Bottom-14,screen.Left+screen.Width*.46f,screen.Top+9,screen.Right-14,screen.Bottom+4,screen.Right,screen.Top+screen.Height*.33f);
                            wave.AddLine(screen.Right,screen.Top+screen.Height*.33f,screen.Right,screen.Bottom);wave.CloseFigure();
                            var clip=g.Save();g.SetClip(inner);g.FillPath(paint,wave);g.Restore(clip);
                        }
                    }
                    if(!phone){
                        using(var metal=new LinearGradientBrush(new Rectangle(3,83,138,10),Color.FromArgb(157,155,184),Color.FromArgb(49,44,76),90))
                        using(var foot=Curve(new Rectangle(3,83,138,9),4))g.FillPath(metal,foot);
                    } else{
                        using(var b=new SolidBrush(Color.FromArgb(31,22,53)))
                        using(var notch=Curve(new Rectangle(60,9,24,6),3))g.FillPath(b,notch);
                    }
                    return;
                }
                using(var bg=Curve(new Rectangle(21,2,102,102),27))
                using(var brush=new LinearGradientBrush(new Rectangle(21,2,102,102),darkPalette?Color.FromArgb(18,57,77):Color.FromArgb(225,245,251),darkPalette?Color.FromArgb(12,36,59):Color.FromArgb(205,234,245),40f))
                using(var pen=new Pen(Shade(Accent),6f){StartCap=LineCap.Round,EndCap=LineCap.Round,LineJoin=LineJoin.Round}){
                    g.FillPath(brush,bg);
                    if(type=="folder"){g.DrawLines(pen,new[]{new Point(42,71),new Point(42,43),new Point(61,43),new Point(68,50),new Point(101,50),new Point(101,71),new Point(42,71)});}
                    else if(type=="transfer"){g.DrawLines(pen,new[]{new Point(54,65),new Point(54,39),new Point(44,48),new Point(54,39),new Point(64,48)});g.DrawLines(pen,new[]{new Point(90,39),new Point(90,65),new Point(80,56),new Point(90,65),new Point(100,56)});}
                    else {g.DrawRectangle(pen,42,35,60,38);g.DrawLine(pen,72,74,72,83);g.DrawLine(pen,62,83,82,83);}
                }
            }
        }

        private static TableLayoutPanel Horizontal(params int[] widths)
        {
            var t=new TableLayoutPanel{Dock=DockStyle.Fill,ColumnCount=widths.Length,RowCount=1,Margin=new Padding(0),BackColor=Color.Transparent};
            t.RowStyles.Add(new RowStyle(SizeType.Percent,100));
            foreach(int n in widths)t.ColumnStyles.Add(new ColumnStyle(n<0?SizeType.Percent:SizeType.Absolute,Math.Abs(n)));
            return t;
        }
        private RoundedCard DeviceCard(string kind,string title,string desc,Label deviceStatus)
        {
            var frame=new RoundedCard{Dock=DockStyle.Fill,ColumnCount=2,RowCount=1,Padding=new Padding(17,9,16,9),Margin=new Padding(0)};
            frame.ColumnStyles.Add(new ColumnStyle(SizeType.Absolute,86));frame.ColumnStyles.Add(new ColumnStyle(SizeType.Percent,100));
            var glyph=new Glyph(kind);glyph.Margin=new Padding(0,4,12,4);frame.Controls.Add(glyph,0,0);
            var words=Stack(new BufferedTable(),21,28,23,0);words.BackColor=Color.Transparent;words.Padding=new Padding(8,1,0,0);
            words.Controls.Add(Caption(desc,8.5f,Muted,true),0,0);
            words.Controls.Add(Caption(title,15,Ink,true),0,1);
            State(words,deviceStatus,2,kind=="laptop"?"Sharing off":"Not paired");
            deviceStatus.Margin=new Padding(3,0,0,0);deviceStatus.AutoEllipsis=true;
            frame.Controls.Add(words,1,0);return frame;
        }

        private sealed class QuickActionButton:Button
        {
            private readonly string glyph,description;
            private bool hot,pressed;
            private readonly Font detailFont=new Font("Segoe UI",8.5f,FontStyle.Regular);
            internal QuickActionButton(string icon,string name,string detail,int gutter){
                glyph=icon;description=detail;Text=name;AccessibleName=name;AccessibleDescription=detail;
                Dock=DockStyle.Fill;Margin=new Padding(0,0,gutter,0);Cursor=Cursors.Hand;TabStop=true;
                FlatStyle=FlatStyle.Flat;FlatAppearance.BorderSize=0;UseVisualStyleBackColor=false;
                Font=new Font("Segoe UI",9.5f,FontStyle.Bold);
                SetStyle(ControlStyles.UserPaint|ControlStyles.AllPaintingInWmPaint|ControlStyles.OptimizedDoubleBuffer|ControlStyles.ResizeRedraw,true);
            }
            protected override void OnMouseEnter(EventArgs e){base.OnMouseEnter(e);hot=true;Invalidate();}
            protected override void OnMouseLeave(EventArgs e){base.OnMouseLeave(e);hot=false;pressed=false;Invalidate();}
            protected override void OnMouseDown(MouseEventArgs e){base.OnMouseDown(e);pressed=e.Button==MouseButtons.Left;Invalidate();}
            protected override void OnMouseUp(MouseEventArgs e){base.OnMouseUp(e);pressed=false;Invalidate();}
            protected override void OnGotFocus(EventArgs e){base.OnGotFocus(e);Invalidate();}
            protected override void OnLostFocus(EventArgs e){base.OnLostFocus(e);Invalidate();}
            protected override void Dispose(bool disposing){if(disposing)detailFont.Dispose();base.Dispose(disposing);}
            protected override void OnPaint(PaintEventArgs e){
                if(ClientSize.Width<4||ClientSize.Height<4)return;
                var g=e.Graphics;g.SmoothingMode=SmoothingMode.AntiAlias;g.Clear(Shade(Canvas));
                float unit=g.DpiX/96f;
                int inset=Math.Max(8,(int)Math.Round(12*unit));
                int size=Math.Min((int)Math.Round(36*unit),Height-2*inset);
                if(size<8)return;
                var bounds=new Rectangle(1,1,Width-3,Height-3);
                using(var card=Curve(bounds,(int)Math.Round(16*unit)))
                using(var fill=new SolidBrush(Shade(hot||pressed?Pale:PanelColor)))
                using(var edge=new Pen(Shade(Focused||hot?Accent:Edge),Focused&&ShowFocusCues?2f:1f)){
                    g.FillPath(fill,card);g.DrawPath(edge,card);
                }
                var icon=new Rectangle(inset,(Height-size)/2,size,size);
                using(var well=Curve(icon,(int)Math.Round(8*unit)))
                using(var fill=new SolidBrush(Shade(Pale)))g.FillPath(fill,well);
                var saved=g.Save();
                g.TranslateTransform(icon.X,icon.Y);g.ScaleTransform(size/36f,size/36f);
                using(var pen=new Pen(Shade(Accent),1.9f){StartCap=LineCap.Round,EndCap=LineCap.Round,LineJoin=LineJoin.Round}){
                    if(glyph=="folder")g.DrawLines(pen,new[]{new Point(8,25),new Point(8,12),new Point(16,12),new Point(19,16),new Point(28,16),new Point(28,25),new Point(8,25)});
                    else if(glyph=="transfer"){
                        g.DrawLines(pen,new[]{new Point(8,17),new Point(13,12),new Point(18,17)});
                        g.DrawLine(pen,13,12,13,25);
                        g.DrawLines(pen,new[]{new Point(18,21),new Point(23,26),new Point(28,21)});
                        g.DrawLine(pen,23,13,23,26);
                    }else{
                        g.DrawRectangle(pen,8,10,20,14);g.DrawLine(pen,18,24,18,28);g.DrawLine(pen,13,28,23,28);
                    }
                }
                g.Restore(saved);
                int left=icon.Right+Math.Max(6,(int)Math.Round(10*unit)),width=Width-left-inset;
                if(width<10)return;
                var titleFlags=TextFormatFlags.NoPadding|TextFormatFlags.NoPrefix|TextFormatFlags.EndEllipsis|TextFormatFlags.SingleLine;
                var detailFlags=TextFormatFlags.NoPadding|TextFormatFlags.NoPrefix|TextFormatFlags.WordBreak|TextFormatFlags.TextBoxControl;
                int titleHeight=(int)Math.Ceiling(Font.GetHeight(g))+2;
                int maxDetail=(int)Math.Ceiling(detailFont.GetHeight(g))*2+2;
                int detailHeight=Math.Min(maxDetail,TextRenderer.MeasureText(g,description,detailFont,new Size(width,maxDetail),detailFlags).Height);
                int y=Math.Max(5,(Height-titleHeight-detailHeight-3)/2);
                TextRenderer.DrawText(g,Text,Font,new Rectangle(left,y,width,titleHeight),Shade(Ink),titleFlags);
                TextRenderer.DrawText(g,description,detailFont,new Rectangle(left,y+titleHeight+3,width,detailHeight),Shade(Muted),detailFlags);
            }
        }
        private Control Tile(string icon,string name,string detail,Action action,int gutter=10)
        {
            var tile=new QuickActionButton(icon,name,detail,gutter);
            tile.Click+=delegate{action();};return tile;
        }



        private PhonePreviewWindow phonePreview;
        private PhoneFolderWindow phoneFolder;
        private volatile int previewEpoch,folderEpoch;
        private string outboxNotice="";

        private bool SendLocal(Process target,string command)
        {
            if(target==null||target!=session)return false;
            try{
                if(target.HasExited)return false;
                target.StandardInput.WriteLine(command);
                target.StandardInput.Flush();
                return true;
            }catch(Exception){return false;}
        }

        private bool RequirePhone(bool needsFiles)
        {
            if(session!=null&&paired&&(!needsFiles||filesAccess.Checked))return true;
            MessageBox.Show(this,needsFiles?
                "Start a connection with laptop file access enabled, then pair your phone.":
                "Start a connection and pair your phone before opening the viewer.",
                "FRIDAY - Connect your phone",MessageBoxButtons.OK,MessageBoxIcon.Information);
            return false;
        }

        private void OfferFile()
        {
            if(!RequirePhone(true))return;
            var target=session;
            using(var picker=new OpenFileDialog{Title="Choose a file to offer to your phone",
                CheckFileExists=true,Multiselect=false,DereferenceLinks=false}){
                if(picker.ShowDialog(this)!=DialogResult.OK||session!=target)return;
                string payload=Convert.ToBase64String(System.Text.Encoding.UTF8.GetBytes(picker.FileName));
                outboxNotice=payload.Length<=8192&&SendLocal(target,"offerfile "+payload)?
                    "Preparing the selected file.":"Couldn't offer that file.";
                RefreshPage();
            }
        }

        private void ViewPhoneScreen()
        {
            if(!RequirePhone(false))return;
            if(phonePreview!=null){phonePreview.Activate();return;}
            var target=session;
            var viewer=new PhonePreviewWindow{Icon=Icon,StartPosition=FormStartPosition.CenterParent};
            phonePreview=viewer;previewEpoch++;
            viewer.FormClosed+=delegate{
                if(phonePreview==viewer){phonePreview=null;previewEpoch++;SendLocal(target,"phonepreview off");}
            };
            viewer.Show(this);
            if(!SendLocal(target,"phonepreview on"))viewer.Close();
        }

        private void ViewPhoneFolder()
        {
            if(!RequirePhone(true))return;
            if(phoneFolder!=null){phoneFolder.Activate();return;}
            var target=session;
            var viewer=new PhoneFolderWindow(()=>{folderEpoch++;SendLocal(target,"phonefolder on");})
                {Icon=Icon,StartPosition=FormStartPosition.CenterParent};
            phoneFolder=viewer;folderEpoch++;
            viewer.FormClosed+=delegate{
                if(phoneFolder==viewer){phoneFolder=null;folderEpoch++;SendLocal(target,"phonefolder off");}
            };
            viewer.Show(this);
            if(!SendLocal(target,"phonefolder on"))viewer.Close();
        }


        private sealed class BufferedPanel:Panel
        {
            public BufferedPanel(){DoubleBuffered=true;ResizeRedraw=true;}
        }
        private sealed class BufferedTable:TableLayoutPanel
        {
            public BufferedTable(){DoubleBuffered=true;ResizeRedraw=true;}
        }
        private sealed class NavButton:Button
        {
            internal bool SelectedPage;
            internal float Selection;
            internal Page Destination;
            private bool hot,down;
            public NavButton(){
                SetStyle(ControlStyles.UserPaint|ControlStyles.AllPaintingInWmPaint|ControlStyles.OptimizedDoubleBuffer|ControlStyles.ResizeRedraw,true);
            }
            protected override void OnMouseEnter(EventArgs e){base.OnMouseEnter(e);hot=true;Invalidate();}
            protected override void OnMouseLeave(EventArgs e){base.OnMouseLeave(e);hot=false;down=false;Invalidate();}
            protected override void OnMouseDown(MouseEventArgs e){base.OnMouseDown(e);down=e.Button==MouseButtons.Left;Invalidate();}
            protected override void OnMouseUp(MouseEventArgs e){base.OnMouseUp(e);down=false;Invalidate();}
            protected override void OnGotFocus(EventArgs e){base.OnGotFocus(e);Invalidate();}
            protected override void OnLostFocus(EventArgs e){base.OnLostFocus(e);Invalidate();}
            protected override void OnPaint(PaintEventArgs e){
                if(Width<5||Height<5)return;
                var g=e.Graphics;g.SmoothingMode=SmoothingMode.AntiAlias;g.Clear(Shade(Rail));
                float u=g.DpiX/96f;
                var area=new Rectangle(1,1,Width-3,Height-3);
                int corner=Math.Max(4,(int)(9*u));
                using(var shape=Curve(area,corner)){
                    if(hot||down){
                        using(var hover=new SolidBrush(Color.FromArgb(down?210:150,Shade(Pale))))g.FillPath(hover,shape);
                    }
                    if(Selection>0){
                        int alpha=(int)(Selection*255);
                        using(var fill=new SolidBrush(Color.FromArgb(alpha,Shade(Pale))))g.FillPath(fill,shape);
                        using(var pen=new Pen(Color.FromArgb(alpha,Shade(Edge))))g.DrawPath(pen,shape);
                        g.SetClip(shape);
                        using(var key=new SolidBrush(Color.FromArgb(alpha,Shade(Accent))))
                            g.FillRectangle(key,area.X,area.Y+area.Height/4,Math.Max(2,3*u),area.Height/2);
                        g.ResetClip();
                    }
                    if(Focused&&ShowFocusCues){
                        using(var focus=new Pen(Shade(Accent)){DashStyle=DashStyle.Dot})g.DrawPath(focus,shape);
                    }
                }
                var iconColor=Shade(SelectedPage?Accent:Muted);
                var save=g.Save();
                g.TranslateTransform(13*u,Height/2f-8*u);g.ScaleTransform(u,u);
                using(var p=new Pen(iconColor,1.25f){StartCap=LineCap.Round,EndCap=LineCap.Round,LineJoin=LineJoin.Round}){
                    switch(Destination){
                        case Page.Dashboard:
                            g.DrawRectangle(p,1,1,14,14);g.DrawLine(p,1,6,15,6);g.DrawLine(p,6,6,6,15);break;
                        case Page.Control:
                            g.DrawRectangle(p,1,2,14,10);g.DrawLine(p,8,12,8,15);g.DrawLine(p,5,15,11,15);break;
                        case Page.Files:
                            g.DrawLines(p,new[]{new Point(1,13),new Point(1,3),new Point(7,3),new Point(9,6),new Point(15,6),new Point(15,13),new Point(1,13)});break;
                        case Page.Transfers:
                            g.DrawLine(p,5,2,5,14);g.DrawLines(p,new[]{new Point(2,5),new Point(5,2),new Point(8,5)});
                            g.DrawLine(p,11,2,11,14);g.DrawLines(p,new[]{new Point(8,11),new Point(11,14),new Point(14,11)});break;
                        case Page.Devices:
                            g.DrawRectangle(p,1,2,10,8);g.DrawLine(p,2,13,9,13);g.DrawRectangle(p,11,6,4,8);break;
                        default:
                            g.DrawLine(p,1,4,15,4);g.DrawLine(p,1,12,15,12);
                            g.DrawLine(p,5,1,5,7);g.DrawLine(p,11,9,11,15);break;
                    }
                }
                g.Restore(save);
                int x=(int)(39*u);
                TextRenderer.DrawText(g,Text,Font,new Rectangle(x,0,Math.Max(1,Width-x-8),Height),Shade(SelectedPage?Ink:Muted),
                    TextFormatFlags.Left|TextFormatFlags.VerticalCenter|TextFormatFlags.NoPrefix|TextFormatFlags.EndEllipsis|TextFormatFlags.SingleLine);
            }
        }

        private sealed class CachedPage
        {
            public Panel View;
            public Label Status;
            public ListBox Transfers;
            public Button Disconnect,SavedDevice,ForgetDevice;
            public Point Scroll;
        }
        private readonly Dictionary<Page,CachedPage> pageCache=new Dictionary<Page,CachedPage>();
        private readonly Stopwatch navigationClock=new Stopwatch();
        private readonly System.Windows.Forms.Timer navigationTimer=new System.Windows.Forms.Timer();
        [DllImport("user32.dll",SetLastError=true)]
        [return:MarshalAs(UnmanagedType.Bool)]
        private static extern bool SystemParametersInfo(uint action,uint parameter,[MarshalAs(UnmanagedType.Bool)]out bool value,uint update);
        private static bool AnimateNavigation()
        {
            if(!SystemInformation.IsMenuAnimationEnabled)return false;
            bool enabled;
            return SystemParametersInfo(0x1042,0,out enabled,0)&&enabled;
        }
        private void FinishNavigation()
        {
            navigationTimer.Stop();navigationClock.Reset();
            foreach(NavButton button in pageButtons.Values){
                button.Selection=button.SelectedPage?1f:0f;
                button.Invalidate();
            }
        }
        private void NavigationFrame()
        {
            float t=Math.Min(1f,navigationClock.ElapsedMilliseconds/140f);
            if(t>=1f){FinishNavigation();return;}
            float fade=1f-(1f-t)*(1f-t);
            foreach(NavButton button in pageButtons.Values){
                if(!button.SelectedPage)continue;
                button.Selection=fade;button.Invalidate();
            }
        }
        protected override void Dispose(bool disposing)
        {
            if(disposing){
                rememberedRetry.Dispose();navigationTimer.Dispose();
                foreach(CachedPage cached in pageCache.Values)
                    if(cached.View.Parent==null)cached.View.Dispose();
                pageCache.Clear();
            }
            base.Dispose(disposing);
        }


        private enum Page { Dashboard, Control, Files, Transfers, Devices, Settings, ScreenShare }
        private readonly Dictionary<Page,NavButton> pageButtons=new Dictionary<Page,NavButton>();
        private Panel pageHost, detail;
        private TableLayoutPanel dashboard;
        private Page activePage;
        private Label detailStatus;
        private ListBox detailTransfers;
        private Button detailDisconnect;

        private string FeatureStatus(bool enabled)
        {
            if(session==null)return "Connection stopped";
            if(!enabled)return "Not enabled for this connection";
            return paired?"Enabled - phone paired":"Enabled - waiting for your phone";
        }
        private void RefreshPage()
        {
            if(detailStatus!=null){
                switch(activePage){
                    case Page.Control: case Page.ScreenShare: detailStatus.Text=FeatureStatus(desktop.Checked);break;
                    case Page.Files: detailStatus.Text=FeatureStatus(filesAccess.Checked);break;
                    case Page.Transfers: detailStatus.Text=String.IsNullOrEmpty(outboxNotice)?transferState.Text:outboxNotice;break;
                    case Page.Devices: detailStatus.Text="Laptop: "+laptopState.Text.TrimStart(' ','·','●')+"   |   Phone: "+phoneState.Text.TrimStart(' ','·','●');break;
                    case Page.Settings: detailStatus.Text="Current appearance: "+appearance;break;
                }
            }
            if(detailDisconnect!=null)detailDisconnect.Enabled=session!=null;
            CachedPage devicesPage;
            if(activePage==Page.Devices&&pageCache.TryGetValue(Page.Devices,out devicesPage)){
                bool remembered=RememberedProfile.Read()!=null;
                if(devicesPage.SavedDevice!=null)devicesPage.SavedDevice.Enabled=remembered&&!forgettingRemembered;
                if(devicesPage.ForgetDevice!=null)devicesPage.ForgetDevice.Enabled=!forgettingRemembered;
            }
            if(detailTransfers!=null&&!SameTransfers(detailTransfers)){
                detailTransfers.BeginUpdate();detailTransfers.Items.Clear();
                foreach(var entry in transferList.Items)detailTransfers.Items.Add(entry);
                detailTransfers.EndUpdate();
            }
        }
        private bool SameTransfers(ListBox target)
        {
            if(target.Items.Count!=transferList.Items.Count)return false;
            for(int i=0;i<target.Items.Count;i++)
                if(!Object.Equals(target.Items[i],transferList.Items[i]))return false;
            return true;
        }
        private static Button PageAction(TableLayoutPanel parent,int column,string label,Action action,bool primary=false)
        {
            var button=new RoundedActionButton{Text=label,Name=label};
            StyleButton(button,primary);button.Margin=new Padding(0,2,10,2);
            button.Click+=delegate{action();};parent.Controls.Add(button,column,0);return button;
        }
        private void OpenWindowsExplorer()
        {
            try{
                Process.Start(new ProcessStartInfo(Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.Windows),"explorer.exe")){UseShellExecute=true});
            }catch(Exception){
                MessageBox.Show(this,"Windows File Explorer could not be opened.","FRIDAY",MessageBoxButtons.OK,MessageBoxIcon.Warning);
            }
        }

        private void OpenPage(Page page)
        {
            if(activePage==page){RefreshPage();return;}
            FinishNavigation();
            if(detail!=null){
                var old=pageCache[activePage];
                old.Scroll=new Point(-pageHost.AutoScrollPosition.X,-pageHost.AutoScrollPosition.Y);
            }
            activePage=page;detailStatus=null;detailTransfers=null;detailDisconnect=null;
            bool animate=Visible&&AnimateNavigation();
            foreach(var entry in pageButtons){
                bool selected=entry.Key==page||(entry.Key==Page.Control&&page==Page.ScreenShare);
                entry.Value.SelectedPage=selected;
                entry.Value.Selection=selected&&!animate?1f:0f;
                entry.Value.BackColor=Shade(Rail);
                entry.Value.ForeColor=Shade(Ink);
                entry.Value.AccessibleDescription=selected?"Current page":"";
                entry.Value.Invalidate();
            }
            pageHost.SuspendLayout();
            try{
                if(detail!=null){pageHost.Controls.Remove(detail);detail=null;}
                pageHost.AutoScrollPosition=Point.Empty;dashboard.Visible=page==Page.Dashboard;
                if(page!=Page.Dashboard){
                    CachedPage cached;
                    if(!pageCache.TryGetValue(page,out cached)){
                        cached=CreatePage(page);
                        pageCache.Add(page,cached);
                    }
                    detail=cached.View;detailStatus=cached.Status;detailTransfers=cached.Transfers;detailDisconnect=cached.Disconnect;
                    pageHost.Controls.Add(detail);detail.BringToFront();
                }
            }finally{pageHost.ResumeLayout(true);}
            if(detail!=null)pageHost.AutoScrollPosition=pageCache[page].Scroll;
            if(animate){navigationClock.Restart();navigationTimer.Start();}
            RefreshPage();
        }

        private CachedPage CreatePage(Page page)
        {
            var region=new BufferedPanel{Dock=DockStyle.Fill,Padding=new Padding(26,20,24,18),BackColor=Canvas,Name="Page"+page};
            var cached=new CachedPage{View=region};
            var layout=page==Page.Transfers?Stack(new BufferedTable(),130,0):
                Stack(new BufferedTable(),130,page==Page.Settings?225:184,0);
            layout.BackColor=Canvas;region.Controls.Add(layout);

            var hero=new HeroCanvas{Dock=DockStyle.Fill,Margin=new Padding(0,0,0,13),Padding=new Padding(20,10,16,10)};
            var heading=Stack(new TableLayoutPanel(),24,43,0);heading.BackColor=Color.Transparent;
            var tile=Card(30,29,51,43,0);tile.Margin=new Padding(0);
            var actions=page==Page.Files||page==Page.ScreenShare||page==Page.Devices?Horizontal(-34,-33,-33):Horizontal(-50,-50);actions.BackColor=Color.Transparent;tile.Controls.Add(actions,0,3);
            string title, subtitle, topic, description;
            switch(page){
                case Page.Control:
                    title="Remote Control";subtitle="Use your Android phone as a touchpad and keyboard for this laptop.";
                    topic="Touch and keyboard";description="On the paired phone, open Remote control, start Live Desktop, and enable Touch Control. Windows cannot control the phone from this page.";
                    PageAction(actions,0,"Desktop connection controls",()=>ShowPairing("desktop"),true);
                    PageAction(actions,1,"Go to Screen Share",()=>OpenPage(Page.ScreenShare));break;
                case Page.ScreenShare:
                    title="Screen Share";subtitle="View this Windows screen on your paired phone.";
                    topic="Live desktop view";description="Open Live Desktop on the phone. Leave Touch Control off to view the screen without sending input.";
                    PageAction(actions,0,"Screen sharing controls",()=>ShowPairing("desktop"),true);
                    PageAction(actions,1,"View phone screen",ViewPhoneScreen);
                    PageAction(actions,2,"Go to Remote Control",()=>OpenPage(Page.Control));break;
                case Page.Files:
                    title="File Explorer";subtitle="Open files locally or make this laptop available to your paired phone.";
                    topic="Laptop file access";description="Open Windows File Explorer to browse on this laptop. To browse from Android, start a connection with file access enabled and open File Explorer on the phone.";
                    PageAction(actions,0,"Open Windows File Explorer",OpenWindowsExplorer,true);
                    PageAction(actions,1,"File access controls",()=>ShowPairing("files"));
                    PageAction(actions,2,"View shared phone files",ViewPhoneFolder);break;
                case Page.Transfers:
                    title="Transfers";subtitle="See completed uploads and downloads for the current connection.";
                    topic="Recent transfers";description="Choose Send to phone, then save the offer from Incoming from laptop on Android. Completed transfers appear here.";
                    PageAction(actions,0,"Go to File Explorer",()=>OpenPage(Page.Files));
                    PageAction(actions,1,"Send to phone",OfferFile,true);
                    cached.Transfers=new ListBox{Dock=DockStyle.Fill,ForeColor=Ink,BackColor=PanelColor,BorderStyle=BorderStyle.None,AccessibleName="Completed transfers"};
                    tile.Controls.Add(cached.Transfers,0,4);break;
                case Page.Devices:
                    title="Connected Devices";subtitle="Check your Windows laptop and Android phone.";
                    topic="This laptop and phone";description="Pair a new phone once, then select the saved phone to open its link. Use Forget to revoke the saved device.";
                    PageAction(actions,0,"Pair or manage connection",()=>ShowPairing(""),true);
                    cached.SavedDevice=PageAction(actions,1,"Saved Android phone",ConnectRemembered);
                    cached.Disconnect=PageAction(actions,2,"Stop connection",()=>StopOnRequest("Connection stopped."));
                    var savedActions=Horizontal(-50,-50);savedActions.BackColor=Color.Transparent;
                    cached.ForgetDevice=PageAction(savedActions,0,"Forget remembered phone",ForgetRemembered);
                    var savedRow=Stack(new BufferedTable(),43,0);savedRow.BackColor=Color.Transparent;
                    savedRow.Controls.Add(savedActions,0,0);tile.Controls.Add(savedRow,0,4);
                    break;
                default:
                    title="Settings";subtitle="Manage FRIDAY's appearance and connection settings.";
                    topic="Appearance";description="Choose a theme without disconnecting your phone.";
                    var theme=Horizontal(-34,-33,-33);theme.BackColor=Color.Transparent;tile.Controls.Remove(actions);actions.Dispose();tile.Controls.Add(theme,0,3);
                    PageAction(theme,0,"Follow System",()=>ChangeAppearance(Appearance.System));
                    PageAction(theme,1,"Light",()=>ChangeAppearance(Appearance.Light));
                    PageAction(theme,2,"Dark",()=>ChangeAppearance(Appearance.Dark));
                    var extra=Stack(new TableLayoutPanel(),44,0);extra.BackColor=Color.Transparent;
                    var connection=Horizontal(-50,-50);connection.BackColor=Color.Transparent;extra.Controls.Add(connection,0,0);
                    PageAction(connection,0,"Connection settings",()=>ShowPairing(""),true);tile.Controls.Add(extra,0,4);break;
            }
            heading.Controls.Add(Caption("DEVICE WORKSPACE",8.6f,Accent,true),0,0);
            var titleLabel=Caption(title,26,Ink,true);titleLabel.Name="PageTitle";heading.Controls.Add(titleLabel,0,1);
            heading.Controls.Add(Caption(subtitle,10,Muted),0,2);hero.Controls.Add(heading);layout.Controls.Add(hero,0,0);
            tile.Controls.Add(Caption(topic,17,Ink,true),0,0);
            cached.Status=Caption("",10,Accent,true);tile.Controls.Add(cached.Status,0,1);
            tile.Controls.Add(Caption(description,10,Muted),0,2);layout.Controls.Add(tile,0,1);
            if(darkPalette)Recolor(region,false,true);
            return cached;
        }

        private void ShowPairing(string purpose)
        {
            if(!pairWindow.Visible)pairWindow.Show(this);
            else pairWindow.Activate();
            if(purpose=="desktop")desktop.Focus();else if(purpose=="files")filesAccess.Focus();
        }
        private void BuildPairing()
        {
            pairWindow=new Form{Text="FRIDAY • Pair a phone",StartPosition=FormStartPosition.CenterParent,Size=new Size(455,665),
                MinimumSize=new Size(405,610),BackColor=Canvas,Font=Font,ShowInTaskbar=false,Icon=Icon};
            pairWindow.HandleCreated+=delegate{TitleBar(pairWindow);};
            pairWindow.FormClosing+=delegate(object s,FormClosingEventArgs e){if(e.CloseReason==CloseReason.UserClosing&&!exiting){e.Cancel=true;pairWindow.Hide();}};
            var connection=Card(35,27,42,59,1,0,31,38);connection.Padding=new Padding(18,12,18,12);connection.Margin=new Padding(0);content=connection;
            pairWindow.Controls.Add(connection);
            connection.Controls.Add(Caption("Connect your devices",19,Ink,true),0,0);
            connection.Controls.Add(Caption("Use local Wi-Fi or a private Tailscale link.",10,Muted),0,1);
            var selects=Horizontal(-100,79);
            networks.DropDownStyle=ComboBoxStyle.DropDownList;networks.Dock=DockStyle.Fill;networks.ForeColor=Ink;networks.BackColor=PanelColor;
            networks.AccessibleName="Network adapter";networks.SelectedIndexChanged+=delegate{if(session==null)SetActive(false);};
            refresh.Text="Refresh";StyleButton(refresh,false);refresh.Click+=delegate{if(session==null)LoadNetworks();};
            selects.Controls.Add(networks,0,0);selects.Controls.Add(refresh,1,0);connection.Controls.Add(selects,0,2);
            var grants=Stack(new TableLayoutPanel(),26,26);grants.BackColor=Color.Transparent;
            desktop.Text="Allow screen viewing and touch";filesAccess.Text="Allow laptop file access and transfer";
            foreach(var check in new[]{desktop,filesAccess}){check.Checked=false;check.Dock=DockStyle.Fill;check.ForeColor=Ink;check.BackColor=Color.Transparent;}
            grants.Controls.Add(desktop,0,0);grants.Controls.Add(filesAccess,0,1);connection.Controls.Add(grants,0,3);
            panel.Dock=DockStyle.Fill;panel.ColumnCount=2;panel.RowCount=2;panel.Margin=new Padding(0,0,0,3);
            panel.ColumnStyles.Add(new ColumnStyle(SizeType.Percent,56));panel.ColumnStyles.Add(new ColumnStyle(SizeType.Percent,44));
            panel.RowStyles.Add(new RowStyle(SizeType.Percent,100));panel.RowStyles.Add(new RowStyle(SizeType.Absolute,37));
            checkLabel.Dock=DockStyle.Fill;checkLabel.TextAlign=ContentAlignment.MiddleCenter;checkLabel.ForeColor=Accent;
            checkLabel.AccessibleName="Compare the verification code on your phone";panel.Controls.Add(checkLabel,0,0);panel.SetColumnSpan(checkLabel,2);
            allow.Text="Codes match. Allow";deny.Text="Deny";StyleButton(allow,true);StyleButton(deny,false);
            allow.Click+=delegate{ReplyToPair(true);};deny.Click+=delegate{ReplyToPair(false);};
            panel.Controls.Add(allow,0,1);panel.Controls.Add(deny,1,1);connection.Controls.Add(panel,0,4);panel.Visible=false;
            var scan=Horizontal(-57,-43);qr.Dock=DockStyle.Fill;qr.SizeMode=PictureBoxSizeMode.Zoom;qr.Margin=new Padding(7);
            qr.AccessibleName="Private pairing QR code";scan.Controls.Add(qr,0,0);
            var code=Stack(new TableLayoutPanel(),36,36,0);code.BackColor=Color.Transparent;
            code.Controls.Add(Caption("Six-character code",10,Muted,true),0,0);
            shortCode.Dock=DockStyle.Fill;shortCode.Font=new Font("Consolas",14f);shortCode.ReadOnly=true;shortCode.BackColor=Pale;
            shortCode.ForeColor=Ink;shortCode.TextAlign=HorizontalAlignment.Center;shortCode.AccessibleName="Manual pairing code";
            code.Controls.Add(shortCode,0,1);code.Controls.Add(Caption("Start a connection to generate a code.",9,Muted),0,2);
            scan.Controls.Add(code,1,0);connection.Controls.Add(scan,0,5);
            State(connection,status,6,"Select your network, then start.");status.AccessibleName="Connection status";
            var actions=Horizontal(-34,-33,-33);
            start.Text="Start local";stop.Text="Stop connection";internet.Text="Connect over internet";
            StyleButton(start,true);StyleButton(stop,false);StyleButton(internet,false);
            internet.Click+=delegate{OpenInternetSetup();};
            start.Click+=delegate{StartSession();};stop.Click+=delegate{StopOnRequest("Connection stopped.");};
            actions.Controls.Add(start,0,0);actions.Controls.Add(internet,1,0);actions.Controls.Add(stop,2,0);connection.Controls.Add(actions,0,7);
        }
        public ControlWindow(bool startHidden=false)
        {
            darkPalette=false; // A new window starts from the light source palette.
            Text="FRIDAY - AI Remote assistant";Icon=FridayIcon;StartPosition=FormStartPosition.CenterScreen;
            DoubleBuffered=true;BackColor=Canvas;ForeColor=Ink;Font=new Font("Segoe UI",10f);AutoScaleMode=AutoScaleMode.Dpi;navigationTimer.Interval=15;navigationTimer.Tick+=delegate{NavigationFrame();};
            ClientSize=new Size(1220,733);MinimumSize=new Size(977,691);
            BuildPairing();
            var shell=Horizontal(207,-100);Controls.Add(shell);
            var rail=Stack(new BufferedTable(),71,32,47,47,47,47,47,47,0,60);
            rail.Padding=new Padding(15,15,15,14);rail.BackColor=Rail;shell.Controls.Add(rail,0,0);
            var brand=Horizontal(47,-100);
            var logo=new Glyph("logo");logo.Margin=new Padding(0,9,0,10);brand.Controls.Add(logo,0,0);
            var word=Stack(new BufferedTable(),31,19,0);word.BackColor=Color.Transparent;word.Padding=new Padding(5,8,0,0);
            word.Controls.Add(Caption("FRIDAY",17,Ink,true),0,0);
            word.Controls.Add(Caption("Remote Assistant",8.5f,Muted),0,1);
            brand.Controls.Add(word,1,0);rail.Controls.Add(brand,0,0);
            var section=Caption("WORKSPACE",8,Muted,true);section.Margin=new Padding(12,0,0,0);rail.Controls.Add(section,0,1);
            var scroller=new BufferedPanel{Dock=DockStyle.Fill,AutoScroll=true,Margin=new Padding(0),BackColor=Canvas};shell.Controls.Add(scroller,1,0);
            var main=Stack(new BufferedTable(),159,34,102,18,260,0);main.Padding=new Padding(26,20,24,18);
            main.MinimumSize=new Size(733,611);main.BackColor=Canvas;scroller.Controls.Add(main);pageHost=scroller;dashboard=main;

            var hero=new HeroCanvas{Decorated=true,Dock=DockStyle.Fill,Margin=new Padding(0,0,0,12),Padding=new Padding(22,13,24,13)};
            var heroGrid=Horizontal(-100,134);heroGrid.BackColor=Color.Transparent;
            var heroCopy=Stack(new BufferedTable(),23,37,24,37,0);heroCopy.BackColor=Color.Transparent;
            heroCopy.Controls.Add(Caption("DEVICE WORKSPACE",8.6f,Accent,true),0,0);
            var homeTitle=Caption("Command Center",25,Ink,true);homeTitle.Name="DashboardTitle";heroCopy.Controls.Add(homeTitle,0,1);
            heroCopy.Controls.Add(Caption("Manage your laptop and phone from one place.",10,Muted),0,2);
            var pair=new RoundedActionButton{Text="Pair a device",Name="PairDevice"};StyleButton(pair,true);pair.Margin=new Padding(0,3,0,0);pair.Click+=delegate{ShowPairing("");};
            var pairLane=Horizontal(133,-100);pairLane.Controls.Add(pair,0,0);heroCopy.Controls.Add(pairLane,0,3);
            heroGrid.Controls.Add(heroCopy,0,0);heroGrid.Controls.Add(new SignalCore(),1,0);
            hero.Controls.Add(heroGrid);main.Controls.Add(hero,0,0);

            var deviceHeading=Horizontal(-100,114);
            deviceHeading.Controls.Add(Caption("Devices",15.5f,Ink,true),0,0);
            var manage=new RoundedActionButton{Text="Manage devices",Name="ManageDevices"};StyleButton(manage,false);
            manage.Margin=new Padding(0,2,0,6);manage.Click+=delegate{OpenPage(Page.Devices);};deviceHeading.Controls.Add(manage,1,0);
            main.Controls.Add(deviceHeading,0,1);
            var devices=Horizontal(-50,13,-50);devices.Margin=new Padding(0,2,0,2);
            devices.Controls.Add(DeviceCard("laptop","This laptop","WINDOWS",laptopState),0,0);
            devices.Controls.Add(DeviceCard("phone","Android phone","MOBILE DEVICE",phoneState),2,0);
            main.Controls.Add(devices,0,2);

            var lower=Horizontal(-55,15,-45);
            var tools=Stack(new BufferedTable(),35,96,10,96,0);
            tools.Controls.Add(Caption("Quick actions",15.5f,Ink,true),0,0);
            var tiles=Horizontal(-50,-50);
            tiles.Controls.Add(Tile("screen","Remote Control","Use phone as touchpad",()=>OpenPage(Page.Control)),0,0);
            tiles.Controls.Add(Tile("folder","Browse Files","Open File Explorer",()=>OpenPage(Page.Files),0),1,0);
            tools.Controls.Add(tiles,0,1);
            var more=Horizontal(-50,-50);
            more.Controls.Add(Tile("transfer","Transfer Files","Send and receive files",()=>OpenPage(Page.Transfers)),0,0);
            more.Controls.Add(Tile("screen","Screen Share","View the live desktop",()=>OpenPage(Page.ScreenShare),0),1,0);
            tools.Controls.Add(more,0,3);lower.Controls.Add(tools,0,0);

            var activity=Stack(new BufferedTable(),35,99,10,93,0);
            activity.Controls.Add(Caption("Session",15.5f,Ink,true),0,0);
            var state=Card(25,22,28);state.Margin=new Padding(0);
            state.Controls.Add(Caption("Connection status",11,Ink,true),0,0);
            var summary=Caption("Sharing is off",9.5f,Accent,true);summary.AutoEllipsis=true;
            status.TextChanged+=delegate{summary.Text=status.Text;summary.AccessibleDescription=status.Text;};
            state.Controls.Add(summary,0,1);
            var revoke=new RoundedActionButton{Text="Connection controls",Name="ConnectionControls"};StyleButton(revoke,false);revoke.Margin=new Padding(0);revoke.Click+=delegate{ShowPairing("");};
            var bottom=Horizontal(147,-100);bottom.Controls.Add(revoke,0,0);state.Controls.Add(bottom,0,2);
            activity.Controls.Add(state,0,1);
            var transfers=Card(24,21,0);transfers.Margin=new Padding(0);
            transfers.Controls.Add(Caption("Recent transfers",11,Ink,true),0,0);State(transfers,transferState,1,"No transfers in this session");
            transferList.Font=new Font("Segoe UI",9f);transferList.Dock=DockStyle.Fill;transferList.BorderStyle=BorderStyle.None;transferList.ForeColor=Ink;transferList.BackColor=PanelColor;
            transferList.IntegralHeight=false;transferList.AccessibleName="Recent transfers";transfers.Controls.Add(transferList,0,2);
            activity.Controls.Add(transfers,0,3);lower.Controls.Add(activity,2,0);main.Controls.Add(lower,0,4);

            Action<string,int,Page> nav=(name,row,page)=>{
                var n=new NavButton{Text=name,Name="Nav"+page,Destination=page,SelectedPage=row==2,Selection=row==2?1f:0f};
                StyleButton(n,false);n.Margin=new Padding(0,2,0,3);n.FlatAppearance.BorderSize=0;n.BackColor=Rail;n.ForeColor=Ink;n.AccessibleDescription=row==2?"Current page":"";
                n.Click+=delegate{OpenPage(page);};pageButtons.Add(page,n);rail.Controls.Add(n,0,row);
            };
            nav("Dashboard",2,Page.Dashboard);
            nav("Remote Control",3,Page.Control);
            nav("Files",4,Page.Files);
            nav("Transfers",5,Page.Transfers);
            nav("Devices",6,Page.Devices);
            nav("Settings",7,Page.Settings);

            status.TextChanged+=delegate{RefreshPage();};
            var footer=Caption("Device access requires"+Environment.NewLine+"your approval",8.5f,Muted);footer.Margin=new Padding(12,0,0,0);rail.Controls.Add(footer,0,9);
            var trayShow=new ToolStripMenuItem("Open FRIDAY");trayShow.Click+=delegate{ShowWindow();};
            trayStop.Click+=delegate{StopOnRequest("Connection stopped from the tray.");};
            var trayQuit=new ToolStripMenuItem("Quit FRIDAY");trayQuit.Click+=delegate{exiting=true;Close();};
            var trayAppearance=new ToolStripMenuItem("Appearance");AddAppearanceChoices(trayAppearance.DropDownItems);
            trayMenu.Items.AddRange(new ToolStripItem[]{trayShow,trayStop,trayAppearance,new ToolStripSeparator(),trayQuit});
            tray.Icon=Icon;tray.ContextMenuStrip=trayMenu;tray.Text="FRIDAY (stopped)";tray.Visible=true;
            tray.DoubleClick+=delegate{ShowWindow();};tray.BalloonTipClicked+=delegate{if(pending!=null){ShowWindow();ShowPairing("");}};
            FormClosing+=OnClosing;Resize+=delegate{if(WindowState==FormWindowState.Minimized)Hide();};
            deadline.Interval=15000;deadline.Tick+=delegate{StopSession("Startup timed out. Check the network adapter and Node.js.");};
            LoadNetworks();
            ReadAppearance();ApplyAppearance();
            darkHandle=delegate{TitleBar(this);};HandleCreated+=darkHandle;
            SystemEvents.UserPreferenceChanged+=OnWindowsAppearanceChanged;
            InitRememberedHost(startHidden);
        }

        private static readonly Color[,] ThemeColors=new Color[,]{
            {Ink,Color.FromArgb(236,242,250)},
            {PanelColor,Color.FromArgb(21,32,46)},
            {Muted,Color.FromArgb(164,183,202)},
            {Mint,Color.FromArgb(125,227,243)},
            {Canvas,Color.FromArgb(12,19,29)},
            {Accent,Color.FromArgb(105,225,244)},
            {Pale,Color.FromArgb(25,49,65)},
            {Edge,Color.FromArgb(42,60,77)},
            {Rail,Color.FromArgb(15,23,34)},
            {Color.FromArgb(28,124,84),Color.FromArgb(124,226,180)}
        };

        private static void StyleButton(Button b, bool primary)
        {
            b.Dock=DockStyle.Fill; b.FlatStyle=FlatStyle.Flat; b.FlatAppearance.BorderSize=1;b.FlatAppearance.BorderColor=Shade(primary?Accent:Edge);b.FlatAppearance.MouseOverBackColor=Shade(primary?Accent:Pale);
            var round=b as RoundedActionButton;
            if(round!=null){round.Primary=primary;b.BackColor=Color.Transparent;b.FlatAppearance.BorderSize=0;}
            else b.BackColor=primary?Accent:PanelColor;
            b.ForeColor=primary?Color.White:Ink; b.Cursor=Cursors.Hand;
            b.Font=new Font("Segoe UI",9f,FontStyle.Bold);
        }
        private static bool PrivateAddress(IPAddress a)
        {
            byte[] v=a.GetAddressBytes();
            return v.Length==4 && (v[0]==10 || (v[0]==192 && v[1]==168) || (v[0]==172 && v[1]>=16 && v[1]<=31));
        }
        private void LoadNetworks()
        {
            string previous=networks.SelectedItem is NetworkChoice?((NetworkChoice)networks.SelectedItem).Address:null;
            var choices=new List<NetworkChoice>();
            try {
                foreach(NetworkInterface n in NetworkInterface.GetAllNetworkInterfaces())
                {
                    if(n.OperationalStatus!=OperationalStatus.Up || n.NetworkInterfaceType==NetworkInterfaceType.Loopback ||
                       n.NetworkInterfaceType==NetworkInterfaceType.Tunnel) continue;
                    foreach(UnicastIPAddressInformation entry in n.GetIPProperties().UnicastAddresses)
                    {
                        if(entry.Address.AddressFamily!=AddressFamily.InterNetwork || !PrivateAddress(entry.Address)) continue;
                        string ip=entry.Address.ToString();
                        choices.Add(new NetworkChoice {Address=ip, Display=n.Name+"  ("+ip+")",
                            Wifi=n.NetworkInterfaceType==NetworkInterfaceType.Wireless80211});
                    }
                }
            } catch(NetworkInformationException) {}
            choices.Sort((x,y)=> x.Wifi==y.Wifi?StringComparer.CurrentCulture.Compare(x.Display,y.Display):x.Wifi?-1:1);
            networks.Items.Clear(); foreach(NetworkChoice n in choices) networks.Items.Add(n);
            int index=choices.FindIndex(n=>n.Address==previous);
            if(choices.Count>0) networks.SelectedIndex=index<0?0:index;
            status.Text=choices.Count>0?"Select your network, then start.":"No private network address found. Join Wi-Fi and then refresh.";
            SetActive(false);
        }

        private static string NodePath()
        {
            var roots=new List<string>();
            roots.Add(Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.ProgramFiles),"nodejs"));
            roots.Add(Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.ProgramFilesX86),"nodejs"));
            foreach(string segment in (Environment.GetEnvironmentVariable("PATH")??"").Split(';'))
                if(!String.IsNullOrWhiteSpace(segment)) roots.Add(segment.Trim().Trim('"'));
            foreach(string folder in roots)
            {
                try {
                    if(!Path.IsPathRooted(folder)) continue;
                    string p=Path.Combine(folder,"node.exe");
                    if(File.Exists(p)) return p;
                } catch(ArgumentException) {}
            }
            return null;
        }
        private void OpenInternetSetup()
        {
            if(session!=null)return;
            using(var setup=new PrivateInternetDialog(RememberedProfile.Read()){Icon=Icon}){
                if(setup.ShowDialog(pairWindow)==DialogResult.OK)
                    StartConnection(setup.HostAddress,setup.PhoneAddress,setup.Remember?
                        new RememberedProfile(setup.HostAddress,setup.PhoneAddress,desktop.Checked,filesAccess.Checked,setup.StartAtSignIn):null);
            }
        }
        private void StartSession()
        {
            var local=networks.SelectedItem as NetworkChoice;
            if(local!=null)StartConnection(local.Address,null);
        }
        private void StartConnection(string address,string meshPeer,RememberedProfile remember=null)
        {
            if(session!=null||forgettingRemembered)return;bool useMesh=meshPeer!=null;
            string node=NodePath(), server=Path.Combine(home,"server.cjs");
            IPAddress parsed;
            if(useMesh){
                if(!PrivateInternetDialog.Valid(address)||!PrivateInternetDialog.Valid(meshPeer)||address==meshPeer)return;
            }else if(!IPAddress.TryParse(address,out parsed)||!PrivateAddress(parsed))return;
            if(node==null){status.Text="Node.js was not found. Install Node.js LTS and reopen FRIDAY.";return;}
            if(!File.Exists(server)||(desktop.Checked&&!File.Exists(Path.Combine(home,"DesktopHelper.exe")))||(filesAccess.Checked&&!File.Exists(Path.Combine(home,"files.cjs")))){
                status.Text="App files are missing. Keep FRIDAY.exe in its windows folder.";return;
            }
            bool share=desktop.Checked, allowFiles=filesAccess.Checked;
            var p=new Process();
            p.StartInfo=new ProcessStartInfo(node,"server.cjs "+(share?"--desktop ":"")+(allowFiles?"--files ":"")+(remember!=null?"--remember ":"")+(useMesh?"--mesh-peer "+meshPeer+" ":"")+"--host "+address){
                WorkingDirectory=home, UseShellExecute=false, CreateNoWindow=true, WindowStyle=ProcessWindowStyle.Hidden,
                RedirectStandardInput=true, RedirectStandardOutput=true, RedirectStandardError=true
            };
            p.StartInfo.EnvironmentVariables["JARVIS_TRAY"]="1";
            p.EnableRaisingEvents=true;
            p.OutputDataReceived += (s,e)=>{
                string line=e.Data;
                if(line==null)return;
                if(line.StartsWith("PHONEFRAME ",StringComparison.Ordinal)){
                    int epoch=previewEpoch;
                    if(line.Length<=131083)Later(()=>{if(session==p&&previewEpoch==epoch&&phonePreview!=null)phonePreview.Display(line.Substring(11));});
                    return;
                }
                if(line.StartsWith("PHONEFOLDER ",StringComparison.Ordinal)){
                    int epoch=folderEpoch;
                    if(line.Length<=49164)Later(()=>{if(session==p&&folderEpoch==epoch&&phoneFolder!=null)phoneFolder.Display(line.Substring(12));});
                    return;
                }
                Later(()=>HandleLine(p,line,share));
            };
            p.ErrorDataReceived += (s,e)=> {
                if(useMesh&&e.Data!=null&&e.Data.StartsWith("MESH ERROR ",StringComparison.Ordinal)&&e.Data.Length<=240){
                    string message=e.Data.Substring(11);
                    Later(()=>{if(session==p){meshFailure=message;status.Text=message;}});
                    return;
                }
                if(e.Data!=null&&e.Data.IndexOf("already in use",StringComparison.OrdinalIgnoreCase)>=0)
                    Later(()=>{if(session==p) status.Text="Another FRIDAY connection is using the port. Stop the old session first.";});
            };
            p.Exited += (s,e) => Later(()=>{
                if(session!=p)return;
                if(status.Text.StartsWith("Another FRIDAY",StringComparison.Ordinal)) StopSession(status.Text);
                else StopSession(meshFailure??(receivedQr?"Connection ended. Start a new session to pair.":(useMesh?"Could not start the private link. Check that both devices are signed into the same Tailscale account.":"Couldn't start. Close any old FRIDAY window and check your network.")));
            });
            session=p;sessionMesh=useMesh;meshFailure=null;activeRemembered=remember;
            status.Text=useMesh?"Checking your private internet link...":"Starting a private local connection..."; laptopState.Text="Starting local session"; phoneState.Text="Waiting to pair";
            SetActive(true);
            try {
                if(!p.Start())throw new InvalidOperationException();
                p.BeginOutputReadLine();p.BeginErrorReadLine();deadline.Start();
            }catch(Exception){StopSession("Couldn't launch FRIDAY. Check Node.js and the app folder.");}
        }
        private void Later(Action a)
        {
            try { if(IsHandleCreated&&!IsDisposed) BeginInvoke(a); }catch(InvalidOperationException){}
        }
        private void HandleLine(Process p,string line,bool share)
        {
            if (session!=p || line.Length>13000) return;
            if(line=="PHONEPREVIEW STOPPED"){
                if(phonePreview!=null)phonePreview.Clear("Sharing stopped. To share again, start on your phone.");
                return;
            }
            if(line=="OUTBOX READY"||line=="OUTBOX ERROR"){
                outboxNotice=line=="OUTBOX READY"?
                    "Ready to save on Android: File Explorer > Incoming from laptop.":
                    "File couldn't be offered. Check its size, location and permissions.";
                RefreshPage();return;
            }
            if(line=="PAIRED")
            {
                paired=true;phoneState.ForeColor=Shade(Color.FromArgb(28,124,84));phoneState.Text="●  Paired to this session";status.Text="Phone paired. Connection active.";status.ForeColor=Shade(Mint);return;
            }
            else if(line.StartsWith("TRANSFER ",StringComparison.Ordinal))
            {
                Match transfer=Regex.Match(line,@"\ATRANSFER (upload|download) ([0-9]{1,12})\z",RegexOptions.CultureInvariant);
                long bytes;
                if(transfer.Success&&Int64.TryParse(transfer.Groups[2].Value,out bytes))
                {
                    string direction=transfer.Groups[1].Value=="upload"?"Phone to laptop":"Laptop to phone";
                    string size=bytes<1024?bytes+" B":bytes<1048576?(bytes/1024d).ToString("0.0")+" KB":(bytes/1048576d).ToString("0.0")+" MB";
                    transferList.Items.Insert(0,DateTime.Now.ToString("HH:mm")+"   "+direction+"   "+size);
                    if(transferList.Items.Count>30)transferList.Items.RemoveAt(30);
                    transferState.Text="Shown for this session: "+transferList.Items.Count;RefreshPage();
                }
                return;
            }
            if(line=="REMEMBERED PAIRED"){
                RememberPairingAccepted();return;
            }
            if(sessionMesh&&line=="MESH READY REMEMBERED"){
                deadline.Stop();ReplaceQr(null);
                shortCode.Text="Remembered";
                status.Text="Private link ready. Select this laptop in Android Devices.";
                laptopState.Text="Private link ready";phoneState.Text="Remembered phone, waiting";
                tray.Text="FRIDAY (remembered host)";
                RememberPairingAccepted();
                return;
            }
            if(sessionMesh&&line=="MESH READY"){
                shortCode.Text="Scan QR";receivedCode=true;
            }
            else if(line.StartsWith("SHORT ",StringComparison.Ordinal))
            {
                string value=line.Substring(6).Trim();
                if(Regex.IsMatch(value,@"\A[0-9A-HJKMNP-TV-Z]{6}\z",RegexOptions.CultureInvariant))
                {
                    shortCode.Text=value; receivedCode=true;
                }
            }
            else if(line.StartsWith("QR ",StringComparison.Ordinal))
            {
                var rows=line.Substring(3).Split('/');
                if(rows.Length>=21 && rows.Length<=100 && rows[0].Length>=21 && rows[0].Length<=100)
                {
                    int w=rows[0].Length, h=rows.Length;
                    foreach(string row in rows)if(row.Length!=w || !Regex.IsMatch(row,@"\A[01]+\z"))return;
                    const int module=6;
                    var img=new Bitmap(w*module,h*module);
                    using(Graphics g=Graphics.FromImage(img))
                    {
                        g.Clear(Color.White);
                        for(int y=0;y<h;y++)for(int x=0;x<w;x++)
                            if(rows[y][x]=='1')g.FillRectangle(Brushes.Black,x*module,y*module,module,module);
                    }
                    ReplaceQr(img); receivedQr=true;
                }
            }
            else if(line.StartsWith("VERIFY ",StringComparison.Ordinal))
            {
                Match check=Regex.Match(line,@"\AVERIFY ([0-9a-f]{32}) ([0-9A-HJKMNP-TV-Z]{6})\z",RegexOptions.CultureInvariant);
                if(check.Success)
                {
                    string id=check.Groups[1].Value, code=check.Groups[2].Value;
                    if(String.Equals(pending,id,StringComparison.Ordinal))return;
                    pending=id;
                    checkLabel.Text="Check that your phone shows: "+code+
                        Environment.NewLine+"Only allow if you requested pairing and the codes match.";
                    allow.Enabled=true; deny.Enabled=true;
                    content.RowStyles[4].Height=99; panel.Visible=true;
                    if(!Visible)tray.ShowBalloonTip(6000,"FRIDAY pairing","Open FRIDAY to compare the verification code.",ToolTipIcon.Info);
                }
                return;
            }
            else if(line.StartsWith("CLEAR ",StringComparison.Ordinal))
            {
                if(String.Equals(pending,line.Substring(6),StringComparison.Ordinal))ClearPair();
                return;
            }
            if(receivedQr&&receivedCode)
            {
                deadline.Stop();
                laptopState.ForeColor=Shade(Color.FromArgb(28,124,84));laptopState.Text=share?"●  Desktop session ready":"●  Local session ready";if(!paired)status.Text=sessionMesh?"Private internet link ready. Scan the QR from FRIDAY on Android.":"Scan the QR or enter the private code.";
                status.ForeColor=Shade(Mint);
                tray.Text=share?"FRIDAY (desktop active)":"FRIDAY (voice active)";
            }
        }
        private void ReplyToPair(bool approved)
        {
            string id=pending; Process p=session;
            if(id==null||p==null||!allow.Enabled)return;
            allow.Enabled=false; deny.Enabled=false;
            try {
                if(p.HasExited)throw new InvalidOperationException();
                p.StandardInput.WriteLine((approved?"approve ":"deny ")+id);
                p.StandardInput.Flush();
                checkLabel.Text=approved?"Approval sent. Waiting for the phone.":"Pairing denied.";
            }catch(Exception){
                ClearPair();
                status.Text="The pairing request could not be sent.";
            }
        }
        private void ClearPair()
        {
            pending=null; checkLabel.Text=""; allow.Enabled=false; deny.Enabled=false;
            panel.Visible=false; content.RowStyles[4].Height=0;
        }
        private void ReplaceQr(Image image)
        {
            Image old=qr.Image; qr.Image=image;
            if(old!=null)old.Dispose();
        }
        private void SetActive(bool active)
        {
            start.Enabled=!active&&!forgettingRemembered&&networks.SelectedIndex>=0;
            stop.Enabled=active; trayStop.Enabled=active;internet.Enabled=!active&&!forgettingRemembered;
            networks.Enabled=!active; desktop.Enabled=!active; filesAccess.Enabled=!active; refresh.Enabled=!active;
        }
        private void StopSession(string message)
        {
            deadline.Stop();
            Process p=session;session=null;sessionMesh=false;meshFailure=null;activeRemembered=null;
            outboxNotice="";
            if(phonePreview!=null)phonePreview.Close();
            if(phoneFolder!=null)phoneFolder.Close();
            receivedQr=false;receivedCode=false;paired=false;laptopState.ForeColor=Shade(Muted);phoneState.ForeColor=Shade(Muted);laptopState.Text="Session stopped";phoneState.Text="Not paired";transferList.Items.Clear();transferState.Text="No transfers in this session";ReplaceQr(null);ClearPair();
            shortCode.Clear(); status.Text=message;status.ForeColor=Shade(Muted);
            tray.Text="FRIDAY (stopped)"; SetActive(false);
            if(p!=null){
                try {
                    if(!p.HasExited){
                        try {p.StandardInput.WriteLine("stop");p.StandardInput.Close();}catch(Exception){}
                        if(!p.WaitForExit(650))p.Kill();
                    }
                }catch(Exception){}finally{p.Dispose();}
            }
        }
        private void ShowWindow()
        {
            Show(); WindowState=FormWindowState.Normal; Activate();
        }
        private void OnClosing(object sender, FormClosingEventArgs e)
        {
            if(e.CloseReason==CloseReason.UserClosing&&!exiting){e.Cancel=true; Hide(); return;}
            SystemEvents.UserPreferenceChanged-=OnWindowsAppearanceChanged; HandleCreated-=darkHandle;
            rememberedRetry.Stop();FinishNavigation();StopSession("Connection stopped."); if(pairWindow!=null)pairWindow.Dispose(); tray.Visible=false; tray.Dispose(); trayMenu.Dispose(); deadline.Dispose();
        }

        [STAThread]
        private static void Main(string[] args)
        {
            bool owner;
            using(var singleton=new Mutex(true,@"Local\JarvisLinkTray",out owner))
            {
                bool startHidden=Array.IndexOf(args,"--background")>=0;
                if(!owner){if(!startHidden)MessageBox.Show("FRIDAY is already open. Find it in the system tray.","FRIDAY");return;}
                Application.EnableVisualStyles();
                Application.SetCompatibleTextRenderingDefault(false);
                Application.Run(new ControlWindow(startHidden));
            }
        }
    }
}
