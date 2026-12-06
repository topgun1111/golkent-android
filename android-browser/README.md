# Gölkent Android browser

Independent Android WebView client for the live HTTPS portal. Android 10+, application ID tr.golkent.portal. No FTP credentials or PHP/student data are bundled. The website remains the source of truth; website updates apply without APK updates.

Supports same-origin navigation and popups, persistent cookies, JavaScript, DOM storage, multi-file upload, authenticated DownloadManager HTTP downloads, JS-generated JPEG/ZIP/blob downloads (256 MiB limit), text clipboard fallback, system printing/PDF, external browser handoff, optional user-approved camera access, fold/orientation configuration changes.

Security: strict HTTPS origin, external sites open in browser, no SSL bypass, no general-purpose JavaScript interface, native messaging limited to the trusted main frame. No third-party cookies. The app cannot guarantee every browser-only action; folder uploads, authentication through external providers, large ZIPs, printing fidelity, camera and clipboard must be device tested. No offline caching of student records.

Build: Gradle 8.9, JDK 17, SDK 35. From android-browser run gradle :app:assembleDebug :app:lintDebug. CI builds and tests a debug APK; debug signing is not stable across clean runners. This repository does not publish unsigned or ephemeral-key builds. This is NOT the final production signing/update path. Do not distribute as a production release. Future production signing requires a persistent private keystore stored in GitHub Actions secrets. No FTP deployment changes.

## Emulator gate
CI starts an Android 15 (API 35) x86_64 emulator on Ubuntu with KVM acceleration, then runs connectedDebugAndroidTest before any future release. Tests use a synthetic HTML fixture, not authenticated production pages; the normal startup may request the public portal. The test checks the activity, WebView JavaScript, DOM storage, trusted-origin native bridge, and blob file export to Downloads with byte-for-byte validation. Test results are summarized in the Actions job; failures prevent publishing. No test artifacts are uploaded. Physical-device, foldable, camera, picker and real authenticated workflows still require manual verification. To run locally with an emulator connected: gradle :app:connectedDebugAndroidTest.

## Standalone repository migration — Parts 01–02 preparation
Standalone repository: topgun1111/golkent-android. Only the Android project and its CI workflow were copied; the private website, its history, deployment workflows, PHP, data, and secrets were excluded. The existing working debug APK remains in the private site repository.

Version information lives in version.properties. The first permanently signed candidate is 1.0.1 / version code 2, with commit suffix. Increase version code for every published APK. The Android application ID stays tr.golkent.portal. The original APK was debug-signed with an ephemeral key; a new permanent signing key cannot update that APK in place. Keep the old APK until a migration decision is made, and expect a one-time uninstall/reinstall if signatures differ.

Generate a new dedicated PKCS12 key on a trusted local device, keep an encrypted offline backup, and never commit it. Use the same store and key password with alias golkent:
```sh
keytool -genkeypair -storetype PKCS12 -keystore golkent-release.p12 -alias golkent -keyalg RSA -keysize 3072 -validity 10000 -dname "CN=Golkent Android"
base64 < golkent-release.p12 | gh secret set GOLKENT_KEYSTORE_BASE64 -R topgun1111/golkent-android
gh secret set GOLKENT_KEYSTORE_PASSWORD -R topgun1111/golkent-android
```
GitHub Actions runs the emulator gate on main. Manual signed_candidate runs additionally compile and verify a permanently signed release APK; production publication uses a separate owner-triggered workflow. Versioning and signing configuration have been migrated. Permanent signing verification still requires the repository signing secrets. The prior working emulator build was run 47558469837.

## Part 03 — update client preparation
The More menu now checks public stable GitHub releases using a versioned update.json manifest. Reused the Chat Resume CRP1 patch format with exact source hash, download size/hash, reconstructed APK, package/version and signing certificate checks. Supports partial updates on Wi-Fi and mobile data, byte progress, automatic full fallback, Android installation permission and user confirmation. Work survives activity recreation while the process lives; process death requires restarting the download. No credentials in the APK. The candidate workflow verifies earlier stable APKs and builds the manifest and smaller verified patches, then installs and launches the exact signed candidate on the emulator. Stable publication and live updater verification still require signing setup and an explicit owner dispatch. No stable release exists yet, so the updater cannot be end-to-end tested. CI runs patch round-trip tests and attempts software emulation if KVM is unavailable; neither gate is bypassed.

## Parts 04–07 (development branch)
Safe page/scroll restoration, text zoom, fullscreen video, renderer recovery, native download panel, background disk writes for blob exports, cancellation, SAF multi-file/camera and bounded folder selection. The website is unchanged. Full browser back history and unsaved form entries are not persisted after process death. Folder selection reconstructs File objects in WebView memory; limits are 256 files, 50 MiB each, 128 MiB combined. Native picker/provider and authenticated upload tests require real device verification. See root handover for verification status.


## Android controls and diagnostics

The download panel can open finished system downloads and the latest in-process web export. The More menu offers link copying, printing and a shareable diagnostics summary with runtime versions and connection/error status. The native toolbar and dialogs follow the system light/dark theme. If a page fails to load, the recovery notice can retry an allowlisted GET or return to the portal home. Returning online does not automatically resend forms.


## Stable publication

From GitHub Actions on the main branch, first run **Golkent Android build and emulator tests** with the signed-candidate option after configuring the signing secrets. To publish, the repository owner runs **Publish Golkent Android stable release** and types `PUBLISH`. Debug and signed checks run before the workflow creates the release and uploads its assets. The signed candidate installs over the last compatible stable release on the emulator when one exists. Verify authenticated school workflows on a phone with authorized test data before distributing the APK. If a draft release remains from an interrupted publish, inspect its tag and files before retrying.
