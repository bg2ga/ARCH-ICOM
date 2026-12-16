# In-app Tailscale transport

Every debug and release APK includes the userspace Tailscale node. The runtime switch defaults to off on a new installation. The app loads the node on demand and never registers an Android VPN service.

## Building the native libraries

- Install Go 1.27.5, Python 3.9+ and Android NDK 29.0.14206865. Add `go` to `PATH`. Gradle runs `python` on Windows and `python3` elsewhere. Set `PYTHON` to override the executable. Set `ANDROID_HOME` to the SDK or `ANDROID_NDK_HOME` to the NDK directory.
- Run `./gradlew :app:assembleDebug` from the repository root. The first native build needs access to the Go modules pinned in `go.mod` and `go.sum`. To build offline, cache both Gradle and Go dependencies first, set `GOPROXY=off` and pass `--offline` to Gradle. Run a clean build after changing toolchains.
- The build creates libarchts.so for arm64-v8a and armeabi-v7a and bundles module notices in assets/TSNET_NOTICES.txt. No credentials are required at build time.

## Connecting

Disconnect the radio before changing transports. Enable the Tailscale switch on the connection screen and use the temporary authorization link in a trusted browser. Approve the new device if required. Its state lives in the application's private no-backup directory. Disabling the switch retains the identity. To sign out, use the logout action before disabling the switch.

All radio profiles and reconnects use the selected transport. Enter an exact peer IPv4, an unambiguous peer name, or an IPv4 covered by an approved [subnet route](https://tailscale.com/docs/features/subnet-routers). Permit the radio's three UDP ports (normally 50001–50003) in the access policy and remote firewall. The node does not provide general DNS, an exit node or a route for other apps. The underlying network must still allow Tailscale connectivity.

The [tsnet](https://tailscale.com/docs/features/tsnet) transport binds each socket to the node's own IPv4 with ListenPacket. The local port returned by the userspace stack is the one advertised during negotiation. Never retry an unresolved target over the phone's LAN.
