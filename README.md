# Ryoku Hub Companion

[Download the Android preview](https://github.com/Ryoku-dev/ryoku-hub-companion/releases) · Android 10 or later

On a Ryoku desktop with Hub support, press **Super+K → Phone**. Start sharing, choose LAN or Tailscale and scan the pairing code in Hub. New pairings start with sharing, desktop control and Ryoni approvals enabled. Use **Access** to turn features off. You can also turn off clipboard sync and background alerts before scanning.

- Switch between **Hub**, **Ryoni** and **RyoTunes** at the top. RyoTunes plays on this phone without pairing and without an account. Search YouTube Music for songs, artists, albums or playlists. Start song radio, paste a YouTube link or share one from Android to Hub. Likes and playlists stay on the phone. Local files, Audius and live radio are also available.
- **Hub → Music** browses and controls RyoTunes on the computer. **Desk mode** keeps the clock, music and system stats in view.
- **Control → Mirror screen** works in both directions. For desktop to phone, turn on **Share desktop** in Super+K, then approve a display for each session. **Trackpad & keyboard** adds control. For phone to desktop, authorize Android wireless debugging once. **Mirror phone** lets this phone start the mirror.
- **Binder** shows your system card and shares it as a PNG or GIF. Turn on **Card Binder** in Super+K → Phone → Share to scan a friend’s card into the desktop collection.
- **Ryoni** holds your project threads, bots, tasks and GitHub issues and pull requests. The threads you opened stay readable on this phone when the computer is off. Write messages, start threads and tasks at any time: they wait on the phone and go out once when the computer answers. New threads can choose project, model, effort and access. **Changes** shows what a thread changed and can commit, push, undo and redo. Several paired computers share one list.
- **Ryoni approvals** lets you answer requests in **Review**. **Ryoni while locked** (Super+K → Phone → Access) keeps Ryoni working while the computer is locked. It starts on for new pairings and off for phones you paired before. Turn on **Stay connected** for alerts.
- **Kit** runs downloads on the PC. With **Files** and **Downloads** enabled, save the result on this phone or open an APK in Android’s installer.
- **RyoTunes → Downloads** shows music saved on this phone. Use the song’s ⋮ menu and choose **Remove download** to delete just that copy. For older YouTube playlists, choose **Find missing albums** from the Downloads list menu while online. Songs with no matching album stay playable.
- **Settings → About** checks for signed updates from GitHub or a paired computer.

For development, run `bin/run-android` with JDK 21 and the Android SDK. `bin/check` runs tests and lint. The pairing test uses a neighbouring Ryoku checkout or `RYOKU_SRC`.
