# WorldTV

**Free live TV and radio from around the world, built for TV remotes: Google TV, Android TV and Amazon Fire TV.**

> **Roku TV user?** There is a separate native BrightScript/SceneGraph Roku build at **[hcallen/WorldTV-Roku](https://github.com/hcallen/WorldTV-Roku)**.

WorldTV is a lightweight Android TV app, inspired by [Famelack](https://famelack.com), that plays public live TV channels and internet radio stations from every country. Search and browse by country and category, spin a 3D globe, or add your own stream links and playlists.

> [!IMPORTANT]
> **WorldTV hosts no video or audio; it only plays publicly listed streams.**
>
> TV channels are sourced from [iptv-org](https://github.com/iptv-org/iptv), [Free-TV](https://github.com/Free-TV/IPTV) and [Famelack](https://github.com/famelack/famelack-data), and radio stations are sourced from [radio-browser.info](https://www.radio-browser.info).

![Search & browse showing Outdoor channels in the United States, with country, category and language filters, a live preview and the on-screen key hints](docs/screenshots/guide.jpg)

<table>
<tr>
<td width="50%" valign="top"><img src="docs/screenshots/globe.jpg" alt="The 3D globe, with the United States selected and the filters above it" width="100%"><br><b>Globe:</b> Hop from country to country to see its channels</td>
<td width="50%" valign="top"><img src="docs/screenshots/globe-time-zones.jpg" alt="The globe with time zones and the Prime time filter on: Each country in its time zone&#x27;s color, and the local time where it is prime time" width="100%"><br><b>Time zones and prime time:</b> The globe as a time zone map, with the local time where it's prime time now</td>
</tr>
<tr>
<td width="50%" valign="top"><img src="docs/screenshots/globe-us-zones.jpg" alt="The globe with the United States selected, split into its time zones with the time in each" width="100%"><br><b>Time zones inside a country:</b> Each zone with its own local time</td>
<td width="50%" valign="top"><img src="docs/screenshots/globe-zoom.jpg" alt="The globe zoomed in on Finland, with only countries that have News channels lit" width="100%"><br><b>Globe filters:</b> Only the countries that match stay lit, zoomed in on the one you chose</td>
</tr>
<tr>
<td width="50%" valign="top"><img src="docs/screenshots/tv-guide.jpg" alt="The Guide: Channels down the side and their programs along a timeline, with the current one partly filled in" width="100%"><br><b>Guide:</b> What's on now, how far along it is, and what's next</td>
<td width="50%" valign="top"><img src="docs/screenshots/tv-guide-later.jpg" alt="The Guide moved on to programs later in the day" width="100%"><br><b>Guide, later on:</b> Programs up to three days ahead</td>
</tr>
<tr>
<td width="50%" valign="top"><img src="docs/screenshots/search.jpg" alt="Searching for “japan”: The country Japan above matching channels, with country, category and language filters" width="100%"><br><b>Search &amp; browse:</b> Search by name, or filter by country, category and language</td>
<td width="50%" valign="top"><img src="docs/screenshots/radio.jpg" alt="Radio Search &amp; browse with France and Jazz chosen in the filters" width="100%"><br><b>Radio:</b> Browse stations by country, genre or language</td>
</tr>
<tr>
<td width="50%" valign="top"><img src="docs/screenshots/menu.jpg" alt="The left menu open over the list of channels, with Search &amp; browse focused" width="100%"><br><b>Menu:</b> The TV / Radio switch on its own row, above every page of the app</td>
<td width="50%" valign="top"><img src="docs/screenshots/streams.jpg" alt="Choosing which of a channel&#x27;s streams to watch, each with its name and quality" width="100%"><br><b>Several streams?</b> Choose the one you want, by name and quality</td>
</tr>
<tr>
<td width="50%" valign="top"><img src="docs/screenshots/my-channels.jpg" alt="My channels, with an Add a channel row and channels imported from a playlist" width="100%"><br><b>My channels / My stations:</b> Add your own links and playlists</td>
<td width="50%" valign="top"><img src="docs/screenshots/stats.jpg" alt="The Stats page with the yearly recap, a 14-day chart and habits" width="100%"><br><b>Stats:</b> Your yearly recap, a 14-day chart and streaks</td>
</tr>
<tr>
<td width="50%" valign="top"><img src="docs/screenshots/recap.jpg" alt="The yearly recap: Time tuned in, data used, days, streak, countries and month by month" width="100%"><br><b>Your year in WorldTV:</b> Time tuned in, data used, days, longest streak and countries explored</td>
<td width="50%" valign="top"><img src="docs/screenshots/globe-explored.jpg" alt="The countries you&#x27;ve tuned in to, listed beside the globe with their ranks" width="100%"><br><b>Countries explored:</b> Ranked on the globe, for TV, radio or both</td>
</tr>
<tr>
<td width="50%" valign="top"><img src="docs/screenshots/settings.jpg" alt="Settings, with its sections on the left and Playback open" width="100%"><br><b>Settings:</b> Grouped into sections</td>
<td width="50%" valign="top"><img src="docs/screenshots/language.jpg" alt="Search &amp; browse in Japanese" width="100%"><br><b>14 menu languages:</b> The whole app translated, country names included</td>
</tr>
<tr>
<td width="50%" valign="top"><img src="docs/screenshots/captions.jpg" alt="Closed captions on a wildlife channel in full screen" width="100%"><br><b>Closed captions:</b> In full screen, on streams that include them</td>
<td width="50%" valign="top"><img src="docs/screenshots/options.jpg" alt="Full-screen options over a wildlife channel with captions, with stream health shown in a corner" width="100%"><br><b>Full-screen options:</b> Add a stream, change the channel, set the quality and captions, manage groups and show stream health</td>
</tr>
<tr>
<td width="50%" valign="top"><img src="docs/screenshots/multiview.jpg" alt="Multi-view playing four live TV streams in a 2x2 grid" width="100%"><br><b>Multi-view:</b> Watch up to 4 channels at once</td>
<td width="50%" valign="top"><img src="docs/screenshots/stream-picker.jpg" alt="Change channel for one stream in multi-view, filtered to News channels from every country" width="100%"><br><b>Change channel:</b> Swap any stream in multi-view, with the same search and filters</td>
</tr>
<tr>
<td width="50%" valign="top"><img src="docs/screenshots/radio-playing.jpg" alt="Full-screen radio Now Playing display with live track metadata" width="100%"><br><b>Radio Now Playing:</b> The station's artwork, the song playing and a clock</td>
<td width="50%" valign="top"><img src="docs/screenshots/groups.jpg" alt="A group of channels, with the group drop-down and its Sort, Edit and Random buttons" width="100%"><br><b>Groups:</b> Your own lists of channels and stations, each with Sort, Edit and Random</td>
</tr>
<tr>
<td width="50%" valign="top"><img src="docs/screenshots/website.jpg" alt="The companion website showing TV and radio stats and a 14-day chart" width="100%"><br><b>Companion website:</b> Stats, settings and backups from a phone or computer</td>
<td width="50%" valign="top"><img src="docs/screenshots/update.jpg" alt="The update pop-up offering a newer version" width="100%"><br><b>Updates:</b> Installed from inside the app, with the release notes</td>
</tr>
</table>

## Features

### Watching and listening
- **Live TV:** Thousands of public channels from [iptv-org](https://github.com/iptv-org/iptv), [Free-TV](https://github.com/Free-TV/IPTV) and [Famelack](https://github.com/famelack/famelack-data), from news and sports to movies, music and local stations.
- **Radio:** Tens of thousands of stations from [radio-browser.info](https://www.radio-browser.info). A Now Playing page shows the song with its album art, the station's logo and a clock.
- **Live preview:** Watch or listen beside the list while you look for something else. It shows what's on now, and how many times and for how long you've watched it; the Guide does too.
- **Channel surfing:** Go up and down the list in full screen. Broken channels are skipped.
- **Multi-view:** Watch up to 4 channels, or different streams of one channel, at once in the layout you like, or open a whole group with one press. They keep playing in the preview when you go back to the list.
- **Several streams per channel:** Choose by name and quality, and switch anytime.
- **Automatic recovery:** A stuck stream reloads, or WorldTV moves on to the channel's next one. Streams that fail can be hidden from the lists.
- **Captions, quality and audio track:** Change them while watching, and set how captions look.
- **Even volume:** Balances loud and quiet channels and stations.
- **Sound on every TV:** Plays broadcast MP2 sound even on TVs that can't decode it themselves.
- **Sleep timer:** Stops playback after the time you set.
- **Stream health:** Resolution, bitrate and buffer, in the corner you choose.
- **Device status:** The TV's CPU, memory, network, storage and heat, in a corner of its own.
- **Opens where you left off,** or always in TV, Radio or the groups of either, with or without the preview playing.

### Finding things
- **Search & browse** by name, country, category and language, with the number of channels for each choice. Your filters are remembered.
- **Guide:** What's on now, how far along it is and what's next, up to three days ahead, with descriptions. Search it by program or channel.
- **Globe:** Spin a 3D globe and explore channels and stations country by country, with the same filters.
- **Time zones:** Turn the globe into a time zone map, with the local time in each country and the real zones inside the big ones.
- **Popular worldwide:** The most listened-to radio stations.
- **Groups:** Your own TV and radio lists, such as news, kids or jazz, down to the exact stream you want. Sort each one your way: Custom, A–Z, or by what you watch most often or longest.
- **Recent:** The channels and stations you played last.
- **Prime time:** See where it's prime time right now on the globe, and browse only those places, in the lists and the Guide too. You choose the hours.
- **Recently added:** Browse only the channels and stations with newly added streams. You choose how long they count as new.
- **Random:** A surprise pick that matches the filters you've chosen.
- **My channels / My stations:** Add stream links, or whole `.m3u` and `.pls` playlists.

### Made for a remote
- **Key hints** on screen, so you always know what each button does.
- **Jump by letter** through long lists, which are sorted A–Z.
- **More room for the list:** The menu folds to a slim row of icons while you browse.
- **Easy on the eyes:** Clear white icons, and logos on a background that keeps them readable.
- **Light and fast:** An app of about 2 MB that runs well on small streaming sticks.

### Stats, languages and more
- **Stats:** Time watched and listened, data used, a 14-day chart, streaks, top channels, a globe of the countries you've explored and a yearly recap, all kept on the TV.
- **14 languages:** English, Español, Français, Deutsch, Português, Italiano, Ελληνικά, 中文（简体）, 日本語, 한국어, हिन्दी, Tiếng Việt, ไทย and Bahasa Indonesia.
- **Companion website:** Change settings, add channels, see stats, and save or restore backups from a phone or computer on your home network. Turn it on in **Settings → Companion website**, scan the QR code to open it, and enter the code shown on the TV.
- **Sync with another TV:** Copy your settings, groups and channels between TVs on your home network.
- **Updates** from inside the app, keeping your settings and lists.
- **Private:** No accounts, ads or tracking.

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

- **No accounts, ads or tracking:** WorldTV collects no data about you.
- **Kept on the TV:** Settings, groups, your channels, Recent, stats and diagnostics stay there unless you back up, sync or download them.
- **Over the internet:** Channel lists come from iptv-org, Free-TV and Famelack (on GitHub) and radio-browser.info, which also receives radio searches. Streams, logos and song artwork come from their own servers, and updates come from GitHub. Like any website, these services can see your internet address.
- **Program guide:** Listings for the Guide and the full-screen channel info come from iptv-org, i.mjh.nz (on GitHub) and epg.kanya.io.
- **On your home network:** While WorldTV is open and the companion website is turned on, any device on the TV's network where the code shown on the TV was entered can use it to see this TV's name, model, Android version and address, view stats, change settings, add channels and download backups. If you turn the code off, any device on that network can.
- **Other TVs:** Other TVs with WorldTV at home can see this TV's name, model and number of groups. They get or replace its setup only after you select Allow on this TV.

## Notes

- **Signing:** Releases are signed with a private key that is not in this repository. GitHub Actions gets it from the repository secrets `WORLDTV_KEYSTORE_BASE64` (the PKCS12 keystore, base64-encoded) and `WORLDTV_KEYSTORE_PASSWORD`, and refuses to publish without them. Local builds read `~/.config/worldtv-signing/keystore.properties` (`storeFile`, `storePassword`, `keyAlias`, `keyPassword`). Without a key, release builds fall back to the standard Android debug key: They install fine, but not over a copy signed with the release key.
- **Country names** in English follow the data sources (for example, Turkiye). Search also accepts other familiar names ("turkey", "czechia", "holland").
- **Translations** live in [`I18n.java`](app/src/main/java/app/worldtv/I18n.java), [`I18nAsia.java`](app/src/main/java/app/worldtv/I18nAsia.java) and [`I18nGreek.java`](app/src/main/java/app/worldtv/I18nGreek.java); corrections are welcome.
- **Lists** are cached and downloaded again once a week by default (**Settings → Sync & data → Refresh lists**). **Refresh lists now**, in the same place, fetches both the TV and the radio lists right away. So does **Refresh channel list** or **Refresh stations** at the bottom of the menu, for the mode you're in.

## Credits

- TV channels: [iptv-org/iptv](https://github.com/iptv-org/iptv), the [iptv-org API](https://github.com/iptv-org/api), [Free-TV/IPTV](https://github.com/Free-TV/IPTV) and [Famelack](https://github.com/famelack/famelack-data)
- Radio stations: [radio-browser.info](https://www.radio-browser.info)
- Program guide: [i.mjh.nz](https://github.com/matthuisman/i.mjh.nz) and epg.kanya.io, found through the iptv-org API
- Country and time zone borders: [Natural Earth](https://www.naturalearthdata.com) shapes (public domain), simplified for the globe
- Time zones: The [IANA Time Zone Database](https://www.iana.org/time-zones) (public domain)
- Country names in other languages: Android's built-in locale data (CLDR)
- Icons: Google's [Material icons](https://github.com/google/material-design-icons) (Apache 2.0)
- Playback: [AndroidX Media3 / ExoPlayer](https://developer.android.com/media/media3) (Apache 2.0)
- MP2 sound on TVs without a decoder for it: [FFmpeg](https://ffmpeg.org) (LGPL 2.1), built by [tools/build_ffmpeg_decoder.sh](tools/build_ffmpeg_decoder.sh)
- QR code of the companion website's address: Project Nayuki's [QR Code generator](https://www.nayuki.io/page/qr-code-generator-library) (MIT)
- Also inside the app, brought along by Media3: Other [AndroidX](https://developer.android.com/jetpack/androidx) libraries, [Guava](https://github.com/google/guava), the [Kotlin standard library](https://kotlinlang.org) and [JSpecify](https://jspecify.dev) (all Apache 2.0)

## License

WorldTV is released under the [PolyForm Noncommercial License 1.0.0](LICENSE.md). You're free to use, study, change and share it for any noncommercial purpose; selling it or using it commercially isn't permitted. The channel and station lists, logos and streams belong to their respective owners and sources (see **Credits**).
