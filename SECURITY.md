# Security Policy

This repository must not contain signing keys, radio credentials, private keys, local SDK paths or APK/AAB artifacts.

PDC760 external PTT has a 15-second fail-safe that sends Icom OFF if the release event is lost. The radio TX Time-out Timer must still be enabled as an independent hardware safety layer. Test with a dummy load, minimum power and direct supervision.