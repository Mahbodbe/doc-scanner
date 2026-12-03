# DocScanner

A fast, lightweight Android document scanner built with **Kotlin**, **Jetpack Compose**, **ML Kit Document Scanner**, and **CameraX**.

## Features
- **Smart Scan (ML Kit):** Auto-crop, perspective correction, multi-page capture, and gallery import.
- **Batch Mode (CameraX):**
  - **Auto Batch:** Live 4-corner document detection with configurable auto-capture timer (`2s`, `3s`, `5s`) — only snaps when a document is in frame.
  - **Manual Batch:** Continuous shutter mode with per-page delete strip until you tap Done.
- **Image Filters & Rotation:** `Original`, `Magic Color`, `Grayscale`, `B&W`, `Contrast`, and 90° rotation.
- **PDF Export & Sharing:** Export multi-page PDFs to `Downloads/DocScanner` or any custom folder, and share as PDF or individual JPG images.
- **Themes & Colors:** `System`, `Light`, `Dark`, and pure `AMOLED` modes with customizable accent colors (`Teal`, `Purple & Gold`, `Emerald`, `Crimson`, `Ocean Blue`, `Amber`, `Black & White`).
