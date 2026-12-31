# Session Handover — v1.3.230 (230)

Branch: `agent/pr166-and-fixes` (cut from `master` at `eb492c5`)
PR: #167 (to `master`) — **Merge with a merge commit (NOT squash)** so PR #166 (`b8e73fe`) shows as merged on GitHub.

Closes #164
Closes #141
Closes #165
Closes #163

---

## PR #166 Verdict

**PASS with 2 follow-up fix commits** (kept author commit `b8e73fe` by `@Claniel` via `--no-ff` merge `f1da07f`):

- Scope check: touched only `PdfText.kt`, `PdfSigner.kt`, `PdfWatermarker.kt`, `PdfViewerViewModel.kt`, and `NonLatinTextTest.kt` (no Gradle, workflows, dependencies, or network code).
- Follow-up fix 1 (`731c663`):
  - **Multi-line font duplication / file size**: Original PR created a separate `android.graphics.pdf.PdfDocument` / embedded font subset per line in `PdfViewerViewModel.kt` and `PdfSigner.kt`. Updated `PdfText` to accept `lines: List<String>` and render the entire multi-line block into **one** `PDFormXObject` (single font subset embedded per block).
  - **CRLF/CR line endings & script bounds**: Added `PdfText.splitLines` (`\r\n`, `\n`, `\r`) so CRLF doesn't fail Helvetica encoding, derived vertical margins from `paint.fontMetrics` so tall Hindi/Telugu/Arabic matras and stacked conjuncts don't clip, and replaced deprecated `setNonStrokingColor(Int, Int, Int)` with float RGB overload.
  - **Non-Latin signature extras**: Shared one `PdfText` block across name, localized date (`Locale.getDefault()`), and initials (splitting newlines in name/initials).
  - Expanded `NonLatinTextTest.kt` (Hindi `गोपनीय`, Telugu `గోప్యమైన`, Arabic `سري`, opacity parity + Form XObject alpha check, 5-line vs 1-line size check, multi-line Helvetica check, localized Russian signature date) and added pure JVM `PdfTextTest.kt`.
- Follow-up fix 2 (`f5d555b`):
  - **Watermark double-applied opacity bug**: Original `PdfWatermarker.kt` passed `Color.argb((config.opacity * 255).roundToInt(), 128, 128, 128)` to `PdfText` while `addTextWatermark` also set `PDExtendedGraphicsState` alpha to `config.opacity`. Helvetica ignored `color`'s alpha (30%), whereas non-Latin Form XObjects applied it twice (`0.3 × 0.3 = 0.09`, i.e. 9%). Fixed by passing opaque `Color.rgb(128, 128, 128)` so `PDExtendedGraphicsState` applies opacity once for both Latin and non-Latin text. Also updated `textHeight = text.height` and tiled `verticalSpacing` for multi-line watermarks.

---

## Phase 2 Bug Fixes (one commit each)

- **#164** (`7507d16`): Applied `.navigationBarsPadding()` inside `AnnotationToolbar`'s `Row` (keeping `Surface` edge-to-edge behind the bar) and avoided duplicate bottom nav inset on the floating page indicator while the edit toolbar is visible. Added `PdfViewerBottomBarInsetsTest.kt`.
- **#141** (`ff0bbbd`): Note that commit `0b9d6f0` (v1.3.225, after `#141` was opened on 2026-09-13) had already divided `listState.dispatchRawDelta` by `newScale`. Extracted `computeZoomedVerticalPan` to also guard against double-scrolling when a child already consumed the drag (first frames of `1x → >1x` pinch), unwind negative edge `offsetY` toward `0f` before scrolling back up, clamp `offsetY` on zoom-out, and skip redundant `(0f, 0f)` resets at `1x`. Added `PdfViewerPanMathTest.kt`.
- **#165** (`703b824`): Configured `CameraScreen` `PreviewView` with `ScaleType.FIT_CENTER` on a black background and a shared 4:3 `ResolutionSelector` (`AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY`) for both `Preview` and `ImageCapture` so the viewfinder matches the captured photo. Added `CameraPreviewConfigTest.kt`. (Skipped the unrelated page-reorder request mentioned at the end of #165.)
- **#163** (`4564b6d`): Moved main-tab `TopAppBar` and `BottomNavigationBar` into a per-tab `MainTabScaffold` so the outer `NavHost` fills the screen with constant bounds (preventing the instant top-bar vanish jump and bottom-bar resize stretch). Removed the unused `currentBackStackEntryAsState` observer from `AppNavigation` and configured `EnterTransition.None`/`ExitTransition.None` for tab-to-tab switches plus smooth `fadeIn` + subtle horizontal slide for `Settings` (keeping `Tools`/`Files` stationary underneath). Added `NavigationTransitionsTest.kt` and `NavigationTest.settingsScreen_opensAndNavigatesBack`.

### Left Alone / Skipped
- PR #158 — untouched.
- Feature requests #144, #122, #120 — skipped.

---

## Verification Gate (on v1.3.230 / `620eb99`)

- `bash scripts/static_analysis.sh`: **PASS** (`0 errors, 12 warnings` — all pre-existing in unrelated files)
- `./gradlew lintFdroidDebug`: **PASS** (`0 errors, 622 warnings`)
- `./gradlew testFdroidDebugUnitTest`: **PASS** (`tests=74, failures=0, errors=0, skipped=0`)
- `./gradlew assembleFdroidDebug`: **PASS** (`app-fdroid-debug.apk`, 66 MB)
- `./gradlew assemblePlaystoreDebug`: **PASS** (`app-playstore-debug.apk`, 77 MB)
- `./gradlew assembleOpensourceDebug`: **PASS** (`app-opensource-debug.apk`, 66 MB)
- `./gradlew compileFdroidDebugAndroidTestKotlin` & packaging `app-fdroid-debug-androidTest.apk`: **PASS** (`1012 KB`)
- `gradle.properties` bumped to `VERSION_CODE=230`, `VERSION_NAME=1.3.230`, `APP_VERSION_CODE=230`, `APP_VERSION_NAME=1.3.230`; `metadata/com.yourname.pdftoolkit.yml` updated to `1.3.230` (`230`); `CHANGELOG.md` updated.

