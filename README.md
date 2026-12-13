# AtlasFM
Android file manager: Kotlin + Compose UI, Rust `.so` core (search, archives, dupes, cleanup).

Build: `cargo install cargo-ndk && gradle assembleDebug -Prust` (needs NDK + rust android targets).
CI: push to GitHub; `CI` builds debug APK. Tag `vX.Y.Z` runs `Release` (signed APK/AAB, GitHub Release, optional Play internal track).

Secrets: `KEYSTORE_B64` (`base64 -w0 release.jks`), `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`, optional `PLAY_SERVICE_JSON`.
