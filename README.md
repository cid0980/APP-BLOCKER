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
| WhatsApp comes to the front | Block screen appears in **~1–3 s** (reads Android's own app-usage log) |
| Screen is up | Drawn as a **window on top of WhatsApp** (not an activity) — nothing underneath is tappable |
| 10 s pass, or you tap **Close WhatsApp** | Screen closes and you land on your home screen |
| Open WhatsApp again | Blocked again, every time |

**v1.4 fixed the "nothing happens on my phone" bug:** the block screen used to be an Activity,
and Android silently refuses to launch Activities from a background service (this is why it
worked in the emulator and not on a real phone). It is now an overlay window, which needs no
such exemption. Settings → open uniShield → **"Test block now (real overlay)"** shows the actual
blocking path any time you want to check it.

## The block screen

Built to WhatsApp's own onboarding layout and Material 3 dark tokens — no app bar, no
third-party chrome:

| Token | Value | Used for |
|---|---|---|
| `#0B141A` | canvas (AMOLED) | background, status & nav strips |
| `#25D366` | primary brand green | logo, language pill, CTA fill |
| `#0B141A` | onPrimary | CTA label |
| `#E9EDEF` | onSurface | heading |
| `#8696A0` | onSurfaceVariant | body copy, countdown |
| `#53BDEB` | link | "Privacy Policy", "Terms of Service" |

Layout matches WhatsApp's welcome screen: 40 dp header holding only the ⋮ overflow button,
a vertically centred official 76 dp WhatsApp mark, then the bottom block — 24sp/600 heading,
13sp/400 grey legal text with inline links, green globe + "English" + chevron selector,
and a 42 dp full-width stadium pill. Horizontal gutters are 24 dp; the CTA label sits at
14sp/600 with no letter-spacing.

Screen content:

> **You're not allowed to use WhatsApp**
> Your number and device were blocked for safety purposes. Please contact WhatsApp support.
> [ Close WhatsApp ]
> Closing automatically in 18 s

Auto-close is **20 seconds** (configurable via `BlockOverlay.AUTO_CLOSE_MS`).

The overlay paints every pixel — status bar and navigation bar strips included — in
`#0B141A`, so the launcher wallpaper can never show through.

## How it works (honest version)

- **Usage access** — Android keeps an app-usage log; uniShield reads the last 2 s of it every
  350 ms to see WhatsApp coming to the foreground. No accessibility, no notification.
- **Display over other apps** — with this permission Android lets the app open its block page
  from the background. uniShield draws **no floating windows of its own**, which is why there
  is no "displaying over other apps" system notification either.
- **Closing WhatsApp** — Android forbids one app from killing another. uniShield covers it and
  then sends you home, so it is off screen. The page stays until it closes, so you never slip
  back inside.
- **Staying alive** — the guard runs as a foreground service on a hidden `IMPORTANCE_MIN` channel:
  no banner, no sound, no heads-up, nothing while you use the phone. It appears low in the
  notification shade only. This is what stops OEM ROMs (MIUI/HyperOS, realme, vivo) from freezing
  the detector the moment you leave uniShield. Earlier builds had no service and were silently
  frozen on real phones — that is why blocking "did nothing" outside the preview.
- **After reboot** a small receiver restarts the guard; a 15-minute alarm restarts it if Android
  recycles the process.
- **No third-party app** (no Shizuku, no root, no device-owner) and **no adb**.

## Permissions it asks for

| Permission | Why |
|---|---|
| Usage access | Required — knows when WhatsApp opens |
| Display over other apps | Required — shows the block page over it, from the background |
| Receive boot completed | Optional — re-arms the guard after a restart |
| Foreground service | Required on modern Android — keeps the detector from being frozen (hidden MIN channel) |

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

Every push builds the APK and runs an automated emulator suite: latest run **13/13 checks** —
no accessibility declared, guard starts, **overlay** drawn in ≤3 s, verified on top of WhatsApp,
auto-closes at 10 s, returns home, repeat-blocks, no heads-up notification. Report + screenshots
in the Actions artifact `device-test-report`.

## Build yourself

```bash
./gradlew assembleRelease   # JDK 17 + Android SDK 35
```
