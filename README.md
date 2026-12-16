# AtlasFM
Android file manager: Kotlin + Compose UI, Rust `.so` core (index, search, archives, dupes, junk scan, treemap, fast delete) plus a trimmed vendored copy of the Atlas Rust core (`core/atlas`).

**License: AGPL-3.0-or-later.** This app includes code from https://github.com/neondeex/atlas-filemanager. If you distribute it, publish the corresponding source under the AGPL. See `NOTICE` and `core/atlas/LICENSE-AGPL-3.0`.

Build: `cargo install cargo-ndk && gradle assembleDebug -Prust` (needs NDK + rust android targets).
CI: push to GitHub; `CI` runs Rust tests and builds the debug APK. Tag `vX.Y.Z` runs `Release`.
Secrets: `KEYSTORE_B64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`, optional `PLAY_SERVICE_JSON`.

## Atlas-backed (Rust)
Archives (ZIP, TAR.gz/bz2/xz/zst, 7Z, passwords), encrypted private vaults (Argon2 + ChaCha20-Poly1305), content search, fuzzy ranking, syntax highlighting, native converters. RAR/ISO use the app's own readers. Requires Rust 1.96+.

## Features
- Views: Grid / List / Details / Miller / Tree, per tab. Tabs, split panes (long-press a tab and drag), session restore, reopen closed tab, workspace profiles, floating drop zone.
- Search: native background index (persisted, WorkManager refresh), recursive fuzzy search with inline peek, Quick Jump, Command Palette, searchable context menu and settings, remappable hardware-keyboard shortcuts.
- Files: parallel copy with progress/cancel, atomic same-volume move, parallel fast delete, batch rename (patterns, numbering, find/replace/regex, case), drag and drop between panes/tabs/sidebar/crumbs/other apps, system clipboard.
- Preview: Quick Look pager (images with zoom, video/audio, PDF, Markdown, syntax-highlighted code, Office/EPUB/RTF, APK), radial converter wheel, quick actions ring, archives (ZIP, TAR, TGZ, 7Z, ISO, RAR) as virtual folders.
- Storage: interactive treemap, junk cleanup, duplicate finder (size → partial hash → full hash), large files, tags, password-protected folders (PBKDF2).
- Connections: Google Drive, OneDrive, Dropbox (OAuth, your own client IDs), SMB, SFTP, FTP/FTPS, WebDAV. Credentials are encrypted with the Android Keystore; saved connections auto-mount in the background.
- Themes: System, Light, Graphite, Midnight, Nord, Dracula, Rosé Pine, Glass, Atlas Ember + Theme Editor.
- Extensions: see `docs/EXTENSIONS.md`.

## OAuth setup
Register your own app and paste the client ID in Settings → Cloud client IDs.
- Google: Android client, package `com.atlas.fm`, your signing SHA-1, Drive API enabled. Redirect `com.atlas.fm:/oauth2redirect`.
- Microsoft: mobile/desktop public client, redirect `com.atlas.fm://oauth`, delegated `Files.ReadWrite.All`.
- Dropbox: redirect `com.atlas.fm://oauth`, enable `files.content.read/write`, `files.metadata.read/write`.
