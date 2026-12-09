# FRIDAY release checks

## Verified on Windows

- The FRIDAY dashboard starts as a Windows GUI and does not start sharing until the user requests a session.
- Windows tests verify certificate/authentication gates, separate opt-in for files and desktop, six-character pairing approval, bounded drag and keyboard inputs, and file browse/download/upload with test data.
- File tests use temporary test files only. They exercise exact download bytes, traversal and junction rejection, and atomic uploads that cannot replace existing files.

## Device checks still needed

- Open the Windows phone screen viewer, grant Android capture, switch to a non-sensitive test screen, confirm it renders, then close the viewer and confirm capture stops. Denying capture, disconnecting, or reopening the viewer should not replay a previous capture.
- Open the Windows phone folder viewer, pick a folder with invented names, confirm the listing, and verify a new Windows request requires another phone confirmation.
- Offer a synthetic text file from Windows and save it from **Incoming from laptop** in Android. Verify exact bytes and that offers expire on disconnect.

- Install the signed Android update and pair with Windows on a trusted local network.
- Open Live Desktop and drag a window or move a selection. Rotate the phone to check that the active session stays paired.
- Enable file access for a new Windows session. Choose a small test file in Android to upload, download it again, and verify the existing Windows copy cannot be overwritten.
- Start a voice turn after allowing the microphone. FRIDAY uses the bundled Indian English recognizer and does not run arbitrary commands or upload audio.

The private internet mode still needs a real Wi-Fi-to-cellular test on enrolled devices. For remembered devices, pair once, restart FRIDAY on Windows and Android, then tap the saved laptop from Devices without rescanning. Check that host startup is opt-in, a temporarily offline phone can return, and forgetting on Windows rejects the old Android credential. Verify QR pairing, then disconnect Android Wi-Fi and check a command, file save and viewer; verify that disconnecting Tailscale stops access. No public listener or Windows administrator/lock screen bypass is included. NTFS supports atomic uploads; some removable filesystems can only be browsed or downloaded from.
