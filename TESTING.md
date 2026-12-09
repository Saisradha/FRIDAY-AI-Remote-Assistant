# FRIDAY release checks

## Verified on Windows

- The FRIDAY dashboard starts as a Windows GUI and does not start sharing until the user requests a session.
- Windows tests verify certificate/authentication gates, separate opt-in for files and desktop, six-character pairing approval, bounded drag and keyboard inputs, and file browse/download/upload with test data.
- File tests use temporary test files only. They exercise exact download bytes, traversal and junction rejection, and atomic uploads that cannot replace existing files.

## Device checks still needed

- Install the signed Android update and pair with Windows on a trusted local network.
- Open Live Desktop and drag a window or move a selection. Rotate the phone to check that the active session stays paired.
- Enable file access for a new Windows session. Choose a small test file in Android to upload, download it again, and verify the existing Windows copy cannot be overwritten.
- Start a voice turn after allowing the microphone. FRIDAY uses the bundled Indian English recognizer and does not run arbitrary commands or upload audio.

No public internet access or Windows administrator/lock screen bypass is included. NTFS supports atomic uploads; some removable filesystems can only be browsed or downloaded from.
