using System;
using System.Drawing;
using System.IO;
using System.Runtime.InteropServices;
using System.Windows.Forms;

namespace JarvisLink
{
    internal sealed class PhonePreviewWindow:Form
    {
        private static readonly Color Ink=Color.FromArgb(214,239,247);
        private static readonly Color Surface=Color.FromArgb(8,20,31);
        private readonly PictureBox screen=new PictureBox();
        private readonly Label status=new Label();
        private readonly Timer expiry=new Timer{Interval=8000};

        internal PhonePreviewWindow()
        {
            Text="FRIDAY - Phone Screen";Size=new Size(760,640);MinimumSize=new Size(440,390);
            BackColor=Surface;ForeColor=Ink;Font=new Font("Segoe UI",10);
            var layout=new TableLayoutPanel{Dock=DockStyle.Fill,ColumnCount=1,RowCount=2,Padding=new Padding(14)};
            layout.RowStyles.Add(new RowStyle(SizeType.Absolute,50));layout.RowStyles.Add(new RowStyle(SizeType.Percent,100));
            status.Dock=DockStyle.Fill;status.TextAlign=ContentAlignment.MiddleLeft;layout.Controls.Add(status,0,0);
            screen.BackColor=Color.FromArgb(4,12,20);screen.SizeMode=PictureBoxSizeMode.Zoom;screen.Dock=DockStyle.Fill;
            screen.AccessibleName="Live Android screen preview";layout.Controls.Add(screen,0,1);Controls.Add(layout);
            expiry.Tick+=delegate{Clear("Preview paused. Waiting for your phone.");};
            Clear("On the paired phone, tap Share phone screen and approve Android's prompt.");
        }

        internal void Clear(string message)
        {
            expiry.Stop();Image previous=screen.Image;screen.Image=null;if(previous!=null)previous.Dispose();
            status.Text=message;
        }

        internal bool Display(string payload)
        {
            if(payload.Length<12||payload.Length>131072)return false;
            Bitmap image;
            try{
                byte[] bytes=Convert.FromBase64String(payload);
                if(!BoundedJpeg(bytes))return false;
                using(var stream=new MemoryStream(bytes,false))
                using(var decoded=Image.FromStream(stream,false,true))
                {
                    if(decoded.Width<1||decoded.Height<1||decoded.Width>1440||decoded.Height>1440)return false;
                    image=new Bitmap(decoded);
                }
            }catch(Exception ex){
                if(ex is FormatException||ex is ArgumentException||ex is ExternalException||ex is OutOfMemoryException)return false;
                throw;
            }
            Image previous=screen.Image;screen.Image=image;if(previous!=null)previous.Dispose();
            status.Text="Live phone screen  |  View only";
            expiry.Stop();expiry.Start();return true;
        }

        private static bool BoundedJpeg(byte[] b)
        {
            if(b.Length<8||b.Length>98304||b[0]!=255||b[1]!=216)return false;
            int p=2;
            while(p<b.Length-5&&b[p++]==255){
                while(p<b.Length&&b[p]==255)p++;
                if(p+2>=b.Length)return false;
                int marker=b[p++];
                if(marker==0xDA||marker==0xD9)return false;
                int size=(b[p]<<8)|b[p+1];
                if(size<2||p+size>b.Length)return false;
                if(marker==0xC0||marker==0xC1||marker==0xC2){
                    if(size<8)return false;
                    int h=(b[p+3]<<8)|b[p+4], w=(b[p+5]<<8)|b[p+6];
                    return h>0&&w>0&&h<=1440&&w<=1440;
                }
                p+=size;
            }
            return false;
        }

        protected override void Dispose(bool disposing)
        {
            if(disposing){
                expiry.Stop();expiry.Dispose();
                Image previous=screen.Image;screen.Image=null;if(previous!=null)previous.Dispose();
            }
            base.Dispose(disposing);
        }
    }
}
