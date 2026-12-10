# Rongon's PDF Reader

A clean Android app to **find, organize, read and print** every PDF on your phone.

## Download the app

1. Open the **[Releases](../../releases/tag/latest)** page of this repo.
2. Download **Rongons-PDF-Reader.apk** on your phone.
3. Open it and allow "Install unknown apps" if Android asks.

The APK is built automatically by GitHub Actions every time the code changes
(see the **Actions** tab).

## Features

### Library
- Finds **all PDFs on the phone** (internal storage, WhatsApp, Telegram, Downloads, SD card).
- **Auto-arrange**: group PDFs by source (WhatsApp, Downloads, Documents…), by date, or by your folders.
- Sort by date, name or size. Search by name. Pull down to scan again.
- Tabs: All PDFs, Folders, Favourites, Recent.

### Folders
- Create your own folders with a name and colour.
- **Hold a PDF** to get options: Open, Print, Move to folder, Remove from folder,
  Add to favourites, Share, Select multiple, Details.
- Select many PDFs and move them together.
- Hold a folder to rename, recolour or delete it (your PDF files are never deleted).
- Auto-arranged folders are made for you from where each PDF came from.

### Reader
- Smooth page-by-page reading, pinch to zoom, double-tap to zoom.
- Go to page, share, print from the reader.
- Can open PDFs from other apps ("Open with").

### Printing (customized)
- Print all pages, the current page, or chosen pages (for example `1-5, 8, 11-13`).
- Print only odd or only even pages.
- **Manual two-sided printing for non-duplex printers**:
  1. The app prints the front sides first.
  2. You put the printed pages back into the printer.
  3. The app prints the back sides.
  Options: reverse back order, reverse front order, blank back for the last sheet.
- Paper size (A4, Letter, Legal), quality (150/200/300 dpi), black & white,
  fit to page, auto-rotate.
- Printer and copies are chosen in Android's print screen (works with any printer
  that has an Android print service, e.g. HP, Canon, Epson, Brother, Mopria).

## Permissions
- **All files access** (Android 11+) or **Storage** (Android 10 and older) – only used
  to find and read PDFs. Nothing is uploaded anywhere.

## Build it yourself
Requires JDK 17 and the Android SDK.

    gradle assembleRelease

The APK will be in `app/build/outputs/apk/release/`.

Tech: Kotlin, Jetpack Compose, Material 3, Android PdfRenderer and PrintManager.
