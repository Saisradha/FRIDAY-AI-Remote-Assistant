using System;
using System.Linq;
using System.Drawing;
using System.Reflection;
using System.Windows.Forms;
using JarvisLink;

internal static class NavigationSmoke
{
    private static Control Find(Control root, Func<Control,bool> match)
    {
        if(match(root))return root;
        return root.Controls.Cast<Control>().Select(c=>Find(c,match)).FirstOrDefault(c=>c!=null);
    }

    private static void Click(Control button)
    {
        if(button==null)throw new InvalidOperationException("Missing button");
        typeof(Control).GetMethod("OnClick",BindingFlags.Instance|BindingFlags.NonPublic)
            .Invoke(button,new object[]{EventArgs.Empty});
    }

    private static void Verify(Control root,string expectedTitle,string action)
    {
        var heading=Find(root,c=>c.Name=="PageTitle");
        if(heading==null||heading.Text!=expectedTitle)throw new InvalidOperationException("Expected page: "+expectedTitle);
        if(Find(root,c=>c is Button&&c.Name==action)==null)throw new InvalidOperationException("Missing action: "+action);
    }

    private static void VerifyDashboard(ControlWindow app,Size size)
    {
        Click(Find(app,c=>c.Name=="NavDashboard"));
        app.Size=size;
        app.PerformLayout();
        Application.DoEvents();
        string[] keys={"PairDevice","ManageDevices","Remote Control","Browse Files","Transfer Files","Screen Share","ConnectionControls"};
        var hit=keys.Select(key=>Find(app,c=>c is Button&&(c.Name==key||c.AccessibleName==key))).ToArray();
        for(int i=0;i<hit.Length;i++){
            var button=hit[i];
            if(button==null||!button.Visible||button.Width<96||button.Height<23)
                throw new InvalidOperationException("Missing or clipped dashboard control: "+keys[i]+" at "+size);
            var box=button.RectangleToScreen(button.ClientRectangle);
            for(Control a=button.Parent;a!=null;a=a.Parent){
                var area=a.RectangleToScreen(a.ClientRectangle);
                if(!area.Contains(box))throw new InvalidOperationException("Control outside visible layout: "+keys[i]+" at "+size+", "+a.GetType().Name);
            }
            for(int j=0;j<i;j++)
                if(box.IntersectsWith(hit[j].RectangleToScreen(hit[j].ClientRectangle)))
                    throw new InvalidOperationException("Dashboard controls overlap: "+keys[i]+" and "+keys[j]);
        }
        if(hit[2].Top!=hit[3].Top||hit[4].Top!=hit[5].Top||
           hit[4].PointToScreen(Point.Empty).Y<=hit[2].PointToScreen(Point.Empty).Y)
            throw new InvalidOperationException("Quick actions should occupy a two-by-two grid");
    }
    [STAThread]
    private static void Main()
    {
        Application.EnableVisualStyles();
        Application.SetCompatibleTextRenderingDefault(false);
        using(var app=new ControlWindow()){
            app.Show();
            VerifyDashboard(app,app.Size);
            VerifyDashboard(app,app.MinimumSize);
            string[,] sidebar={{"Control","Remote Control","Desktop connection controls"},
                {"Files","File Explorer","Open Windows File Explorer"},{"Transfers","Transfers","Go to File Explorer"},
                {"Devices","Connected Devices","Pair or manage connection"},{"Settings","Settings","Follow System"}};
            string[,] tiles={{"Remote Control","Remote Control","Desktop connection controls"},
                {"Browse Files","File Explorer","Open Windows File Explorer"},{"Transfer Files","Transfers","Go to File Explorer"},
                {"Screen Share","Screen Share","Screen sharing controls"}};
            for(int i=0;i<sidebar.GetLength(0);i++){
                Click(Find(app,c=>c is Button&&c.Name=="Nav"+sidebar[i,0]));
                Verify(app,sidebar[i,1],sidebar[i,2]);
            }
            for(int i=0;i<tiles.GetLength(0);i++){
                Click(Find(app,c=>c is Button&&c.Name=="NavDashboard"));
                if(Find(app,c=>c.Name=="PageTitle")!=null)throw new InvalidOperationException("Dashboard retained a detail page.");
                Click(Find(app,c=>c is Button&&c.AccessibleName==tiles[i,0]));
                Verify(app,tiles[i,1],tiles[i,2]);
                string newAction=i==1?"View shared phone files":i==2?"Send to phone":i==3?"View phone screen":null;
                if(newAction!=null&&Find(app,c=>c is Button&&c.Name==newAction)==null)
                    throw new InvalidOperationException("Missing paired-phone action: "+newAction);
            }
        }
        Console.WriteLine("Dashboard actions fit at normal and minimum sizes. All nine navigation paths work.");
    }
}
