# uniShield

**Blocks WhatsApp & WhatsApp Business on your own Android phone — no computer, no adb, no accessibility.**

The moment WhatsApp opens, a WhatsApp-styled "blocked for safety" screen covers it and you are
returned to your home screen. It repeats every time the app is opened.

![Block screen](docs/proof/blockpage.png)

---

## Download

**→ https://github.com/cid0980/APP-BLOCKER/releases/latest/download/uniShield.apk**

Install on the phone (allow "install unknown apps" once). Free, self-contained, no other app needed.

## Setup (2 minutes, all on the phone)

1. Open **uniShield**.
2. Tap **Usage access** → uniShield → allow. *(This is how it notices WhatsApp opening.)*
3. Tap **Display over other apps** → allow. *(This lets it show the block page from the background.)*
4. Status turns to **BLOCKING ACTIVE**. Open WhatsApp to see it.

> **No Accessibility permission is used.** UPI / GPay / PhonePe do not flag this app —
> the "Payments blocked for safety" screen cannot happen because the app never requests
> accessibility.

## What happens when WhatsApp opens

| Step | What you see |
|---|---|
| WhatsApp comes to the front | Block page appears in **~1–2 s** (reads Android's own app-usage log) |
| Page is up | It covers WhatsApp completely — nothing underneath is tappable |
| 10 s pass, or you tap **Close WhatsApp** | Page closes and you land on your home screen |
| Open WhatsApp again | Blocked again, every time |

## The block screen

Styled in WhatsApp's own dark palette — green app bar, `#0B141A` body, WhatsApp-green
button — with a red danger sign:

> ⚠️ **WhatsApp blocked this phone for safety**
> Access to WhatsApp on this device has been blocked.
> No messages can be sent or received on this phone.
> Service · WhatsApp · WhatsApp Business / Date / Reason: Safety restriction

## How it works (honest version)

- **Usage access** — Android keeps an app-usage log; uniShield reads the last 2 s of it every
  350 ms to see WhatsApp coming to the foreground. No accessibility, no notification.
- **Display over other apps** — with this permission Android lets the app open its block page
  from the background. uniShield draws **no floating windows of its own**, which is why there
  is no "displaying over other apps" system notification either.
- **Closing WhatsApp** — Android forbids one app from killing another. uniShield covers it and
  then sends you home, so it is off screen. The page stays until it closes, so you never slip
  back inside.
- **After reboot** a small receiver restarts the guard; a 15-minute alarm restarts it if Android
  recycles the process. Both are silent — no notification.
- **No third-party app** (no Shizuku, no root, no device-owner), **no adb**, **no notification**.

## Permissions it asks for

| Permission | Why |
|---|---|
| Usage access | Required — knows when WhatsApp opens |
| Display over other apps | Required — shows the block page over it, from the background |
| Receive boot completed | Optional — re-arms the guard after a restart |

It never reads messages, contacts, or any app's content. The usage query only checks two package
names: `com.whatsapp` and `com.whatsapp.w4b`.

## Removing it

uniShield → **Remove protection**, then uninstall like a normal app.

## Limits — read once

- **Android forbids killing another app.** After the page closes WhatsApp may stay in memory;
  opening it always triggers the block again. A truly disabled app needs the owner's tools on a PC
  (`adb shell pm disable-user --user 0 com.whatsapp`).
- Some OEM skins (MIUI/HyperOS, ColorOS, Funtouch) need **Autostart** enabled for the guard to
  stay alive; if blocking stops, open uniShield once.
- Turning Usage access off, or revoking Display over apps, disarms the block. This is a strong
  fence, not a prison.
- The screen is a **self-restriction screen for your own phone**. Offline, stores nothing, no
  tracking. Don't use it on someone else's device.

## Testing

Every push builds the APK and runs an automated emulator suite: latest run **14/14 checks** —
no accessibility declared, guard starts, block page fires in ≤2 s, covers WhatsApp, auto-closes,
returns home, repeat-blocks, zero notifications. Report + screenshots in the Actions artifact
`device-test-report`.

## Build yourself

```bash
./gradlew assembleRelease   # JDK 17 + Android SDK 35
```
