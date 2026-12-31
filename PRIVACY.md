# Feeds — Privacy Policy

Version 0.6.40. Last updated 29 December 2026.

## The short version

The developer collects nothing about you. There is no account with the developer, no sign-up, no analytics, no advertising and no crash reporting, and no server belonging to the developer that the app talks to. What the app stores, it stores on your phone. The app contacts the servers of the feeds, podcasts, pages and capsules you add, directly, only if you sign in to one in Settings, the one feed server whose address you typed; and, only when you search for a podcast by name, Apple's podcast directory; nothing else. The hosts are listed below.

## Where it comes from

Feeds is a fork of Feeder by Jonas Kalderstam (GPL-3.0), reduced to a reader and rebuilt on Mudita's public MMD library. Feeder's other services are not part of it.

## What the app stores, and where

In the app's own private storage on the phone: the feeds and capsules you subscribe to (their addresses, and the folder name you file a feed under), read and saved state, downloaded article text and pages you saved, podcast listening positions, the feed server's address, your login name and API or app password if you sign in to one (the password sealed with a key in the phone's Android Keystore, which never leaves the phone), which feeds and articles came from that server, the certificate fingerprint of each Gemini capsule you have visited (shown in Settings, Capsule certificates, where you can forget one), and settings. Downloaded podcast episodes are kept in the app's own external files folder, fetched by Android's download service. A folder of audio files you choose with Audio files on this phone is read where it is, on the phone: the app keeps the folder's address, Android's permission to read it, and each file's name, and gives the permission back when you remove that podcast. The files are never copied or sent anywhere.

The app turns Android's backup off (`allowBackup="false"`, with rules that exclude everything from cloud backup and from moving to a new phone), so nothing it stores leaves the phone that way: feed addresses can hold a login. To move your feeds, export them as OPML. The developer holds no backup and cannot see yours. Uninstalling the app deletes what is in its private storage. OPML import and export read and write only the file you pick.

## Permissions, and what each is for

From `app/src/main/AndroidManifest.xml`:

- `INTERNET`: to fetch feeds, articles, podcasts and capsules.
- `ACCESS_NETWORK_STATE`: to fetch only on Wi-Fi when you ask for that, and to send a feed server at a plain http address nothing unless the phone is on Wi-Fi, Ethernet or a VPN.
- `POST_NOTIFICATIONS`: to say when a feed has something new, and for the player.
- `RECEIVE_BOOT_COMPLETED` and `RUN_USER_INITIATED_JOBS`: to keep the sync schedule across a restart and run a sync you start.
- `FOREGROUND_SERVICE` and `FOREGROUND_SERVICE_MEDIA_PLAYBACK`: so a podcast keeps playing with the screen off.
- `WAKE_LOCK`: so a sync or a podcast is not cut off while the screen is dark.
- `CAMERA`: to read a QR code holding a feed's, site's or story's address, and for nothing else. It is asked for only when you press Scan a QR code, and the camera is held only while the scanner is open. The picture is read on the phone (with ZXing) for the code and nothing else: no frame is kept, saved or sent anywhere, and the camera is let go when the scanner closes. Refusing it leaves everything else in the app as it was; the address can still be typed.

The store also lists `com.wanderwildwood.kirinuki.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION` because it reads the APK. AndroidX declares it for its own internal receivers; it is signature-level and namespaced to this app, so nothing else can hold it and it grants no access to anything on the phone.

The manifest also lets the app see whether anything on the phone opens web pages, a text-to-speech engine, other apps' text actions, or anything that takes shared text, so it can offer them; it reads nothing from them. It can also see two apps by the same developer: Home, whose dark mode switch it reads when Home is installed (that one on/off answer), and whose Nextcloud account it asks for only to show or use Use the phone's Nextcloud account (below), and Files (Cabinet), which, when installed, is asked to show its own screens for picking a file to import or a place to export to. Neither is sent anything else. It can also see whether DuraSpeed, the Kompakt's background manager, is on the phone, so Settings can offer a way to its App info page; nothing is read from it or sent to it. Read aloud hands the article's text, a sentence at a time, to the phone's own text-to-speech engine, which speaks it; Feeds sends it nowhere else, and what the engine does with it is that engine's to say. Plain http is permitted; see "Plain http (cleartext traffic)" below.

### Plain http (cleartext traffic)

The app's network security config (`res/xml/network_security_config.xml`) permits plain http, and Android scanners flag it. It is on on purpose: some feeds, and many older sites, are only served over plain http, and gopher is a bare, unencrypted socket by design. Feeds served over plain http are fetched as the site serves them, with no encryption, so anyone on the same network can read the feed text on its way, and could alter it. Only the feed or page you asked for is requested, with a user agent that names the app's version (still the one inherited from Feeder, "SpaceCowboys Android RSS Reader"; a feed server you sync with is told "Feeds" instead); nothing else about you or your phone is sent. An address that starts with https:// is always fetched encrypted, its certificate checked against the ones Android itself trusts (never a user-added one), Gemini capsules are encrypted and pinned to the certificate seen on the first visit. Gopher and Spartan, like plain http, are not encrypted.

## Licenses

Settings, About, Licenses shows the license of the app (GNU General Public License, version 3, in full), the open-source libraries it is built on and the license of each, and a link to the source code. The terms are also in About, in the app, as two short paragraphs.

## Who else receives anything

Yes, necessarily. The app fetches each feed, page, episode or capsule directly from the server that publishes it, so those operators see the request: your IP address, the address asked for, and the user agent with the app's version. Nothing is routed through the developer, and no analytics, advertising or crash-reporting service is contacted. A feed address that holds a login (name:password@) gives it only to that feed's own host, on its own scheme and port: never to another server it redirects to, never over plain http when the address is https, and never to a proxy.

Hosts contacted: the ones you add, open or follow, the site a new feed names as its home page (fetched once, when the feed is first added, for its icon), and one fixed address, Apple's podcast directory, only when you search it.

- **A feed server, only if you sign in to one** (Settings, Sync with a feed server; off by default): the server at the address you typed (a Google Reader-style server such as FreshRSS or Miniflux, or a Nextcloud with the News app), and no other. The app sends it your login name and API or app password (to sign in), the addresses and folders of your feeds (except a feed whose address holds a login, name:password@, which stays on the phone and is not offered to the server), and which articles you have read or starred; it receives your subscriptions and their articles from it. While sync is on, the feeds that server has are fetched from it instead of from their sites. Podcasts are the one exception: once a day the app also fetches the feed of each podcast the server has from the podcast's own site, as it would without a server, to read the chapters and transcript addresses a feed server does not pass on; nothing about you is sent with that request beyond what any fetch of a feed sends. An `http://` address is accepted only for a home server (private address ranges, `.local`, `.lan`, `.home`, `.home.arpa`, `.internal`, Tailscale); anything else must be `https://`. Plain http is used only on Wi-Fi or a VPN, never on mobile data, and a Tailscale address only while a VPN is up; otherwise the sync is skipped, nothing is sent, and the app says it is not on your home network. A Wi-Fi elsewhere that happens to use the same private address range still counts as Wi-Fi, so an `https://` address is the safer choice away from home. Stop syncing forgets the address, login and password. With Use the phone's Nextcloud account, the server, login and app password come from Home instead of being typed: Feeds asks Home for them before each sync and when it opens, keeps the password in memory only, and keeps only which account it chose (server and login). The same server is the only one contacted, as above.

- **Web feeds, saved pages and full article text**: over https or http, from the site you subscribed to or the page you asked to save, or an address you share into the app. When a feed's own page is fetched for its full text, that page's server sees the request.
- **Podcast episodes**: from the address in the feed, streamed or downloaded.
- **Gemini, gopher and Spartan capsules**: by direct connection to the capsule's host and port, for an address you open or a gemlog you subscribe to. A capsule link tapped in another app is shown first, and nothing is fetched until you press Open. Gemini connections are checked against the certificate fingerprint the app remembered from the first visit.
- **A site's page, when you add it by its address**: an address shared into the app or handed to it by another app is shown first and fetched once you press Open, one scanned from a QR code is fetched once as soon as it arrives, and a typed one when you press Subscribe, to see whether it is a feed, a page that links a feed, or a single story. A linked feed is then fetched like any other; a story is fetched again only if you choose Read this page, and is then shown and not stored unless you keep it.
- **A web page a story links to**: fetched directly from its own site when you press the link, and not before, then shown and not stored unless you keep it. That site sees the request like any other. Open in browser, at the foot of a story, is there only when the phone has a browser: it hands the story's address to that browser, which fetches the page itself.
- **Apple's podcast directory** (`itunes.apple.com`), only when you press Search in Add feed, Find a podcast: the words you typed are sent, with your IP address and the user agent with the app's version, and Apple answers with matching shows and the address of each one's feed. Nothing else is sent, no account is used, and nothing is sent while you type or at any other time. Apple handles the request under its own privacy policy. Tapping a show subscribes to its feed, which is then fetched from its publisher like any other.
- **YouTube**: only when the address you add is a YouTube channel page. That page is fetched to find the channel's public feed (`www.youtube.com/feeds/videos.xml`), which is then fetched like any other feed.

In About, "feed the llamas" opens a donation page (square.link) and wanderthe.dev opens the author's website, in your browser and only when you press them. The app does not fetch either page and learns nothing about whether you went.

No data is sold, rented, or shared for advertising. There is no profiling, no personalization, and no automated decision-making about you.

## Legal basis (EU / EEA and UK)

Processing on the device is carried out for your own purposes and at your own direction. Where the app contacts an outside service, that request is made at your request and is necessary to provide the feature you asked for (Article 6(1)(b) GDPR); that operator is an independent controller for what it then does, under its own policy.

## Children

The app is suitable for all ages and does not knowingly collect anything from anyone, of any age, because the developer does not collect anything.

<!-- shared-about privacy section -->
## Who we are

Feeds is made by wander wildwood, an independent developer: one person, not a company. wander wildwood is the data controller for anything the app itself handles, and that is very little. What you put in Feeds stays on your phone. The only things that go out are the requests described above: to the sites, podcasts and capsules you add or open, one for each feed, page, episode or capsule, carrying the address asked for and the user agent with the app's version; a podcast search, only when you search, carrying the words you typed to Apple's podcast directory; and, only if you sign in to one, to the feed server whose address you typed, carrying your login name and password, the addresses and folders of your feeds, and which articles you have read or starred. The developer receives nothing, so the developer holds no data about you.

## How to contact us

Write to email@wanderthe.dev about your data, this policy or anything else. The same address is in the app, under About.

## Your rights

If you are in the EU, the EEA or the UK, the GDPR gives you the right to:

- see the personal data held about you (access)
- have it corrected (rectification) or deleted (erasure)
- limit how it is used (restriction)
- object to its use (objection)
- get a copy to take elsewhere (portability)
- withdraw your consent at any time, where something rests on it
- complain to a data protection supervisory authority, for example the one where you live

Similar laws elsewhere, such as the CCPA in California, give you the right to know, delete and correct, and to opt out of the sale or sharing of your data. Nothing from Feeds is sold or shared.

Since Feeds keeps what it stores only on your phone, you can exercise most of these rights yourself: export your feeds as OPML, remove a feed or a page you kept, forget a capsule's certificate in Settings, stop syncing to forget a feed server's address and login, clear the app's data in Android's settings, or uninstall the app, which deletes all of it. For anything you cannot do yourself, write to the address above.

Feeds connects to the sites, podcasts and capsules you add, and a feed server if you sign in to one. They are separate from this app and from its developer, and what they receive is covered by their own privacy policies; ask them about what they hold.

If you point Feeds at a server of your own, what that server keeps is yours to manage.
<!-- /shared-about privacy section -->

<!-- shared-about legal section -->
## How long data is kept

What the app keeps on this phone stays until you delete it, clear the app's data in Android's settings or uninstall the app. Anything saved, shared or synced outside the app stays there until it is removed there. How long a service or a server keeps a request is set by whoever runs it.
<!-- /shared-about legal section -->

## Changes

If a later version changes what the app stores or which hosts it contacts, this policy is updated in the same release and the change is described in the release notes. The source is public, so any claim here can be checked against the code: <https://github.com/wanderwildwood/kirinuki>. GitHub reports its license as GPL-3.0.
