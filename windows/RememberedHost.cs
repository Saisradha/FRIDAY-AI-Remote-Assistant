using System;
using System.Diagnostics;
using System.IO;
using System.Windows.Forms;

namespace JarvisLink
{
    internal sealed partial class ControlWindow
    {
        private readonly Timer rememberedRetry=new Timer{Interval=30000};
        private RememberedProfile activeRemembered;
        private bool retryRemembered,forgettingRemembered;

        private void InitRememberedHost(bool startHidden)
        {
            rememberedRetry.Tick+=delegate{
                if(retryRemembered&&!exiting&&session==null&&!forgettingRemembered)StartRememberedHost();
            };
            if(!startHidden)return;
            Shown+=delegate{
                BeginInvoke(new Action(delegate{
                    if(exiting)return;
                    Hide();
                    retryRemembered=true;
                    StartRememberedHost();
                    if(retryRemembered)rememberedRetry.Start();
                }));
            };
        }

        private void StartRememberedHost()
        {
            if(session!=null||forgettingRemembered)return;
            var saved=RememberedProfile.Read();
            if(saved==null||!saved.StartAtSignIn){
                retryRemembered=false;rememberedRetry.Stop();return;
            }
            ConnectProfile(saved);
        }

        private void ConnectProfile(RememberedProfile selected)
        {
            desktop.Checked=selected.Desktop;filesAccess.Checked=selected.Files;
            StartConnection(selected.Host,selected.Peer,selected);
        }

        private void ConnectRemembered()
        {
            if(forgettingRemembered)return;
            var saved=RememberedProfile.Read();
            if(saved==null){ShowPairing("");return;}
            if(session!=null){
                if(activeRemembered!=null&&activeRemembered.Peer==saved.Peer)ShowPairing("");
                else MessageBox.Show(this,"Stop the current session before selecting your remembered phone.","FRIDAY",MessageBoxButtons.OK,MessageBoxIcon.Information);
                return;
            }
            ConnectProfile(saved);
        }

        private void StopOnRequest(string message)
        {
            retryRemembered=false;rememberedRetry.Stop();StopSession(message);
        }

        private void RememberPairingAccepted()
        {
            var approved=activeRemembered;
            if(approved==null)return;
            try{
                approved.Save(Application.ExecutablePath);
                retryRemembered=approved.StartAtSignIn;
                if(retryRemembered)rememberedRetry.Start();else rememberedRetry.Stop();
                status.Text="Phone remembered. Tap your saved laptop in Android Devices next time.";
            }catch(Exception){
                retryRemembered=false;rememberedRetry.Stop();
                status.Text="Connected, but Windows could not save startup preferences.";
            }
        }

        private void ForgetRemembered()
        {
            if(forgettingRemembered)return;
            if(MessageBox.Show(this,
                "Revoke the saved phone and stop any current FRIDAY connection? A new QR will be required.",
                "Forget remembered phone",MessageBoxButtons.YesNo,MessageBoxIcon.Warning,MessageBoxDefaultButton.Button2)!=DialogResult.Yes)return;
            var node=NodePath();
            if(node==null||!File.Exists(Path.Combine(home,"server.cjs"))){
                status.Text="Could not revoke pairing: FRIDAY server files were not found.";return;
            }
            StopOnRequest("Revoking the saved phone...");
            forgettingRemembered=true;SetActive(false);
            var child=new Process{StartInfo=new ProcessStartInfo(node,"server.cjs --forget-remembered"){
                WorkingDirectory=home,UseShellExecute=false,CreateNoWindow=true
            },EnableRaisingEvents=true};
            child.Exited+=delegate{
                int result=-1;
                try{result=child.ExitCode;}catch(Exception){}finally{child.Dispose();}
                Later(()=>{
                    forgettingRemembered=false;
                    if(result==0){
                        try{RememberedProfile.Clear();status.Text="Remembered phone removed. Windows startup disabled.";}
                        catch(Exception){status.Text="Phone access was revoked; FRIDAY could not remove the local startup entry.";}
                    }else status.Text="Could not revoke the phone. The remote connection remains stopped.";
                    SetActive(false);RefreshPage();
                });
            };
            try{
                if(!child.Start())throw new InvalidOperationException();
            }catch(Exception){
                child.Dispose();forgettingRemembered=false;SetActive(false);
                status.Text="Could not revoke the phone. The remote connection remains stopped.";
            }
        }
    }
}
