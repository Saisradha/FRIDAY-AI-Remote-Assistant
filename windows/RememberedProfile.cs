using System;
using System.IO;
using Microsoft.Win32;

namespace JarvisLink
{
    internal sealed class RememberedProfile
    {
        private const string KeyPath=@"Software\FRIDAY\RememberedPhone";
        private const string RunPath=@"Software\Microsoft\Windows\CurrentVersion\Run";
        private const string RunName="FRIDAY Remote Host";
        internal readonly string Host,Peer;
        internal readonly bool Desktop,Files,StartAtSignIn;

        internal RememberedProfile(string host,string peer,bool desktop,bool files,bool startAtSignIn)
        {
            if(!PrivateInternetDialog.Valid(host)||!PrivateInternetDialog.Valid(peer)||host==peer)
                throw new ArgumentException("Invalid remembered device addresses.");
            Host=host;Peer=peer;Desktop=desktop;Files=files;StartAtSignIn=startAtSignIn;
        }

        internal static RememberedProfile Read()
        {
            try{
                using(var k=Registry.CurrentUser.OpenSubKey(KeyPath,false)){
                    if(k==null)return null;
                    return new RememberedProfile(k.GetValue("Host","") as string,k.GetValue("Peer","") as string,
                        (int)k.GetValue("Desktop",0)==1,(int)k.GetValue("Files",0)==1,(int)k.GetValue("StartAtSignIn",0)==1);
                }
            }catch(Exception){return null;}
        }

        internal void Save(string executable)
        {
            if(String.IsNullOrWhiteSpace(executable)||!Path.IsPathRooted(executable)||executable.Contains("\"")||
                !String.Equals(Path.GetFileName(executable),"JarvisLink.exe",StringComparison.OrdinalIgnoreCase))
                throw new ArgumentException("Invalid FRIDAY launch path.");
            // The registry contains only addresses and locally granted permissions.
            // FRIDAY server independently protects and validates the actual identity and credentials.
            using(var k=Registry.CurrentUser.CreateSubKey(KeyPath)){
                k.SetValue("Host",Host,RegistryValueKind.String);
                k.SetValue("Peer",Peer,RegistryValueKind.String);
                k.SetValue("Desktop",Desktop?1:0,RegistryValueKind.DWord);
                k.SetValue("Files",Files?1:0,RegistryValueKind.DWord);
                k.SetValue("StartAtSignIn",StartAtSignIn?1:0,RegistryValueKind.DWord);
            }
            using(var startup=Registry.CurrentUser.CreateSubKey(RunPath)){
                if(StartAtSignIn)startup.SetValue(RunName,"\""+executable+"\" --background",RegistryValueKind.String);
                else startup.DeleteValue(RunName,false);
            }
        }

        internal static void Clear()
        {
            using(var startup=Registry.CurrentUser.OpenSubKey(RunPath,true)){
                if(startup!=null)startup.DeleteValue(RunName,false);
            }
            Registry.CurrentUser.DeleteSubKeyTree(KeyPath,false);
        }
    }
}
