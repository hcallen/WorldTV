# WorldTV

**Free live TV and radio from around the world, built for Google TV and Android TV remotes.**

WorldTV is a lightweight Android TV app, inspired by Famelack, that plays public live TV channels and internet radio stations from every country. Browse by country or category, search by name, or spin a 3D globe and pick a country.

WorldTV hosts no video or audio; it only plays publicly listed streams. Some channels will be offline or blocked in your region.

![A country's channel list with category filters and a live preview](docs/screenshots/guide.jpg)

| | |
|---|---|
| ![The 3D globe, with the United States selected](docs/screenshots/globe.jpg) | ![The globe zoomed in on Finland](docs/screenshots/globe-zoom.jpg) |
| **Globe:** the arrow keys hop from country to country | It zooms in to fit the selected country |
| ![Search results with a country above matching channels](docs/screenshots/search.jpg) | ![Radio stations in the United States, with genre chips](docs/screenshots/radio.jpg) |
| **Search:** countries and channels together | **Radio:** over 12,000 stations in the US alone, with genre chips |
| ![The left menu, with the TV button focused](docs/screenshots/menu.jpg) | ![The banner shown when switching from TV to Radio](docs/screenshots/mode-switch.jpg) |
| **Menu:** hold ↑ to jump to the TV / Radio / 🔍 / 🌍 row | **Switching modes** says what changed and what keeps playing |
| ![The Settings page](docs/screenshots/settings.jpg) | ![The guide in Spanish](docs/screenshots/language.jpg) |
| **Settings** | **Six menu languages**, with translated country names |

## Features

- **Live TV:** thousands of public channels from the [iptv-org](https://github.com/iptv-org/iptv) community list, by country or category.
- **Radio:** every station in the [radio-browser.info](https://www.radio-browser.info) directory, tens of thousands in all. Big countries load in pages, so the first stations appear within a second or two while the rest fill in.
- **🌍 Globe:** a 3D globe you steer with the arrow keys. Each press hops to the next country in that direction, and the globe turns and zooms to fit it, so even Malta or Luxembourg is easy to reach. Countries without channels are dimmed and skipped.
- **Category filters:** when browsing a country, a row of chips (All, Animation, Movies, News, Sports…) narrows the list, with a count on each. TV uses the iptv-org categories; radio sorts stations into genres (Rock, Jazz, Talk, Christian & gospel…) from their tags. Chips are in alphabetical order.
- **🔍 Search:** by channel, station or country name. Countries appear above the channels in the results; open one to see everything from that country. Accents are ignored, and codes and common names work too ("uk", "usa", "turkey", "holland").
- **Full-width browsing:** the left menu folds away when you move into a list, so the list and a bigger preview fill the screen. Press ← to bring it back.
- **Live preview** in the guide; press OK again for full screen.
- **TV-style channel surfing:** in full screen, ↑/↓ or CH+/CH− change channel.
- **Automatic backup streams:** if a channel has more than one stream, the next one is tried when the first fails.
- **Favorites**, a random channel button, and the last channel resumes on launch.
- **🕘 Recent:** the last channels you watched and stations you listened to (10 of each by default), newest first. Only streams that actually played are added.
- **Clear on-screen cues:** solid blue marks what is active (TV or Radio, the chosen filter) and a ring marks where you are, so there is only ever one focus mark. Switching between TV and Radio shows a banner saying what changed. The main remote shortcuts, including hold ↑, are listed under the preview.
- **⚙ Settings** and **six menu languages** (see below).

## Remote controls

| Where | Button | Action |
|---|---|---|
| Channel list | OK on a channel | Play it in the preview |
| | OK on the playing channel | Full screen |
| | Hold OK (or Menu) | Add or remove a favorite |
| | ↑ from the top of a country's list | Jump to the category chips (← / → to pick, OK to filter) |
| | Hold ↑ | Jump to the top of the list |
| | ← (at the left edge) or BACK | Bring back the left menu |
| Left menu | → | Into the list (the menu folds away) |
| | ← | Jump to Search |
| | Hold ↑ | Jump to the TV / Radio / 🔍 / 🌍 row; the menu moves to its top (Favorites, Recent, Search, Globe, Settings…) |
| | BACK | Jump to the top row (lands on 🌍); BACK again exits |
| Top row | OK on 📺 TV / 📻 Radio | Switch mode |
| | OK on 🔍 / 🌍 | Search / open the globe |
| Search results | OK on a country | Open that country's list |
| Globe | ◀ ▲ ▼ ▶ | Move to the next country in that direction |
| | OK | Open the selected country |
| | BACK | Close the globe |
| Settings | OK or ← / → | Change the highlighted setting |
| | BACK | Close Settings |
| Full screen | ↑ / ↓, CH+ / CH− | Previous / next channel |
| | OK, ← / → | Show channel info |
| | Hold OK | Add or remove a favorite |
| | BACK | Return to the guide |
| Anywhere | Play/Pause | Stop / resume |

## Settings

Open **⚙ Settings** near the top of the left menu (hold ↑ in the menu, then ↓ a few times).

| Setting | Choices | Default |
|---|---|---|
| Menu language | Device language, English, Español, Français, Deutsch, Português, Italiano | Device language |
| Start in | Last used, TV, Radio | Last used |
| Resume the last channel | On, Off | On |
| Start in full screen (when resuming) | On, Off | Off |
| Fold the menu while browsing | On, Off | On |
| Hide region-locked TV channels | On, Off | Off |
| Recently played (how many Recent shows, for TV and for radio) | Off, 5, 10, 20, 50 | 10 |
| Sound in the preview | On, Off (sound only in full screen) | On |
| Give up on a stream after | 10, 15, 25, 40 seconds | 25 seconds |
| Channel info in full screen | 3, 5, 10 seconds | 5 seconds |
| Clear favorites | Press OK twice | |
| Clear recently played | Press OK twice | |

### Languages

Menus, hints, messages, settings, categories and radio genres are translated; channel and station names stay as published. Country names come from Android's own locale data, so every country is translated, and the lists re-sort in the new language. Searching by the English name still works in any language. Changing the language redraws the screen after a moment, keeps the current channel playing, and returns you to Settings.

The translations live in [`I18n.java`](app/src/main/java/app/worldtv/I18n.java). Corrections, and new languages, only need a new column there.

## Install on a Google TV

Every push to `main` builds the APK with GitHub Actions and publishes it under **Releases** as the version set in `app/build.gradle` (for example `v1.1`). The newest one is always at the same link:

```
https://github.com/hcallen/WorldTV/releases/latest/download/WorldTV.apk
```

**First, on the TV:** Settings → System → About → click **Android TV OS build** 7 times to turn on Developer options.

### A. Downloader app
1. Install **Downloader** (by AFTVnews) from the Play Store on the TV.
2. Settings → Apps → Security & restrictions → **Unknown sources** → allow **Downloader**.
3. Open Downloader, enter the release link above, and choose **Install**.

### B. From a computer with ADB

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

WorldTV appears in the TV's app row. New versions install over the old one and keep your favorites and settings.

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
  MainActivity.java     guide UI, playback, remote handling, search, settings
  GlobeView.java        3D globe (orthographic projection drawn on a Canvas)
  I18n.java             menu languages: translation table, translated country names, search aliases
  TvRepository.java     iptv-org channel list: download, cache, group by country/category
  RadioRepository.java  radio-browser.info client, paged loading
  Favorites.java, Recents.java   saved favorites and recently played
  Channel.java, Group.java, Http.java, ImageLoader.java, Util.java
app/src/main/assets/countries.json   simplified country borders for the globe
docs/screenshots/                    images used in this README
.github/workflows/build.yml          builds the APK and publishes a release on every push
```

## Notes

- **Signing:** releases are signed with a private key that is not in this repository. GitHub Actions gets it from the repository secrets `WORLDTV_KEYSTORE_BASE64` (the PKCS12 keystore, base64-encoded) and `WORLDTV_KEYSTORE_PASSWORD`, and refuses to publish without them. Local builds read `~/.config/worldtv-signing/keystore.properties` (`storeFile`, `storePassword`, `keyAlias`, `keyPassword`). Without a key, release builds fall back to the standard Android debug key: they install fine, but not over a copy signed with the release key.
- **Country names** follow the data sources, which use current official names (for example Türkiye and Czechia). Search also accepts the familiar names ("turkey", "czech republic").
- **Versions:** each release raises `versionName` by one small step (1.1 → 1.2) and `versionCode` by 1. Pushing without changing the version replaces that version's release.
- The TV channel list is cached on the device and refreshed once a day. Use **Refresh channel list** in the menu to force an update.
- Webcams (a Famelack feature) are not included; there is no open directory of webcam streams.

## Credits

- TV channels: [iptv-org/iptv](https://github.com/iptv-org/iptv) and the [iptv-org API](https://github.com/iptv-org/api)
- Radio stations: [radio-browser.info](https://www.radio-browser.info)
- Country borders: [Natural Earth](https://www.naturalearthdata.com) 1:50m admin-0 countries (public domain), simplified for the globe
- Country names in other languages: Android's built-in locale data (CLDR)
- Playback: [AndroidX Media3 / ExoPlayer](https://developer.android.com/media/media3)
