# Architecture

## Goal

Every frame arrives on time at the display's highest refresh rate, and a tapped video starts at once.
Flow is the baseline: we compare release builds on the same phone.

## Name

The app is Remora, after the fish that travels attached to sharks. App stores show "Remora Player", because small apps called Remora exist.
The app ID is `io.github.redshark_dev.remora` and can never change after the first release.
Flow always means the [upstream app](https://github.com/Flow-Tube/Flow).

## Scope

- The first version plays videos only: search, player, mini player, background playback, subscriptions. Music comes after that feels perfect.
- Never a Google account. Subscriptions, history and playlists live on the device.
- Sync comes later, through a server people host themselves. Records therefore get IDs that are unique across devices from the start.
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
| Streams | SABR as a Media3 source | Plain stream URLs returned 403 past the first part in our prototype |
| Tokens | BotGuard in a WebView | It needs a browser environment; prepared before the first tap |
| Signatures | QuickJS | Runs YouTube's player code without a second WebView |
| Network | Cronet | HTTP/3 and connection reuse |
| Images | Coil | |
| Storage | Room | |

## Own code or dependency

Copying a library does not make it faster: R8 optimises dependencies together with our code.
It gets faster only when we change it, and then we also maintain it.

**We own** what makes this app different: the YouTube client, SABR, tokens, signatures and all UI components.
Copied files keep their copyright notice and name the upstream commit.

**We depend on** Compose, Media3, Cronet, Coil and Room.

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

- The emulator cannot judge smoothness: even the system settings app misses every frame there.
- Debug builds are much slower than release builds. Never compare them.
- Blur costs GPU time on every frame. Keep it to small areas.
