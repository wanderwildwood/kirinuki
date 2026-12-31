# 切抜 kirinuki — Feeds

A reader and podcast player for the [Mudita Kompakt](https://mudita.com/products/kompakt/),
built for its E Ink screen: feeds as plain text, podcasts played under their show notes, and
Gemini, gopher and Spartan alongside. No images, and everything kept on the phone.

*Kirinuki* is 切抜 — a cutting, the thing you take out of a newspaper with scissors and
keep. 切 (to cut), 抜 (to take out). It is what this is: pieces cut from somewhere else and
kept, most of them only as much as the paper gave you.

Fork of [Feeder](https://github.com/spacecowboy/Feeder) by
[Jonas Kalderstam](https://github.com/spacecowboy), pared to a reader and rebuilt on
Mudita's MMD design system.

| | |
|---|---|
| ![The feeds, podcasts and reading kept apart](screenshots/1-feeds.png) | ![A feed's articles](screenshots/2-articles.png) |
| ![An article](screenshots/3-article.png) | ![A capsule, over Gemini](screenshots/4-capsule.png) |

## What it is

Three screens. The feeds, what is in one, and the thing itself.

- **No account, and no server of ours.** Feeds are fetched straight from the sites that
  publish them. Nothing is registered and nothing phones home.
- **Sync with a feed server**, only if you sign in to one (Settings → Sync with a feed server):
  FreshRSS, Miniflux or another server that speaks the Google Reader API, or Nextcloud News.
  The app then also talks to that one server, sending your login, your feeds and what you have
  read or starred. A plain http address is taken only for a home server, and used only on
  Wi-Fi or a VPN, never on mobile data.
  For podcasts that come through the server, the app also reads each podcast's own feed from
  its site once a day, for the chapters and transcripts a feed server does not pass on.
  With [Home](https://github.com/wanderwildwood/iori) on the phone and signed in to Nextcloud,
  **Use the phone's Nextcloud account** there syncs with that Nextcloud's News app, with no
  password typed here. Home keeps the password; Feeds asks Home for it before each sync, and
  stops syncing when Home signs out.
- **Dark mode**, a switch in Settings; the app also follows the phone's own dark setting.
- **Read with the radio off.** Everything is fetched on wifi and stored; the reading
  afterwards needs nothing.
- **Text only.** No images, no embedded web view. A photograph at sixteen grays costs a
  redraw to say less than the headline did, and a page that drags in a site's own CSS is
  unreadable on this screen.
- **Pull down to fetch again.** A swipe down at the top of a feed list or a feed's articles
  fetches the feeds as the Sync button does, and a line says "Syncing…", then "Up to date" or
  what went wrong. Saved articles, which live on the phone, do nothing.
- **OPML in and out.** How you arrive with feeds, and how you leave with them.
- **Save a single page.** Share an article's link to Feeds, or type it into Add feed,
  and choose **Save the page**. The whole article is fetched and kept under **Pages** and
  in Saved articles, to read offline like anything else. With no network it is fetched on
  the next sync.
- **Links open in Feeds.** Press a link in a story and the page it names is fetched and shown
  as plain text, like a story; Back returns to where you were. The star keeps it.
- **QR codes, both ways.** Make a QR code of a site's or a feed's address on a computer and
  press **Scan a QR code** in Add feed: the address lands in the box, and a site's address
  is followed to the feed it names when you subscribe. At the foot of a story,
  **Show the link as a QR code** puts its address on the screen for a computer or another
  phone to open. The camera is asked for only when you scan, and nothing it sees is kept.
- **Open in browser**, at the foot of a story, on a phone that has a browser.
- **Downloaded articles stay until you say.** Whole articles are kept in the app's own
  storage, not a cache the phone can empty when it is short of space. Settings has
  **Remove downloaded articles** (after 7, 30 or 90 days, or never; 30 to begin with) and
  **Clear downloaded articles**. Neither touches a kept (starred) article; anything removed
  is fetched again when you next open it.
- **Read aloud**, from the article's menu, with the phone's own text-to-speech voice. The sentence being read is
  underlined and the page turns with it; a row of steps under the text goes to another part
  of the article, and the buttons go back or on a sentence. Nothing on the screen changes
  between two sentences.
- **Volume keys page the article**, because dragging a finger down E Ink is a poor way to
  read. A swipe pages it too, and stops at the paragraph the bottom of the screen cut
  through, so the next page opens on the line you did not finish.

## Podcasts

A podcast is a feed whose posts carry a sound file, so it is subscribed to like any other
feed — paste its address into Add feed, find it by name with **Find a podcast**, or bring it
in with OPML. Find a podcast asks Apple's podcast directory, and only when you press Search;
a tap on a show subscribes to its own feed. Podcasts are kept apart
from the reading: they have their own **Podcasts** row, which lists every episode, and its
**+** shows each podcast on its own. All feeds is the articles alone, unless **Show podcasts in
All feeds** is turned on in Settings, and then it is everything together, newest first. An episode opens like
an article, with its show notes as the text and the player along the bottom.

- **Plays with the screen off**, from the lock screen and the notification as well.
- **Remembers where you stopped** in every episode, and starts there next time.
- **Back 15 seconds, on 30**, a speed button (1× to 2×) and a sleep timer of 15, 30, 45 or
  60 minutes.
- **Skip buttons on headphones** skip 30 seconds ahead and 15 back; held, they go to the next
  episode in the show or start this one again. Settings swaps the two.
- **Play from headphones, a car or a navigation app** with Feeds closed: the episode heard
  last carries on where it stopped. One heard to the end is not started again.
- **Download** keeps an episode on the phone to hear with the radio off. It waits for wifi
  unless **Download episodes only on Wi-Fi** is turned off in Settings — a switch of its own,
  apart from the feeds' — and the episode is removed once you have heard it to the end.

**Audio files on this phone**, in Add feed, makes a folder of sound files into one podcast:
pick the folder, and its files (and those in folders inside it) are its episodes, named by
their title tag or else their file name, in name order — "Part 2" before "Part 10", the last
name counted as the newest. Each keeps its place and plays with the same speed button and sleep
timer. A refresh picks up files added to the folder and drops those taken away. Nothing is
fetched for it.

## The smolnet

`gemini://`, `gopher://` and `spartan://` open in the app and read like anything else.
Nothing else on the phone opens them, so Feeds offers to — a capsule link tapped or
shared anywhere arrives here, shown with an Open button before anything is fetched.

- **Subscribe to a gemlog.** Gemini has no feed format; the convention is that a page *is*
  a feed when its links carry dates. Subscribe to one and its entries arrive like any
  other feed's, with the text fetched at sync time, so a gemlog reads with the radio off.
- **Certificates.** Gemini has no authorities, so a capsule is trusted the first time it
  is seen and checked against that afterwards. A host presenting a different certificate
  before the known one has expired is refused, and the screen says why rather than
  quietly carrying on. When you know the change is genuine, the capsule's remembered
  certificate can be forgotten under **Settings → Capsule certificates**, and the next
  visit trusts what it is shown.
- **Gopher text is fitted rather than reflowed** — it was written against eighty columns,
  and reflowing it destroys tables and art. It shrinks until it fits, and scrolls sideways
  rather than shrinking past the point of being readable.

## What it will not do for you

Most feeds carry a summary rather than the whole article. Feeds will fetch the full
text from the page and keep it beside the summary — and that fetch is genuinely unreliable,
because it depends on a stranger's markup. When it fails, the screen says so and gives you
back the summary. It does not show you half an article as though it were whole.

## Installing it

The APK is on the [releases page](https://github.com/wanderwildwood/kirinuki/releases/latest).

```sh
curl -LO https://github.com/wanderwildwood/kirinuki/releases/latest/download/kirinuki.apk
curl -LO https://github.com/wanderwildwood/kirinuki/releases/latest/download/kirinuki.apk.sha256
sha256sum -c kirinuki.apk.sha256
adb install kirinuki.apk
```

Or point [Obtainium](https://github.com/ImranR98/Obtainium) at this repository and let it
track releases. Choose `kirinuki.apk` rather than `kirinuki-v*.apk` when it asks: the fixed
name keeps working after the next release.

Android 10 (API 29) or newer.

## On a Mudita Kompakt

DuraSpeed, a MediaTek service on the Kompakt, closes installed apps a few minutes after the
screen goes dark and keeps them closed until they are opened again. For Feeds that means
feeds are not refreshed in the background. Mudita's own apps are on its allow list; this one has
to be added, once.

Kompakt's Settings has no way in to DuraSpeed: no menu entry, and no search box to look for it
in. Feeds has one: on a phone with DuraSpeed, its Settings, under Fetching, has an **Open DuraSpeed** row;
**Continue** there goes to DuraSpeed's App info page. Then:

1. Tap **Open** on DuraSpeed's App info page.
2. Switch **Feeds** on in the list. **On means allowed** to run in the background, which is
   easy to read the wrong way round. Switching DuraSpeed off at the top works too, for every app.

## Building it

```sh
./gradlew :app:assembleDebug     # or :app:assembleRelease
```

MMD comes from Mudita's own Artifactory repository, which is already declared in
`settings.gradle.kts`.

## What was taken out of Feeder

Feeder is a much larger app, and most of the work here was removal: the OpenAI integration,
the Bergamot translation engine, the device-to-device sync chain, the Nostr feeds, the home
screen widget, image loading, and the bundled fonts. Its podcast player and read-aloud went too;
smaller ones were written back in later. The reader's own machinery — the feed parsers, the
full-text extraction, the HTML-to-text pipeline, the database — is Feeder's and is the
reason this exists at all.

## Credits

- Built on [Feeder](https://github.com/spacecowboy/Feeder) by Jonas Kalderstam (GPL-3.0).
- Full-text extraction via [Readability4J](https://github.com/dankito/Readability4J).
- UI built with Mudita's [MMD](https://github.com/mudita/MMD) component library for Kompakt.

## Privacy

Privacy: what the app stores and what it sends is set out in [PRIVACY.md](PRIVACY.md).

## License

GPL-3.0, the same as upstream Feeder. See [LICENSE](LICENSE).
