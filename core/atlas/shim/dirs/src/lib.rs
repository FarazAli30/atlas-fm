//! Android shim for the `dirs` API. Directories come from environment variables set by the host app
//! (`ATLAS_HOME`, `ATLAS_CONFIG`, `ATLAS_DATA`, `ATLAS_CACHE`) because Android has no XDG layout.
use std::path::PathBuf;
fn env(k: &str) -> Option<PathBuf> { std::env::var_os(k).filter(|v| !v.is_empty()).map(PathBuf::from) }
fn home() -> Option<PathBuf> { env("ATLAS_HOME").or_else(|| env("HOME")) }
fn sub(n: &str) -> Option<PathBuf> { home().map(|h| h.join(n)) }
pub fn home_dir() -> Option<PathBuf> { home() }
pub fn config_dir() -> Option<PathBuf> { env("ATLAS_CONFIG").or_else(|| sub(".config")) }
pub fn data_dir() -> Option<PathBuf> { env("ATLAS_DATA").or_else(|| sub(".local/share")) }
pub fn data_local_dir() -> Option<PathBuf> { data_dir() }
pub fn cache_dir() -> Option<PathBuf> { env("ATLAS_CACHE").or_else(|| sub(".cache")) }
pub fn desktop_dir() -> Option<PathBuf> { sub("Desktop") }
pub fn download_dir() -> Option<PathBuf> { sub("Download") }
pub fn document_dir() -> Option<PathBuf> { sub("Documents") }
pub fn picture_dir() -> Option<PathBuf> { sub("Pictures") }
pub fn video_dir() -> Option<PathBuf> { sub("Movies") }
pub fn audio_dir() -> Option<PathBuf> { sub("Music") }
