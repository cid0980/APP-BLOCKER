# uniShield

**Blocks WhatsApp & WhatsApp Business on your own Android phone — no computer, no adb.**

The moment WhatsApp or WhatsApp Business opens, a full-screen block page appears
on top and the app is closed. It stays until you close it, or auto-closes in 10 seconds.

![Block screen](docs/proof/blockpage.png)

---

## Download

**→ https://github.com/cid0980/APP-BLOCKER/releases/latest/download/uniShield.apk**

Download on the phone, allow "install unknown apps", install. Free and self-contained.

## Setup (2 minutes, all on the phone)

1. Open **uniShield**.
2. Tap **Accessibility service** → find **uniShield** → turn it **ON** → Allow.
   (This is what lets uniShield notice WhatsApp instantly and cover it.)
3. Done. Open WhatsApp to see the block page.

The status card shows **BLOCKING ACTIVE** when it is armed.

## What it does when WhatsApp opens

| Step | What you see |
|---|---|
| WhatsApp comes to the front | Block page appears **in ~1 second** (Accessibility event, not polling) |
| Block page is up | It **covers WhatsApp completely** — nothing underneath is tappable |
| 10 seconds pass, or you tap **Close WhatsApp** | WhatsApp is closed and you land on your home screen |
| You open WhatsApp again | Blocked again, every time |

## How it works (honest version)

- **AccessibilityService** — Android tells the app the instant any app comes to the
  foreground. That is how the block page appears immediately instead of seconds later.
- **Closing WhatsApp** — Android does **not** allow one app to kill another app. What
  uniShield can always do: cover it, then send you home so it is off-screen. The page
  stays put until it closes, so you never continue inside WhatsApp.
- **No notification.** The guard is silent; nothing sits in your notification shade.
- **No usage-access hack, no device owner, no adb.** (Those were v1.0/v1.1; removed.)

## Permissions it asks for

| Permission | Why |
|---|---|
| **Accessibility** | Required — detect WhatsApp opening + close it |
| Notifications | Optional — only for a one-time error toast |

uniShield never reads your messages, contacts or any other app's content. The
accessibility config only listens for "window changed" events from two known package
names (`com.whatsapp`, `com.whatsapp.w4b`).

## Removing it

Open uniShield → **Remove protection**, or Settings → Accessibility → uniShield → Off,
then uninstall like any normal app.

## Limits — read this once

- **Android forbids one app from killing another.** After the page closes, WhatsApp
  may still exist in memory; opening it always triggers the block again. For a
  completely dead app, the owner can disable it at OS level from a PC
  (`adb shell pm disable-user --user 0 com.whatsapp`) — that is the only true kill.
- **Factory reset / turning Accessibility off** disables the block. This is a strong
  fence, not a prison.
- The block screen is a **device-policy-style screen for your own phone**. It makes no
  network calls and stores no data. Do not use it on anyone else's device.
- Some aggressive OEM skins (MIUI, ColorOS) may kill background services; the
  Accessibility Service is protected by the system and typically survives, but if the
  block stops, re-open uniShield / re-check the Accessibility toggle.

## Testing status

Every push builds the APK and runs an automated emulator test. Latest run: **12/12 checks
passed** — accessibility bound, block page fired ≤1s, page covering WhatsApp, auto-close
after 10s, repeat-blocking, no notifications. Report + screenshots:
Actions → `build-apk` → latest run → artifact `device-test-report`.

Screenshots in [`docs/proof/`](docs/proof/).

## Build yourself

```bash
./gradlew assembleRelease   # needs JDK 17 + Android SDK 35
```
