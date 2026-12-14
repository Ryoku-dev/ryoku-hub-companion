# Ryoku Hub

Run `bin/run-android` with JDK 21 and the Android SDK. It starts the Ryoku_Hub emulator or uses `ANDROID_SERIAL`.

Open **Ryoku Settings → Connections → Phone → Connect Ryoku Hub** on your computer. Choose **Pair phone** and scan the code on the same network.

For a local test, close the emulator and run `bin/run-android --desktop`. Tap **Scan QR code** to give the emulator access to this computer’s clipboard, file sharing and controls. Press Ctrl+C to stop.
