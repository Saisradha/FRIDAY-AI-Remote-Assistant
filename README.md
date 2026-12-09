# FRIDAY - AI Remote assistant

Control your own Windows laptop from Android on a trusted local network. FRIDAY includes a Windows tray dashboard, Android chat and offline voice for supported commands, Live Desktop with touch and drag, and a separate file browser for local drives.

## Start a session

1. Open the Windows app and select the network shared with your phone.
2. Enable **Live Desktop** and/or **File access** as needed before starting. Both are opt-in for that session.
3. Pair on Android by scanning the QR or entering the six-character code. With a typed code, approve only after comparing the verification codes.
4. In Android, open laptop controls for **Live Desktop** or **Browse laptop files**. Use Android's file picker to save a download or choose an upload. Click **Stop connection** on Windows to revoke access.

File transfers are limited to 512 MiB each, run as the current Windows user, and cannot overwrite existing files. Uploads require a supported Windows filesystem such as NTFS. Network drives, junction targets and privileged Windows screens are not supported. For this version, keep both devices on the same trusted Wi-Fi; do not forward any ports. Voice recognizes Indian English locally and handles supported commands; it does not run arbitrary shell commands.

## Use FRIDAY from Windows

- **Transfers > Send to phone**: choose one file on Windows. In Android, open **File Explorer > Incoming from laptop**, choose the offer, then select a save destination. The file is not delivered until the phone saves it.
- **Screen Share > View phone screen**: open the viewer on Windows. On the paired Android phone, open **Remote control > Share phone screen** and approve the Android capture prompt. This is view-only; close the Windows viewer or stop on the phone to end it.
- **Files > View shared phone files**: open the viewer on Windows, then choose **Share a phone folder** on the phone and confirm. Windows shows only the names, types and optional sizes in that selected folder, not a browsable copy of all phone storage.

These features are for a paired, trusted local network. Phone folder sharing and transfers also require File access to be enabled for the Windows session. FRIDAY does not support control of the Android screen from Windows, unrestricted phone storage, or connections across different networks in this release. Do not forward ports or expose the existing listener.

## Build from source on Windows

- Windows: Node.js 22 or later, Git for Windows, and the .NET Framework C# compiler. Run `powershell -File windows/Build-Windows.ps1`; open the compiled `windows/JarvisLink.exe`.
- Android: JDK 17+, Android SDK platform 36 and Build Tools 36.0.0. Run `powershell -File android/Prepare-Android.ps1`, then `powershell -File android/Build-Android.ps1`. The APK is built under `android/build/standalone/`. Android 12 or later is required. Android Studio can also open the `android` folder after dependencies are prepared.
- Windows tests: `node --test windows/*.test.cjs` (PowerShell 7 / recent Node) or pass the individual test filenames.

Signing keys, pairing credentials, compiled binaries and the offline model are not checked in. The preparation script downloads official dependencies and verifies pinned SHA-256 hashes.
