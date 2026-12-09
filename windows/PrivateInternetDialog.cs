using System;
using System.Drawing;
using System.Net;
using System.Net.NetworkInformation;
using System.Net.Sockets;
using System.Text.RegularExpressions;
using System.Windows.Forms;

namespace JarvisLink
{
    internal sealed class PrivateInternetDialog:Form
    {
        private readonly TextBox host=new TextBox();
        private readonly TextBox peer=new TextBox();
        private readonly CheckBox remember=new CheckBox(), startAtSignIn=new CheckBox();
        internal bool Remember { get { return remember.Checked; } }
        internal bool StartAtSignIn { get { return remember.Checked&&startAtSignIn.Checked; } }
        internal string HostAddress { get { return host.Text.Trim(); } }
        internal string PhoneAddress { get { return peer.Text.Trim(); } }

        internal PrivateInternetDialog(RememberedProfile saved=null)
        {
            Text="FRIDAY - Private internet link";AutoScaleMode=AutoScaleMode.Dpi;ClientSize=new Size(560,370);MinimumSize=new Size(520,390);
            BackColor=Color.FromArgb(10,23,35);ForeColor=Color.FromArgb(217,239,246);
            Font=new Font("Segoe UI",10);StartPosition=FormStartPosition.CenterParent;FormBorderStyle=FormBorderStyle.FixedDialog;
            MaximizeBox=false;MinimizeBox=false;ShowInTaskbar=false;
            var layout=new TableLayoutPanel{Dock=DockStyle.Fill,Padding=new Padding(19),ColumnCount=1,RowCount=8};
            foreach(int h in new[]{36,62,35,35,31,33,34,39})layout.RowStyles.Add(new RowStyle(SizeType.Absolute,h));
            var title=LabelText("Connect across networks");title.Font=new Font("Segoe UI",17,FontStyle.Bold);layout.Controls.Add(title,0,0);
            layout.Controls.Add(LabelText("Connect Windows and Android to the same personal Tailscale account. Enter the phone's Tailscale IPv4 address. FRIDAY will accept this phone only."),0,1);
            host.Text=saved==null?Detect():saved.Host;
            peer.Text=saved==null?"":saved.Peer;
            host.MaxLength=15;peer.MaxLength=15;
            remember.Text="Remember this phone after the first QR scan";
            startAtSignIn.Text="Keep FRIDAY available after Windows sign-in";
            foreach(var check in new[]{remember,startAtSignIn}){check.Dock=DockStyle.Fill;check.ForeColor=ForeColor;}
            remember.Checked=saved!=null;startAtSignIn.Checked=saved!=null&&saved.StartAtSignIn;
            startAtSignIn.Enabled=remember.Checked;
            remember.CheckedChanged+=delegate{startAtSignIn.Enabled=remember.Checked;if(!remember.Checked)startAtSignIn.Checked=false;};
            layout.Controls.Add(remember,0,4);layout.Controls.Add(startAtSignIn,0,5);
            AddField(layout,host,2,"Windows Tailscale IP");AddField(layout,peer,3,"Android Tailscale IP");
            var error=LabelText("");error.ForeColor=Color.FromArgb(255,164,151);layout.Controls.Add(error,0,6);
            var actions=new TableLayoutPanel{Dock=DockStyle.Fill,ColumnCount=2};
            actions.ColumnStyles.Add(new ColumnStyle(SizeType.Percent,55));actions.ColumnStyles.Add(new ColumnStyle(SizeType.Percent,45));
            var start=new Button{Text="Start private link",Dock=DockStyle.Fill,BackColor=Color.FromArgb(15,66,84),ForeColor=ForeColor,FlatStyle=FlatStyle.Flat};
            var cancel=new Button{Text="Cancel",Dock=DockStyle.Fill,DialogResult=DialogResult.Cancel,FlatStyle=FlatStyle.Flat};
            start.Click+=delegate{
                if(!(Valid(HostAddress)&&Valid(PhoneAddress))||HostAddress==PhoneAddress){
                    error.Text="Enter two different Tailscale IPv4 addresses (100.64–100.127).";return;
                }
                DialogResult=DialogResult.OK;Close();
            };
            AcceptButton=start;CancelButton=cancel;actions.Controls.Add(start,0,0);actions.Controls.Add(cancel,1,0);
            layout.Controls.Add(actions,0,7);Controls.Add(layout);
        }

        private Label LabelText(string value){return new Label{Text=value,ForeColor=ForeColor,AutoSize=false,TextAlign=ContentAlignment.MiddleLeft,Dock=DockStyle.Fill};}
        private void AddField(TableLayoutPanel layout,TextBox text,int index,string label)
        {
            var row=new TableLayoutPanel{Dock=DockStyle.Fill,ColumnCount=2};
            row.ColumnStyles.Add(new ColumnStyle(SizeType.Absolute,165));row.ColumnStyles.Add(new ColumnStyle(SizeType.Percent,100));
            row.Controls.Add(LabelText(label),0,0);text.Dock=DockStyle.Fill;text.AccessibleName=label;
            text.ForeColor=ForeColor;text.BackColor=Color.FromArgb(15,39,54);row.Controls.Add(text,1,0);layout.Controls.Add(row,0,index);
        }

        internal static bool Valid(string raw)
        {
            if(String.IsNullOrEmpty(raw)||!Regex.IsMatch(raw,@"\A100\.(?:0|[1-9]\d{0,2})\.(?:0|[1-9]\d{0,2})\.(?:0|[1-9]\d{0,2})\z"))return false;
            IPAddress ip;
            if(!IPAddress.TryParse(raw,out ip)||ip.AddressFamily!=AddressFamily.InterNetwork)return false;
            var bytes=ip.GetAddressBytes();
            return bytes[1]>=64&&bytes[1]<=127;
        }

        private static string Detect()
        {
            try{
                foreach(var n in NetworkInterface.GetAllNetworkInterfaces()){
                    if(n.OperationalStatus!=OperationalStatus.Up||
                        (n.Name+" "+n.Description).IndexOf("Tailscale",StringComparison.OrdinalIgnoreCase)<0)continue;
                    foreach(var a in n.GetIPProperties().UnicastAddresses){
                        string value=a.Address.ToString();
                        if(Valid(value))return value;
                    }
                }
            }catch(NetworkInformationException){}
            return "";
        }
    }
}
