# 📋 Changelog

## 🚀 v2.0.0 (Unreleased)

A major update: this is a rewrite of the app's foundations more than a redesign. Until now it still rested on old code, patched over the years, which held back every improvement. Version 2 replaces it: a new database, today's build tools, Android 16 as its target, and no Google build plugins left. On top of that comes a new look throughout, and sending and opening conversations are much faster.

### ➕ Added
- **Menus in floating cards** with an icon for each action. The one of a conversation, under its ⋮ button, takes the place of the details page and adds a "See all media" page.
- **New scheduling dialog:** times at hand (in 1 hour, this morning, this evening, tomorrow morning or afternoon) or any day on a calendar, and scheduled messages shown in their conversation.
- **Time and sending state inside each bubble**, with day headings only when the day changes.
- **Contacts grouped by initial**, with a letter rail to jump through them, the letter following the finger in large.
- **Voice recorder as a bottom sheet**, any file attachable, and videos shrunk to fit an MMS.
- **Hidden conversations:** out of every list, the search, the widget, the shortcuts and the recent apps, without notifications, or with a bare "New message" if you prefer. A long press on the title of the inbox opens them, behind the phone's own lock. Android Auto, which reads SMS by itself, still shows them.
- **Two SIM cards:** messages go out on the phone's default SIM, or on the one chosen in the settings. The SIM picked in a conversation is kept for it, and the details of a message name the one it used.
- **Glass effect**, an option in the appearance settings, off by default: headers, message bar, side menu, dialogs and buttons float over the content like frosted glass, neutral or tinted with the theme color. Android 12 and later.
- **Emoji reactions**, an option off by default: hold a message or a photo to react to it. Each one is sent as a message, which Google Messages and Open Messages show on the message itself, and other apps as a short text. On a photo without text, only Open Messages does.
- **A tap on the picture of a conversation** in the list opens its options: the contact, calling, pinning, its media, its title, notifications, archiving, hiding, blocking and more.
- **A limit on automatic backups:** only the latest are kept, five by default. Those made by hand are never deleted.
- **An undo bar after blocking** a conversation from the list.
- **Translations completed** in every language the app ships.

### 🔄 Changed
- **A new look throughout:** flat toolbars, rounded blocks, a redrawn side menu, a deeper colour palette and Material 3 dialogs. Each conversation wears its own colour on every screen opened from it.
- **Voice messages and sounds as a slim player** in their bubble, with a play button, a progress bar and the time, instead of a large card.
- **Conversation list laid out like Google Messages,** with an unread count on each conversation and the contact's company next to their name.
- **"Strip accents" now removes them from every SMS sent,** as its description says, instead of only from those they would make longer.
- **The phishing list, once turned on, is refreshed every week** over Wi-Fi.
- **The "suspected spam" label is gone,** along with its setting.

### ⚡ Faster
- **A sent SMS appears the moment you tap send,** and long conversations open at once, older messages loading as you scroll.
- **The conversation list and typing no longer stall** with hundreds of conversations or contacts, or a long message.

### 🐛 Fixed
- **A received message could stay out of sight for good,** without a notification, when access to the contacts was refused, when it came without a sender, or when the app Should I Answer did not reply.
- **Messages arriving during a synchronisation** were stored twice, the oldest went missing, and the app could stop responding while it waited.
- **Removing duplicates deleted different pictures** received from one person at the same moment, and the copies of a message sent to several people.
- **An MMS that could not be downloaded was lost:** it is now tried again until it comes through. A blocked or filtered one is no longer pushed again by the carrier.
- **An MMS Android could not download,** as happens on some phones with Wi-Fi calling, is now fetched by the app itself.
- **A long SMS one of whose parts failed** showed as sent, and an SMS received without text was lost.
- **A message the carrier could not deliver** showed as delivered: it now says so.
- **The automatic clean-up emptied the app's cache,** and automatic deletion and backups stopped after settings were restored.
- **Restoring a backup,** on another phone as well, brings back every message, picture and conversation setting without duplicates, tells what could not be restored, and takes half the time.
- **A message could leave on another SIM** than the one picked when the network changed while it was written, or when a scheduled one was edited.
- **Scheduled pictures** could be erased before they were sent, or reach only the first of several people.
- **A scheduled message** could go out twice when the phone was off at its time, or not at all once the app had been force stopped.
- **A message with a picture the phone can't read** vanished when sent, and one interrupted while it was sent stayed on its way for ever: it now shows as failed, to be sent again.
- **Turning the phone** lost selections, the place in a conversation, the text being typed in a dialog and a voice recording, and the app's icon closed the conversation that was open.
- **A conversation emptied of its messages** became a second one, without its name, colour, SIM or notification settings, when written in again.
- **The app's shortcuts** could open the conversation left on screen instead of the one chosen.
- **Conversations could not be unblocked** from the blocked messages page.
- **Links that start a message** lost part of their text, and searching a number missed it when typed without its spaces.
- **A conversation left open under the share sheet** notified its new messages instead of reading them.
- **Forwarding** keeps the pictures, and a shared text, a cancelled delayed message, a draft and adding a recipient no longer lose what was typed.
- **Replying from a notification** dismisses it, and the home screen widget opens the conversation tapped on Android 16 and is readable in the dark.
- **The automatic night theme** could come hours late, or not at all after a restart.
- **Videos in a conversation** show their picture again, and very light or very dark theme colours, such as yellow or black, stay readable.
- **Various fixes.**

