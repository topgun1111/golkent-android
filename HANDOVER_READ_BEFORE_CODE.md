# READ BEFORE CODE — Gölkent Android handover

Last checked: 2026-12-06. Continue in Work mode from this document and the current repository, not from assumptions about the earlier chat. This is the single continuation plan; update it as milestones complete.

## Target and boundaries

- Repository: https://github.com/topgun1111/golkent-android (public), branch main.
- Live website: https://golkent.gamer.gd/portal.php. Private PHP website repository: topgun1111/site. Do not expose or copy its history, data, credentials, or deployment files into this public repository. Do not modify or deploy the PHP website unless separately authorized.
- Android project: android-browser/. Application ID tr.golkent.portal; min SDK 29, target 34, compile 35; Java 17, AGP 8.7.3, Gradle 8.9. Keep existing ID, features and compatibility; assess target SDK changes independently.
- The Android app is a thin native WebView client for the live website, not a replacement backend. Website changes should work without APK updates. Native features support downloads, file picker, camera permission, printing, sharing and clipboard. Strict HTTPS origin; external links open externally; no SSL bypass or embedded secrets.
- Owner works primarily from Android. Prefer GitHub Actions for build/test/sign/release. Releases only, no stored Actions artifacts. Checkpoint commits at least every 15 minutes of active implementation; avoid unnecessary builds and separate roadmap documents. Keep incomplete changes off main; don't release unverified builds. Apply repository-wide engineering guidance if AGENTS.md appears.

## Verified baseline

- Last code commit before this handover: 9c40a048a90a16a9213853d5289354103ab65a74.
- Version: 1.0.1 (versionCode 2), with eight-character commit suffix.
- Latest successful standalone CI: https://github.com/topgun1111/golkent-android/actions/runs/47561381839. Checked via job logs: debug compilation and lint successful, 2 Python patch tests passed, 1 Android 15 instrumentation test passed, debug APK signature verified. Signed-candidate step skipped. Earlier run 47560551539 failed at KVM access, not compilation; current workflow handles missing KVM by attempting software emulation while still requiring tests.
- No standalone Releases exist as of this check. No production APK has been signed or published.
- User reported that the original app worked. Last published fallback is the older debug APK from the private site repo: https://github.com/topgun1111/site/releases/download/golkent-android-test-2dec210e/Golkent-test.apk (requires authorized GitHub login). It passed emulator CI run 47558469837. Preserve it until a replacement is verified.
- Do not interpret CI success as physical-phone verification or claim that authenticated website functions or live APK updates have been tested.

## Parts and next actions

| Part | State | Scope / acceptance |
|---|---|---|
| 01 | Incomplete: configuration prepared | Permanent signing and versioning. Complete signing setup securely, verify certificate and installation path. |
| 02 | Complete | Separate public Android repo; private website unchanged. |
| 03 | In progress | Partial update client, UI, patch generator implemented; unit tests pass. Finish release producer, verify exact-source patches, full fallback and installation end-to-end. |
| 04 | Parts 04–07 branch CI passed | Preserve current page, login, scroll, history through folding, backgrounding and process recreation. Avoid restoring sensitive token URLs to logs or external storage; don't promise recovery of unsaved website forms after process death. |
| 05 | Parts 04–07 branch CI passed | Browser navigation/popups, zoom, full-screen video, external links and JS dialogs; preserve site behavior. |
| 06 | Parts 04–07 branch CI passed | Robust normal and blob download management; progress, speed, ETA, cancel, failures and safe cleanup. |
| 07 | Parts 04–07 branch CI passed | File/multi-file/folder picker, camera capture and gallery; test actual upload compatibility. |
| 08 | Implemented; device checks pending | Android printing/PDF, clipboard, sharing, open downloaded files and notifications. |
| 09 | Implemented manual recovery; device checks pending | Connection changes, safe retries and network recovery; never automatically replay unsafe form submissions. |
| 10 | Implemented adaptive native chrome; foldable checks pending | Compact Lumen-style UI, theme handling, responsive/foldable layouts. |
| 11 | Implemented redacted summary and share | Redacted diagnostics screen/export; no student data, tokens, credentials or full sensitive URLs. |
| 12 | Pending | Comprehensive runtime regression/security/performance tests and authorized production publication. |

