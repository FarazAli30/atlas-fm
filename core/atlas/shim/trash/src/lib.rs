//! Android shim: moves items into the app trash folder (`ATLAS_TRASH`, default `<home>/.AtlasTrash`).
use std::{fs, io, path::{Path, PathBuf}};
fn dir() -> PathBuf { std::env::var_os("ATLAS_TRASH").map(PathBuf::from).unwrap_or_else(|| PathBuf::from(std::env::var_os("ATLAS_HOME").unwrap_or_default()).join(".AtlasTrash")) }
pub fn delete<P: AsRef<Path>>(p: P) -> Result<(), io::Error> {
    let p = p.as_ref(); let d = dir(); fs::create_dir_all(&d)?;
    let name = p.file_name().ok_or_else(|| io::Error::new(io::ErrorKind::InvalidInput, "no name"))?.to_string_lossy().into_owned();
    let mut t = d.join(&name); let mut i = 1;
    while t.exists() { t = d.join(format!("{name} ({i})")); i += 1; }
    if fs::rename(p, &t).is_ok() { return Ok(()); }
    if p.is_dir() { copy_dir(p, &t)?; fs::remove_dir_all(p) } else { fs::copy(p, &t)?; fs::remove_file(p) }
}
fn copy_dir(a: &Path, b: &Path) -> io::Result<()> {
    fs::create_dir_all(b)?;
    for e in fs::read_dir(a)? { let e = e?; let t = b.join(e.file_name()); if e.file_type()?.is_dir() { copy_dir(&e.path(), &t)?; } else { fs::copy(e.path(), t)?; } }
    Ok(())
}
