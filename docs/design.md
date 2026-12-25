# Design

Our own look: calm, high contrast, no filler, but never cold: soft shapes, fine shadows and things that give way under the finger. The video is the subject and everything else gets out of its way.
It must not look like a Google app. It still behaves like Android: back gesture, system font size, TalkBack.

The team picked these values and layouts from drafts in #8.

## Principles

- **Text:** cut every sentence nobody would miss. Labels are nouns, buttons are verbs.
- **Grouping:** by space and alignment, not by cards, boxes or divider lines.
- **Colour:** black, white and neutral greys. The accent is the text colour itself and marks 1 thing at a time, such as the progress or the text cursor. Red only for errors.
- **Type:** the system font, few sizes with clear steps, 2 weights. Digits of equal width only where numbers run, never in a list of videos: Android measures such text without its cache, and scrolling stutters.
- **Shape:** grey fills without borders, small radii. Only the floating bar and the grey buttons in the player are fully round. Inner radius = outer radius minus padding.
- **Icons:** 1 set in 1 stroke style; only play and pause over the video are filled, with soft corners. Never unicode symbols as icons, and no dot between 2 texts: a gap separates them.
- **Press:** whatever is pressed shrinks a little and springs back. A switch changes at the tap and never waits for storage.
- **Feedback:** at the place it concerns. Only what went wrong is told at the top. Undo instead of "Are you sure?".
- **Motion:** what a finger moves follows it exactly and keeps its speed on release. Everything else is short. Respect the system setting that turns animations off.
- **Way back:** a page that comes in from the right leaves by a swipe to the right from anywhere on it, and follows the finger. It has no button for it, a sheet from below has a cross.
- **Pulling down:** the swipe that brings a list back to its start ends there. Only the next one pulls the sheet down, so scrolling up never closes it by accident.
- **Nothing there:** an empty list or a search without results shows an icon above the text, in the middle of the free space.
- **Touch:** every target is at least 48 dp. The progress line below a video has 36 dp, otherwise it would take the taps meant for the title.

## Colour

The theme follows the system. The player is always dark.

| | Dark | Light |
|---|---|---|
| Background | `#000000` | `#FFFFFF` |
| Fill | `#1C1C1C` | `#F0F0F0` |
| Chosen part of the bar | `#3A3A3A` | `#C8C8C8` |
| Buttons and cards in the player | `#2E2E2E` | |
| Text, icons, accent | `#FFFFFF` | `#0A0A0A` |
| Secondary text | `#A3A3A3` | `#666666` |

No dark box behind white text. Text on the video is white with a soft shadow. The only exception is the duration on list images: white on 60 % black, because it has to be readable on any picture without a second look.

## Type

Size / line height in sp. Weights are 400 and 600.

| | Size | Weight |
|---|---|---|
| Title in the player and the list, heading of the sheet | 18 / 23 | 600 |
| Input, suggestions, buttons, notes on the video | 16 / 22 | 400, buttons and notes 600 |
| Title in the mini player | 14 / 20 | 600 |
| Buttons, channel and numbers in the player, messages | 14 / 18 | 600 |
| Description | 14 / 20 | 400, links 600 |
| Channel and age in the list | 14 / 18 | 400 |
| Times on the video, duration in the list | 13 / 18 | 600 |
| Channel in the mini player | 13 / 18 | 400 |

## Space and shape

- Spacing comes from 4, 8, 12, 16, 24 dp. The screen edge is 16 dp. `DesignTest` checks spacing, radii and that type sizes come from `Theme.kt`.
- Radius: 16 dp the edge of the sheet, 12 dp images in the list and cards, 10 dp fields and buttons, 4 dp the duration. The card with the mini player has 28 dp like the bar, the mini player on it 20 dp and its video 16 dp.
- Icons are 24 dp, 20 dp in fields, suggestions and grey buttons, 32 dp for the retry arrow and 40 dp for play and pause over the video, 20 dp in the mini player.
- Every line is 1.75 dp on the screen with round ends, whatever the size of the icon: icons, chevrons, the loading arc. An icon drawn at another size than its viewport needs its stroke scaled back.

## Screens

What a thumb needs sits at the bottom, so search and mini player never move to the top.

