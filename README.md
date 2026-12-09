# FRIDAY - AI Remote assistant

Control your own Windows laptop from Android on a trusted local network. FRIDAY includes a Windows tray dashboard, Android chat and offline voice for supported commands, Live Desktop with touch and drag, and a separate file browser for local drives.

## Start a session

1. Open the Windows app and select the network shared with your phone.
2. Enable **Live Desktop** and/or **File access** as needed before starting. Both are opt-in for that session.
3. Pair on Android by scanning the QR or entering the six-character code. With a typed code, approve only after comparing the verification codes.
4. In Android, open laptop controls for **Live Desktop** or **Browse laptop files**. Use Android's file picker to save a download or choose an upload. Click **Stop connection** on Windows to revoke access.

File transfers are limited to 512 MiB each, run as the current Windows user, and cannot overwrite existing files. Uploads require a supported Windows filesystem such as NTFS. Network drives, junction targets and privileged Windows screens are not supported. Use the same trusted Wi-Fi or the private internet link below. Do not forward any public ports. Voice recognizes Indian English locally and handles supported commands; it does not run arbitrary shell commands.

## Use FRIDAY from Windows

- **Transfers > Send to phone**: choose one file on Windows. In Android, open **File Explorer > Incoming from laptop**, choose the offer, then select a save destination. The file is not delivered until the phone saves it.
- **Screen Share > View phone screen**: open the viewer on Windows. On the paired Android phone, open **Remote control > Share phone screen** and approve the Android capture prompt. This is view-only; close the Windows viewer or stop on the phone to end it.
- **Files > View shared phone files**: open the viewer on Windows, then choose **Share a phone folder** on the phone and confirm. Windows shows only the names, types and optional sizes in that selected folder, not a browsable copy of all phone storage.

These features require a paired FRIDAY session. Phone folder sharing and transfers also require File access to be enabled on Windows. FRIDAY does not support controlling the Android screen from Windows or unrestricted phone storage.

## Connect across networks

1. Install Tailscale on Windows and Android and sign both devices into the same personal account. Keep Tailscale running on both.
2. In the Windows FRIDAY connection controls, choose the permissions for the session and click **Connect over internet**. Enter the Android device's Tailscale IPv4 address; the Windows address is filled in if detected.
3. Scan the private QR in FRIDAY on Android. Internet sessions do not use the local six-character pairing code. Do not post a pairing QR or code online.
4. To test, keep Windows on Wi-Fi, turn off Wi-Fi on Android, leave Tailscale on, and try a non-sensitive action and a test file over cellular. Keep Windows awake and FRIDAY running.

This mode is built for a user-selected, same-account Android phone over Tailscale. FRIDAY binds to the verified adapter and preserves its TLS pin and per-session permissions. No public port forwarding and no shared/public device are supported. The LAN mode remains available without Tailscale. A temporary link uses a fresh QR for each session.

### Remember a device

On the first private internet setup, select **Remember this phone after the first QR scan** and pair. On Android, open **Devices** and tap a saved laptop to connect over the same private Tailscale account. This does not add a separate Google login. Windows can host one selected phone at a time; Android can store multiple trusted laptops. **Keep FRIDAY available after Windows sign-in** is optional and reuses only the capabilities chosen for that trust. Windows must be awake, signed in and online. **Forget remembered phone** on Windows revokes the credential and removes startup; forgetting on Android removes only that phone's saved copy.

## Build from source on Windows

- Windows: Node.js 22 or later, Git for Windows, and the .NET Framework C# compiler. Run `powershell -File windows/Build-Windows.ps1`; open the compiled `windows/JarvisLink.exe`.
- Android: JDK 17+, Android SDK platform 36 and Build Tools 36.0.0. Run `powershell -File android/Prepare-Android.ps1`, then `powershell -File android/Build-Android.ps1`. The APK is built under `android/build/standalone/`. Android 12 or later is required. Android Studio can also open the `android` folder after dependencies are prepared.
- Windows tests: `node --test windows/*.test.cjs` (PowerShell 7 / recent Node) or pass the individual test filenames.

Signing keys, pairing credentials, compiled binaries and the offline model are not checked in. The preparation script downloads official dependencies and verifies pinned SHA-256 hashes.
