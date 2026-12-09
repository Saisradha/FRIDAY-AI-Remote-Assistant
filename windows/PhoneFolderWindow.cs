using System;
using System.Drawing;
using System.Text;
using System.Web.Script.Serialization;
using System.Windows.Forms;

namespace JarvisLink
{
    internal sealed class PhoneFolderWindow:Form
    {
        public sealed class Entry { public string name { get; set; } public string kind { get; set; } public long? size { get; set; } }
        public sealed class Snapshot { public Entry[] entries { get; set; } public bool truncated { get; set; } }
        private readonly Label state=new Label();
        private readonly ListView files=new ListView();
        private readonly JavaScriptSerializer parser=new JavaScriptSerializer { MaxJsonLength=49152, RecursionLimit=5 };

        internal PhoneFolderWindow(Action request)
        {
            Text="FRIDAY - Phone Files";Size=new Size(660,460);MinimumSize=new Size(430,310);Font=new Font("Segoe UI",10);
            var surface=Color.FromArgb(8,20,31);var ink=Color.FromArgb(214,239,247);
            BackColor=surface;ForeColor=ink;
            var layout=new TableLayoutPanel{Dock=DockStyle.Fill,ColumnCount=1,RowCount=3,Padding=new Padding(15)};
            layout.RowStyles.Add(new RowStyle(SizeType.Absolute,47));layout.RowStyles.Add(new RowStyle(SizeType.Percent,100));layout.RowStyles.Add(new RowStyle(SizeType.Absolute,45));
            state.Dock=DockStyle.Fill;state.TextAlign=ContentAlignment.MiddleLeft;layout.Controls.Add(state,0,0);
            files.Dock=DockStyle.Fill;files.View=View.Details;files.HeaderStyle=ColumnHeaderStyle.Nonclickable;files.FullRowSelect=true;
            files.BackColor=Color.FromArgb(12,28,42);files.ForeColor=ink;files.AccessibleName="Shared Android folder contents";
            files.Columns.Add("Name",310);files.Columns.Add("Type",110);files.Columns.Add("Size",100);layout.Controls.Add(files,0,1);
            var again=new Button{Text="Request another folder",Dock=DockStyle.Right,Width=200,FlatStyle=FlatStyle.Flat};
            again.Click+=delegate{Waiting();request();};layout.Controls.Add(again,0,2);
            Controls.Add(layout);Waiting();
        }
        private void Waiting()
        {
            files.Items.Clear();state.Text="On Android, tap Share a phone folder and choose what to show.";
        }
        internal bool Display(string payload)
        {
            if(payload.Length<4||payload.Length>49152)return false;
            Snapshot page;
            try{page=parser.Deserialize<Snapshot>(new UTF8Encoding(false,true).GetString(Convert.FromBase64String(payload)));}
            catch(Exception ex){
                if(ex is ArgumentException||ex is FormatException||ex is InvalidOperationException)return false;
                throw;
            }
            if(page==null||page.entries==null||page.entries.Length>150)return false;
            files.BeginUpdate();files.Items.Clear();
            foreach(var entry in page.entries){
                if(entry==null||String.IsNullOrEmpty(entry.name)||entry.name.Length>255||entry.kind!="file"&&entry.kind!="folder")continue;
                string size=entry.size.HasValue&&entry.size.Value>=0?entry.size.Value.ToString("N0")+" B":"";
                files.Items.Add(new ListViewItem(new[]{entry.name,entry.kind=="folder"?"Folder":"File",size}));
            }
            files.EndUpdate();
            state.Text=files.Items.Count==0?"No files shown in this folder.":files.Items.Count+" entries shared by the phone"+(page.truncated?" (list limited).":".");
            return true;
        }
    }
}
