# Session Handover — v1.3.231 (231)

Branch: `fix/crashes-1.3.231` (cut from `master` at `deae9e3`)
PR: [#171](https://github.com/Karna14314/Pdf_Tools/pull/171) (base: `master`)

---

## Changes Made

### Phase 1 — Viewer & On-Screen Bitmap Recycling (`8123130`)
- **`PdfViewerViewModel.kt`**:
  - Removed manual `uiBitmapRefs.values.forEach { if (!it.isRecycled) it.recycle() }` in `onCleared()` (recycling bitmaps still in `bitmapCache` drops `byteCount` to `0` on Android ART, causing `LruCache.evictAll()` to throw `IllegalStateException: sizeOf() is reporting inconsistent results!`).
  - Updated `onCleared()` `CoroutineExceptionHandler` to log cleanup errors via `Log.e` instead of rethrowing (`else throw e`) or updating `_uiState`.
  - Removed `entryRemoved` recycling (`safeRecycle(oldValue)`) from `bitmapCache` (and explicitly typed `bitmapCache: LruCache<Int, Bitmap>`) so GC reclaims evicted/removed bitmaps instead of risking `RecordingCanvas.throwIfCannotDraw` races.
  - Preserved `safeRecycle()` for temporary export bitmaps in `saveAnnotations` raster fallback.
- **`PdfThumbnailGrid.kt`**, **`MergeViewModel.kt`**:
  - Removed `entryRemoved` recycling overrides from `thumbnailCache` (`LruCache<String, Bitmap>(100)` / `(50)`); let GC reclaim evicted thumbnails.
- **`InteractivePreviewEngine.kt`**:
  - Audit confirmed lines 88 and 122 recycled `pageBitmapCache` bitmaps from `Dispatchers.IO` while `Canvas` reads and draws them on the UI/RenderThread. Removed both `.recycle()` calls and let GC reclaim cleared/evicted bitmaps.
- **Tests** (`@Config(sdk = [34])`, verified failing before fix and passing after):
  - `PdfViewerViewModelTest.kt`: `onCleared does not recycle bitmaps or throw LruCache IllegalStateException`, `bitmapCache removal does not recycle bitmap`, `onCleared cleanup coroutine logs errors instead of rethrowing`.
  - `PdfThumbnailGridCacheTest.kt`: `thumbnailCache eviction does not recycle bitmap`.
  - `MergeViewModelTest.kt`: `thumbnailCache eviction does not recycle bitmap`.

### Phase 2 — `MemoryGuard` & Callers (`41a34d9`)
- **`MemoryGuard.kt`**:
  - Added `LowMemoryException : IOException` and changed `MemoryGuard.checkMemory` to throw `LowMemoryException` with a `"Not enough memory..."` message instead of uncatchable `OutOfMemoryError`.
  - Added `internal var freeMemoryMbProvider` for deterministic unit testing without heap exhaustion.
- **`ExceptionHandler.kt`**:
  - Mapped `is LowMemoryException` **before** `is IOException` in `getErrorMessage`, `isRecoverable`, and `getSuggestedAction`.
- **Callers (moved `MemoryGuard.checkMemory` inside `try` blocks and prevented silent `0`/`""`/`false`/`emptyList()` fallbacks)**:
  - `PdfSplitter.kt`: `splitAllPages`, `splitByRanges`, `extractPages`, `getPageCount` (`getPageCount` rethrows `LowMemoryException` instead of returning `0`).
  - `PdfMerger.kt`: `mergeItems` (restored empty-items check inside `try`), `getTotalPageCount` (already propagates outside loop's `try/catch`).
  - `PdfMetadataManager.kt`: `readMetadata`, `updateMetadata`, `removeMetadata`.
  - `TextExtractor.kt`: `extractToTextFile`, `extractToString`, `extractFromPage`, `hasExtractableText`, `searchText` (non-`Result` methods rethrow `LowMemoryException`; `getWordCount` propagates it from `checkMemory`/`extractToString`).
  - `PdfSecurityManager.kt`: `encryptPdf`, `decryptPdf` (checks `e is LowMemoryException` before password-substring matching).
- **UI screens** (display clear `"Not enough memory..."` error via `ExceptionHandler.getErrorMessage`, no crashes or silent failures):
  - `SplitScreen.kt`, `ExtractScreen.kt`, `RotateScreen.kt`, `MergeScreen.kt`, `MetadataScreen.kt` (no longer swallows `readMetadata` `onFailure`), `ExtractTextScreen.kt` (no longer misreports low memory as "No Text Detected"), `SecurityScreen.kt`.
- **Tests** (`@Config(sdk = [34])`, 6/7 failed before `ExceptionHandler` + caller fixes; 7/7 pass after):
  - `MemoryGuardTest.kt`.

### Phase 3 — OOM Hardening in Split & Image-to-PDF (`ea2712b`)
- **`PdfSplitter.kt`**:
  - `splitAllPages`, `splitByRanges`, and `extractPages` now create output documents with `PDDocument(MemoryUsageSetting.setupTempFileOnly())`.
  - Replaced `ByteArrayOutputStream` heap buffering in `splitAllPages`/`splitByRanges` with temp-file streaming in `context.cacheDir`, and staged `extractPages` in a temp file before writing to `outputStream` so OOM never leaves partial output bytes or leftover temp files.
  - Added `catch (oom: OutOfMemoryError)` returning `Result.failure(LowMemoryException(..., oom))` and safely closed documents in `finally`.
- **`ImageConverter.kt`**:
  - `imagesToPdf` now creates `PDDocument(MemoryUsageSetting.setupTempFileOnly())` inside `try`, stages to a temp file in `context.cacheDir` before copying to `outputStream`, catches `OutOfMemoryError` returning `Result.failure(LowMemoryException(..., oom))`, and closes/deletes cleanly in `finally`.
- **UI cleanup**:
  - `SplitScreen.kt`, `ExtractScreen.kt`, `ConvertScreen.kt`: close output streams with `.use {}`, delete partial `ALL_PAGES` files on failure, and delete local or SAF (`DocumentsContract.deleteDocument`) output files on failure/exception.
- **Tests** (`@Config(sdk = [34])`, 4/5 failed before fix with uncaught `OutOfMemoryError`; 5/5 pass after):
  - `SplitAndImageOomTest.kt`.

### Release Bump (`1.3.231` / `231`)
- `gradle.properties`: `VERSION_CODE=231`, `VERSION_NAME=1.3.231`, `APP_VERSION_CODE=231`, `APP_VERSION_NAME=1.3.231` (`origin/master` confirmed at `deae9e3`, `v1.3.230` / `230`).
- `CHANGELOG.md`: added `[1.3.231] - 2027-01-01`.
- `metadata/com.yourname.pdftoolkit.yml`: updated `CurrentVersion: 1.3.231`, `CurrentVersionCode: 231`.
- `distribution/whatsnew/whatsnew-en-US`: updated (371 characters, under 500-character limit).

---

## Verification Results (run on code commit `ea2712b`)

Local environment note: `repo.maven.apache.org` returned HTTP 429 on this VM, so a local-only Gradle init script (`~/.gradle/init.d/maven-mirror.gradle`, outside the repo) redirected Maven Central and Robolectric artifact fetches to `https://maven-central.storage-download.googleapis.com/maven2/`.

| Command | Result | Details |
| --- | --- | --- |
| `./gradlew testFdroidDebugUnitTest` (baseline on `master`) | **PASS** | 74 tests completed, 0 failures (confirmed via Gradle exit 0 after mirror setup) |
| `./gradlew testFdroidDebugUnitTest` (after Phases 1–3) | **PASS** | `tests=91, failures=0, errors=0, skipped=0` (+17 new tests) |
| `./gradlew lintFdroidDebug --continue` | **PASS** | `0 errors, 623 warnings, 33 info` (no errors; vs `622 warnings` recorded on `master` in v1.3.230 handover) |
| `./gradlew :app:assembleFdroidDebug :app:assemblePlaystoreDebug` | **PASS** | `app-fdroid-debug.apk` (66 MB), `app-playstore-debug.apk` (77 MB) |
| `./gradlew :app:assemblePlaystoreRelease` (unsigned, R8 full mode) | **PASS** | `pdftoolkit-playstore-v1.3.230.apk` (55 MB; 3 pre-existing Apache POI R8 unreachable-method warnings) |
| `bash scripts/static_analysis.sh` | **PASS** | `0 errors, 13 warnings` (`PdfSplitter.kt` no longer warns for missing OOM catch; vs `12 warnings` on v1.3.230 handover) |
| `test.yml` `Canvas(bitmap)` crash-pattern grep | **PASS** | No unguarded `Canvas(bitmap)` calls |

---

## NOT Verified

1. **Robolectric reproduction of `LruCache` `IllegalStateException` on recycled bitmaps**: Verified directly on Robolectric 4.11.1 (SDK 34) that `Bitmap.byteCount` stays `400` after `bitmap.recycle()` (`before=400 after=400`) rather than returning `0` as on Android ART. Unit tests therefore guard the root cause directly (`!bitmap.isRecycled` after `onCleared()`, removal, and eviction) rather than triggering the ART `sizeOf()` mismatch exception.
2. **Runtime / on-device testing & instrumented tests (`connectedFdroidDebugAndroidTest`)**: No physical device or KVM-accelerated emulator is available in this remote Linux VM.
3. **`fdroid rewritemeta`**: `fdroid` CLI is not installed on this VM; only `CurrentVersion` and `CurrentVersionCode` values were edited to keep canonical YAML formatting intact.
4. **Release builds with version `1.3.231` bumped & Play Store signing**: Verification ran on `ea2712b` before the `gradle.properties` bump (unsigned R8 build). Check PR #171 CI after push for `1.3.231` builds.

---

## Open Crashes & Follow-Up Findings

### Phase 4 — Unconfirmed Crashes (no stack traces provided; NOT guess-fixed)
- **`TextRangeKt.packWithCheck`**: Open — no stack trace provided.
- **`Constraints.bitsNeedForSize`**: Open — no stack trace provided.
- **`LayoutNodeSubcompositionsState.subcompose`**: Open — no stack trace provided.
- **`SkSurface::getCanvas` SIGSEGV**: Open — no stack trace provided.
- **`RecordingCanvas.throwIfCannotDraw`**: Partially mitigated / open — no stack trace provided. Phase 1 fixes the recycled-bitmap cache paths in `PdfViewerViewModel`, `PdfThumbnailGrid`, `MergeViewModel`, and `InteractivePreviewEngine`, which covers this crash **only** if caused by a recycled bitmap from those caches.

### Additional Audit Notes (left untouched — outside task scope)
- `ScanToPdfScreen.kt:497` and `DocToPdfScreen.kt:195` still call `.recycle()` on the previous single preview bitmap right before replacing the state reference while Compose may still draw it.
- `PdfViewerViewModel.kt:522` throws `OutOfMemoryError` directly when `_annotations.value.size > 500` (outside `MemoryGuard`).
- `PdfViewerViewModel.kt:1140` creates `destDoc = PDDocument()` in `saveAnnotations` without `MemoryUsageSetting.setupTempFileOnly()`.
- `PdfSecurityManager.kt` (`encryptPdf`, `decryptPdf`, `isEncrypted`, `validatePassword`) calls `PDDocument.load(inputStream)` without `MemoryUsageSetting.setupTempFileOnly()`.

---

## Phone Verification Checklist

- [ ] **Open and exit a PDF repeatedly**: Open several PDFs (small and large), scroll briefly, and navigate back 10+ times; confirm no crash in `onCleared()` or `RecordingCanvas.throwIfCannotDraw`.
- [ ] **Scroll 100+ pages**: Open a 100+ page PDF and fling rapidly up/down in the viewer (and in Split/Extract/Rotate thumbnail grids); confirm smooth scrolling with no recycled-bitmap crash.
- [ ] **Merge 50+ pages**: Select PDFs/images totaling 50+ pages, switch to Page View, scroll thumbnails, reorder, and merge; confirm completion (or a clean `"Not enough memory"` dialog under memory pressure, with no crash or partial file).
- [ ] **Split a large PDF**: Test both **All Pages** and **Extract Range / Specific Pages** on a large PDF; confirm valid outputs and clean error + no leftover partial files if cancelled/low on memory.
- [ ] **Convert many large photos**: Select many high-resolution camera photos in **Images to PDF** and convert (both default folder and custom SAF location); confirm success (or a clean `"Not enough memory"` dialog with no crash and no 0-byte/partial output).
- [ ] **Low-memory error UX** (if reproducible via low-RAM device/background apps): Confirm Split, Extract, Rotate, Merge, Metadata, Extract Text, and Security show a clear `"Not enough memory"` message rather than crashing or showing `0 pages` / `"No Text Detected"` / blank state.
