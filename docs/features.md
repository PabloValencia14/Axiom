# Axiom Features Guide

This document expands on the overview in [README.md](../README.md) with details on each area of the app, how optional integrations work, and relevant technical specifications.

---

## 1. Local library

- Organized by **All**, **Authors**, **Series**, **Collections**, **Formats**, and **Folders**.
- Reading statuses (**To read**, **Reading now**, **Read**, **Favorites**) and a **safe trash bin**.
- Search, filtering, and sorting run off the main thread to stay responsive with large libraries.
- Automatic folder scanning on app resume (throttled to once every 30 s; manual refresh is immediate), preserving metadata, annotations, and trash state.

## 2. Adaptive reader

- Adaptive navigation tailored for tablets and phones (`NavigationRail` on wide screens, `NavigationBar` on smartphones).
- **Single-page** and **two-page spread** modes in landscape.
- Light, dark, and high-contrast reading themes, accessible touch targets (48 dp), modular floating toolbars, and movement/rotation lock.
- Shared page bitmap cache (32–128 MiB) for faster page turns and zooming.
- Supports **EPUB**, **PDF**, **CBZ**, **TXT**, **Markdown**, **FB2**, and **DOCX**, plus explicit local conversion of **DRM-free MOBI / AZW / AZW3** to EPUB (DRM is never removed or bypassed).

## 3. Academic papers & citations

- Dedicated screen to **search scientific papers on arXiv** by title, author, or topic, filter by discipline, download the PDF with a progress indicator, and open it directly.
- **Local citation resolution** for numeric and author-year references inside academic PDFs, with a preview of the bibliography entry (indexes up to the final 80 pages / 1 M characters).
- Optional **Open full paper** action from a citation: queries only the title or identifier (arXiv/DOI) on [OpenAlex](https://help.openalex.org/api/) or the public HTTPS link (100 MB limit) and never uploads the PDF you are reading.

## 4. PDF tools & scanner

- **Non-destructive page manager:** delete or reorder pages and save the result as a new copy without modifying the original file.
- **Built-in Latin OCR:** creates a searchable text layer on scanned documents (non-Latin scripts are not guaranteed).
- **Document scanner** powered by ML Kit (may download components via Google Play Services).
- **Visual PDF signatures:** places a graphic mark on a copy of the PDF. **Important:** these are visual annotations, not certificate-backed cryptographic signatures.
- **Export** content to image or text.

## 5. Comics & manga

- Dedicated section to **search comics and manga** in external catalogs.
- Chapter language filter (**Spanish**, **English**, **All**).
- Local download and direct **CBZ** reading with fixed-page controls.

## 6. Quotes, notes, journal & stylus

- Highlights, bookmarks, and notes linked to the open document, gathered in the **Quotes & notes** / **Reading journal** view.
- **Stylus handwriting** support directly over the document.

## 7. Built-in translation

- **On-device full-document translation (default):** powered by **ML Kit (Google Translate)** locally, with no per-paragraph cap once the language model is downloaded.
- In **PDFs**, rebuilds native paragraphs while preserving layout, vector graphics, images, formulas, and citations. When Type3 fonts, vertical text, transparencies, or collisions near formulas are detected, the operation is explicitly rejected without clipping text or publishing partial copies.
- **Page translation / online mode (optional):** sends text to Google Translate. An HTTP 429 error aborts export without saving incomplete results.
- Machine translation may contain errors and requires review.

## 8. Read aloud & statistics

- **Voice (TTS):** read the document aloud with clean cancellation.
- **Reading stats:** daily log, current streak, daily goals, and weekly reading-time charts.

## 9. Explore & OPDS catalogs

- Browse external **OPDS** catalogs and download books directly into your local library (4 MiB limit per catalog page).

## 10. Optional sync (Google Drive)

- Syncs using **portable snapshots (v4)** in your own Google Drive account, bound to the authorized account.
- Preserves persistent note and bookmark identities together with deletion records (*tombstones*) to prevent resurrecting deleted items across devices.
- Coalesces immediate requests for 20 s to reduce redundant traffic and writes.

## 11. Optional AI assistant

- Ask questions about the open document with **page citations**.
- Supports **ChatGPT** ([Sign in with ChatGPT](https://developers.openai.com/siwc/token-sharing-open-source), no personal API key required) and **OpenRouter** (bring your own key).
- Requests explicit consent before the first send for each document. With OpenRouter, long documents send only relevant chunks.
- Credentials and tokens are stored encrypted using **Android Keystore**.

---

## Technical limits reference

- **Maximum sizes:** documents 256 MiB · covers 8 MiB · sync snapshots 16 MiB · OPDS catalog pages 4 MiB · paper download from citation 100 MB.
- **EPUB safety:** 2 MiB per uncompressed member, 16 MiB cumulative, 10,000 entries, and 2,000 spine items.
- **Formats without a reader engine yet:** `CBR`, `DOC`, `RTF`, `DJV/DJVU`, `CHM` (recognized by the app, but not readable in this version).
