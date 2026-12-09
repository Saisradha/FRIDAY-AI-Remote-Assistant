# FRIDAY progress

| Area | Evidence and current limits |
| --- | --- |
| Windows desktop | Reference-based dashboard, local host, and corrected action navigation. Windows compiled; 16 automated tests and dashboard smoke checks passed. Replacing the installed executable requires FRIDAY to be closed. |
| Android controller | Existing LAN pairing, desktop controls, file browser and offline command recognition. Physical-device checks for the latest build are still required. |
| Appearance | Windows and Android support Light, Dark and Follow system. Windows theme renders were inspected; Android 0.8 verified with the existing signer. Physical-phone testing remains pending. |
| Remote Mode | Isolated device-trust module tested. No signaling routes, relay, or cross-network access enabled. |
| Reverse control | Windows-to-Android control is not implemented. |
| Assistant | Offline commands are available; a conversational model and verified tool orchestration are not implemented. |

For repeatable checks and device verification, see [TESTING.md](TESTING.md).
