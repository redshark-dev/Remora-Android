# Architecture

## Goal

Every frame arrives on time at the display's highest refresh rate, and a tapped video starts at once.
Flow is the baseline: we compare release builds on the same phone.

## Modules

- `youtube`: talks to YouTube. Plain Kotlin without Android, so its tests need no emulator.
- `app`: UI, playback and everything else that needs Android.
- `benchmark`: startup, scrolling and mini player, measured on a real phone.

A new module needs a reason such as build time or a platform boundary.

## Decisions

| Area | Choice | Reason |
|---|---|---|
| UI | Compose | Gestures and animations run without a bridge to another runtime |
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

**We own** what makes this app different: the YouTube client, SABR, tokens, signatures, the player UI and visual effects.
Copied files keep their copyright notice and name the upstream commit.

**We depend on** Compose, Media3, Cronet, Coil and Room.

A dependency moves into the repo when all three are true:

1. A trace on a real phone shows it is the bottleneck.
2. Its extension points cannot fix it.
3. The changed copy is measurably faster.

Offer the fix upstream as well, so the copy can go again.

## Traps

- The emulator cannot judge smoothness: even the system settings app misses every frame there.
- Debug builds are much slower than release builds. Never compare them.
- Blur and glass cost GPU time on every frame. Keep them to small areas.
