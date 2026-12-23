# WorldTV

Free live TV and radio from around the world, for Google TV, Android TV and Amazon Fire TV.

> Have a Roku? There's a separate Roku version at [hcallen/WorldTV-Roku](https://github.com/hcallen/WorldTV-Roku).

WorldTV is a small Android TV app that plays public TV channels and internet radio stations from every country. You can search and filter by country and category, spin a globe to see what's on somewhere else, or add your own stream links and playlists. The idea came from [Famelack](https://famelack.com).

> [!IMPORTANT]
> WorldTV hosts no video or audio. It only plays publicly listed streams.

![Search & browse showing Outdoor channels in the United States, with country, category and language filters, a live preview and the on-screen key hints](docs/screenshots/guide.jpg)

<table>
<tr>
<td width="50%" valign="top"><img src="docs/screenshots/globe.jpg" alt="The 3D globe, with the United States selected and the filters above it" width="100%"><br>The globe, with the United States chosen</td>
<td width="50%" valign="top"><img src="docs/screenshots/globe-time-zones.jpg" alt="The globe with time zones and the Prime time filter on: each country in its time zone&#x27;s color, and the local time where it is prime time" width="100%"><br>The globe as a time zone map, with local times where it's prime time</td>
</tr>
<tr>
<td width="50%" valign="top"><img src="docs/screenshots/globe-us-zones.jpg" alt="The globe with the United States selected, split into its time zones with the time in each" width="100%"><br>A country with several time zones shows the time in each</td>
<td width="50%" valign="top"><img src="docs/screenshots/globe-zoom.jpg" alt="The globe zoomed in on Finland, with only countries that have News channels lit" width="100%"><br>The globe zoomed in on Finland, with only the countries that have News channels lit</td>
</tr>
<tr>
<td width="50%" valign="top"><img src="docs/screenshots/tv-guide.jpg" alt="The Guide: channels down the side and their programs along a timeline, with the current one partly filled in" width="100%"><br>The Guide, with what's on now, how far along it is and what's next</td>
<td width="50%" valign="top"><img src="docs/screenshots/tv-guide-later.jpg" alt="The Guide moved on to programs later in the day" width="100%"><br>Later in the Guide, which goes up to three days ahead</td>
</tr>
<tr>
<td width="50%" valign="top"><img src="docs/screenshots/search.jpg" alt="Searching for &quot;japan&quot;: the country Japan above matching channels, with country, category and language filters" width="100%"><br>A search for "japan" finds the country as well as channels</td>
<td width="50%" valign="top"><img src="docs/screenshots/radio.jpg" alt="Radio Search &amp; browse with France and Jazz chosen in the filters" width="100%"><br>Radio, with France and Jazz chosen in the filters</td>
</tr>
<tr>
<td width="50%" valign="top"><img src="docs/screenshots/menu.jpg" alt="The left menu open over the list of channels, with Search &amp; browse focused" width="100%"><br>The menu open over the list, with the TV / Radio switch at the top</td>
<td width="50%" valign="top"><img src="docs/screenshots/streams.jpg" alt="Choosing which of a channel&#x27;s streams to watch, each with its name and quality" width="100%"><br>Picking one of a channel's streams</td>
</tr>
<tr>
<td width="50%" valign="top"><img src="docs/screenshots/my-channels.jpg" alt="My channels, with an Add a channel row and channels imported from a playlist" width="100%"><br>My channels, with channels added from a playlist</td>
<td width="50%" valign="top"><img src="docs/screenshots/stats.jpg" alt="The Stats page with the yearly recap, a 14-day chart and habits" width="100%"><br>Stats, with the yearly recap, a 14-day chart and streaks</td>
</tr>
<tr>
<td width="50%" valign="top"><img src="docs/screenshots/recap.jpg" alt="The yearly recap: time tuned in, days, streak, countries and month by month" width="100%"><br>The yearly recap: time tuned in, days, longest streak and countries</td>
<td width="50%" valign="top"><img src="docs/screenshots/globe-explored.jpg" alt="The countries you&#x27;ve tuned in to, listed beside the globe with their ranks" width="100%"><br>The countries you've tuned in to, ranked beside the globe</td>
</tr>
<tr>
<td width="50%" valign="top"><img src="docs/screenshots/settings.jpg" alt="Settings, with its sections on the left and Playback open" width="100%"><br>Settings, with the Playback section open</td>
<td width="50%" valign="top"><img src="docs/screenshots/language.jpg" alt="Search &amp; browse in Japanese" width="100%"><br>Search &amp; browse in Japanese, one of 14 menu languages</td>
</tr>
<tr>
<td width="50%" valign="top"><img src="docs/screenshots/captions.jpg" alt="Closed captions on a wildlife channel in full screen" width="100%"><br>Closed captions on a channel in full screen</td>
<td width="50%" valign="top"><img src="docs/screenshots/options.jpg" alt="Full-screen options over a wildlife channel with captions, with stream health shown in a corner" width="100%"><br>The options in full screen, with stream health in the corner</td>
</tr>
<tr>
<td width="50%" valign="top"><img src="docs/screenshots/multiview.jpg" alt="Multi-view playing four live TV streams in a 2x2 grid" width="100%"><br>Four channels playing at once in multi-view</td>
<td width="50%" valign="top"><img src="docs/screenshots/stream-picker.jpg" alt="Change channel for one stream in multi-view, filtered to Sports channels from every country" width="100%"><br>Changing one stream in multi-view, with the same search and filters as Search &amp; browse</td>
</tr>
<tr>
<td width="50%" valign="top"><img src="docs/screenshots/radio-playing.jpg" alt="Full-screen radio Now Playing display with live track metadata" width="100%"><br>A radio station in full screen, with its artwork, the current song and a clock</td>
<td width="50%" valign="top"><img src="docs/screenshots/groups.jpg" alt="A group of channels, with the group drop-down and its Sort, Edit and Random buttons" width="100%"><br>A group of news channels, with its Sort, Edit and Random buttons</td>
</tr>
<tr>
<td width="50%" valign="top"><img src="docs/screenshots/website.jpg" alt="The companion website showing TV and radio stats and a 14-day chart" width="100%"><br>The companion website, open on its Stats page</td>
<td width="50%" valign="top"><img src="docs/screenshots/update.jpg" alt="The update pop-up offering a newer version" width="100%"><br>The update pop-up, with the new version's release notes</td>
</tr>
</table>