---

## NOT Verified

1. **Instrumented tests on emulator (`connectedFdroidDebugAndroidTest`)**: This remote Linux VM has no `/dev/kvm` and no `vmx`/`svm` CPU flags. Booting an API 30 `x86_64` AVD with TCG software emulation (`ANDROID_I_WANT_MY_TCG=yes`) caused `system_server` watchdog restart loops (load average 14.65; `cmd: Can't find service: package`), so `NonLatinTextTest` and `NavigationTest` could **not** execute at runtime.
2. **PR #166 runtime rendering & text selection**:
   - Pixel-level opacity parity between Latin and Cyrillic 30% watermarks in Android `PdfRenderer` / Poppler.
   - Visual glyph shaping, clipping, and text-selection/copy order for **Hindi** (`गोपनीय`), **Telugu** (`గోప్యమైన`), and **Arabic** (`سري`) — especially RTL BiDi ordering and Indic conjunct ToUnicode extraction in Skia's PDF backend.
   - Multi-line non-Latin text annotation output file size on device (verify 1 font subset embedded per block, not N×).
   - Non-Latin signature name + localized non-Latin date rendering and placement.
3. **On-device visual & gesture verification** for **#164** (Android 17 3-button & gesture nav bars), **#141** (real touchscreen H/V pan parity when zoomed), **#165** (Motorola Edge 70 Fusion camera preview vs captured photo), and **#163** (Settings open/close animation smoothness at 120 Hz / 60 Hz).
4. **Release R8 / Play Store signing**: Not run in the local verify gate (check GitHub Actions `PlayStore Release Build Check` on PR #167 before merging).
5. **Draft release APK**: Debug APK (`fdroidDebug`, unsigned for release) is attached to a draft release for phone sideload testing; `deploy.yml` has NOT run.

---

## Phone Test Steps

1. **Install** the debug APK from the draft release (`app-fdroid-debug.apk`). It installs side-by-side with the production app (`com.yourname.pdftoolkit.debug`).
2. **PR #166 — Watermark opacity parity**:
   - Apply a 30% opacity text watermark with Latin text (`SAMPLE`, rotation 45° or 0°) to a PDF.
   - Apply a 30% opacity text watermark with Cyrillic (`ОБРАЗЕЦ`), Turkish (`GİZLİ`), Hindi (`गोपनीय`), Telugu (`గోప్యమైన`), and Arabic (`سري`).
   - Open both in the viewer and verify Cyrillic/non-Latin darkness visually matches Latin (should NOT look faint/washed-out at 9%).
3. **PR #166 — Rendering & selection (Hindi / Telugu / Arabic)**:
   - Inspect the watermarked PDFs closely for unclipped matras/diacritics and proper shaping/joining.
   - Long-press and select/copy the text in PDF Toolkit and in another PDF reader (e.g., Adobe/Chrome/Drive) to verify selectable text matches logical reading order.
4. **PR #166 — Multi-line text annotation & file size**:
   - Open a small PDF → Edit → Text tool → paste a 5-line Cyrillic/Hindi/Telugu/Arabic block → Save.
   - Reopen and verify all 5 lines appear cleanly spaced and readable, and compare file size against a 1-line annotation (should stay roughly similar, not ~5× bigger).
5. **PR #166 — Non-Latin signature name & date**:
   - Open Sign PDF → draw a signature → enable Name (`Иван Петров` or Hindi/Telugu/Arabic name) and Date (ideally test with device language set to Russian/Hindi/Arabic) → Save and verify both render cleanly below the signature.
6. **#164 — Edit toolbar above nav bar**:
   - On 3-button navigation (and gesture navigation), open a PDF → tap Edit → confirm `AnnotationToolbar` buttons sit completely above the system navigation bar and are easy to tap (in both portrait and landscape), and the page indicator doesn't jump awkwardly.
7. **#141 — Zoomed H/V pan parity**:
   - Open a multi-page PDF and a wide/landscape plan PDF. Pinch-zoom to ~2.5×–3× and double-tap zoom.
   - Drag diagonally and alternating horizontal/vertical: confirm vertical and horizontal move at the same 1:1 speed with your finger, pinching from 1× doesn't jump, and hitting the bottom edge then dragging down unwinds smoothly without a blank dead band.
8. **#165 — Scan preview matches photo**:
   - Open Scan to PDF → Camera. Confirm the live preview shows the full 4:3 frame (black letterbox bars on tall screens, no heavy crop/zoom). Capture a page with text near all four edges and confirm the captured image matches the preview framing.
9. **#163 — Settings transition**:
   - From both `Tools` and `Files` tabs, tap the Settings gear icon and press Back several times. Verify the top/bottom bars don't jump or vanish abruptly and the slide/fade transition is smooth with no flicker.

---

## Merge & Deploy Instructions (After `SHIP`)

1. Wait for all CI checks on PR #167 to pass.
2. Merge PR #167 using **Create a merge commit** (do **NOT** squash-merge or rebase-merge) so PR #166's commit (`b8e73fe`) remains in history and PR #166 shows as merged.
3. Monitor the resulting `deploy.yml` run on `master` (version `1.3.230`, code `230`).
4. Note: `v1.3.230-debug` is a temporary draft release for sideload testing; delete or ignore it after `deploy.yml` publishes the signed `v1.3.230` release.
