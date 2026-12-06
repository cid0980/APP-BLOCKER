# uniShield

**Your phone, your rules.** Blocks WhatsApp and WhatsApp Business on your own Android device.

When someone tries to install or open either app, uniShield shows this screen instead:

> **ACCESS · REVOKED — Account banned**
> *This number and network address (IP) have been flagged for violating the WhatsApp Terms of Service.*

The blocked app is also actually stopped: greyed-out icon, "paused by admin" system dialog,
or hidden entirely — your choice. It survives reboots.

---

## Download

- **Direct APK:** https://github.com/cid0980/APP-BLOCKER/releases/latest/download/uniShield.apk
- **Download page:** https://cid0980.github.io/APP-BLOCKER/ (after enabling Pages once — see below)
- **Every build:** Actions → `build-apk` → artifacts → `uniShield-apk`

The APK is debug-signed so it installs directly. Android will warn "unknown app" — that's expected.

## How it works (two layers)

| Layer | Needs | What it does |
|---|---|---|
| **Tripwire** | Usage access + "Display over other apps" | Polls usage events; when WhatsApp comes to foreground, the ban page slams over it and the app is stopped |
| **Enforcement** | Device owner (one-time `adb` command) | OS-level: `setPackagesSuspended` — app icon greys out, opening shows "paused by admin", install attempts are caught and suspended immediately |

Both run inside a foreground service that restarts after reboot.
A watchdog inside the service re-applies the block every ~10 s if anything slips.

### Block modes

- **Suspend** (default) — icon stays, greyed out; app is force-stopped; system dialog appears if opened
- **Hide** — the app disappears from the launcher completely

Switch modes in the app's *Block Mode* section.

## One-time setup (10 minutes, computer needed)

1. **Phone:** Settings → About phone → tap **Build number** 7×
2. **Phone:** Developer options → enable **USB debugging**
3. Connect USB, tap **Allow** on the prompt
4. **Computer:** install [platform-tools](https://developer.android.com/tools/releases/platform-tools), then:

```bash
adb shell dpm set-device-owner me.unishield.lock/.AdminReceiver
```

You should see `Success: Device owner set to package me.unishield.lock`.

> ⚠️ **The command fails if any Google account is on the phone.**
> Settings → Passwords & accounts → remove all accounts, run the command, add the account back.
> If that's not possible (e.g. FRP-locked after reset), factory-reset and during setup skip signing in
> with Google, run the command, then sign in.

5. Open uniShield → tap any red ✗ in the STATUS list to grant those permissions
6. Tap **Start guard** — status should show `PROTECTION: LOCKED IN`

### Removing it

You said it should be deletable. A device-owner app can't be uninstalled normally, so:

- **In app:** *Remove protection* button → clears device owner, unsuspends apps, stops the guard
- **Or ADB:** `adb shell dpm remove-active-admin me.unishield.lock/.AdminReceiver` (or `adb uninstall me.unishield.lock` after)
- Without device owner, the app uninstalls like any normal app

## ✅ Tested — real device evidence

The latest automated run on a **real Android 14 emulator** passed **16/16 checks**:

| Check | Result |
|---|---|
| uniShield installs & guard service arms | ✅ |
| Tripwire detects fake WhatsApp in foreground | ✅ (logcat: `blocked app detected in foreground`) |
| Ban page launched when WhatsApp opens | ✅ |
| Device owner set | ✅ |
| WhatsApp + WhatsApp Business suspended after ownership boot | ✅ (`suspended=true` ×2) |
| Suspended app cannot reach foreground | ✅ (system blocks with `ActionDisabledByAdminDialog`) |
| Fresh install of blocked app auto-blocked | ✅ **within 2 seconds** |
| Suspension survives reboot | ✅ |
| Guard auto-restarts after reboot | ✅ |
| Ban page renders | ✅ |
| Self-test report renders | ✅ |

Proof screenshots are in [`docs/proof/`](docs/proof/): the ban page, phase-1 tripwire,
and the on-device self-test. You can verify yourself: Actions → `build-apk` → latest run →
artifact `device-test-report` contains `RESULT.txt`, screenshots and logcat.

Run the same test yourself anytime: push a commit, or trigger the workflow manually.

## What CI does on every push

Every push to `main` automatically:

1. **Builds** the APK (`build-apk` workflow)
2. **Runs a real device test** on an Android emulator (`e2e` job):
   - installs uniShield + a harmless **fake WhatsApp** stub (`com.whatsapp`)
   - Phase 1: launches the stub without device owner → asserts the ban page takes over the screen
   - Phase 2: becomes device owner → fresh-installs the stub → asserts the receiver suspends it
   - asserts a suspended app cannot reach the foreground
   - reboots the emulator → asserts suspension survives
   - captures screenshots of the ban page as proof
3. **Publishes** the APK to Releases and the download page

Check the latest run: Actions tab → `build-apk` → open the run → artifact `device-test-report`
contains `RESULT.txt` + `banpage.png`.

## Honest limits

- **iPhone is not supported.** iOS does not let any app watch, close or delete another app. No exception.
- **Factory reset removes device owner.** That's Android's escape hatch. A determined person can always
  reset the phone; this is a fence for impulse control, not a prison.
- **The "banned" screen is fiction.** It's a local prank-style screen that never contacts any server.
  Only use it on **your own phone** — faking bans/impersonating WhatsApp on someone else's device is
  harassment and can violate laws. uniShield deliberately ships this way (self-use).
- **Play Protect** may flag sideloaded apps; choose "Install anyway".
- Some OEM skins (MIUI, ColorOS, Funtouch) aggressively kill background services. If the tripwire
  layer dies, enforcement mode (device owner) still blocks the app at OS level.

## Building it yourself

```bash
./gradlew assembleRelease        # needs JDK 17 + Android SDK 35
# APK: app/build/outputs/apk/release/app-release.apk
```

The GitHub workflow does this automatically — no local SDK needed.

## Project layout

```
app/src/main/java/me/unishield/lock/
  MainActivity.kt     — setup + status UI
  GuardService.kt     — tripwire service (usage polling + overlay + self-heal)
  InstallReceiver.kt  — catches installs/updates, suspends immediately
  BootReceiver.kt     — restarts guard after reboot
  BanPageActivity.kt  — full-screen "banned" page
  Blocker.kt          — suspend/hide logic in one place
  AdminReceiver.kt    — device admin component
.test/                — fake WhatsApp stub + e2e script used by CI
docs/index.html       — download page (GitHub Pages)
```

## Legal / ethics

Built for the repo owner to lock their **own** device. Do not install on a device you don't own,
or use the fake "banned" screen to impersonate WhatsApp to other people.
No real ban data, IP lookups, or phone-number checks exist in this app.
