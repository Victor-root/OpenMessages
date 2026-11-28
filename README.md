<p align="center"><strong>📱 Screenshots</strong></p>
<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="images/screenshots/dark-inbox.png"/>
    <img src="images/screenshots/light-inbox.png" width="200" alt="Conversation list"/>
  </picture>
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="images/screenshots/dark-conversation.png"/>
    <img src="images/screenshots/light-conversation.png" width="200" alt="A conversation"/>
  </picture>
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="images/screenshots/dark-menu.png"/>
    <img src="images/screenshots/light-menu.png" width="200" alt="Conversation menu"/>
  </picture>
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="images/screenshots/dark-drawer.png"/>
    <img src="images/screenshots/light-drawer.png" width="200" alt="Side menu"/>
  </picture>
</p>

## 📥 Installation

<p align="center">
  <a href="https://victor-root.github.io/Omnify/add.html?url=https%3A%2F%2Fgithub.com%2FVictor-root%2FOpenMessages"><img src="https://victor-root.github.io/Omnify/assets/get-it-on-omnify.svg" alt="Get it on Omnify"/></a>&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;<a href="https://github.com/Victor-root/OpenMessages/releases"><img src="images/get-it-on-github.svg" alt="Get it on GitHub"/></a>
</p>

### APK Certificate Signing Key Hash

```
io.openmessages
F2:2B:D7:B4:63:D8:D8:9C:A1:AC:3B:6C:41:DB:0B:25:AA:C7:7B:86:24:C9:70:E4:52:81:2D:32:19:42:A9:71
```

## ✨ What's different from upstream

Open Messages, package `io.openmessages`, brings UX, theming and privacy improvements. The
highlights:

### 🛡️ Privacy-first spam & phishing blocking
* On-device blocking in two clear sections: **Integrated** (no third-party app) and **External apps**
  (optionally delegate to Call Control, Should I Answer? or Call Blocker).
* Opt-in **anti-phishing** source: messages whose links point to known phishing sites.
* **"Suspected spam"**: borderline senders stay in your inbox with a discreet label and an
  in-conversation **Approve / Block** banner, or go straight to the blocked list. The **allowlist**
  permanently approves a sender.
* **Offline-first**: no network connection on its own. The phishing list downloads once when you
  enable it (from [The Block List Project](https://github.com/blocklistproject/Lists)); all matching
  then happens on your device.

### 🎨 Theming & appearance
* Tabbed theme picker with **live in-app updates**: theme, dark mode and text size crossfade instead
  of flashing, no restart. **Per-conversation colors** use the same picker.
* **Pure-black (AMOLED) mode** for OLED screens.
* Dedicated **App icon** tab: color the launcher icon independently or have it follow the theme; it
  swaps instantly and keeps the splash and recent-apps colors in sync. New Tabler-style launcher icon.
* **Each conversation wears its own color** on every screen opened from it: toolbar, bubbles,
  switches, dialogs, scheduling and notification settings.
* **Material 3 switches and dialogs**, settings and lists grouped in rounded blocks, flat toolbars
  with a slim back chevron, and system-bar icons kept legible on every color.
* **Themed send and mic buttons** that swap with a smooth animation, and a redesigned attachment
  picker as a themed bottom sheet.
* **Optional contact avatar** in conversations: turn it off to give message bubbles more width.
* Optional **edge-to-edge** mode (off by default): content draws behind the transparent system bars,
  with a lighter nav-bar veil in light theme and a status-bar scrim that fades in as the main list
  scrolls behind it.

### 📋 Main screen
* **Conversation list laid out like Google Messages**: flat rows, rounded avatars, the time above an
  unread count, and the contact's **company** after the name.
* **SIM marker** in the color Android gives each SIM, shown only on phones with two SIMs.
* Unread badge in the toolbar, redesigned side menu (optionally opened with a swipe), search that
  unrolls over the toolbar, and a scroll-to-top button.

### 💬 Messaging
* **Instant sending**: a sent SMS appears the moment you tap send, and new messages rise into the
  conversation from the composer. Long conversations open at once and load older messages as you
  scroll up.
* **Time and sending state inside each bubble**, with day headings only when the day changes.
* **Conversation menu in a floating card** under the ⋮ button (contact, media, rename,
  notifications, mark unread, archive, block, delete), and a **media page** gathering a
  conversation's photos and videos.
* **Scheduling in one dialog**: times at hand (in 1 hour, this evening, tomorrow morning or
  afternoon) or any day on a calendar.
* **Voice messages** recorded from a bottom sheet, **any file** attached through the system picker,
  and **videos shrunk to fit an MMS**.
* Saved message **Templates** (optional titles, insert from inside a conversation).
* **Expandable message input** with a full-screen editor.
* **Read/unread swipe** toggle with a matching envelope icon; defaults are swipe right = mark read,
  swipe left = archive.
* Redesigned signature settings, and the target conversation flashes when you jump to the next unread.
* **Configurable conversation header**: optionally hide the country code prefix in the title, and
  add a quick-action button next to the call icon (Archive, Mark unread, Block, Delete, or none).
* **Optional sound on send**: a short confirmation tone, with a choice of 5 tones, including a
  brighter one that cuts through background noise, previewed live before you pick.

### 💾 Backup & restore
* **Full local backup and restore**, on-device with no cloud or account. Pick what to include:
  **messages (SMS, MMS and attachments)**, **settings** (including your templates), **blocking
  rules**, **scheduled messages** and the **archived / pinned** state of conversations.
* Saved to **Documents/OpenMessages** or a **custom folder**, as a dated folder or a single **.zip**;
  restore from either.
* **Automatic backups** (off, daily, weekly or a custom interval), plus a built-in **manager** to
  rename or delete backups from inside the app.
* MMS attachments are **streamed to separate files** to stay light on memory, and restoring
  **scheduled messages** re-arms their alarms.

### 🔔 Notifications
* Notifications show **"Messages"** as the app name in the notification panel.
* **Copy codes from notifications**: an authentication or one-time-code SMS gets a **Copy code**
  action on its notification, so you paste the code without opening the app. Detection is keyword-based
  (English and French) to avoid grabbing unrelated numbers. On by default, with a toggle in
  Notification settings.

### 🔒 Privacy
* **No Google services or Firebase** in the app, and the Lato font ships inside it instead of being
  downloaded.
* The voice-input (speech-to-text) button is **off by default**.

### 🌍 Languages & requirements
* Available in **English and 45 other languages**, from Arabic and Chinese to Malayalam and Kurdish.
* Runs on **Android 6.0 and later**, built for Android 16.

---

## 🎯 OpenMessages will simply be a place where I can

* 🔧 implement changes upstream does not want
* 🐛 fix issues I personally encounter
* 📱 improve the Android user experience
* 🤖 experiment freely with modern development workflows
* 🌱 maintain a version aligned with my own vision of open source

---

## 🚀 Why this fork exists

OpenMessages started from a few small improvements I wanted while using Open Messages as my daily SMS
app.

Like many developers today, I use AI tools as part of my workflow, *not to blindly generate code*,
but to understand codebases faster, test ideas, and work more efficiently while still **reviewing
everything myself**.

My first instinct was to contribute upstream. But after submitting a small contribution, I realized
some projects are still more focused on ***how*** code is written than on the **actual quality of the
contribution itself**. I disagree with that approach: good code should be judged on the final result,
maintainability, and whether the contributor understands what they are shipping, not on whether
modern tools were involved. So instead of stopping there, I decided to maintain my own fork.
