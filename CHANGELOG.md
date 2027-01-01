# Changelog

All notable changes to the PDF Toolkit project are documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.0.0/),
and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

---

## [1.3.231] - 2027-01-01

### Fixed
- Fixed `PdfViewerViewModel.onCleared()` `IllegalStateException` (`LruCache` `sizeOf() is reporting inconsistent results!`) by no longer recycling bitmaps still held in `bitmapCache`, and stopped the cleanup coroutine from rethrowing errors (errors are now logged).
- Stopped recycling on-screen cached bitmaps on eviction/removal in `PdfViewerViewModel`, `PdfThumbnailGrid`, `MergeViewModel`, and `InteractivePreviewEngine`, preventing recycled-bitmap draw crashes (`RecordingCanvas.throwIfCannotDraw`) while keeping `recycle()` for temporary export/conversion bitmaps.
- Replaced `MemoryGuard`'s uncatchable `OutOfMemoryError` with `LowMemoryException : IOException`, mapped it before generic `IOException` in `ExceptionHandler`, moved `MemoryGuard.checkMemory` inside `try` blocks across `PdfSplitter`, `PdfMerger`, `PdfMetadataManager`, `TextExtractor`, and `PdfSecurityManager`, and surfaced clear low-memory error messages in their UI screens instead of crashes or silent empty/`0`/`false` results.
- Backed output documents with `MemoryUsageSetting.setupTempFileOnly()` and temp-file staging in `PdfSplitter` (`splitAllPages`, `splitByRanges`, `extractPages`) and `ImageConverter.imagesToPdf`, caught `OutOfMemoryError` to return `Result.failure(LowMemoryException)`, closed documents safely, and cleaned up partial outputs on failure.

---

## [1.3.230] - 2026-12-31

### Added
- Non-Latin text rendering support (PR #166 by @Claniel): watermarks, signature extras (name, localized date, initials), and viewer text annotations now fall back to Android device fonts embedded as selectable vector Form XObjects when Helvetica cannot encode characters (Cyrillic, Turkish, Greek, CJK, Hindi, Telugu, Arabic).
- Expanded JVM and instrumented test coverage (`PdfTextTest`, `NonLatinTextTest`, `PdfViewerBottomBarInsetsTest`, `PdfViewerPanMathTest`, `CameraPreviewConfigTest`, `NavigationTransitionsTest`).

### Fixed
- Fixed double-applied watermark opacity on non-Latin text by passing opaque gray to `PdfText` so `PDExtendedGraphicsState` opacity applies once, matching Latin watermarks (#166 follow-up).
- Fixed per-line embedded font duplication for multi-line non-Latin text overlays and signature extras by rendering each block in a single vector Form XObject, with CRLF/CR splitting and `fontMetrics`-derived vertical margins for Indic/Arabic scripts (#166 follow-up).
- Fixed PDF viewer edit toolbar (`AnnotationToolbar`) being hidden behind the Android navigation bar in edge-to-edge mode and avoided duplicate bottom nav insets on the floating page indicator (#164).
- Fixed zoomed vertical pan edge unwind, prevented double-scrolling during 1x→zoomed pinch transitions, and added 1:1 H/V pan parity regression tests (#141).
- Fixed Scan to PDF camera preview appearing zoomed/cropped compared with the captured photo by using `PreviewView.ScaleType.FIT_CENTER` on a black background and a shared 4:3 `ResolutionSelector` (#165).
- Fixed visual jump and flicker when opening Settings by moving main-tab bars into `MainTabScaffold` so `NavHost` stays full-screen with smooth transitions (#163).

---

## [1.3.210] - 2026-08-08

### Added
- Created `SafeLauncher.kt` extension abstraction (`safeLaunch`) to safely launch all `ActivityResultLauncher` intents.
- Centralized `ActivityNotFoundException` error handling with fallback user notifications on devices missing document providers or file managers.
- Added static release versioning architecture using `gradle.properties` as the single source of truth for `APP_VERSION_CODE` and `APP_VERSION_NAME`.

### Fixed
- Fixed potential application crashes caused by unprotected Storage Access Framework (SAF) calls when no `DocumentsUI` or compatible document provider activity is available.
- Hardened image cropping flow (`CropHelper.kt`) against missing target activity exceptions.
- Synchronized F-Droid metadata, GitHub Actions workflows, and Play Store build properties.

### Changed
- Preserved Git release tags permanently in GitHub Action workflows to support F-Droid build reproducibility.

---

## [1.3.175] - 2026-05-07

### Added
- Introduced dedicated `fdroid` product flavor maintaining 100% open-source software (FOSS) compliance.
- Integrated Tesseract OCR (`tesseract4android`) for offline text extraction in F-Droid and OpenSource flavors.
- Added feature flavor switches in `BuildConfig` for ML Kit vs. Tesseract OCR.

---

## [1.0.0] - 2026-01-15

### Added
- Initial public release of PDF Toolkit.
- Core PDF tools: Merge, Split, Compress, Convert to/from Images, Page Rotation, Watermarking, and Password Protection.
