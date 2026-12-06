# Notes

- The adb command in the README/app uses `me.unishield.lock` — the GitHub Actions
  workflow in this repo builds the same package id, so the command matches every artifact.
- The "fake WhatsApp" APKs in `.test/` are **test stubs only**. They claim the package
  names `com.whatsapp` / `com.whatsapp.w4b` so the automated device test can prove the
  block logic on a real emulator. They are never shipped to users.
- Device-owner can only be set on a phone with zero accounts (or via a factory reset).
  The app shows this instruction on the main screen.
- The "banned" screen is a local prank screen on **your own** device; it performs no
  network calls and contains no real ban data.
