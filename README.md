# WorldTV

**Free live TV and radio from around the world, built for Google TV and Android TV remotes.**

WorldTV is a lightweight Android TV app, inspired by Famelack, that plays public live TV channels and internet radio stations from every country. Browse by country or category, search by name, or spin a 3D globe and pick a country.

WorldTV hosts no video or audio; it only plays publicly listed streams. Some channels will be offline or blocked in your region.

## Features

- **Live TV:** thousands of public channels from the [iptv-org](https://github.com/iptv-org/iptv) community list, by country or category.
- **Radio:** every station in the [radio-browser.info](https://www.radio-browser.info) directory, tens of thousands in all. Big countries load in pages, so the first stations appear within a second or two while the rest fill in.
- **🌍 Globe:** a 3D globe you steer with the arrow keys. Each press hops to the next country in that direction, and the globe turns and zooms to fit it, so even Malta or Luxembourg is easy to reach. Countries without channels are dimmed and skipped.
- **🔍 Search:** by channel, station or country name. Countries appear above the channels in the results; open one to see everything from that country. Accents are ignored, and country codes work too ("uk", "de").
- **Live preview** in the guide; press OK again for full screen.
- **TV-style channel surfing:** in full screen, ↑/↓ or CH+/CH− change channel.
- **Automatic backup streams:** if a channel has more than one stream, the next one is tried when the first fails.
- **Favorites**, a random channel button, and the last channel resumes on launch.

## Remote controls

| Where | Button | Action |
|---|---|---|
| Guide | OK on a channel | Play it in the preview |
| Guide | OK on the playing channel | Full screen |
| Guide | Hold OK (or Menu) | Add or remove a favorite |
| Guide | BACK | Jump to the left menu |
| Left menu | ← | Jump to Search |
| Left menu | BACK | Jump to the top row (lands on 🌍); BACK again exits |
| Top row | 🔍 / 🌍 | Search / open the globe |
| Search results | OK on a country | Open that country's list |
| Globe | ◀ ▲ ▼ ▶ | Move to the next country in that direction |
| Globe | OK | Open the selected country's channels |
| Globe | BACK | Close the globe |
| Full screen | ↑ / ↓, CH+ / CH− | Previous / next channel |
| Full screen | OK, ← / → | Show channel info |
| Full screen | Hold OK | Add or remove a favorite |
| Full screen | BACK | Return to the guide |
| Anywhere | Play/Pause | Stop / resume |

## Install on a Google TV

Every push to `main` builds the APK with GitHub Actions and publishes it under **Releases**, always at the same link:

```
https://github.com/<user>/<repo>/releases/latest/download/WorldTV.apk
```

**First, on the TV:** Settings → System → About → click **Android TV OS build** 7 times to turn on Developer options.

### A. Downloader app (public repositories)
1. Install **Downloader** (by AFTVnews) from the Play Store on the TV.
2. Settings → Apps → Security & restrictions → **Unknown sources** → allow **Downloader**.
3. Open Downloader, enter the release link above, and choose **Install**.

### B. From a computer with ADB (works with private repositories)

**TV on Ethernet (or Wi-Fi):**
1. On the TV: Settings → System → Developer options → turn on **USB debugging**. This also enables ADB over the network.
2. Find the TV's IP address under Settings → Network & Internet.
3. On the computer: `adb connect <tv-ip>:5555`, then accept the **Allow USB debugging?** prompt on the TV.
4. `adb install -r WorldTV.apk`

**TV on Wi-Fi, using wireless debugging:**
1. On the TV: Developer options → **Wireless debugging** → **Pair device with pairing code**.
2. `adb pair <tv-ip>:<pair-port>` (enter the code), then `adb connect <tv-ip>:<port>`.
3. `adb install -r WorldTV.apk`

### C. From a phone
Send the APK with "Send Files to TV" (installed on both phone and TV), then open it on the TV.

WorldTV appears in the TV's app row. New versions install over the old one and keep your favorites.

## Build it yourself

Requirements: JDK 17 and the Android SDK (platform 35, build tools 35.0.0).

```sh
echo "sdk.dir=$HOME/Android/Sdk" > local.properties   # path to your Android SDK
./gradlew assembleRelease
# APK: app/build/outputs/apk/release/app-release.apk
```

Or open the folder in Android Studio and choose **Build → Build APK(s)**.

To sign with your own release key, create `~/.config/worldtv-signing/keystore.properties` (see **Notes** below). If you fork this repository, add your own key as the two repository secrets so GitHub Actions can publish releases.

## Project layout

```
app/src/main/java/app/worldtv/
  MainActivity.java     guide UI, playback, remote handling, search
  GlobeView.java        3D globe (orthographic projection drawn on a Canvas)
  TvRepository.java     iptv-org channel list: download, cache, group by country/category
  RadioRepository.java  radio-browser.info client, paged loading
  Channel.java, Group.java, Favorites.java, Http.java, ImageLoader.java, Util.java
app/src/main/assets/countries.json   simplified country borders for the globe
.github/workflows/build.yml          builds the APK and publishes a release on every push
```

## Notes

- **Signing:** releases are signed with a private key that is not in this repository. GitHub Actions gets it from the repository secrets `WORLDTV_KEYSTORE_BASE64` (the PKCS12 keystore, base64-encoded) and `WORLDTV_KEYSTORE_PASSWORD`, and refuses to publish without them. Local builds read `~/.config/worldtv-signing/keystore.properties` (`storeFile`, `storePassword`, `keyAlias`, `keyPassword`). Without a key, release builds fall back to the standard Android debug key: they install fine, but not over a copy signed with the release key.
- The TV channel list is cached on the device and refreshed once a day. Use **Refresh channel list** in the menu to force an update.
- Webcams (a Famelack feature) are not included; there is no open directory of webcam streams.

## Credits

- TV channels: [iptv-org/iptv](https://github.com/iptv-org/iptv) and the [iptv-org API](https://github.com/iptv-org/api)
- Radio stations: [radio-browser.info](https://www.radio-browser.info)
- Country borders: [Natural Earth](https://www.naturalearthdata.com) 1:50m admin-0 countries (public domain), simplified for the globe
- Playback: [AndroidX Media3 / ExoPlayer](https://developer.android.com/media/media3)
