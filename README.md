<p align="center"><img src="docs/images/banner.png" alt="Dutchman: movies, shows and anime"></p>

<p align="center">
  <a href="https://github.com/Shinibourne/Dutchman/releases/latest"><b>Download</b></a> ·
  <a href="#install">Install</a> ·
  <a href="#pc-controls">PC controls</a> ·
  <a href="#transfer-between-devices">Transfer</a> ·
  <a href="#build-it-yourself">Build it</a> ·
  <a href="https://ko-fi.com/alfredojohnsonog">Support on Ko-fi</a>
</p>

Dutchman is a free, open-source app for browsing movies, TV shows and anime and streaming them from torrents. It runs on Android phones and tablets, Windows and Linux, and can cast to your TV from Android.

<p align="center"><img src="docs/images/screens.webp" width="640" alt="A movie page, the remote shown while casting to a TV, and the video player"></p>

## Features

- **Movies, TV, anime and Asian titles** in one place, with search and filters
- **Plays while it downloads.** Sources show their quality, size and number of seeders
- **Resume and next episode.** Pick up where you stopped, with optional autoplay
- **Skip the filler.** Filler episodes of long anime are marked, and one button hides them. Next and autoplay skip them too
- **Picture-in-picture.** Keep watching in a small window while you do something else
- **Built-in players.** On Android ExoPlayer, with VLC for the formats it can't handle; VLC on PC
- **Audio and subtitle tracks**, with your preferred languages picked for you
- **Cast to a DLNA TV** from Android and use the phone as the remote. Tested on LG webOS
- **TorBox and Premiumize** support, if you have an account (Premiumize is untested)
- **Stash and history** kept on your device, with backup and restore
- **Transfer over Wi-Fi.** A 4-digit code brings your stash and history together on your phone and PC. No account, no server
- **Mobile data warning**, so a movie doesn't use up your plan

No ads and no sign-up.

## Install

Everything is in the [latest release](https://github.com/Shinibourne/Dutchman/releases/latest).

### Android 7.0 or newer

1. Open the [latest release](https://github.com/Shinibourne/Dutchman/releases/latest) on your phone or tablet.
2. Download the file that ends in **`arm64-v8a.apk`**. It fits almost every phone and tablet. If it won't install, use `universal`.
3. Open it, and allow your browser to install apps if Android asks.

### Windows 10 or 11

1. Download the file that ends in **`windows-x64.exe`** and open it.
2. Windows may warn about an unknown publisher, because the app isn't signed with a paid certificate. Choose **More info > Run anyway**.

To update, install the new version over the old one.

### Linux

1. Download the file that ends in **`linux-x64.AppImage`**.
2. Allow it to run: right-click it, then **Properties > Permissions**, or `chmod +x` it in a terminal.
3. Open it. Nothing gets installed.

It needs a 64-bit PC and a recent system: Fedora 39, Ubuntu 24.04, Debian 13 or newer. To update, open the new file instead of the old one.

### Updates and safety

The app checks for new versions once a day and tells you when there is one. You can turn that off in Settings.

Only download Dutchman from this page or its [backup on GitLab](https://gitlab.com/dutchman-app/dutchman), where the app also looks if GitHub is down. `SHA256SUMS.txt` in each release lists every file's checksum. The Android files are always signed with the same key, whose SHA-256 fingerprint is:

```
71:4E:4A:85:B5:01:48:B8:64:68:E8:AE:9B:1D:A0:BD:06:7A:76:E8:56:D2:57:45:D0:41:BF:08:3D:31:DE:14
```

## PC controls

While a video plays on Windows or Linux:

| Key or mouse | What it does |
|---|---|
| **Space** or **K**, or click the video | Play or pause |
| **←** / **→**, or **J** / **L** | Back or forward 10 seconds |
| **↑** / **↓**, or the mouse wheel | Volume up or down |
| **M** | Mute |
| **F** or **F11**, or double-click | Full screen |
| **P** | Picture-in-picture |
| **S** | Next subtitle track, or off |
| **N** | Next episode |
| **Esc** | Leave picture-in-picture or full screen, then the player |

Move the mouse to see the buttons. In picture-in-picture the video moves to a small window that stays on top of your other apps: drag it by its title bar, and press **P** or **Esc**, or double-click the video, to make it big again. Closing the small window closes Dutchman.

Outside the player, **Esc** and the mouse's back button go back a page. To remove something from "Continue the voyage", point at it and click the **✕**.

On Android, picture-in-picture starts when you leave the app while a video plays, or with the button at the top of the player.

## Transfer between devices

Your stash, history and resume positions can go from one device to another, between any mix of Android, Windows and Linux:

1. Connect both devices to the same Wi-Fi or home network and open **Settings** in Dutchman on each.
2. On one, choose **Show a code** under **Transfer**.
3. On the other, choose **Enter a code** and type it.

It works both ways at once: each device gets what the other has, and nothing is removed. Where both have the same title, the one you watched last counts.

The data is encrypted and goes straight from one device to the other. A code works for 5 minutes, and three wrong tries replace it. TorBox and Premiumize keys are not sent.

If a PC shows the code and the other device can't find it, allow Dutchman in the PC's firewall, or show the code on the phone instead. For devices in different places, use **Export backup** and **Import backup**.

## Good to know

- **Dutchman hosts no video.** It searches public torrent indexes that this project doesn't run or control.
- **What you watch is your responsibility.** Only stream what you're allowed to where you live. Many films are free to share, like [Sintel](https://durian.blender.org/), the one in the screenshots.
- **Torrents aren't private.** Other people sharing the same torrent can see your IP address, and you upload while you watch.
- **Crash reports stay on your device** unless you export the log and share it yourself.

## Problems and ideas

[Open an issue](https://github.com/Shinibourne/Dutchman/issues/new/choose). For a bug, attach the file from **Settings > Export logs**. Keys and links are removed from it, but look through it before you post it.

## Build it yourself

You need JDK 17, the Android SDK and a free [TMDB API key](https://www.themoviedb.org/settings/api).

```
git clone https://github.com/Shinibourne/Dutchman.git
cd Dutchman
echo "TMDB_API_KEY=your_key" >> local.properties
./gradlew assembleDebug
```

The APKs end up in `app/build/outputs/apk/debug`. A debug build installs next to the released app.

The steps for the Windows and Linux files are in [`pc.yml`](.github/workflows/pc.yml).

## Support

Dutchman is free and stays free. If you like it, you can [support its development on Ko-fi](https://ko-fi.com/alfredojohnsonog).

## Credits and licence

- Movie and TV data from [TMDB](https://www.themoviedb.org/). This product uses the TMDB API but is not endorsed or certified by TMDB.
- Anime data from [AniList](https://anilist.co/). Filler episodes as marked on [MyAnimeList](https://myanimelist.net/), read through [Tenrai](https://api.tenrai.org/).
- Built on [libtorrent](https://www.libtorrent.org/), [libtorrent4j](https://github.com/aldenml/libtorrent4j), [VLC](https://www.videolan.org/vlc/) and [ExoPlayer](https://github.com/androidx/media). The full list is in the app, under **Settings > Open-source licences**.
- The screenshots show *Sintel*, © Blender Foundation, [CC BY 3.0](https://creativecommons.org/licenses/by/3.0/).

Dutchman is licensed under the [GNU GPL 3.0](LICENSE). You may use, change and share it, as long as versions you share stay under the same licence with their source code. It comes with no warranty.