### 🗑️ Removed
- **The quick reply popup** on Android 10 and later, where the system no longer lets it show reliably.
- **The leftovers of the Plus upgrade,** billing and referral code from the original app.

### 🔧 Under the hood
- **The app's data moved from Realm to Room,** carried over on the first launch of v2.
- **Targets Android 16 (API 36),** built with Gradle 9, AGP 9, Kotlin 2.4 and RxJava 3, with no Firebase or Google Services plugins and the Lato font shipped inside the app.

## 🚀 v1.0.1 (2026-08-19)

A bug-fix release. Every issue below is marked with where it comes from. Most are pre-existing bugs from the original codebase rather than regressions introduced during the Open Messages rebrand: they were already present in the code this project forked from, and only ever showed up on certain phones or with certain settings, which is why they went unnoticed until now. The two that came in with v1.0.0 say so.

### 🔄 Changed
- **The maximum MMS size now defaults to "Automatic"**, meaning whatever limit the carrier itself reports, instead of a fixed 300 KB guessed on its behalf. Where a carrier reports no limit, 300 KB is still what's used, so nothing is lost by asking first. Anyone who has already picked a size keeps it.

### 🐛 Fixed
- **(inherited from upstream) Conversations imported from another SMS app** no longer land in the inbox if they were archived there before switching to Open Messages.
- **(inherited from upstream) MMS (photo/video) sends failing instantly** on some phones, where the app mistook a missing SIM preference for subscription "0" and tried to send over a SIM that doesn't exist.
- **(inherited from upstream) Recipients possibly resolving to the wrong number** on phones whose system address book doesn't lay out its columns in the same order Android's reference implementation does.
- **(inherited from upstream) MMS sends failing when the "Automatic" size setting was used** and the carrier reported no known limit, which the app mistook for a limit of zero.
- **(inherited from upstream) The navigation drawer getting stuck reopening itself** right after closing it, during the first sync after installing.
- **(inherited from upstream) A conversation started with a photo staying empty** and missing from the conversation list until the app was left and reopened, because the message was filed under a different conversation from the one on screen.
- **(inherited from upstream) Retrying a failed MMS** resending it untouched instead of rebuilding it, so a message that failed for its size failed again at the same size.
- **(inherited from upstream) Several photos in one message taking a long time to appear**, each having been encoded at full size only to be discarded, then shrunk by fixed steps that overshot.
- **(inherited from upstream) Photos in MMS coming out far smaller than they needed to be.** The app asked for a sensible image quality and the request was ignored, so every photo was saved at maximum quality and had to give up most of its pixels to fit the size limit.
- **(inherited from upstream) Conversation shortcuts and share targets showing a coloured initial** in place of the contact's photo.
- **(inherited from upstream) The app crashing on leaving the conversation details screen**, where the spacing of a row being removed was worked out from a position that row no longer had. The same fault was found and fixed in eleven other lists, where it would have been reached by tapping a row at the moment its list changed.
- **(introduced in v1.0.0, not inherited) A message holding several photos reading "Picture" untranslated** in the conversation list. Search results, the home-screen widget and notifications never translated it at all.
- **(introduced in v1.0.0, not inherited) The attachment menu opening in mid-screen** when the keyboard was up, left where the keyboard had been instead of settling at the bottom of the screen.

## 🚀 v1.0.0 (2026-08-13)

First public release of Open Messages. Everything below is relative to the app this project started from.

### ➕ Added
- **Multi-category backup and restore:** back up SMS, MMS with attachments, app settings, blocking rules, conversation states (archived, pinned, blocked, custom name, flagged) and scheduled messages. Saved to Documents/OpenMessages by default, a custom folder, or a single .zip, with configurable automatic backups and an in-app manager to rename or delete existing backups.
- **Scheduled messages shown in the conversation:** a message you've scheduled now appears at the bottom of its conversation, faded and captioned with its send time, instead of only being reachable from a separate screen.
- **Integrated anti-spam blocking:** a phishing-link blocklist, an allowlist, and content filters, built into the app rather than left to a third party.
- **Saved message templates:** write a message once, reuse it from any conversation.
- **Themed launcher icon:** pick the app icon's colour from an in-app picker instead of a single fixed icon.
- **Optional sound on send:** off by default, with a choice of tones and a volume slider, independent from the notification sound for incoming messages.
- **Configurable quick-action button** in the conversation header.
- **Setting to show or hide the contact photo** in conversations.
- **"Copy code" action on verification-code notifications**, and more reliable code detection (letter-prefixed codes, multi-group codes, and codes preceded by a shorter number).
- **Edge-to-edge display setting.**
- **A landing page for the project**, under `website/`.

### 🔄 Changed
- **Rebranded to Open Messages**, name, icons, package and branding, with no functional link to the app it was forked from.
- **UI, theme system and dependency injection overhaul**, including a modernized send button, mic button, and a Material bottom-sheet attachment menu in place of the old speed-dial.
- **Backup manager UI redesigned** and moved into the settings list.

### 🐛 Fixed
- **A number of bugs inherited from the original codebase.**