- **Bar:** a pill and a round button next to it, both 56 dp high, float above the list at the bottom, above the keyboard. The list runs on below them and fades out. The pill holds what the screen is about, the button leads to the other screen.
- **Search:** the pill is the field, the button opens the library. Suggestions grow upwards, the best one next to the field, and start where its text does. What was typed is white and bold, the rest grey. A long one is cut at its start, because its end is what tells it apart.
- **List:** rounded 16:9 images with the duration in the lower right corner. Below them the title in 1 line, then the channel on the left and the age on the right. 16 dp between videos. The list runs behind the status bar, where a shade keeps the clock readable.
- **Library:** the same list as the search. The pill holds the shelves New videos, Saved, Liked and Disliked as icons, and the lists lie next to each other: a swipe or a tap on an icon slides to the other one, and the lighter shape in the pill moves with it. A tap on the icon already chosen scrolls its list to the start; every bar that chooses between lists does so. The button is a cross; it or back closes the library.
- **New videos:** the first shelf, newest first, Shorts without a duration. It shows what is stored at once, and newer videos come in on top; whoever has scrolled stays at their video. Pulling down opens a gap with the turning arc and loads. If channels fail, the message at the top names the channel or their number and offers another try for only those. A channel that keeps failing is told once, and again only after pulling down.
- **Channels:** a row above the new videos shows 3 channel pictures and the number of channels, and opens a sheet with all of them by name. It always stays in reach: once the list scrolls, it shrinks into a floating grey bar like the one below, and it grows back at the start. The one turns into the other, it never jumps. The sheet is as high as its rows; from 10 channels on it fills the screen and has a search. The bar of the library stays above it and never changes its colour; its cross closes the sheet first. The check of a channel turns into the plus of the player, without a message: the channel stays in its place, so the plus takes a mistake back and the next one never slides under the finger. A tap on a channel slides its page over the sheet. A channel whose videos did not load says so below its name.
- **Channel page:** 1 sheet for both ways in. From the overview it is a page up to the top of the screen; from the player it is a sheet that reaches up to the video, which plays on, and pulling its head up makes it that page with the same rows, so nothing jumps. Its colours turn with the finger from those of a sheet into those of a page, down to the black background. The page shows the banner of the channel below the status bar, and it folds away before the rows scroll; the sheet has no banner. Neither has a cross: back or pulling it down returns to where it was opened, and it is still there after a video opened from it. Picture, name, subscribers and the button to subscribe stay at the top, below them 1 line of the channel's own text, which folds away after the banner and is back once the rows are at their start. Each list keeps what it folded away: swiping to one that was scrolled folds the banner with the finger. Once rows run behind picture and name, they shrink into a floating grey bar, like the channels above the new videos, on every page of the channel. A tap on picture, name, subscribers or the line, or a swipe to the left there or on the banner, opens the info of the channel: the whole text, a grey card of its links with the logo of the site on the left, and a second card with videos, views, joined date and country, 1 per row. It slides in from the right over the rows and the bar, while the banner, picture, name and button stay as they are. Back or a swipe to the right from anywhere returns to the page. The pill in the bar holds Videos, Shorts, Lists and Posts as icons, and the round button next to it turns it into a search of the shown one, which a cross ends. Videos are searched by YouTube on Enter, Shorts and lists by their titles and posts by their text while typing. If there is only 1 of the 4, the pill is its search field. An empty field or back brings everything back where it was. The heading of the videos is the button for their order: it opens a menu below itself with Latest, Popular, Oldest and Live. What a channel does not have is not shown, and there is no bar and no banner if the channel does not load. It scrolls away with the rows. Each row has the picture on the left, 148 dp wide, and next to it the title in 2 lines and the age. Shorts are a grid of tall pictures.
- **Lists of a channel:** a grid of large pictures, 2 next to each other, with the number of videos on them and the title below. Releases, courses, podcasts and playlists each stand under a heading that cannot be tapped, for all of their lists are there already. Playlists come last, for some channels have hundreds of them. Square covers are never cut. A tap slides in the videos of a list. While a kind loads, grey tiles hold its place and nothing shows below it, so nothing jumps.
- **Posts of a channel:** grey cards without the sender, who stands above them. The text is cut after 4 lines, a tap on it or on "Show more" shows all of it. Several pictures lie next to each other until a tap makes them large. Answers stand in 1 lighter block, separated by lines, with their numbers in small squares; how many answered is below it. The chosen or right one has a white square and a check. A quiz tells what is right only after an answer, and marks a wrong one with a cross. An answer never changes the height of the card: the explanation stands behind "Why?". Tapping the own answer takes it back. Below are the like and dislike button of the player and the age. YouTube tells no number of dislikes for posts, and none per answer without an account. Links to a channel open in the browser, videos play here.
- **Player:** the video sits at the top, below it the title in 1 line and 1 row of grey buttons that are 36 dp high. The channel button has 2 halves: picture and name open the page of the channel, then a plus that turns into a grey check once subscribed. It never changes its size. Next to it like and dislike share a button with their numbers: the icons are never filled. The tapped thumb hops with a tilt and comes back to rest, the other one fades to 40 % and stays so. When subscribing and saving, the 2 strokes of the plus swing into the check with the same hop. The arrow for sharing darts forward and springs back. A number takes only the room it needs, the channel name gets the rest. Then comes saving, the bookmark of the library with the plus inside. The row never scrolls; a long channel name is cut. A tap shows the controls on it: play in the centre, time and fullscreen in the lower corners, progress on the lower edge. They leave after 3 s while it plays. A thin progress line stays, except in fullscreen. The line lies centred on the lower edge of the video, its ends are round and it is 2 dp thin. It is brightest where it was played, brighter where it is loaded, also after seeking back, and has a short gap between chapters if they are at least 12 dp wide on average; with more of them it stays smooth. While the controls show, only the part of the current chapter is thicker, a little more while dragging, and the circle grows with it. Its circle shrinks away while a sheet comes up from below. The sheet ends 5 dp below the video, so the line stays whole.
- **Description:** a tap on the title or the arrow next to it slides a sheet up to the lower edge of the video, which plays on. The full title is its heading, without a word like "Description" above it. Below come likes, dislikes, views and age across the full width, then the text and the channel. The bar of the other screens floats at the bottom: sharing and saving in the pill, the cross next to it. Times at an edge of their line jump there; amid a sentence they are a time of day. A link to an account or video that YouTube knows is a grey, rounded chip amid the text with the logo of the site and the name instead of the address; all other links stay bold addresses. A link to a channel, and the card of the channel at the end, slide its page over the description, which is still there afterwards. It covers at least 60 % of the screen, so also a part of a tall video. The cross, back or pulling it down closes it.
- **Chapters:** the name of the current one stands next to the time and opens the list, with a picture each and the time below the name. It has no heading; the cross floats at the lower right. Upright it is the same sheet as the description. In landscape it comes in from the right with smaller pictures, and the video makes room instead of being covered. A tap jumps and leaves the list open. The name also stands in the preview while seeking.
- **Gestures on the video:** a tap shows or hides the controls at once, also where a second one may follow. On the left or right third that one takes it back and jumps 10 s; holding plays at 2×, swiping up opens fullscreen and swiping down leaves it.
- **Seeking:** while a finger drags, the dimmed video follows live and a small preview with the time sits above the finger. The exact position comes on release. In videos of at least 5 min, pulling the finger up while dragging stretches the line 8 times around it. A hint above the preview says so; while it is stretched, "8× zoom" stands there. Only release ends it, so the place never jumps under the finger.
- **Skip and 2×:** no boxes. 3 chevrons run through over a faint gradient, below them the skipped seconds add up with each further tap. 2× shows the same at the top centre.
- **Loading:** nothing for the first second, then a turning quarter arc, without a track, around the place of the play icon. It never replaces a control.
- **Errors:** every message comes in at the top of the screen, never at the bottom, and leaves after 3 s. The ring around its exclamation mark runs down meanwhile; swiping it up sends it away sooner. There is 1 at a time, a newer one takes its place. What is missing on the screen keeps a circular arrow with "Try again" in its place: over the dimmed video, in the list, in the description. Once the network is back, playback goes on by itself.
- **Fullscreen:** pulling up zooms the video until it touches the upper edge; title and lower edge stay where they are. Only on release does it turn into landscape, as on an iPhone. On the way back the picture follows the finger down, by at most a quarter of the height, and also turns only on release. A swipe from the upper edge belongs to the status bar and moves nothing. Dimming and play icon turn with the picture. Tall videos and large screens grow without turning. Black bars inside a video, as in many trailers, leave the screen, so the picture reaches the edge.
- **Mini player:** it shares 1 card with the bar at the bottom, the same on every screen: the video lies as a lighter shape 56 dp high in the upper half, the bar without its own shapes in the lower. Without a video the bar is a pill and a button again. A page that covers the bar leaves the upper half standing. Video, title, channel and pause are always visible, at the price of a second row. Pause stands at the right edge, where every bar below has an icon, too. Pulling the player down shrinks it into the card and pulling it up brings it back, always under the finger; back and a tap do the same. Pulling the card further down sinks it behind the bar and closes the video; it has no cross, which would stand above the one of the library, so TalkBack offers closing as an action. On a phone held sideways the video grows into fullscreen, without turning upright first. Lists end above the card.
