<img src="docs/logo.svg" width="96" alt="">

# Youtopia

[По-русски](README.ru.md)

An unofficial YouTube client for Android phones, built on the core of
[SmartTube](https://github.com/yuliskov/SmartTube). It's a separate app, not made or supported by SmartTube's author, and
it isn't affiliated with YouTube or Google.

Runs on Android 7 and newer (arm64). **[Download the APK](https://github.com/9paradox00/Youtopia-releases/releases/latest)**

Older versions of Android do without a few things: the glass is there from Android 13 on (plain panels before it), the
wallpaper's colours and opening YouTube links from Android 12, the window over other apps from Android 8.

https://github.com/user-attachments/assets/f3b32e87-5600-4722-b679-6a5f3bfda950

<p>
<img src="docs/screens/home.jpg" width="24%" alt="Home">
<img src="docs/screens/video.jpg" width="24%" alt="A video with its description, comments and similar videos">
<img src="docs/screens/shorts.jpg" width="24%" alt="Shorts">
<img src="docs/screens/languages.jpg" width="24%" alt="Choosing the language, with a video in the mini player">
</p>
<img src="docs/screens/fullscreen.jpg" width="97%" alt="Full screen">

<sub>The videos in the pictures belong to their authors.</sub>

- No ads, and marked parts of videos are skipped with SponsorBlock
- Signing in to an account: subscriptions, likes, comments, playlists, history. Most things work without one too
- Playing in a small window over other apps, or only the sound in the background
- Shorts, live streams with their chat, subtitles, dubs, chapters, comments
- Videos and sound downloaded for watching offline
- A sleep timer, speed, quality up to 4K and HDR where the video and the phone have them
- 14 languages, and the app updates itself

Found a mistake or miss something? [Open an issue](https://github.com/9paradox00/Youtopia/issues), and please don't ask
SmartTube's support about this app.

## Languages

English, Russian, Spanish, Portuguese, French, German, Ukrainian, Turkish, Indonesian, Vietnamese, Japanese, Korean, Hindi
and Arabic. The app takes the phone's language, or English if that one isn't in the list. Another one can be chosen in
“Account and settings” → “Appearance” → “Language”, and YouTube answers in it as well.

To add a language, translate `app/src/main/res/values/strings.xml` into `values-<code>` and add the code to
`app/src/main/res/xml/locales_config.xml`. Corrections by native speakers are very welcome.

## Gestures

They are as in the YouTube app. The app itself describes them in “Account and settings” → “Gestures”.

- two taps on the left or right: 5 seconds back or 10 forward, and each further tap adds as much again;
- two taps with two fingers: the previous or next chapter;
- a long press: speed 2× for as long as the finger is down;
- a swipe up: full screen, and in full screen, similar videos;
- a swipe down: out of full screen, and on the video's screen, into the mini player;
- two fingers in full screen: zoom in, or fill the screen with the picture;
- the seek bar: the frame is shown above the finger, and moving the finger up opens a row of frames under the bar. The row
  can be scrolled; a tap above it plays from the chosen place, the cross or Back returns to where you were.

In full screen the video's title and author are at the top left, and the like button is at the bottom left, above the seek
bar.

The mini player: a tap opens it, two taps or two fingers change its size. It can be put anywhere, hidden behind the left or
right edge, and closed with a swipe down.

In the window over other apps, a tap shows a bar with how much has been watched, along with the pause button (Android 14 and
newer).

Outside the app a video goes on playing by default: in the small window or as sound only, with buttons in the notification
shade and on the lock screen. “Pause when leaving” (in the player's settings and in “Account and settings”) stops it when you
leave the app, though the small window goes on playing. “Pause when the screen goes off”, in the same places and off at first too,
stops it when the screen goes dark.

While the video can be seen, even in the small window, there's nothing in the shade: the player appears there and on the lock
screen only when the app isn't on the screen. The video can be liked from there too if you're signed in.

When the network is lost, the video plays what has been loaded, then waits and goes on by itself as soon as the network is
back. Feeds and descriptions that failed to open without a network load by themselves in the same way.

On some phones, such as vivo, showing things on the lock screen is off for every app at first. “Player on the lock screen” in
“Account and settings” opens the system screen where it's turned on. If the app isn't allowed notifications, that row says so.

The video turns with the phone: sideways it opens in full screen, upright it goes back. If auto-rotate is off in the system,
the screen doesn't turn by itself: Android offers it with its own button. Only a video that's sideways already still turns
over to the other side with the phone, so it's never upside down.

## Shorts

Shorts have a tab of their own, which opens a random one at once, in full screen: those from subscriptions are mixed with
general ones, the same for everybody (the core asks for them without the account). Back returns to the tab that was open
before. With “Open a Short at once” turned off in the settings, the tab shows a grid of covers to choose from, those from
subscriptions first.

On a phone Shorts are always upright, however it is held.

A Short repeats until it's closed or swiped away. One opened from any other place, like the home screen, is followed by the
others beside it, and then by the same mix.

- A swipe up or down plays the next or previous one, a swipe left opens the author's channel. Back returns to the video.
- A tap pauses, two taps like, and each further tap adds a heart.
- Holding near the edge plays at double speed, holding in the middle opens a menu: speed, “Scroll by itself”, “Only the
  picture”, saving, downloading.
- Comments open below the video, which gets smaller and goes on playing.

The next ones are prepared ahead (`ShortsAhead`): the beginnings of three are loaded, and the streams of the one after them
are found. This starts once enough of the open one has been loaded. That one is loaded piece by piece, and what has been shown is
kept in a cache (up to 100 MB), so repeating and going back don't use data.

## Opening videos

What a video is played from is asked for the quick way first (`QuickStreams`): on behalf of a client of YouTube's that needs
no proof and has no puzzles to solve, many at a time if need be. What it doesn't give, like live streams, videos for kids or
for adults, comes from the core, which knows the account but takes longer. Should YouTube close the quick way, the core is
left for everything. Surround sound is only given to the core as well. Where the device can play it, as spatial sound or
Dolby (`SurroundSound`), each video is asked at the same time whether it has any, and those that do come from the core.

The videos in sight are looked up as soon as the list has come to rest (`LookUpVisible`), so that the one that's opened can
be loaded at once. That's some 10 KB each; nothing of the videos themselves is loaded. YouTube only gives a guest so many an
hour, so it stops well before that, and with Android's Data Saver on it isn't done on mobile data.

The beginning of the home feed is kept on the device (`KeptHome`), so there's something to watch right after the start, and
without a network. What's in sight never changes by itself: the new videos come below it. If the last start was less than
three hours ago and there are no favourite channels yet, all the kept videos that haven't been in sight yet stay as well. Pulling the feed down replaces everything. If
YouTube has nothing to give, videos from further down that haven't been in sight come to the top instead.

While the player is getting ready, the app already connects to the server the video is on, and asks for its beginning along
with the table of contents. At first only some twenty seconds are loaded, and full portions once the video is really being
watched: leaving it early costs little. What has been loaded is kept in a cache (up to 400 MB, less on a phone with little
free space), so going back to a video doesn't load it again.

## On a TV

The button with a TV in the corner of the player sends the video to a TV, from the same moment. The video on the phone is
paused, and a remote control opens in its place. From then on the TV plays on its own: put the phone away or close the app.

- **SmartTube** (32.70 and newer) takes the video at once, without a code. On the TV, turn on Settings → Remote control → Show in YouTube cast
  list (DIAL) once. The phone and the TV have to be on the same Wi-Fi.
- **YouTube on a TV** works too, but shows its ads. The remote control skips them as soon as YouTube lets it. If the TV isn't
  found by itself, it can be linked by a code.

The app only asks for the permission to see devices at home (Android 17) when the button is tapped for the first time.

The Remote tab is there once a video has been sent to a TV, and looks for that TV when it's opened. It shows what's playing, and
has a touchpad, seeking, the volume and subtitles. While it's open, the phone's volume keys change the volume of the TV. "Go on
here" takes the video back to the phone at the same second, and pauses the TV. The phone is only connected while the remote is
open.

A tap on the video at the top of the remote opens it on the phone, while the TV goes on playing. The phone does as the TV does:
pauses, seeks and goes to the next video. The sound on the phone is off at first, and a button in the corner of the player turns
it on. To end it, close the video or open another one.

A tap on the TV's name opens a list, where another TV can be chosen. The pencil there renames a TV or removes it, and the Remote
tab goes with the last one.

If another app is open on the TV, the remote leaves it there: the last video stays paused, and “Open” brings SmartTube back. Only
the full remote knows which app is open. Without it, the phone goes on with its last connection to SmartTube for a minute or so
after the remote was left. Later than that it doesn't know what's on, and there's a refresh button in place of Play. It finds that
out without pausing anything, but brings SmartTube to the front if something else is open, which is why the phone doesn't do it by
itself. If SmartTube is closed, the remote says so once you tap.

The full remote is linked once by a code the TV shows, and replaces the TV's own: it turns the TV on and off, moves through
menus, opens apps, types, and turns the TV off by a timer. It takes Android TV or Google TV; Fire TV hasn't got it. The timer
also works with the app closed, but the phone has to be at home then.

The microphone of the full remote passes your voice to the TV's assistant. When SmartTube is open on the TV, the phone's own
speech service (which may send the sound to its servers) turns it into text, and SmartTube gets the text. It's the same in
other apps if the assistant doesn't answer, but their search has to be open. A text that has nowhere to go stays on the phone,
and can be sent again. The app only listens while the microphone's sheet is open.

## Touch feedback

Presses and gestures answer with a short vibration that tells what has happened:

- a light tick: an ordinary button, a tab, a choice from a list, seeking with two taps;
- a firm click: the player's main buttons, as well as liking, subscribing and starting a download;
- barely felt: switches, a little stronger for on than for off;
- heavy: holding (a video's menu, speed 2×);
- double: something didn't work, for example an account is needed;
- a tick during a gesture: it has been pulled far enough, or the finger is at the start of a chapter, the edge of the video
  or the next frame.

Scrolling doesn't vibrate. How strong it is and how it feels is up to the phone, so it's the same as in other apps. It can be
turned off in “Account and settings” → “Appearance” or in the phone's settings. On phones whose motor can only buzz, only
holding and failure are left. The rules follow the recommendations of
[Android](https://developer.android.com/develop/ui/views/haptics/haptics-principles) and
[Apple](https://developer.apple.com/design/human-interface-guidelines/playing-haptics).

## Subtitles

The button at the top right of the player turns subtitles on, and their language is chosen in the playback settings. There are
the author's, automatic ones and translations. The app first looks for subtitles in the phone's language, and if there are
none, shows those in the video's language; the chosen language is remembered. A video's subtitles are downloaded with it.
YouTube doesn't always give a translation: then the app shows subtitles in the video's language and doesn't ask for a
translation again for half an hour.

## Audio tracks

If a video is dubbed, “Audio track” appears in the playback settings. The original plays by default. The chosen language is
remembered: other videos that have it will play in it, the rest in the original. A video is downloaded with the same track.

## Live chat

Below a live stream there's a card with the last messages, and a tap opens the whole chat. In full screen it stands beside
the video: the button with a cloud at the top of the player. The chat is only for reading: the core can't send messages or
show channels' own emoji.

## Comments

The comments open with a tap on their card below the player, or with their button in Shorts; both tell how many there are. “Add a comment…” above them opens
a field; a sent comment comes first in the list. If YouTube doesn't take it, the app tells why, and the text stays. Writing
needs an account. ⋮ beside one's own comments is for editing and deleting them.

“Reply” below a comment opens the same field, and the sent reply is shown in the comment's thread. A reply to somebody
else's reply begins with their “@name” and stays in the same thread, as on YouTube. One's own replies can be edited and
deleted too.

## The next video

When a video ends, a card with the next one appears on the player: a tap plays it, and the button beside it repeats the one
just watched. In 5 seconds the next one starts by itself. The cross or a tap beside the card stops the countdown; it also
doesn't get in the way of reading comments, and doesn't run while the settings are open. Autoplay can be turned off
altogether in the video's settings (the gear). If the app can't be seen, the next video starts at once. Playlists play one
video after another in any case.

## Skipping parts

Parts of a video marked by the users of [SponsorBlock](https://sponsor.ajay.app) are skipped, and are green on the seek bar.
What to skip is chosen in “Skipping parts”: in the player's settings or in “Account and settings”. At first only sponsors'
ads are on; the rest (self-promotion, requests to subscribe, intros, credits, previews, parts without music, tangents) can be
turned on one by one. A downloaded video keeps all the marks, so the choice applies to it too. “Undo” takes a skip back.

## Sleep timer

The video's settings (the gear) let you choose when it stops by itself: in 10–90 minutes or at the end of the video. The sound
fades over the last 10 seconds, and the message after that offers 15 minutes more. The timer works with the screen off too.

## History

A video longer than six minutes goes on from where you stopped: the app remembers the last 500, separately for each account.
With an account YouTube is told what has been watched too, so its recommendations get better, and what was started on another
device can be finished here. The last watched videos stand in a row in “Subscriptions”, and the arrow opens all of
them. History can be turned off in “Account and settings”, and then it isn't there either.

## Recommendations

The app arranges what YouTube recommends by rules of its own, on the home screen and in the list below the player:

- What has been watched to the end (no more than 10% left) doesn't come again. What you've liked may come back a year after it
  was published. The app learns what was watched earlier and on other devices from the account's history: the first time that
  takes a few minutes in the background. With Data Saver on, the old history isn't loaded.
- The last video of the history stands first on the home screen if more than 10% of it is left.
- Your favourite channels are found by the app itself: you're subscribed to them, and you've watched more than half of at least
  3 of their videos, either among the last 300 of your history or among the last 5 the channel has published. Up to 10 of
  their videos that are less than 15 days old and that you haven't opened are among the first 20 on the home screen, in other
  places after each refresh. The channels take turns, and videos that have been on the screen wait until the others have been,
  too. Videos of your other subscriptions come only when YouTube recommends them.
- If you've watched a part of a series, the next one is among the same 20 for three days, until you open it. The app looks for it
  on the same channel by the title: “#4” after “#3”, “Part 2” after “Part 1”.
- Below the player favourite channels are the first, and the first video of that list is what plays next.
- All the Shorts of the home screen are in one row after the third video. It goes on sideways.
- Videos that have been on the screen but weren't opened go after the new ones for a day when the home screen is refreshed.
- “Not interested” and “Don't recommend this channel” in a video's menu hide the video or the channel for good.

What's hidden is in “Account and settings” → “Blacklist”, and the cross there lets it be recommended again. Search,
subscriptions, channels' pages, history and playlists aren't affected by these rules.

## Without an account

Everything works except subscriptions, likes, playlists and writing comments. YouTube gives no recommendations to guests, so the app puts the
home screen together itself: first videos similar to those watched on this phone, then popular music, games and sports.

## Subscriptions

Above the videos from subscriptions there's a row of channels: first those with new videos (they are circled), then those
opened last. A tap on a channel leaves only its videos in the feed, “All subscriptions” or Back returns the rest, and “Go to
channel” opens its page. Below the channels is a row where you choose between “History” and
“Liked”, and the arrow at its end opens the whole list.

## A channel's page

A channel's videos can be shown in another order: new, popular or old. The magnifying glass at the top searches only among
its videos.

## Playlists

The account's playlists, “Watch later” and “Liked” open from “Account and settings”. Videos from a playlist play one after another,
with the screen off as well, and below the player you can see which one is on and which is next. Playback stops after the last
one.

A video is added to a playlist from the menu on a long press or with “Save” below the player. A new playlist is made there
too.

## The home grid

“Account and settings” has the size of the cards on the home screen: large, 2 or 3 in a row. Wide screens fit more.

## A video's menu

A long press on a video in any list opens a menu: “Watch later”, “Save to a playlist”, “Download”, “Go to channel”, “Share”,
and in your own playlist “Remove from this playlist” as well.

Recommended videos also have “Not interested” and “Don't recommend this channel”: the video or the whole channel disappears
at once, and YouTube starts recommending fewer like it. For a few seconds it can be undone. Later it can be taken off the
“Blacklist” in the app, but YouTube itself doesn't let it be undone any more.

## Links to YouTube

Links from messengers and the browser can open in the app: videos (from the time in the link too), Shorts, playlists and
channels. Android only gives other sites' links to an app with the user's permission, so it has to be turned on once:
“Account and settings” → “Open links to YouTube”, which describes the steps. Without that, “Share” works: choose Youtopia in
the list of apps.

## Search

An empty search field shows recent searches, separate for each account. They are kept on the phone: a cross removes one,
“Clear” removes all. This doesn't affect the search history in YouTube itself.

## Downloads

“Download” below a video or in its menu offers the video (MP4) in a chosen quality or only the sound (M4A). What has been
downloaded is in “Downloads”, video and audio apart, and plays in the same player without the internet, together with the
description and SponsorBlock's parts. An interrupted download goes on from the same place. Streams that are live can't be
downloaded. The app asks before deleting a download.

The files are kept inside the app: other programs can't see them, and they are deleted together with it. “Save as a file” in a
download's menu makes an ordinary file in the phone's `Movies/Youtopia` or `Music/Youtopia` folder. The picture and sound
aren't converted, so no quality is lost. YouTube has no MP3, and converting to it would only make the sound worse.

## Building

You need JDK 17 or newer and the Android SDK with platforms 37 and 37.1.

```bash
git clone --recurse-submodules https://github.com/9paradox00/Youtopia.git
```

```bash
./gradlew assembleDebug
```

The APK: `app/build/outputs/apk/debug/app-debug.apk`.

A debug build scrolls much more slowly: Android doesn't compile it ahead of time. For everyday use there's an optimized one,
see “An APK for the phone” below. The core relies on reflection, so check that one too after updating it: what R8 has to keep
is written in `app/src/main/keepRules/core.keep`.

Checks against the real YouTube: feed, search, sign-in (skipped by default):

```bash
./gradlew :app:testDebugUnitTest -PliveTests
```

### An APK for the phone

```bash
tools/release/release.sh Youtopia.apk
```

The script builds an optimized APK for arm64 and signs it, and puts `Youtopia.dm` beside it: a profile by which Android
compiles what the app does most often while installing it. It also needs Python 3 and `llvm-strip`. The key isn't in the
repository but in a `Youtopia-key` folder beside the project (another one can be given in the `YOUTOPIA_KEY` variable):
`release.p12` and its password in `password.txt`. An update can't be released without the key the app was first signed with:
Android only installs it over an app with the same one.

### Releasing a new version

```bash
tools/release/publish.sh 0.3.0 notes-ru.txt notes-en.txt
```

The script adds patches to a release: the difference from the last six versions (`tools/release/MakePatch.java`). The app
downloads one instead of the whole APK, usually 1–2 MB instead of 20, and puts the new version together from the installed one.
It checks the result against a checksum, and downloads the whole APK if the patch doesn't fit.

`notes-ru.txt` and `notes-en.txt` briefly tell what's new: the app shows the first in Russian and the second in any other
language. The script runs the tests and Lint first, and releases nothing if something is wrong. Then it raises the version,
builds the APK, commits, and puts the APK with its profile and `version.json` in the public
[Youtopia-releases](https://github.com/9paradox00/Youtopia-releases) repository. It needs `gh`, signed in.

The app checks for a new version itself: when opened, but at most once in six hours, and on a tap on the version in “Account
and settings”. It's downloaded and installed only with the “Update” button; the sign-in, downloads and settings stay. The
first time, Android asks to let the app install. A debug build doesn't check by itself: it's signed with another key, and a
release can't be installed over it. The app can be left meanwhile: the download goes on with a notification, and another one
tells if Android wants to ask about installing.

### Profiles

For the app to be fast from its first start, the APK has profiles: what Android compiles ahead of time (`baseline-prof.txt`)
and in what order the code lies in the APK, so that a start reads it in one go (`startup-prof.txt`). They are recorded in
`app/src/release/generated/baselineProfiles/`: the `baselineprofile` module goes through the main paths on a device or an
emulator (start, feed, video, Shorts, search, account) and records what code has run. Without Google Play a profile reaches
Android in two ways: with an update (a `.dm` file, as Google Play does it) or at the first start through `profileinstaller`,
and then it's compiled when the phone is idle and charging.

They are worth recording again after big changes or an update of the core (about 40 minutes on an emulator):

```bash
./gradlew :app:generateBaselineProfile
```

To compare starting without a profile and with one:

```bash
./gradlew :baselineprofile:connectedBenchmarkReleaseAndroidTest
```

## Updating the core

The code that works with YouTube is in the `MediaServiceCore` and `SharedModules` submodules. We don't change them, and update
them together when YouTube changes something:

```bash
git submodule update --remote
```

The core's own build files are written for old tools, so its modules are built with ours from `core-build/`, while the sources
are taken from the submodules unchanged. The versions of the core's libraries are read from its `constants.gradle` and are
updated with it. If an update changes the core's list of modules or dependencies, the build stops and names the changed files:
what to do next is described in [core-build/README.md](core-build/README.md).

## Thanks and licenses

Youtopia's code is under the [GNU GPL version 3](LICENSE), © 2026 paradox. You may use it, change it and pass it on, but
changed versions have to be open source under the same license. There is no warranty.

There is a permission on top of the license to combine Youtopia's code with J2V8, a library in the core, and to distribute the
result. Without it J2V8's own license, EPL 1.0, would stand in the way:

> Additional permission under GNU GPL version 3 section 7
>
> If you modify this Program, or any covered work, by linking or combining it with J2V8 (or a modified version of that
> library), containing parts covered by the terms of the Eclipse Public License 1.0, the licensors of this Program grant
> you additional permission to convey the resulting work. Corresponding Source for a non-source form of such a
> combination shall include the source code for the parts of J2V8 used as well as that of the covered work.

The core and the libraries have licenses of their own:

- [MediaServiceCore](https://github.com/yuliskov/MediaServiceCore) and
  [SharedModules](https://github.com/yuliskov/SharedModules), MIT, © yuliskov: working with YouTube.
- [SmartTube](https://github.com/yuliskov/SmartTube), MIT, © yuliskov: an example of using the core.
- [Haze](https://github.com/chrisbanes/haze), Apache 2.0, © Chris Banes: the glass in the interface.

All the other libraries and the texts of the licenses: [NOTICE](NOTICE). The same file is inside the APK, in `assets`.
