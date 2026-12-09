# FRIDAY architecture

## Current LAN release

Android connects directly to the Windows host on a trusted private network. The Windows tray app controls the host lifecycle and exposes screen sharing and file access only after separate session opt-ins. Android validates the paired TLS fingerprint. A typed six-character code locates the Windows host; comparing the verification code and approving on Windows is required before credentials are released. These credentials are scoped to the running sharing session, not an internet device registry.

The Windows host dispatches supported actions, talks to the desktop helper for capture/input, and restricts file operations to authorized Windows locations. Android includes an offline English recognizer and constrained command handling. This is not a model-driven agent. Android controls Windows through Live Desktop. The reverse phone preview is view-only and requires explicit Android screen-capture consent and an open Windows viewer. A selected-folder snapshot is read-only metadata and expires when its one-shot viewer request is consumed. Windows file offers are selected locally, held for the session and saved explicitly on Android. Phone artifact transport reuses the pinned and authenticated LAN connection, with bounded payloads and no new public listener. Windows-to-Android input control is not implemented.

## Private internet mode (Tailscale)

In a separately started internet session, Windows validates the laptop and selected same-account Android phone against the local Tailscale client, binds only to the laptop's Tailscale address, and admits only the selected peer IP. It revalidates device identity during the session. FRIDAY then uses its own pinned TLS and a new random bearer credential carried by the remote QR. Temporary mode discards it when the session ends. If both devices opt into remembering, a successful pinned status request creates a per-user Windows DPAPI vault entry tied to the exact Tailscale peer, and Android stores the paired credential encrypted with its Android Keystore key. The Windows listener can use the approved identity again without displaying pairing material. The same local pairing and capability rules still apply, and no listener bypasses Windows sign-in or protected desktop.

## Future standalone Remote Mode boundary

The isolated Windows device-trust module tests owner approval, short-lived signed signaling challenges and revocation. It is in-memory, not connected to a network route, and is not a remote session implementation.

Keep the LAN route independent of any internet service. Use a separate, authenticated signaling service for approved devices, and negotiate a mutually authenticated encrypted session for direct or relay transport. The existing LAN listener is not a public endpoint: do not port-forward it or remove its private-network checks. A numeric or short pairing code is not a standalone internet credential.

Give each platform a protected per-install identity. Pairing, trusted-device revocation, permissions, session expiration and transport negotiation must be verified before files, screen input or voice commands are accepted remotely. Cross-network reconnects should reuse a valid device identity, not reuse an expired session credential.

A relay must not receive decrypted screen or file payloads. Start with self-hosting and document operations and bandwidth costs before deployment. Do not require a paid subscription or a separate VPN for the intended native user flow.

A laptop must be powered on, Windows running, and FRIDAY reachable. Do not present offline or fully shut-down devices as controllable. Android capture and input remain subject to system consent and restrictions.