## Features

### Watching and listening
- Thousands of public TV channels from [iptv-org](https://github.com/iptv-org/iptv), [Free-TV](https://github.com/Free-TV/IPTV) and [Famelack](https://github.com/famelack/famelack-data), and tens of thousands of radio stations from [radio-browser.info](https://www.radio-browser.info).
- A live preview plays beside the list while you look for something else. Under it you can see what's on now, and how often and how long you've watched that channel. The Guide shows the same.
- In full screen you can flip up and down through the list. Channels that don't work are skipped.
- Multi-view plays up to 4 channels at once, or different streams of the same channel: side by side, one above the other, in a grid, or with one of them large. A whole group opens in it with one press, and it keeps playing in the preview when you go back to the list.
- When a channel has several streams you pick one by name and quality, and can switch at any time.
- A stream that gets stuck is reloaded, or WorldTV moves on to the channel's next one. Streams that failed can be hidden from the lists.
- Captions, quality and the audio track can be changed while you watch, and you can set how captions look.
- Even volume balances loud and quiet channels and stations.
- Channels that broadcast MP2 sound play with it on every TV, including TVs that can't decode it themselves.
- A sleep timer stops playback after the time you set.
- Stream health shows resolution, bitrate and buffer in the corner you choose.
- While a radio station plays, the screen shows the song with its album art, the station's logo and a clock.
- WorldTV opens where you left off, or always in TV or in Radio.

### Finding things
- Search & browse looks up channels by name and narrows them by country, category and language. Each choice shows how many channels it has, and your filters are remembered.
- The Guide shows what's on now, how far along it is and what's next, up to three days ahead, with descriptions. You can search it by program or channel.
- The globe lets you go through channels and stations country by country, with the same filters. It can also turn into a time zone map, with the local time in each country and the real zones inside the larger ones.
- Prime time marks where it's prime time right now, in the lists and on the globe, and can narrow browsing and the Guide to those places. You set the hours.
- Recently added leaves only the channels and stations with newly added streams. You choose how long they count as new.
- Popular worldwide lists the most listened-to radio stations.
- Groups are your own TV and radio lists, down to the exact stream of a channel. Each group can be in your own order, A to Z, or sorted by what you watch most often or longest.
- Recent lists the channels and stations you played last.
- Random plays something that matches the filters you've set.
- My channels and My stations take your own stream links, or whole `.m3u` and `.pls` playlists.

### With a remote
- Key hints on each screen say what the buttons do there.
- Long lists are sorted A to Z, and you can jump through them by letter.
- The menu folds to a narrow strip of icons while you browse, which leaves more room for the list.
- Icons are plain white, and logos sit on a background that keeps them readable.
- The app is about 2 MB and runs well on small streaming sticks.

### Everything else
- Stats cover time watched and listened, data used, a 14-day chart, streaks, top channels, a globe of the countries you've explored and a yearly recap. All of it stays on the TV.
- The menus come in 14 languages: English, Español, Français, Deutsch, Português, Italiano, Ελληνικά, 中文（简体）, 日本語, 한국어, हिन्दी, Tiếng Việt, ไทย and Bahasa Indonesia.
- The companion website lets you change settings, add channels, look at stats and groups, and save or restore backups from a phone or computer on your home network. Scan the QR code in **Settings → About & updates** to open it.
- Two TVs on your home network can copy settings, groups and channels from one to the other.
- Updates install from inside the app and keep your settings and lists.
- There are no accounts, ads or tracking.

## Install

[Download the latest APK](https://github.com/hcallen/WorldTV/releases/latest/download/WorldTV.apk) or enter **4461597** in Downloader ([short link](https://aftv.news/4461597)). Update later in **Settings → About & updates**.

### A. Downloader app (easiest)

**Google TV / Android TV**
1. Settings → System → About ▶ click **Android TV OS build** 7 times to turn on Developer options.
2. Install **Downloader** (by AFTVnews) from the Play Store.
3. Settings → Apps → Security & restrictions → **Unknown sources** ▶ allow **Downloader**.
4. Open Downloader, enter **4461597**, and choose **Install**.

**Amazon Fire TV**
1. Install **Downloader** (by AFTVnews) from the Amazon Appstore.
2. Settings → My Fire TV → **Developer options** → **Install unknown apps** ▶ turn on **Downloader**. If Developer options is missing: Settings → My Fire TV → **About** ▶ click your device's name 7 times.
3. Open Downloader, enter **4461597**, and choose **Install**.

### B. From a computer with ADB

The computer and TV connect over your home network; no cable is needed.

**Network ADB (Fire TV and most Google TVs):**
1. On the TV, turn on ADB (enable Developer options first using the steps above):
   - Fire TV: Settings → My Fire TV → Developer options → **ADB debugging**.
   - Google TV / Android TV: Settings → System → Developer options → **USB debugging**. Despite the name, on TVs this also turns on ADB over the home network.
2. Find the TV's IP address: Settings → Network & Internet (Google TV) or Settings → My Fire TV → About → Network (Fire TV).
3. On the computer: `adb connect <tv-ip>:5555`, then accept the **Allow USB debugging?** prompt on the TV (it uses that name for network connections too).
4. `adb install -r WorldTV.apk`

**Wireless debugging (Android TV 11 or later on Wi-Fi, if `adb connect <tv-ip>:5555` is refused):**
1. On the TV: Developer options → **Wireless debugging** → turn it on, then **Pair device with pairing code**.
2. `adb pair <tv-ip>:<pair-port>` (enter the code), then `adb connect <tv-ip>:<port>` using the port shown on the Wireless debugging screen.
3. `adb install -r WorldTV.apk`

### C. From a phone
Send the APK with the "Send Files to TV" app (installed on both the phone and the TV), then open it on the TV.

WorldTV appears in the TV's app row (on Fire TV, under **Your Apps & Games**). New versions install over the old one and keep your settings, groups, Recent list, stats and added channels.

## Build it yourself

Requirements: JDK 17 and the Android SDK (platform 35, build tools 35.0.0).

```sh
echo "sdk.dir=$HOME/Android/Sdk" > local.properties   # path to your Android SDK
./gradlew assembleRelease
# app/build/outputs/apk/release/app-release.apk
```

Or open the folder in Android Studio and choose **Build → Build APK(s)**.

To sign with your own release key, create `~/.config/worldtv-signing/keystore.properties` (see **Notes** below). If you fork this repository, add your own key (with the alias `worldtv`) as the two repository secrets so GitHub Actions can publish releases, and point `UPDATE_API` and `UPDATE_PAGE` in `MainActivity.java` at your repository.

## Privacy

- WorldTV has no accounts, ads or tracking, and collects no data about you.
- Your settings, groups, own channels, Recent, stats and diagnostics stay on the TV unless you back up, sync or download them.
- Channel lists come from iptv-org, Free-TV and Famelack (on GitHub) and from radio-browser.info, which also receives your radio searches. Streams, logos and song artwork come from their own servers, and updates come from GitHub. Like any website, these services can see your internet address.
- Program listings for the Guide and the full-screen channel info come from iptv-org, i.mjh.nz (on GitHub) and epg.kanya.io.
- While WorldTV is open, any device on your home network can use the companion website to see this TV's name, model, Android version and address, view stats and Recent, change settings, add channels and download backups.
- Other TVs with WorldTV at home can see this TV's name, model and number of groups. They get or replace its setup only after you choose Allow on this TV.

## Notes

- Releases are signed with a private key that is not in this repository. GitHub Actions gets it from the repository secrets `WORLDTV_KEYSTORE_BASE64` (the PKCS12 keystore, base64-encoded) and `WORLDTV_KEYSTORE_PASSWORD`, and refuses to publish without them. Local builds read `~/.config/worldtv-signing/keystore.properties` (`storeFile`, `storePassword`, `keyAlias`, `keyPassword`). Without a key, release builds fall back to the standard Android debug key: they install fine, but not over a copy signed with the release key.
- Country names in English follow the data sources (Turkiye, for example). Search also accepts other familiar names such as "turkey", "czechia" and "holland".
- The translations are in [`I18n.java`](app/src/main/java/app/worldtv/I18n.java), [`I18nAsia.java`](app/src/main/java/app/worldtv/I18nAsia.java) and [`I18nGreek.java`](app/src/main/java/app/worldtv/I18nGreek.java). Corrections are welcome.
- The lists are cached and downloaded again once a week by default (**Settings → Sync & data → Refresh lists**). **Refresh lists now**, in the same place, fetches them right away, and so does **Refresh channel list** or **Refresh stations** at the bottom of the menu, for the mode you're in.

## Credits

- TV channels: [iptv-org/iptv](https://github.com/iptv-org/iptv), the [iptv-org API](https://github.com/iptv-org/api), [Free-TV/IPTV](https://github.com/Free-TV/IPTV) and [Famelack](https://github.com/famelack/famelack-data)
- Radio stations: [radio-browser.info](https://www.radio-browser.info)
- Program guide: [i.mjh.nz](https://github.com/matthuisman/i.mjh.nz) and epg.kanya.io, found through the iptv-org API
- Country and time zone borders: [Natural Earth](https://www.naturalearthdata.com) shapes (public domain), simplified for the globe
- Time zones: the [IANA Time Zone Database](https://www.iana.org/time-zones) (public domain)
- Country names in other languages: Android's built-in locale data (CLDR)
- Icons: Google's [Material icons](https://github.com/google/material-design-icons) (Apache 2.0)
- Playback: [AndroidX Media3 / ExoPlayer](https://developer.android.com/media/media3) (Apache 2.0)
- MP2 sound on TVs without a decoder for it: [FFmpeg](https://ffmpeg.org) (LGPL 2.1), built by [tools/build_ffmpeg_decoder.sh](tools/build_ffmpeg_decoder.sh)
- QR code of the companion website's address: Project Nayuki's [QR Code generator](https://www.nayuki.io/page/qr-code-generator-library) (MIT)
- Also inside the app, brought along by Media3: other [AndroidX](https://developer.android.com/jetpack/androidx) libraries, [Guava](https://github.com/google/guava), the [Kotlin standard library](https://kotlinlang.org) and [JSpecify](https://jspecify.dev) (all Apache 2.0)

## License

WorldTV is released under the [PolyForm Noncommercial License 1.0.0](LICENSE.md). You're free to use, study, change and share it for any noncommercial purpose; selling it or using it commercially isn't permitted. The channel and station lists, logos and streams belong to their respective owners and sources (see **Credits**).
