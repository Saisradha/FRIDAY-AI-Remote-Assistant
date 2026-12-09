using System;
using System.Linq;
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

    [STAThread]
    private static void Main()
    {
        Application.EnableVisualStyles();
        Application.SetCompatibleTextRenderingDefault(false);
        using(var app=new ControlWindow()){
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
        Console.WriteLine("All five sidebar destinations and four quick actions open their intended pages.");
    }
}