Proceed sequentially, preserving the working app. For independent low-risk work, Part 04 can be staged while waiting for signing setup, but do not falsely mark Parts 01/03 complete.

## Signing and release blocker (address first)

- No permanent signing key has been verified in this repository. Existing configuration reads GOLKENT_KEYSTORE_BASE64 and GOLKENT_KEYSTORE_PASSWORD through GitHub Actions secrets; keystore PKCS12 alias golkent, same store/key password. Build workflow manual input signed_candidate builds/lints a signed APK, verifies the signature and generates update manifest without publication.
- Use authorized Work/CLI access if available to configure secrets without exposing their values. If a key already exists, verify it before generating another. If none exists, establish a dedicated long-lived key, secure backup and secret storage with owner approval when necessary. Never commit a keystore/password, print it, place it in public artifacts, or put credentials into the app. Do not create a disposable signing key every run.
- Initial installed APK was debug-signed on an ephemeral runner. A permanent release key likely differs: do not promise in-place upgrade from that debug APK. Inform user of the possible one-time uninstall/reinstall and loss of local login/state; only user decides to uninstall. Future releases must maintain the same package and signing certificate.
- The CI workflow is read-only. The separate owner-triggered release workflow grants contents: write to its release job and requires the PUBLISH confirmation on main. Release tags vMAJOR.MINOR.PATCH, signed Golkent.apk, update.json and smaller verified .crp patches. Reject duplicate/non-increasing version codes, mismatched certificates and existing immutable release assets. Use GitHub Releases only. Verify the exact signed candidate and update/install path; do not treat debug tests alone as complete release validation. Obtain approval for production publishing if not already authorized.
- Generate patches from up to five verified previous compatible signed release APKs, not the old debug release. Validate old manifests, source hashes, package, version and certificate. Reconstruct and verify each patch byte-for-byte before publishing. On first stable release, patches can be empty. Prefer a partial update on every network type, with full fallback. No GitHub token required for public release checks.

## Important source map

All paths below relative to repository root:
- .github/workflows/android-browser.yml: CI, Android SDK setup, KVM/software fallback, emulator test gate and manual signed-candidate step.
- android-browser/version.properties, app/build.gradle: version and signing (app/build.gradle is inside android-browser).
- android-browser/app/src/main/AndroidManifest.xml: permissions, package installer FileProvider, activity.
- android-browser/app/src/main/java/tr/golkent/portal/MainActivity.java: browser, history, menus, lifecycle, download handler, native bridge, printing, camera/picker.
- Same package: UpdateClient.java (public GitHub release API, validated manifest, bounded HTTPS downloads, APK identity/hash/signature checks), ApkPatch.java (CRP1 patch application), UpdateUi.java (dialog, changelog, partial/full fallback, progress, installer permission, process-lifetime worker).
- android-browser/app/src/main/assets/bridge.js: document-start trusted-origin bridge for JS blob exports, clipboard and print; chunked base64. Blob exports limited to 256 MiB.
- android-browser/app/src/androidTest/java/tr/golkent/portal/PortalRuntimeTest.java: synthetic page, JS/DOM storage, trusted-origin bridge, actual Downloads byte validation, external-origin isolation. No real school data mutations.
- android-browser/tools/make_update.py, test_update.py: CRP1 patch and manifest generation, Python round-trip tests.
- android-browser/tools/emulator-test.sh, summarize-tests.py: connected tests and reporting.
- android-browser/README.md: existing technical notes and signing instructions.

## Test gaps / risks

- Update client is implemented but not tested against actual signed stable release. Updater currently survives activity recreation only while process lives. Process death restarts downloads. Future work should improve progress UI, cancellation, timeout/error states and resilient install flow; distinguish absence of releases from up-to-date status.
- Existing test validates one synthetic instrumentation scenario; extend tests for Java patch application, malformed manifests/patches, signature mismatch, cancellation, version monotonicity, navigation/state and uploads. Consider runtime verification of the actual signed release build and upgrade across versions.
- Verify live login, JPG homework reports, gallery ZIPs, file selection/folder uploads, printing, clipboard, video and camera on authorized test data/physical phone. Do not make production student records part of CI. Use privacy-safe diagnostics.
- Review UI thread I/O and cleanup for blob downloads (large files, navigation, process death), browser popup lifecycle, and clipboard fallback. Avoid making security policy less strict to fix compatibility.
- Public repo contains Android client only. Keep private website repository unchanged. No unrelated FTP changes.

