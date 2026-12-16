#!/usr/bin/env python3
from pathlib import Path
import re
import xml.etree.ElementTree as ET

root = Path(__file__).resolve().parents[1]
kotlin = (root / "app/src/main/java/uk/hamdigital/ExternalPttBroadcasts.kt").read_text(encoding="utf-8")
pairs = re.findall(r'"([^"]+)"\s+to\s+"([^"]+)"', kotlin)
expected = {action for pair in pairs for action in pair}
if len(expected) != 62:
    raise SystemExit(f"unexpected external PTT action count: {len(expected)}")

manifest = ET.parse(root / "app/src/main/AndroidManifest.xml")
android = "{http://schemas.android.com/apk/res/android}"
static_receivers = {
    node.attrib.get(android + "name")
    for node in manifest.iter("receiver")
}
if ".ExternalPttBroadcastReceiver" in static_receivers:
    raise SystemExit("external PTT receiver must not be statically exported")

activity = (root / "app/src/main/java/uk/hamdigital/MainActivity.kt").read_text(encoding="utf-8")
receiver = (root / "app/src/main/java/uk/hamdigital/ExternalPttBroadcastReceiver.kt").read_text(encoding="utf-8")
for required in (
    "Build.VERSION.SDK_INT >= 37",
    "ContextCompat.RECEIVER_EXPORTED",
    "ExternalPttBroadcasts.allActions()",
    "unregisterExternalPttReceiver()",
    "externalPttBroadcastPackage.isNotBlank()",
):
    if required not in activity:
        raise SystemExit(f"dynamic external PTT receiver guard missing: {required}")
tx_safety = (root / "app/src/main/java/uk/hamdigital/core/TxSafety.kt").read_text(encoding="utf-8")
for required in ("addOnModeChangedListener", "Build.VERSION.SDK_INT >= 31"):
    if required not in tx_safety:
        raise SystemExit(f"process-level audio-mode safety missing: {required}")
for required in ("getSentFromPackage()", "handleBroadcast(context, intent, senderPackage)"):
    if required not in receiver:
        raise SystemExit(f"sender authentication missing: {required}")

external_ptt = (root / "app/src/main/java/uk/hamdigital/ExternalPtt.kt").read_text(encoding="utf-8")
for required in (
    "!foreground", "senderPackage != approved", "approved.isBlank()",
    "RELEASE_TIMEOUT_MS = 15_000L", "mainHandler.postDelayed(timeout, RELEASE_TIMEOUT_MS)",
    "ownedSource == Source.KEY", "start(configured, Source.BROADCAST)) armReleaseTimeout()",
    "releaseTimeout === this && ownedSession == token", "IcomNet.forceUnkeyIfOwned(token)",
):
    if required not in external_ptt:
        raise SystemExit(f"external PTT authentication/timeout check missing: {required}")

ic705 = (root / "app/src/main/java/uk/hamdigital/rig/Ic705.kt").read_text(encoding="utf-8")
tune_start = ic705.index("fun tuneAtu()")
tune_end = ic705.index("fun stopAtuForSafety()", tune_start)
if ic705[tune_start:tune_end].count("TxSafety.inCommunicationMode()") < 2:
    raise SystemExit("ATU transmit safety gate missing")

accessibility = (root / "app/src/main/res/xml/accessibility_service_config.xml").read_text(encoding="utf-8")
for required in ("flagRequestFilterKeyEvents", "canRequestFilterKeyEvents=\"true\""):
    if required not in accessibility:
        raise SystemExit(f"accessibility key filtering missing: {required}")
print(f"EXTERNAL_PTT_ACTIONS={len(expected)} STATIC_RECEIVER=NONE SENDER_AUTH=OK ACCESSIBILITY_KEY_FILTER=OK")
