# FRIDAY staged implementation

The existing Android and Windows project is the source of truth. Keep working LAN features available while implementing Remote Mode independently. Do not add placeholder controls that claim connection, AI execution, or transfer success.

1. **Baseline.** Preserve the approved dashboard, verify the Windows suite and confirm local build and device-test boundaries.
2. **Appearance.** Keep the provided layouts. Add persistent Light, Dark and System preferences; test theme changes during pairing and control, including rotation.
3. **Trust before transport.** Define per-install device identity, owner-approved pairing, separate screen/input/file permissions, revocation and signed short-lived sessions. Test rejected, expired and revoked credentials using fixtures.
4. **Cross-network transport.** Add authenticated discovery and direct/relay negotiation without exposing the existing LAN host. Verify two real networks, carrier NAT, no-internet local operation, relay fallback and reconnect without re-pairing. Keep Remote Mode unavailable until those checks pass.
5. **Windows-to-Android.** Implement consent-based mirroring first; add only input capabilities Android allows. Verify protected screens and lock-screen restrictions.
6. **Files, transfers and AI.** Extend the authorized file and transfer flows, then add local/configurable model support behind validated tools, with confirmations and verifiable outcomes. Never execute arbitrary model text as a shell command.
7. **Release.** Rebuild Windows and Android from this folder; verify both physical devices, then update the test report. Commit and push source in tested increments. Keep keys and signed artifacts out of public GitHub.