## Continue workflow

1. Read this handover, root README, android-browser/README.md and any applicable AGENTS.md. Recheck current main, commits, Actions and releases because state may change.
2. Inspect signing status and available authorized tools without reading/printing secret values. Resolve the signing/release gate or report the exact blocker. Do not fabricate successful signing or releases.
3. Complete Part 03 producer and tests, then Part 04 onward. Use working branch and coherent checkpoints, run tests before merging completed work, update this document and existing README only. Preserve fallback APK. Report actual links, commit, tests, limitations and next step.
4. Standard local commands from android-browser: gradle :app:assembleDebug :app:lintDebug; python3 tools/test_update.py; gradle :app:connectedDebugAndroidTest with emulator connected. CI handles SDK setup and emulator. Avoid running paid services or changing production credentials without authorization.

### Suggested Work-mode prompt

Continue topgun1111/golkent-android. Read HANDOVER_READ_BEFORE_CODE.md first, verify current CI and repository state, then continue Parts 01–12 sequentially as documented. Reuse existing code, resolve permanent signing safely, preserve the working APK and private website, test all changes, commit checkpoints, update the handover, and report verified results. Do not publish a production APK before the signing and runtime gates pass.

## Parts 04–07 branch checkpoint

Branch `parts-04-07` passed Android build, lint and emulator tests in [run 47563335568](https://github.com/topgun1111/golkent-android/actions/runs/47563335568). The continuation branch `complete-android` includes these commits. Production publication requires an explicit owner dispatch and passing signed checks.

- 04: SessionState stores only allowlisted HTTPS page paths without query or fragment and scroll offsets in private preferences; in-process WebView survives background/fold. Process-death restore reloads safe page with cookies and best-effort scroll. It does not replay POST or retain complete back stack or unsaved form contents after process death.
- 05: forward navigation, persistent text zoom (80–150%), fullscreen custom view and Back handling, renderer crash recovery. Default WebView dialogs remain; external-link and popup rules unchanged. Physical media/zoom/renderer crash checks remain.
- 06: BlobDownloads serializes MediaStore writes off UI thread; pending URI marker permits interrupted export cleanup on next start. DownloadPanel shows size/progress/speed/ETA, DownloadManager status/error code, cancel, recent normal transfers and last blob result. Normal transfers continue in Android DownloadManager. JS-generated downloads still require the page/process to remain alive; one at a time, 256 MiB limit; navigation cancels. Do not claim persistent/resumable blobs.
- 07: UploadPicker uses system document picker, MIME normalization, multi-select, camera capture with narrow FileProvider cache path, read-grant validation and callback ownership. FolderUpload uses SAF tree chooser, bounded background enumeration and reads, trusted-origin scoped messages and JS DataTransfer with relative paths. Folder limits: 256 files, 50 MiB/file, 128 MiB total, depth 16; unknown size rejected. Real provider/camera/website upload flows and memory behavior on low-RAM phones need physical checks.
- New emulator tests: safe session storage, MIME normalization, fullscreen/Back and background retention, actual bridge folder File reconstruction using mocked picker replies, existing byte-for-byte blob export and external origin isolation. The folder bridge test does not exercise Android SAF UI/provider or server uploads.
## Parts 03 and 08–12 continuation

- The candidate producer now validates the signed APK against the project version and validates up to five older stable APKs against their manifests, package, version and signer. It reconstructs generated patches byte-for-byte and keeps only smaller patches. Its emulator step installs the exact signed candidate, upgrading the most recent verified base when available. These signed checks require access to the existing signing secrets or owner-authorized key setup. Candidate-only runs upload no assets. The owner-triggered release workflow publishes the tested APK and its update assets to GitHub Releases only after the checks pass.
- Parts 08–11 add opening completed downloads, copying the current portal link, a safe manual connection recovery notice, system light/dark native chrome, and a shareable diagnostics summary containing version, Android API level, WebView version, network availability and a fixed page error category. The summary contains no page titles, URLs, cookies, download names or student data. Existing normal download notifications remain managed by Android.
- The emulator suite includes Java CRP1 reconstruction and invalid source offset rejection. Live signed update behavior, authenticated site workflows and physical foldable behavior still need verification. Keep the fallback APK available. No private website or FTP changes.
