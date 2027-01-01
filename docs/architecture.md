# Architecture

## Goal

Every frame arrives on time at the display's highest refresh rate, and a tapped video starts at once.
Flow is the baseline: we compare release builds on the same phone.
`Comparison` in `benchmark` measures both apps. Its numbers count only while `adb shell dumpsys thermalservice` reports status 0: a hot phone runs its fast cores slower.

Targets on a Galaxy A71 (60 Hz, Android 13), set from Flow 3.0.5. A test runs 5 iterations; repeat it only when a value is far off:

| Measured | Flow | Target |
|---|---|---|
| Daily cold start to first frame, shaders cached, median | 731 ms | 400 ms |
| Link to first video frame, median | 842 ms | 600 ms |
| Tap in the results to first video frame, median | 692 ms | 500 ms |
| Scrolling the results, frames missed by the app per test | 14 | none the app can avoid (see Traps) |
| Dragging to the mini player, P99 past the frame deadline | 24 ms | 0 ms |

## Name

Remora is the fish that travels attached to sharks. The app has 2 parts, "Remora Video" and "Remora Music" (#10), each with an icon of its own. The Pixel Launcher cuts the first to "Remora Vid…", which still tells the 2 apart.
Both come in 1 APK with the app ID `io.github.redshark_dev.remora`, which can never change.
Flow always means the [upstream app](https://github.com/Flow-Tube/Flow).

## Scope

- What each version brings, its critical path and what can run in parallel stand in the milestones on GitHub.
- The first version plays videos only: search, player, mini player, background playback, subscriptions, watch history (#46), recommendations on the start page (#49) and settings (#35). Music comes after sync, once the targets are met, with an icon and interface of its own in the same APK (#10): it needs a different interface throughout, but 1 installation, 1 update and the same data are enough.
- After that comes everything Flow offers (#34). The plan for each feature is signed off in its issue before any code.
- Shorts show up like other videos in every list and open in a player of their own, also from a link or an own list. "Play" and the queue stay in the normal one (#45). A setting hides them everywhere, also in the history, own lists and the queue, and deletes nothing (#35).
- Never a Google account. Subscriptions, history and playlists live on the device.
- Sync comes once the video app has its features, through a server people host themselves (#9). Records therefore have IDs that are unique across devices from the start.
- Android 13 is the minimum. It has to run perfectly there, not just start.

## Modules

- `youtube`: talks to YouTube. Plain Kotlin without Android, so its tests need no emulator.
- `app`: UI, playback and everything else that needs Android.
- `benchmark`: startup, scrolling and mini player, measured on a real phone.

A new module needs a reason such as build time or a platform boundary.

## Decisions

| Area | Choice | Reason |
|---|---|---|
| UI | Compose Foundation with our own components, no Material | Gestures and animations run without a bridge to another runtime; the look is [our own](design.md) |
| Video | Media3 on a `SurfaceView` | The display hardware can compose the video: less battery, HDR |
| Fullscreen | Copies of the running video turn, then Android switches the orientation without an animation | A `SurfaceView` cannot turn, and a `TextureView` would cost battery and HDR all the time. The copies are at most as wide as the upright window, larger ones cost frames. The picture stands still for about 0.1 s while Android switches |
| Black bars in a video | A tiny copy of the picture is checked once a second while it plays | YouTube does not say that a video has bars. A dark scene looks like bars too, so cutting waits for 3 equal looks and showing more happens at once |
| Streams | Direct URLs from YouTube's visionOS client, played as DASH | The one client found that needs no SABR, token or signature, so a video starts after a single request |
| HLS | Only once 3 other visitor IDs were refused in a row, or if the answer names no direct stream. The same video goes on from the same place, and further ones start over HLS until the app restarts | The same answer names it, and refused IDs are served. But it has no AV1 or Opus, nothing of it is kept in the cache, and switching stops the video briefly. HDR and dubbed sound are cut out of the playlist, because Media3 would pick a dub in the language of the phone |
| Live streams | Over HLS, as YouTube sends it, started where Media3 puts them | It needs no token, and YouTube names no DASH manifest for them. It reaches back 1 h, 15 min at low latency and 30 s if the channel allows no seeking; on the emulator it played 7 to 26 s behind what was sent (January 2027). YouTube's own player reaches back 12 h, for which the app would have to write the manifest itself |
| Visitor ID | One that YouTube served a video to its end is kept across starts, and only YouTube refusing it replaces it. A new one is checked once its first video of at least 2 min plays, with 1 byte from the end of a stream. After a refusal at most 3 others are tried, then videos play over HLS | About 1 in 4 is refused (see Traps), and trying many in a row is not wanted. Checking earlier would slow down the start. It stands apart from the settings, so backup and sync leave it out |
| Start of a video | The first request asks for 256 KB more than the player wants, and the next part reads on from the same answer. The decoder for the picture is created while those bytes are on their way, the one for the sound after the first picture | On mobile data a round trip costs about as much as creating a decoder, about 50 ms, and both happen at the same time. So saving only one of them hardly helps |
| Going on with a video | It starts at the key frame before the place, up to about 5 s earlier. Seeking by hand and a time in a link stay exact, and so does the next video of the queue | An exact start decodes every frame since the key frame before the first one shows. The next video is loaded in advance, so there is nothing to wait for. The stored place stays until it is passed, else opening a video again and again would move it back |
| A refused stream | The loader asks for the video again and goes on with the new addresses, below the player | The player has up to 50 s in advance, so nobody notices. Addresses also grow old or belong to another network, so a kept ID first gets new ones before it is given up |
| Loaded parts of a video | In the app's cache up to the size in the settings, 512 MB at first. The oldest go first, at once when the size is made smaller. If one cannot be parsed, all parts of its video go and it loads once more | The player drops what it loaded when seeking back, and even on a short drag the sound, so it fetched the same part twice. A phone that goes down while a part is written leaves it damaged, and Media3 only checks its length |
| Downloads (#48) | Sound and picture as YouTube sends them, in the files of the app; an export writes an mp4 elsewhere | Android may empty the cache, and files in a visible folder can be moved or deleted behind the app's back. A downloaded video always plays from its files. A half loaded file is only gone on with if YouTube still names the same stream, else the parts would not fit. The quality is kept with each video, so changing the setting loads nothing again. Several videos at once never ask for one |
| Loading a whole video | Parts of 10 MB, 1 after another | Asked for as a whole, YouTube stopped after 2 MB; in parts it came at about 37 Mbit/s, and 4 at once were no faster (December 2026) |
| Why a download is kept | By hand, for a list or for a channel; it goes once no reason is left | Lists and channels load by themselves, and nothing forgotten may fill the phone |
| Background | The player belongs to the process, a `MediaSessionService` shows it to the system | Playback outlives the screen, and the UI talks to the player without IPC. The service starts with the first picture, or when the app is left while a video still loads: battery saver takes the network from an app without a foreground service, and an earlier start delays the first picture |
| Leaving the app | Home shows picture-in-picture, or plays on as sound where that is off. Back leaves fullscreen first, then shrinks the video to the mini player; at the root of the app it acts like Home | Closing the small window means stop, so it pauses. Only pulling the mini player down ends a video, so back never stops one by accident. A Short has no mini player, so there back ends it, and what waits below it stays. Without a visible picture no video is loaded |
| Description, likes, views, age, channel picture, related videos with those of their channels | A second request with a field mask, next to the one that plays the video | The player answer has none of them. It asks as the web client, the only one that is told the logo and name behind a link. The mask makes it 2 to 5 KB instead of 60 to 80; playback never waits for it, and without it the player still works |
| Comments | Their number and the tokens of both orders come with the description. The first page loads once the sheet opens, 20 comments or 10 replies each, as the web client with a field mask. A post only tells the number and its own page, so its sheet asks that page for the token first | Nobody pays for comments they do not read. The mask makes a page 23 KB instead of 290. A video without comments sends tokens but no number, so the number decides whether the button shows |
| Chat replay | Its token comes with the description, and it loads once its page is chosen. The first request names the time of the video and brings about 50 messages before and after it. The next follow when fewer than 25 are left, older ones on scrolling up. A jump out of what is loaded asks anew | The messages carry the time of the video, so seeking and speed need nothing of their own. The mask makes an answer 80 to 100 KB instead of 215 |
| Queue | 1 pure value with what was, is and comes. Android's player holds only the current video and the next one | What happens to the order is testable without a player, and the player never holds more than it has to load. The next video is requested about 20 s before the end, because its addresses grow old. A video that cannot play is skipped, but a second in a row stops: then the fault is not the video. An answer that is known to be about the connection, such as the bot check, skips nothing |
| Related videos without an end | Each page is asked for with the token of the last one. A page of which nothing is left loads the next one by itself, and the list ends after 3 of those in a row | Whoever has opened most of them would otherwise see an empty list or wait for page after page. YouTube itself stops after about 200 videos |
| Autoplay | YouTube's own suggestion, from the request for the description. If it is hidden or has yet to start, the first related video that is neither. Off at first. Without a visible player or in the small window it starts without a countdown | It costs no request of its own, and what is hidden is decided in 1 place, where the related videos load. Nobody could cancel a countdown they do not see |
| Queue on the device | A row per video. Earlier ones leave after 1 day, waiting ones after 7, unless the settings say otherwise, checked only at app start | It outlives the app, and nothing vanishes while somebody looks at it. The app starts with the next video standing in the mini player and loads it only on play |
| Chapters | Read from the times in the description: at least 3, ascending, the first at 0:00 | The answers of our client carry no chapters. So those that YouTube generates by itself are missing |
| Speed, quality, captions | A choice in the player holds for that video, the next one starts with the settings. Nothing is remembered per channel | Every video starts the way somebody expects. Mobile data is limited to 720p unless the settings say otherwise |
| Limits of the quality | Our own track selection asks for the limit before each part of the stream: the mini player, the small window, the network or a choice. What is loaded stays when the limit sinks and makes way when it rises | Media3's own limits are parameters of the player. Each change of them throws the buffer away and stops the picture. Only a quality that the loaded codec lacks, or one above the display, still does that |
| Name of a stream | Video id, itag and YouTube's quality label, written into the manifest | The selection sees only this name. A choice must not reach the next video, which already loads, and the height of a wide video says less than its label |
| Codec | Media3 takes the one the phone decodes in hardware. A chosen codec is only passed on if the phone has hardware for it | Media3 puts a wished codec before hardware, and decoding in software drains the battery |
| Sleep timer | Holds across videos and runs by the clock, also while the video is paused. Closing the video turns it off, and it is not stored | It says at what time it stops. A timer without a video could not be seen, and one from yesterday would stop a video for no visible reason |
| Captions | The tracks listed in the player answer, loaded as `json3` only when they are shown or read. An address that is refused is asked for anew once | The list costs no request. Automatic captions repeat every line in `vtt`. YouTube's own translation is left out, it answered 429 in 6 of 6 tries (December 2026). The addresses end after about 7 h, so a download keeps the lines of the tracks it takes along: that of the video and that of the phone. One that fails does not stop the download |
| Dislikes | Return YouTube Dislike, shown by default | YouTube hides the number, so it is an estimate. The service learns which video is opened, so the setting that hides the number also stops asking |
| SponsorBlock | Off at first. It is asked with the first 4 characters of the hash of the video id, and if it does not answer, the video plays in full without a message | It answers for all videos that share them, so it does not learn which one is opened. Its data are CC BY-NC-SA 4.0, so it is named under "Licences". Parts that only mute, and videos that are paid as a whole, play as they are |
| Likes, dislikes, saved videos, own lists | Only on the device, in 1 table with a row per video and shelf | YouTube never learns of them. An own list is a shelf named by its UUID, and what is downloaded is a shelf, too: whatever writes the shelves also starts and deletes downloads, and their files follow. Title, length and picture link are stored too, so the library opens without a request |
| Watch history | 1 row per opening, kept until deleted. Its place and whether it is watched are derived from these rows | Several openings of a video are several entries. Pausing stores nothing at all, not even the place |
| Watched | Played within the last 10 % of the length, at most the last 1:30 min, also after jumping there, or marked by hand. A mark is an opening of its own that ran in full, also while the history is paused, but then it teaches nothing. Taking it back removes that opening and what it taught | Whoever jumps to the end is done with it, and 10 % of 5 h would be 30 min. A mark that is a row can be found again to take it back. The new videos leave out watched ones, related videos and the start page everything that was opened, but only with the next load, so nothing moves under the finger. The search shows all of them, for somebody may look for one |
| Skipped time | 1 number per year, counted from the first skip on and deleted with the history. The app does not show it | The recap (#59) needs it, and the history does not know what was skipped. An imported year only counts where the device has none, for 2 sums of the same year could hold the same skips |
| Recommendations | Ranked on the device from the related videos of what was watched, the RSS feeds of the channels watched most and a search for each word somebody said they like. All subscriptions never watched together count as much as 1 watched video, so an import fills the page without taking it over. Each suggestion has an estimate and an uncertainty, and the order is drawn at random within it | Without an account YouTube's own start page is empty and its trending page is gone. The chance brings in weaker suggestions on purpose, otherwise the feed would only ever show what it already knows |
| What they learn | A preference per channel, apart from the history: how much of its videos ran and how much did not, likes and dislikes, all worth half after 60 days. The words somebody said they like count like 1 watched video each, so the more is watched, the less they matter. The app does not show it, but it can be deleted. Which video the start page reminded of stands in the history | Whoever removes a video from the history wants it gone, but has still watched it. So the video really goes and the preference stays |
| What somebody likes | Asked once, at the very first start: when there was no storage yet. Skipping it is not stored, the empty start page leads back to it | An update always finds a storage, so nobody who knows the app is asked, and no setting has to remember it |
| YouTube playlists in the library | Only the link is kept, with name, picture and count for the tile | A copy would grow old. Opening one loads its current state, so it needs a connection |
| Likes, dislikes and votes on posts | Only on the device, in a table by post | As with videos, YouTube never learns of them, so the numbers of others do not change |
| Search | The same client, without a visitor ID | It is answered without one, so a search never waits for a second request |
| Network | `HttpEngine`, the Cronet built into Android | HTTP/3 and connection reuse without shipping Cronet; phones without it use `HttpURLConnection` |
| Images | Coil, decoding at background priority, pictures narrower than 200 px without a GPU buffer | The A71 has 2 fast cores. A list row with a channel picture has twice as many images, and decoding them there made the threads that draw wait |
| New videos | The RSS feed of each channel, stored on the device, at most every 15 min unless the user pulls | About 20 KB instead of 430 KB for the channel page, with exact dates and the views, but only the last 15 uploads. The channel page is only asked for while a length is missing, and then also tells how many watch a live video. It leaves out planned streams, so a video it does not know and nobody has seen is asked for by itself. YouTube renews a feed only every 15 min. The list shows the latest 1,000, so it stays quick with thousands of channels |
| Notifications (#50) | A job of Android's own scheduler loads the RSS feeds of the channels with a bell, 4 at a time, and stores what it finds with the new videos. It only exists while a channel has a bell and "New videos" is on. Each bell keeps the time up to which its videos were told | No server and no Google services, so one can come as late as the interval, and later while the phone saves power. The time per channel tells nothing twice and nothing from before the bell, also after a pause. A failed feed moves no time, so the next run makes up for it. A planned video is told by the first run that finds it has started, but not if the app itself loaded the channel in between or the feed dropped it; a reminder is the sure way. The feeds never hold videos for members |
| Reminders (#194) | 1 exact alarm for the next one (`USE_EXACT_ALARM`). When it goes off, YouTube is asked whether the video has begun: a moved one waits for its new start, a late one is asked for again after 1 min to 1 h for up to a day, one that is gone is dropped. Without an answer it is told as planned: the bot check (see Traps) only hits videos that have begun. While a video has a reminder, its bell stays silent | An inexact alarm may come long after the start. Android grants this permission by itself; `SCHEDULE_EXACT_ALARM` is off from Android 14 on until somebody finds it in the system settings. Only Google Play restricts it, and the app is not there. Android forgets alarms with a restart, an update and a forced stop; the first 2 plan them anew at once, the last only when the app opens |
| Their durations, channel pictures | 1 browse request per channel with new videos or without a picture, as the web client with a field mask | The feed has neither, and the mask makes the answer 700 bytes instead of 44 KB. Shorts are missing from it |
| Page of a channel | 1 browse request as the web client with a field mask, 1 more for each other order, for Shorts, posts, each kind of list, an opened list, and each next page | The feed ends after 15 uploads. The first answer tells what the channel has; the rest loads on the first look at it. The info is 1 more request, made only when it is opened. A search is YouTube's own within the channel, 1 request per page, and leaves out the Shorts it mixes in. It has none for Shorts and lists, so the app goes through their titles and loads on while they are searched. The mask makes it about 15 times smaller. Videos for members only are left out, they would not play here. The rows take the smallest image that is sharp, about 22 KB instead of 95 KB |
| Unsubscribing | The row is only marked, and removed once the overview opens at least 1 min later | Subscribing again brings back the videos and the date without a request. The bell comes back only within that minute |
| Settings | 1 table with a row per setting | A new setting needs no migration, and backup (#53) takes them along like everything else. Sync (#9) leaves out those that depend on the device, such as quality |
| Feed of the start page | The last one is stored in full and read together with the settings before the first frame. A renewed one is stored as soon as it is loaded, but takes its place on the screen only while the page stands at its start and nobody touches it | The page is there without a request, and nothing moves under the finger. A video it reminds of never comes a second time, so a loaded feed must not get lost |
| Settings at the start | Read while the activity starts, and the first frame waits for them. Android itself keeps the light or dark mode (`setApplicationNightMode`) | The first window has its colour before the app runs, so nothing flashes. A restored backup has to set the mode again |
| Backup | 1 file, a copy of the whole storage (`VACUUM INTO`), opened through the same migrations as the app. One from a newer version is refused | A new table is in the backup without any code. It names the downloads, but holds no files because of their size, and an import leaves them out. It holds no visitor ID |
| Backup by itself (#201) | A job of Android's own scheduler, once a day or week while nobody uses the phone. The folder and the files written there stand apart from the settings; of these files the 5 newest stay | At the start of the app it would miss what was done since, and cost time there. The folder belongs to 1 device. By its name a file could be one saved by hand or by another phone, so only noted ones are deleted. Their name has an "auto", because what is noted is a path that a file saved by hand could take over. A new folder or a new installation starts the notes over |
| Last searches | 100 on YouTube, only on the phone, stored as a whole list. "Pause history" stops new ones too, but the old ones are still offered. They come with "Suggestions while typing" off as well. Searches inside channels, lists and settings are not remembered | They ask nobody, so that switch does not concern them |
| Importing | Every source is read into a `Stock`, and only what this device lacks is added. An own backup also replaces the settings. The queue, the reminders, the feed and the last searches are in the file but are not taken over | Importing twice changes nothing, "Undo" removes just what was added, and a new source only needs what reads its file. The queue and the reminders belong to the moment, and the feed is made anew |
| Google Takeout | Zips are read as a stream, never unpacked. Files, columns, dates and the words around a title are known by their content, for they are in the language of the account. "Watch later" is known by its name in English and German only | An export can hold GBs of own videos. Nothing in it says which list "Watch later" is, so in other languages it becomes an own list |
| NewPipe | Tubular and BravePipe write the same zip with a database, so 1 reader serves all 3, and FreeTube and Invidious write the same JSON of subscriptions. The rows are read by the names of their columns. The other services, the feed and the settings are left out | Old versions lack some columns. The position is the only sign of how far a video was watched, so the rule of this app decides what counts as watched |
| Videos known by ID only | 1 player request each as the web client with a field mask, once their row is on the screen, then kept. A list tells no length until all are known | The mask makes the answer 0.4 KB instead of 11, and a list may hold thousands. Searching and sorting by title only know the loaded ones |
| What is a Short | An upright or square video of at most 3 min | The player answer that brings the streams has no mark for it. The Shorts tab, the RSS feed and the answer for videos known by ID only name theirs, for others the app knows it once the answer is there, before the first picture |
| Hidden Shorts | Filtered where a list is shown, by 1 rule. What was loaded, the stored feed and the rows of the queue keep them | They are back at once when the setting changes, and paging counts what YouTube sent |
| Country | That of the phone's region setting, never its location, or a chosen one, for search and suggestions. The answers stay English | The app reads their texts. Outside the 111 countries YouTube offers it finds nothing, without an error, so the app asks for the US there |
| Links | Links to videos, channels, playlists and posts of YouTube open here, those of Piped only when they are shared to the app. A page opens once YouTube has told that it exists, over everything that was open, and going back leads there. A player that is open becomes the bar, a Short closes | Piped has too many addresses to name them all to Android. Whether a link leads anywhere is only known to YouTube, and nothing on the screen should give way for a link that does not |
| Shorts after a swipe | Those of the list it was opened from, or of the channel after a link, then the end | YouTube's own feed works without an account, but brought any popular video after 3 to 4 Shorts (December 2026). Nobody asked for an endless one |
| Sync (#9) | The devices merge, the server only stores. As much as possible is kept; a deletion counts unless another device has changed the same thing meanwhile, and where only 1 can be right, the later change does | Each person can choose to encrypt, and then the server cannot read what it would have to merge |
| Connecting to the server | Name and password, or "Allow" on a device that is connected already. With encryption the key comes from the password, and an emergency key of simple words is shown once | Nobody needs a second device, a camera or a long code |
| Updates | The app asks the releases of this repo on GitHub at most once a day, only on unmetered Wi-Fi and some seconds after the start, and loads the APK at once. It shows up only after its sum matches `SHA256SUMS.txt`. The list of releases is asked for, because `/releases/latest` leaves out prereleases such as `v0.*` | GitHub learns nothing about the user, nothing slows down the start, and "Install" never has to wait for a download. A failed try waits for the next day |
| Installing | A `PackageInstaller` session that asks for no confirmation | Android asks for the permission by itself, and later updates need 1 tap. It ends the app, so it never happens without that tap |
| What is new | `whats_new.json`, written by hand for each version. It is part of the app and also a file of its release, and `release.yml` stops if it is about another version | The old app shows it before installing and the new one afterwards without a request. An icon the old app does not know becomes a check |
| Crash report | The last crash and up to 12 steps before it, as 1 text file on the device that is shown and shared as it is. Steps are fixed words. A message is kept only for kinds of errors with fixed texts, up to the first word that could be a value. Nothing is ever sent by itself | Reports end up in public issues, so no title, channel, search, link or ID may get in |
| Crash in the first 10 s | The next start shows only the report, in an activity of its own, and loads the app once it is closed. Whether there is one is looked up on the main thread, as long as the app start on the phone gets no slower | The notice would come too late if the app crashed again, and the answer decides whether anything else may load |
| Places in a crash report | As R8 left them. `mapping.txt.gz` lies beside each release, and `retrace mapping.txt report.txt` from the Android SDK turns them into files and lines | R8 drops the real lines even without renaming. Without renaming the APK was 13% larger, and a table of the lines inside it would add about 5% (December 2026) |
| Builds of our own | Never ask for updates; they keep `versionCode` 1 | They have another key, so Android would refuse the release, and a download would disturb measurements |
| Storage | Room | |

## Own code or dependency

Copying a library does not make it faster: R8 optimises dependencies together with our code.
It gets faster only when we change it, and then we also maintain it.

**We own** what makes this app different: the YouTube client and all UI components.
Copied files keep their copyright notice and name the upstream commit.
A new dependency or copied file gets its entry in `Licences.kt`, which the settings show.

The QR code is ours too: it only ever holds a link to YouTube, so 1 fixed size is enough, and a library would bring all of them.

**We depend on** Compose, Media3, Coil and Room.

This is not final: any dependency can move into the repo at any time, as soon as all three are true:

1. A trace on a real phone shows it is the bottleneck.
2. Its extension points cannot fix it.
3. The changed copy is measurably faster.

Offer the fix upstream as well, so the copy can go again.

## Rejected

| Idea | Reason |
|---|---|
| React Native, Expo | Our prototype worked, but we want the best app per device, not one good enough for all |
| Rust, Tauri | Long builds, and a web view instead of native UI |
| Kotlin on iOS | iOS gets its own Swift app later; we share design and recorded test data |
| Forking Flow | About 570,000 lines of Kotlin; we take the streaming parts and keep the rest small |
| Material 3 look | We do not want to look like a Google app |
| Liquid Glass | Only wanted on iOS; on Android it costs GPU time for nothing |
| Own renderer in C++ and Vulkan | A frame that is on time does not look smoother when it is faster, and we would rebuild text, input and accessibility |

## References

- [Flow](https://github.com/Flow-Tube/Flow): SABR, tokens, signatures and benchmarks in Kotlin
- [NewPipeExtractor](https://github.com/TeamNewPipe/NewPipeExtractor): search, channels, comments
- [googlevideo](https://github.com/LuanRT/googlevideo), [BgUtils](https://github.com/LuanRT/BgUtils): SABR and BotGuard, easy to read
- [SmartTube](https://github.com/yuliskov/SmartTube): second opinion when YouTube changes something
- [androidx/media](https://github.com/androidx/media), [nowinandroid](https://github.com/android/nowinandroid): player samples, benchmark setup

## Traps

- YouTube changes its blocks often. Streaming code needs to be easy to replace.
- When YouTube closes the direct streams, HLS takes over: all 26 refused visitor IDs checked were served. When it closes HLS or the visionOS client too, the way out is SABR with BotGuard tokens and signatures, as Flow does it (#13). SABR alone does not help: refused IDs got about 60 s without a token, and with one made in a desktop browser too (December 2026).
- Stream URLs are bound to the IP address that asked for them. Player and API requests have to leave through the same network.
- YouTube can answer 403 in the middle of a video. About 1 in 4 new visitor IDs (12 of 44 in December 2026) gets only the beginning of every stream, for new URLs too and also later. So only another visitor ID helps, and that one can be refused as well. IDs kept their result for the 3 h measured; days and a change of network are unknown. The refused ones carried `52227522` in `fexp` of the stream URLs, but the app does not rely on it, because the number can change any day.
- YouTube can answer a request for a video with "Sign in to confirm you’re not a bot" (7 of 18 cold starts on the emulator, 0 of 18 on a Galaxy A71, December 2026). It does not stick to the visitor ID. The app shows the error and does not ask again by itself: that would hide the cause, which is not known. It still gives up the visitor ID, otherwise a kept one that does get stuck would lock the app for good.
- A live stream that ended can lack normal streams for at least 44 min (January 2027). Until they come, it plays over HLS from what is left, for a long one not from its beginning, so the history keeps no place in it.
- YouTube marks the end of a live stream in its playlist only minutes later; until then it just stops growing. Media3 reports that as an error after 3.5 parts. The app loads the stream once more, for the channel may only have paused, and after the 2nd time takes it as ended. Until then the picture stands still, about 20 s with parts of 5 s.
- The timeouts of a connection only watch single steps, so a trickling answer or a hanging name lookup would never end. The whole request therefore ends after 30 s from outside.
- The assigned stream server is sometimes unreachable, and waiting for the dead one costs 3 s per start. So the player's first requests go to all servers of a video at once, the first usable answer counts and the others are cancelled. A refusal never wins, but is reported once no server is left. The connections are opened as soon as the servers are known, because the player asks only about 60 to 100 ms later.
- Android raises the CPU clock while an activity launches, but not for a tap inside the app. The same code takes about twice as long from the search results as from a link, so measure both.
- YouTube repeats videos across result pages. A lazy list crashes on 2 equal keys, so repeated ones are dropped.
- After a pause Android runs the app on its slow cores, where a frame takes 3 to 4 times as long. A finger on the screen raises the clocks; swipes from UiAutomator do not, so the benchmark scrolls with a touchscreen of its own (`Finger`).
- A video played before starts from the cache, about 80 ms sooner. The benchmark opens the same video every time, so it empties the cache of the measured app before each start, Flow's too. It taps with `Finger` as well, because a click from UiAutomator alone takes about 50 ms to arrive.
- An updated app runs uncompiled until the phone compiles it at night, and misses many more frames. Before measuring, run `adb shell cmd package compile -f -m speed-profile <app>`, for Flow too.
- With `StartupMode.COLD` Macrobenchmark drops the shader cache before every start, like the first start after an install, about 100 ms slower on the A71. The target is for daily starts, so `Comparison` keeps the cache. An install empties it: open the app once for a few seconds before measuring.
- 1 late frame puts the rest of its fling 1 frame behind, so count missed frames ("App Deadline Missed" in the trace) instead of reading P99. The app cannot avoid these, seen on the A71: the first use of a shader after an install (once, 20 to 40 ms), except where a hidden frame can use it earlier as `Mini.rehearse` does, Android giving the fast cores to another process or running late with its own compositor, and the garbage collector freeing many pictures at once.
- The A71 raises its GPU clock only 2 to 3 frames after a movement starts. At the lowest step (180 of 700 MHz) a frame takes more than twice as long, so the first frame of a movement has no room for what something else covers, nor for buffers as large as the window. A `graphicsLayer` with an alpha between 0 and 1 makes one unless it uses `CompositingStrategy.ModulateAlpha`.
- The emulator cannot judge smoothness: even the system settings app misses every frame there.
- Debug builds are much slower than release builds. Never compare them.
- Blur costs GPU time on every frame. Keep it to small areas.
- On Android 13, Macrobenchmark uninstalls the measured app unless it runs with `CompilationMode.Ignore()`, and Gradle's `connected…AndroidTest` tasks can uninstall it too. To keep the data on a phone, use `adb install -r` and `adb shell am instrument -e class`. `StartupProfile` belongs on an emulator.
- The Galaxy A71 can restart with a kernel panic while a benchmark runs (#29). The fault is in Samsung's kernel and also hit a run that measured Flow. About 30 starts without Macrobenchmark went without it, which is not enough to call that a way around. Run one test at a time, and after a restart check WiFi and mobile data and run that test again.
