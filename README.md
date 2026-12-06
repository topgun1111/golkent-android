# Gölkent Android

Android client for https://golkent.gamer.gd. The website remains the live source of truth. This public repository contains only the Android application and its test/build infrastructure, not the private website or its data.

- Android 10 or newer; package `tr.golkent.portal`.
- Android 15 emulator tests run in GitHub Actions before any future APK publication.
- Stable publication requires a permanent signing key, passing Android checks, and an explicit dispatch by the repository owner.

See [the Android project documentation](android-browser/README.md) for build, testing, signing and migration details.

**Continuing development in Work mode?** Read [HANDOVER_READ_BEFORE_CODE.md](HANDOVER_READ_BEFORE_CODE.md) first.
