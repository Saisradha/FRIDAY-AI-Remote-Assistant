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

namespace JarvisLink
{
    internal sealed class ControlWindow : Form
    {
        private static readonly Color Ink = Color.FromArgb(226, 239, 254);
        private static readonly Color PanelColor = Color.FromArgb(23, 44, 63);
        private static readonly Color Muted = Color.FromArgb(158, 183, 209);
        private static readonly Color Mint = Color.FromArgb(78, 225, 236);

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
        private readonly Button allow = new Button(), deny = new Button();
        private TableLayoutPanel content;
        private string pending;
        private readonly Button start = new Button();
        private readonly Button stop = new Button();
        private readonly Button refresh = new Button();
        private readonly NotifyIcon tray = new NotifyIcon();
        private readonly ContextMenuStrip trayMenu = new ContextMenuStrip();
        private readonly ToolStripMenuItem trayStop = new ToolStripMenuItem("Stop connection");
        private readonly System.Windows.Forms.Timer deadline = new System.Windows.Forms.Timer();
        private readonly string home = AppDomain.CurrentDomain.BaseDirectory;

        private Process session;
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

        private static readonly Color Canvas=Color.FromArgb(10,18,32);
        private sealed class RoundedCard:TableLayoutPanel
        {
            protected override void OnPaintBackground(PaintEventArgs e)
            {
                if(Width<3||Height<3)return;
                e.Graphics.Clear(Canvas);e.Graphics.SmoothingMode=SmoothingMode.AntiAlias;
                int r=Math.Min(28,Math.Min(Width-1,Height-1));
                using(var p=new GraphicsPath()){
                    p.AddArc(0,0,r,r,180,90);p.AddArc(Width-1-r,0,r,r,270,90);
                    p.AddArc(Width-1-r,Height-1-r,r,r,0,90);p.AddArc(0,Height-1-r,r,r,90,90);
                    p.CloseFigure();using(var fill=new SolidBrush(Color.FromArgb(15,29,46)))e.Graphics.FillPath(fill,p);
                    using(var pen=new Pen(Color.FromArgb(28,59,78)))e.Graphics.DrawPath(pen,p);
                }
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
        public ControlWindow()
        {
            Text="FRIDAY - AI Remote assistant";Icon=SystemIcons.Application;StartPosition=FormStartPosition.CenterScreen;
            BackColor=Canvas;ForeColor=Ink;Font=new Font("Segoe UI",10f);AutoScaleMode=AutoScaleMode.Dpi;
            ClientSize=new Size(1090,748);MinimumSize=new Size(890,710);
            var shell=Twin(17,83);Controls.Add(shell);
            var rail=Stack(new TableLayoutPanel(),85,42,42,42,42,0,46,34);rail.BackColor=Color.FromArgb(11,23,39);rail.Padding=new Padding(12,12,12,11);
            shell.Controls.Add(rail,0,0);
            rail.Controls.Add(Caption("FRIDAY\nAI REMOTE ASSISTANT",12,Mint,true),0,0);
            var page=new Panel {Dock=DockStyle.Fill,AutoScroll=true,Margin=new Padding(0)};shell.Controls.Add(page,1,0);
            var main=Stack(new TableLayoutPanel(),111,106,0);main.Padding=new Padding(17,15,7,0);
            main.MinimumSize=new Size(680,650);page.Controls.Add(main);
            var banner = new Banner { Dock=DockStyle.Fill, Margin=new Padding(0,0,10,12) };
            var titles=Stack(new TableLayoutPanel(),24,41,25);titles.Padding=new Padding(17,5,12,0);titles.BackColor=Color.Transparent;
            titles.Controls.Add(Caption("FRIDAY  /  CONNECTION HUB",9,Color.White,true),0,0);
            titles.Controls.Add(Caption("Your Devices, Connected",24,Color.White,true),0,1);
            titles.Controls.Add(Caption("Pair for a private session on a trusted network.",10,Color.White),0,2);
            banner.Controls.Add(titles);main.Controls.Add(banner,0,0);
            var devices=Twin(50,50);var laptop=Card(22,23,0);var phone=Card(22,23,0);
            laptop.Controls.Add(Caption("MY LAPTOP",9,Mint,true),0,0);laptop.Controls.Add(Caption("Windows desktop",13,Ink,true),0,1);
            phone.Controls.Add(Caption("MY PHONE",9,Mint,true),0,0);phone.Controls.Add(Caption("Android controller",13,Ink,true),0,1);
            State(laptop,laptopState,2,"Session stopped");State(phone,phoneState,2,"Not paired");
            devices.Controls.Add(laptop,0,0);devices.Controls.Add(phone,1,0);main.Controls.Add(devices,0,1);

            var lower=new TableLayoutPanel {Dock=DockStyle.Fill,ColumnCount=3,RowCount=1,Margin=new Padding(0)};
            lower.ColumnStyles.Add(new ColumnStyle(SizeType.Percent,34));lower.ColumnStyles.Add(new ColumnStyle(SizeType.Percent,29));
            lower.ColumnStyles.Add(new ColumnStyle(SizeType.Percent,37));
            var sections=Stack(new TableLayoutPanel(),237,0);lower.Controls.Add(sections,0,0);main.Controls.Add(lower,0,2);
            var storage=Card(30,48,50,32,0);lower.Controls.Add(storage,1,0);
            storage.Controls.Add(Caption("Laptop storage",13,Ink,true),0,0);
            storage.Controls.Add(Caption("Use Files on the paired phone to browse and transfer laptop files.",9,Muted),0,1);
            var enableFiles=new Button {Text="Select file access"};StyleButton(enableFiles,false);
            enableFiles.Click+=delegate{
                if(!filesAccess.Enabled){status.Text="Stop the session to change file permissions.";return;}
                filesAccess.Checked=true;filesAccess.Focus();
            };
            storage.Controls.Add(enableFiles,0,2);
            storage.Controls.Add(Caption("Mobile storage",13,Ink,true),0,3);
            storage.Controls.Add(Caption("Choose files on your phone for upload. This desktop app does not browse phone storage.",9,Muted),0,4);
            var quick=Card(28,24,38,30,30,42,0);sections.Controls.Add(quick,0,0);
            quick.Controls.Add(Caption("Quick actions",14,Ink,true),0,0);
            quick.Controls.Add(Caption("Trusted Wi-Fi or Ethernet",10,Muted),0,1);
            var select=Twin(79,21);
            networks.DropDownStyle=ComboBoxStyle.DropDownList;networks.Dock=DockStyle.Fill;networks.ForeColor=Ink;networks.BackColor=PanelColor;
            networks.AccessibleName="Network adapter";networks.SelectedIndexChanged+=delegate{if(session==null)SetActive(false);};
            refresh.Text="Refresh";StyleButton(refresh,false);refresh.Click+=delegate{if(session==null)LoadNetworks();};
            select.Controls.Add(networks,0,0);select.Controls.Add(refresh,1,0);quick.Controls.Add(select,0,2);
            desktop.Text="Allow live desktop and input";filesAccess.Text="Allow laptop file access and transfers";
            foreach(var check in new[]{desktop,filesAccess}){check.Checked=false;check.Dock=DockStyle.Fill;check.ForeColor=Ink;check.BackColor=Color.Transparent;}
            quick.Controls.Add(desktop,0,3);quick.Controls.Add(filesAccess,0,4);
            var actions=Twin(50,50);start.Text="Start connection";stop.Text="Stop connection";StyleButton(start,true);StyleButton(stop,false);
            start.Click+=delegate{StartSession();};stop.Click+=delegate{StopSession("Connection stopped. The old pairing code is invalid.");};
            actions.Controls.Add(start,0,0);actions.Controls.Add(stop,1,0);quick.Controls.Add(actions,0,5);
            var transfers=Card(26,27,0);sections.Controls.Add(transfers,0,1);transfers.Controls.Add(Caption("Recent transfers",14,Ink,true),0,0);
            State(transfers,transferState,1,"No transfers in this session");
            transferList.Dock=DockStyle.Fill;transferList.BorderStyle=BorderStyle.None;transferList.ForeColor=Ink;transferList.BackColor=Color.FromArgb(15,29,46);
            transferList.IntegralHeight=false;transferList.AccessibleName="Completed transfers";transfers.Controls.Add(transferList,0,2);

            var connection=Card(29,46,0,63,1,30);content=connection;lower.Controls.Add(connection,2,0);
            connection.Controls.Add(Caption("Connection status",14,Ink,true),0,0);State(connection,status,1,"Select your network, then start.");
            status.AccessibleName="Connection status";
            qr.Dock=DockStyle.Fill;qr.SizeMode=PictureBoxSizeMode.Zoom;qr.Margin=new Padding(5,0,5,5);qr.AccessibleName="Private pairing QR code";
            connection.Controls.Add(qr,0,2);var manual=Stack(new TableLayoutPanel(),23,0);
            manual.Controls.Add(Caption("Manual pairing code",10,Muted),0,0);
            shortCode.Dock=DockStyle.Fill;shortCode.Font=new Font("Consolas",14f);shortCode.ReadOnly=true;shortCode.BackColor=PanelColor;
            shortCode.ForeColor=Ink;shortCode.TextAlign=HorizontalAlignment.Center;shortCode.AccessibleName="Manual pairing code";
            manual.Controls.Add(shortCode,0,1);connection.Controls.Add(manual,0,3);
            panel.Dock=DockStyle.Fill;panel.ColumnCount=2;panel.RowCount=2;panel.Margin=new Padding(0,0,0,3);
            panel.ColumnStyles.Add(new ColumnStyle(SizeType.Percent,50));panel.ColumnStyles.Add(new ColumnStyle(SizeType.Percent,50));
            panel.RowStyles.Add(new RowStyle(SizeType.Percent,100));panel.RowStyles.Add(new RowStyle(SizeType.Absolute,38));
            checkLabel.Dock=DockStyle.Fill;checkLabel.TextAlign=ContentAlignment.MiddleCenter;checkLabel.ForeColor=Mint;
            checkLabel.AccessibleName="Compare the verification code on your phone";
            panel.Controls.Add(checkLabel,0,0);panel.SetColumnSpan(checkLabel,2);
            allow.Text="Codes match. Allow";deny.Text="Deny";StyleButton(allow,true);StyleButton(deny,false);
            allow.Click+=delegate{ReplyToPair(true);};deny.Click+=delegate{ReplyToPair(false);};
            panel.Controls.Add(allow,0,1);panel.Controls.Add(deny,1,1);connection.Controls.Add(panel,0,4);panel.Visible=false;
            var fold=new LinkLabel{Dock=DockStyle.Fill,TextAlign=ContentAlignment.MiddleCenter,Text="Minimize to tray",LinkColor=Mint};
            fold.LinkClicked+=delegate{Hide();};connection.Controls.Add(fold,0,5);

            Action<string,int,Control> nav=(title,row,target)=>{
                var n=new Button{Text=title,TextAlign=ContentAlignment.MiddleLeft,Padding=new Padding(7,0,0,0)};StyleButton(n,false);
                if(row==1){n.FlatAppearance.BorderSize=1;n.FlatAppearance.BorderColor=Mint;n.ForeColor=Mint;}
                n.Click+=delegate{page.ScrollControlIntoView(target);target.Select();};rail.Controls.Add(n,0,row);
            };
            nav("Dashboard",1,start);nav("My devices",2,shortCode);nav("File transfers",3,transferList);nav("Network settings",4,networks);
            var hide=new Button{Text="Hide to tray"};StyleButton(hide,false);hide.Click+=delegate{Hide();};rail.Controls.Add(hide,0,6);
            rail.Controls.Add(Caption("LOCAL NETWORK ONLY",8,Muted,true),0,7);
            var trayShow=new ToolStripMenuItem("Open FRIDAY");trayShow.Click+=delegate{ShowWindow();};
            trayStop.Click+=delegate{StopSession("Connection stopped from the tray.");};
            var trayQuit=new ToolStripMenuItem("Quit FRIDAY");trayQuit.Click+=delegate{exiting=true;Close();};
            trayMenu.Items.AddRange(new ToolStripItem[]{trayShow,trayStop,new ToolStripSeparator(),trayQuit});
            tray.Icon=Icon;tray.ContextMenuStrip=trayMenu;tray.Text="FRIDAY (stopped)";tray.Visible=true;
            tray.DoubleClick+=delegate{ShowWindow();};tray.BalloonTipClicked+=delegate{if(pending!=null)ShowWindow();};
            FormClosing+=OnClosing;Resize+=delegate{if(WindowState==FormWindowState.Minimized)Hide();};
            deadline.Interval=15000;deadline.Tick+=delegate{StopSession("Startup timed out. Check the network adapter and Node.js.");};
            LoadNetworks();
        }
        private static void StyleButton(Button b, bool primary)
        {
            b.Dock=DockStyle.Fill; b.FlatStyle=FlatStyle.Flat; b.FlatAppearance.BorderSize=0;
            b.BackColor=primary?Mint:PanelColor; b.ForeColor=primary?Color.FromArgb(7,24,36):Ink;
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
        private void StartSession()
        {
            if(session!=null || !(networks.SelectedItem is NetworkChoice))return;
            string node=NodePath(), server=Path.Combine(home,"server.cjs"), address=((NetworkChoice)networks.SelectedItem).Address;
            IPAddress parsed;
            if(!IPAddress.TryParse(address,out parsed)||!PrivateAddress(parsed))return;
            if(node==null){status.Text="Node.js was not found. Install Node.js LTS and reopen FRIDAY.";return;}
            if(!File.Exists(server)||(desktop.Checked&&!File.Exists(Path.Combine(home,"DesktopHelper.exe")))||(filesAccess.Checked&&!File.Exists(Path.Combine(home,"files.cjs")))){
                status.Text="App files are missing. Keep FRIDAY.exe in its windows folder.";return;
            }
            bool share=desktop.Checked, allowFiles=filesAccess.Checked;
            var p=new Process();
            p.StartInfo=new ProcessStartInfo(node,"server.cjs "+(share?"--desktop ":"")+(allowFiles?"--files ":"")+"--host "+address){
                WorkingDirectory=home, UseShellExecute=false, CreateNoWindow=true, WindowStyle=ProcessWindowStyle.Hidden,
                RedirectStandardInput=true, RedirectStandardOutput=true, RedirectStandardError=true
            };
            p.StartInfo.EnvironmentVariables["JARVIS_TRAY"]="1";
            p.EnableRaisingEvents=true;
            p.OutputDataReceived += (s,e)=> { if(e.Data!=null) Later(()=>HandleLine(p,e.Data,share)); };
            p.ErrorDataReceived += (s,e)=> {
                if(e.Data!=null&&e.Data.IndexOf("already in use",StringComparison.OrdinalIgnoreCase)>=0)
                    Later(()=>{if(session==p) status.Text="Another FRIDAY connection is using the port. Stop the old session first.";});
            };
            p.Exited += (s,e) => Later(()=>{
                if(session!=p)return;
                if(status.Text.StartsWith("Another FRIDAY",StringComparison.Ordinal)) StopSession(status.Text);
                else StopSession(receivedQr?"Connection ended. Start a new session to pair.":"Couldn't start. Close any old FRIDAY window and check your network.");
            });
            session=p;
            status.Text="Starting a private local connection..."; laptopState.Text="Starting local session"; phoneState.Text="Waiting to pair";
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
            if(line=="PAIRED")
            {
                paired=true;phoneState.ForeColor=Color.FromArgb(68,237,172);phoneState.Text="●  Paired to this session";status.Text="Phone paired. Connection active.";status.ForeColor=Mint;return;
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
                    transferState.Text="Shown for this session: "+transferList.Items.Count;
                }
                return;
            }
            if(line.StartsWith("SHORT ",StringComparison.Ordinal))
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
                laptopState.ForeColor=Color.FromArgb(68,237,172);laptopState.Text=share?"●  Desktop session ready":"●  Local session ready";if(!paired)status.Text="Scan the QR or enter the private code.";
                status.ForeColor=Mint;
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
            start.Enabled=!active&&networks.SelectedIndex>=0;
            stop.Enabled=active; trayStop.Enabled=active;
            networks.Enabled=!active; desktop.Enabled=!active; filesAccess.Enabled=!active; refresh.Enabled=!active;
        }
        private void StopSession(string message)
        {
            deadline.Stop();
            Process p=session;session=null;
            receivedQr=false;receivedCode=false;paired=false;laptopState.ForeColor=Muted;phoneState.ForeColor=Muted;laptopState.Text="Session stopped";phoneState.Text="Not paired";transferList.Items.Clear();transferState.Text="No transfers in this session";ReplaceQr(null);ClearPair();
            shortCode.Clear(); status.Text=message;status.ForeColor=Muted;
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
            StopSession("Connection stopped."); tray.Visible=false; tray.Dispose(); trayMenu.Dispose(); deadline.Dispose();
        }

        [STAThread]
        private static void Main()
        {
            bool owner;
            using(var singleton=new Mutex(true,@"Local\JarvisLinkTray",out owner))
            {
                if(!owner){MessageBox.Show("FRIDAY is already open. Find it in the system tray.","FRIDAY");return;}
                Application.EnableVisualStyles();
                Application.SetCompatibleTextRenderingDefault(false);
                Application.Run(new ControlWindow());
            }
        }
    }
}
