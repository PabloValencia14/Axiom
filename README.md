<div align="center">

<img src="app/src/main/res/drawable-nodpi/axiom_launcher_mark.png" alt="Axiom logo" width="112" />

# Axiom

**Open-source Android reader for books, comics, and academic papers.**

Local library and reading progress · EPUB, PDF, CBZ, DOCX, FB2, TXT/MD, and MOBI conversion · Stylus annotations · Bibliographic references · On-device OCR and translation · Optional AI assistant.

<p>
  <a href="https://github.com/PabloValencia14/Axiom/releases/latest">
    <img src="https://img.shields.io/badge/release-v1.5.17-1d4ed8?style=flat-square" alt="Release 1.5.17" />
  </a>
  <a href="LICENSE">
    <img src="https://img.shields.io/badge/license-AGPL--3.0--or--later-2563eb?style=flat-square" alt="License AGPL-3.0-or-later" />
  </a>
  <img src="https://img.shields.io/badge/Android-7.0%2B%20(API%2024)-3ddc84?style=flat-square&logo=android&logoColor=white" alt="Android 7.0+" />
  <img src="https://img.shields.io/badge/Kotlin-Jetpack%20Compose-7f52ff?style=flat-square&logo=kotlin&logoColor=white" alt="Kotlin and Jetpack Compose" />
</p>

<p>
  <a href="#features">Features</a> ·
  <a href="#screenshots">Screenshots</a> ·
  <a href="#installation">Installation</a> ·
  <a href="#data-and-privacy">Privacy</a> ·
  <a href="#documentation">Documentation</a> ·
  <a href="#contributing">Contributing</a> ·
  <a href="#license">License</a> ·
  <a href="#trademarks-and-forks">Trademarks &amp; forks</a>
</p>

</div>

---

Axiom prioritizes local-first storage, comfortable reading on **tablets and smartphones**, and technical precision for scientific and literary PDFs.

## Features

- **Local library:** organize your books by *All*, *Authors*, *Series*, *Collections*, *Formats*, and *Folders*, with search, filters, reading statuses (*To read*, *Reading now*, *Read*, *Favorites*), and a safe trash bin.
- **Adaptive reader:** tailored experience on both tablets and phones, single-page or two-page spread view, light/dark themes, modular floating controls, and rotation lock.
- **Academic papers:** search **arXiv** by title, author, or topic, download PDFs directly, resolve citations and bibliographies locally, and optionally open public papers via **OpenAlex / arXiv / DOI**.
- **PDF tools & scanner:** non-destructive page management on a copy, document scanner, searchable Latin OCR, text/image export, and visual graphic signatures.
- **Comics & manga:** catalog search, chapter language filtering (Spanish/English/all), and direct **CBZ** reading.
- **Quotes, notes & stylus:** highlights, bookmarks, a reading journal linked to each book, and handwriting with a stylus.
- **Built-in translation:** **on-device** full-document translation (ML Kit) after downloading the language model — preserving PDF layout — plus an optional online mode.
- **Read aloud & stats:** text-to-speech (TTS), session log, reading streak, daily goals, and weekly charts.
- **Explore (OPDS):** browse and download books from external OPDS catalogs.
- **Optional sync & AI:** **Google Drive** backup and a page-cited Q&A assistant via **ChatGPT** or **OpenRouter** (with explicit per-document consent).
- **Free & open source:** licensed under `AGPL-3.0-or-later`, with no ads or subscriptions.

See the [detailed features guide](docs/features.md) for how each module works and its technical details.

## Screenshots

### Tablet (landscape)

| Home | Library |
| :---: | :---: |
| <img src="docs/assets/tablet-home.png" alt="Axiom Home on landscape tablet" width="100%" /> | <img src="docs/assets/tablet-library.png" alt="Axiom Library on landscape tablet" width="100%" /> |

| Reader (two-page spread · light theme) | Reader (two-page spread · dark theme) |
| :---: | :---: |
| <img src="docs/assets/tablet-reader-light.png" alt="Axiom Reader light theme on landscape tablet" width="100%" /> | <img src="docs/assets/tablet-reader-dark.png" alt="Axiom Reader dark theme on landscape tablet" width="100%" /> |

| Quotes & notes | Reading stats |
| :---: | :---: |
| <img src="docs/assets/tablet-notes.png" alt="Axiom Quotes and notes on landscape tablet" width="100%" /> | <img src="docs/assets/tablet-stats.png" alt="Axiom Reading stats on landscape tablet" width="100%" /> |

| Explore (OPDS & catalogs) | Settings |
| :---: | :---: |
| <img src="docs/assets/tablet-explore.png" alt="Axiom Explore on landscape tablet" width="100%" /> | <img src="docs/assets/tablet-settings.png" alt="Axiom Settings on landscape tablet" width="100%" /> |

### Smartphone

| Home | Library | Reader | Quotes & notes | Explore |
| :---: | :---: | :---: | :---: | :---: |
| <img src="docs/assets/phone-home.png" alt="Axiom Home on phone" width="100%" /> | <img src="docs/assets/phone-library.png" alt="Axiom Library on phone" width="100%" /> | <img src="docs/assets/phone-reader.png" alt="Axiom Reader on phone" width="100%" /> | <img src="docs/assets/phone-notes.png" alt="Axiom Quotes and notes on phone" width="100%" /> | <img src="docs/assets/phone-explore.png" alt="Axiom Explore on phone" width="100%" /> |

## Installation

