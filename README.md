# Ryoku Hub

On Ryoku, open **Super+K → Phone**. Start sharing, choose LAN or Tailscale and scan the QR code within two minutes. Turn on **RyoTunes library** there to browse your music.

Use **Stay connected** for incoming files and camera requests. For optional background text sync, start Shizuku in ADB mode and turn on **Sync clipboard → Background clipboard** in Hub settings.

Run `bin/run-android` with JDK 21 and the Android SDK. It starts the Ryoku_Hub emulator or uses `ANDROID_SERIAL`. For camera pairing, close the emulator and run `bin/run-android --desktop`. It uses the active LAN service or starts a loopback preview with real desktop controls.

`bin/check` runs tests and lint. The integration test uses the neighbouring desktop checkout.
