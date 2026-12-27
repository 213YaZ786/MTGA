<img src="fastlane/metadata/android/en-US/images/icon.png" width="96" alt="">

# MTGA

Read public X (Twitter) posts on Android, with no account, no tracking and no ads.

<img src="fastlane/metadata/android/en-US/images/demo.webp" width="270" alt="MTGA filmed on a phone">

## What it does

- **Follow accounts** without an X account. Your list stays on your phone.
- **Read everything in one place.** Home shows all the accounts you follow, newest first. Pull down to refresh.
- **Sort accounts into folders** and switch Home between them from the folder menu at the top.
- **Hide what you have read** in a feed, from its folder menu, and see your liked and archived posts there.
- **Mute words**, for a day, a week, a month or for good: posts that hold them fold away.
- **Look up any account** from the Accounts tab before deciding to follow it. Paste an x.com link, even one copied from a Google search.
- **Hide an account's reposts or replies**: hold its card in Accounts.
- **Open a post** to read it in full with all its replies, most liked or newest first, copy its text or its link, share it or open it on X.
- **Translate a post** with [Language](https://github.com/213YaZ786/Language), our translation app, from a long press.
- **Look at an account's media** in a grid, and search its saved posts from its page.
- **View photos and videos** full screen with the description their author wrote, zoom in, share them and save them to your phone.
- **Read offline.** Posts you have seen are saved on the phone and stay readable without a connection. Their pictures and videos can be saved automatically too.
- **Get notified** of new posts, with an optional check in the background.
- **Back up everything in one file**: accounts, folders, likes, archives, muted words and settings. Files from Fritter, Squawker and QuaX can be restored too.
- **Choose your look**: light, dark, pure black, text size, colours that follow your wallpaper, buttons on the left for the left-handed, and liquid glass zones you can turn off.

## Privacy

- No account, no sign in, no ads, no analytics, no crash reporting.
- A link copied from a search engine or another site is cleaned on your phone, so it leads straight to the page. Google's own result links hide the address: for those only, the app asks Google once where the link leads, without cookies, and opens nothing there.
- Few permissions: internet access and network status, notifications only if you turn on new post alerts or automatic saving, one that lets a batch of saves show a single progress line instead of one per file, and one that asks Android, when you turn on background checks, to leave MTGA out of battery optimisation so the checks are not postponed.
- The accounts you follow and the posts you saved never leave your phone, unless you share them or back them up yourself.
- Posts are read from public servers (see below). The option "Newest posts from X" in Settings reads the latest posts straight from X, which is faster but lets X see your IP address. You can turn it off.

## Where the posts come from

X no longer lets anyone read without an account. MTGA reads the same public posts through several doors, each one a switch in **Settings > Sources**: FxTwitter, independent Nitter servers run by volunteers, the service X offers to embed a post in a web page, the Internet Archive and DuckDuckGo for older posts, and X itself for the newest posts when you allow it.

These servers sometimes slow down or go offline. When that happens, MTGA says so, keeps showing your saved posts, and switches to another one. **Settings > Connection check** shows the state of each server.

Some servers occasionally ask for a **quick check** to confirm a real person is reading. MTGA usually does it by itself. If it can't, tap "Do the check" once and it is remembered.

## Install

Download the latest APK from [Releases](https://github.com/213YaZ786/MTGA/releases) and install it. Android 12 or newer is required. [Store](https://github.com/213YaZ786/Store), our installer, then keeps it up to date.

## Check the file

Each release gives the file's SHA-256 and the SHA-256 of the certificate that signed it.

- The file: `sha256sum MTGA-<version>.apk` must give the release's line.
- The certificate: `apksigner verify --print-certs MTGA-<version>.apk` must give `ba03ab7dd2e037ea72478c6ebc3676e641da5adb642a9bec13bc978d3d81f395`.
- Where it was built: `gh attestation verify MTGA-<version>.apk -R 213YaZ786/MTGA`.

## Having a problem?

Open **Settings > Activity log**, tap "Save to Downloads", and attach the file to an issue. It lists what the app asked each server and what came back. It contains no personal data beyond the accounts you opened.

## Thanks

To the Nitter maintainers and the people who run its servers. Parts of the approach were inspired by [Nitterium](https://github.com/kaleedtc/Nitterium) (MIT).

Links are checked before they open, after [URLCheck](https://github.com/TrianguloY/URLCheck) (CC BY 4.0). The tracking rules are [ClearURLs](https://github.com/ClearURLs/Rules) (LGPL-3.0), the site names come from the [Public Suffix List](https://publicsuffix.org) (MPL-2.0), the names written in look-alike letters are found by the rules of [Chromium](https://github.com/chromium/chromium) (BSD-3-Clause, Copyright 2017 The Chromium Authors), the shorteners that Expand opens come from the [URL shorteners list](https://github.com/PeterDaveHello/url-shorteners) by PeterDaveHello (CC BY-SA 4.0).

Code is ported from [Feeder](https://github.com/spacecowboy/Feeder) (GPL-3.0), [AntennaPod](https://github.com/AntennaPod/AntennaPod) (GPL-3.0), [SparkButton](https://github.com/connyduck/sparkbutton) (Apache-2.0), [OneBusAway](https://github.com/OneBusAway/onebusaway-android) (Apache-2.0), [Dictionary](https://github.com/rdoeffinger/Dictionary) (Apache-2.0), Android's [storage-samples](https://github.com/android/storage-samples) (Apache-2.0), [Apache Commons IO](https://github.com/apache/commons-io) (Apache-2.0), [Arrow](https://github.com/arrow-kt/arrow) and [resilience4j](https://github.com/resilience4j/resilience4j) (Apache-2.0, a source that keeps failing left alone for a while), [Guava](https://github.com/google/guava) (Apache-2.0, the quantiles that tell an account's old stray posts apart), [Nitter](https://github.com/zedeus/nitter) (AGPL-3.0, its parts keep that licence), [nitter-status](https://github.com/4cuck/nitter-status) (AGPL-3.0, the shape of its public server list is read), [FxEmbed](https://github.com/FxEmbed/FxEmbed) (MIT), [Bluesky](https://github.com/bluesky-social/social-app) (MIT, the order of replies, hidden reposts and replies, copying from a post, the viewer's description and Share, the search inside an account), [Fritter](https://github.com/jonjomckay/fritter) (MIT, the shape of the backup), [QuaX](https://github.com/Teskann/QuaX) (MIT, the Media grid), [Glide](https://github.com/bumptech/glide) (BSD-2-Clause and Apache-2.0, a picture's type read from its bytes), the [Android Open Source Project](https://source.android.com) (Apache-2.0, sending a text to a translator), [LinkedOut](https://github.com/213YaZ786/LinkedOut) (MIT, the account cards and the left-handed layout), [Squawker](https://github.com/j-fbriere/squawker) (MIT), [jsoup](https://github.com/jhy/jsoup) (MIT), [seroval](https://github.com/lxsmnsyc/seroval) (MIT), [DoubleTapPlayerView](https://github.com/vkay94/DoubleTapPlayerView) (MIT, the player's double tap) and [mpv-android](https://github.com/mpv-android/mpv-android) (MIT, the player's brightness and volume drags).

GPL-3.0 licensed, except the tab that scrolls its list back to the top when tapped again, taken from [Jerboa](https://github.com/LemmyNet/jerboa), and a read post's tint, from [Infinity for Reddit](https://github.com/Docile-Alligator/Infinity-For-Reddit), which stay under AGPL-3.0. The terms of AGPL-3.0 apply to the app as built. Releases up to 2.15.17 were MIT.