Download the latest release from [GitHub Releases](https://github.com/PabloValencia14/Axiom/releases/latest) (requires **Android 7.0 / API 24 or later**).

### Which file should I download?

| File | When to use it |
| :--- | :--- |
| `Axiom-vX.Y.Z-universal.apk` | Works on any Android architecture; recommended if you are unsure. |
| `Axiom-vX.Y.Z-arm64-v8a.apk` | Most modern phones and tablets (smaller download). |
| `Axiom-vX.Y.Z-armeabi-v7a.apk` | Older 32-bit ARM devices. |
| `Axiom-vX.Y.Z-x86_64.apk` | Emulators and x86_64 devices. |

Verify the integrity of the downloaded file by comparing its hash against `SHA256SUMS.txt` before installing.

## Data and privacy

Axiom is **local-first**: your library, reading progress, notes, bookmarks, ink strokes, and conversations are stored on the device, and integration tokens are encrypted with **Android Keystore**. There are no trackers and no Axiom-operated servers.

| Feature | Processing | Data sent / Notes |
| :--- | :--- | :--- |
| Reading, library, notes, local citations, and OCR | On-device | Nothing sent externally. Bundled Latin OCR (non-Latin scripts are not guaranteed). |
| Document scanner | On-device (ML Kit) | May fetch components through Google Play Services. |
| Full-document translation (default) | On-device (ML Kit) | Requires downloading language models once; processes locally afterward. |
| Page translation / online mode | Remote | Sends text to Google Translate. HTTP 429 aborts export without publishing partial copies. |
| *Open full paper* from a citation | Remote (on tap) | Sends only the title or identifier (arXiv/DOI) to [OpenAlex](https://help.openalex.org/api/) or the public HTTPS link; never uploads the open PDF. Limit: 100 MB. |
| Google Drive / OPDS catalogs | Remote (optional) | Only when configured and enabled. Drive authorization is bound to the selected account. |
| AI assistant (ChatGPT / OpenRouter) | Remote (optional) | Only after explicit per-document consent. OpenRouter receives only relevant chunks for long documents. |

### Format compatibility

| Format | Status | Notes |
| :--- | :---: | :--- |
| **EPUB** | Full | Safety limits: 2 MiB/uncompressed member, 16 MiB cumulative, 10,000 entries, and 2,000 spine items. |
| **PDF** | Full | Local citations/bibliography (last 80 pages / 1 M characters), Latin OCR, native layout-preserving translation, and non-destructive editing. |
| **CBZ** | Full | Fixed-page controls (no EPUB reflow). |
| **TXT / Markdown / FB2 / DOCX** | Full | Reflowable reading and native translation (DOCX preserves structure and resources, though pagination may shift). |
| **MOBI / AZW / AZW3** | Local conversion | **DRM-free** files only; explicit conversion to EPUB via vendored `libmobi`. DRM is never removed or bypassed. |
| **CBR, DOC, RTF, DJV/DJVU, CHM** | Not implemented | Recognized by the app, but no reader engine is included in this version. |

### Known limitations

- **File limits:** documents 256 MiB, covers 8 MiB, sync snapshots 16 MiB, catalog pages 4 MiB.
- **Machine translation:** may contain errors and requires review; in PDFs, Type3 fonts, vertical text, transparencies, or collisions near formulas trigger an explicit rejection without clipping text or publishing partial output.
- **Automatic library scan:** preserves metadata, annotations, and trash state; throttled to once every 30 s on app resume (manual refresh is immediate).
- **PDF signatures:** visual mark placed on a copy; no certificate or cryptographic validation.

> [!CAUTION]
> **Privacy in issues and PRs:** do not post books, keys, databases, unredacted logs, private screenshots, or personal data.

## Documentation

- [Features guide (docs/features.md)](docs/features.md)
- [Changelog (CHANGELOG.md)](CHANGELOG.md)
- [Contributing & local build guide (CONTRIBUTING.md)](CONTRIBUTING.md)
- [Code of conduct (CODE_OF_CONDUCT.md)](CODE_OF_CONDUCT.md)
- [Security policy & private reporting (SECURITY.md)](SECURITY.md)

## Contributing

Small, focused bug fixes are the most likely to be merged quickly. For large features or architectural changes, open an issue first to agree on the approach.

- Read [CONTRIBUTING.md](CONTRIBUTING.md) before filing a bug or opening a pull request (includes build and test requirements).
- Review our [CODE_OF_CONDUCT.md](CODE_OF_CONDUCT.md).
- For security vulnerabilities, follow the private reporting process in [SECURITY.md](SECURITY.md).

## License

First-party code in this repository is licensed under the **GNU Affero General Public License v3.0 or later** (`AGPL-3.0-or-later`). See [LICENSE](LICENSE).

Third-party notices:

- `libmobi` (`app/src/main/cpp/third_party/libmobi/`) retains **LGPL-3.0-or-later** and its included notices.
- The converter and its notice retain the license stated in their source; `miniz` includes a public-domain notice.
- Gradle dependencies remain under their respective licenses.
- The `google_translate_attribution.png` badge comes from the [official Google Translate attribution pack](https://docs.cloud.google.com/translate/attribution), is kept unmodified, and is subject to its brand guidelines.

## Trademarks and forks

The AGPL license covers **source code only**. It does not grant rights to the **Axiom** name, icon, or branding.

If you distribute a fork or derivative build:

- **Use your own branding:** replace the **Axiom** name, `applicationId`, and icon in any published builds, derivative repositories, or listings.
- **Clarify that it is unofficial:** state clearly that your project is an unofficial version and is not affiliated with or endorsed by this repository.
