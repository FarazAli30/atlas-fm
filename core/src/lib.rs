use jni::{objects::{JClass, JString}, sys::{jboolean, jint, jlong, jstring}, JNIEnv};
use std::{collections::HashMap, fs::File, io::{self, Read}, path::{Path, PathBuf}};
use walkdir::WalkDir;

fn jstr(e: &mut JNIEnv, j: &JString) -> String { e.get_string(j).map(String::from).unwrap_or_default() }
fn rs(e: &mut JNIEnv, v: String) -> jstring { e.new_string(v).map(|x| x.into_raw()).unwrap_or(std::ptr::null_mut()) }
fn g<T>(d: T, f: impl FnOnce() -> T + std::panic::UnwindSafe) -> T { std::panic::catch_unwind(f).unwrap_or(d) }
fn files(root: &str) -> impl Iterator<Item = walkdir::DirEntry> {
    WalkDir::new(root).into_iter().filter_map(|x| x.ok()).filter(|d| d.file_type().is_file())
}

fn score(q: &[char], n: &str) -> Option<i32> {
    let (mut i, mut sc, mut prev) = (0usize, 0i32, false);
    for (k, c) in n.to_lowercase().chars().enumerate() {
        if i < q.len() && c == q[i] {
            sc += (if prev { 5 } else { 1 }) + (if k == 0 { 4 } else { 0 });
            prev = true;
            i += 1;
        } else {
            prev = false;
        }
    }
    (i == q.len()).then_some(sc * 10 - n.len() as i32)
}

fn is_tar(p: &str) -> bool { p.ends_with(".tar") || p.ends_with(".tar.gz") || p.ends_with(".tgz") }

fn tar_rd(p: &str) -> io::Result<tar::Archive<Box<dyn Read>>> {
    let f = File::open(p)?;
    let r: Box<dyn Read> = if p.ends_with(".tar") { Box::new(f) } else { Box::new(flate2::read::GzDecoder::new(f)) };
    Ok(tar::Archive::new(r))
}

fn list(p: &str) -> io::Result<String> {
    let mut o = String::new();
    if is_tar(p) {
        for en in tar_rd(p)?.entries()? {
            let en = en?;
            let n = en.path()?.to_string_lossy().into_owned();
            o += &format!("{}\t{}\t{}\n", n.trim_start_matches("./"), en.size(), en.header().entry_type().is_dir() as u8);
        }
    } else {
        let mut z = zip::ZipArchive::new(File::open(p)?)?;
        for i in 0..z.len() {
            let f = z.by_index_raw(i)?;
            o += &format!("{}\t{}\t{}\n", f.name(), f.size(), f.is_dir() as u8);
        }
    }
    Ok(o)
}

fn ext(p: &str, d: &str) -> io::Result<()> {
    if is_tar(p) { tar_rd(p)?.unpack(d) } else { zip::ZipArchive::new(File::open(p)?)?.extract(d).map_err(io::Error::from) }
}

fn one(p: &str, n: &str, o: &str) -> io::Result<()> {
    let mut w = File::create(o)?;
    if is_tar(p) {
        for en in tar_rd(p)?.entries()? {
            let mut en = en?;
            let m = en.path()?.to_string_lossy().trim_start_matches("./") == n;
            if m { io::copy(&mut en, &mut w)?; return Ok(()); }
        }
        Err(io::ErrorKind::NotFound.into())
    } else {
        let mut z = zip::ZipArchive::new(File::open(p)?)?;
        let mut f = z.by_name(n)?;
        io::copy(&mut f, &mut w)?;
        Ok(())
    }
}

fn hash(p: &Path) -> io::Result<String> {
    let mut f = File::open(p)?;
    let mut h = blake3::Hasher::new();
    io::copy(&mut f, &mut h)?;
    Ok(h.finalize().to_hex().to_string())
}

fn dupes(root: &str, min: u64) -> String {
    let mut by: HashMap<u64, Vec<PathBuf>> = HashMap::new();
    for d in files(root) {
        if let Ok(m) = d.metadata() { if m.len() >= min { by.entry(m.len()).or_default().push(d.into_path()); } }
    }
    let mut o = String::new();
    for (sz, ps) in by.into_iter().filter(|x| x.1.len() > 1) {
        let mut h: HashMap<String, Vec<PathBuf>> = HashMap::new();
        for p in ps { if let Ok(x) = hash(&p) { h.entry(x).or_default().push(p); } }
        for (k, gs) in h.into_iter().filter(|x| x.1.len() > 1) {
            for p in gs { o += &format!("{}\t{}\t{}\n", k, sz, p.display()); }
        }
    }
    o
}

fn large(root: &str, min: u64, n: usize) -> String {
    let mut v: Vec<(u64, String)> = files(root)
        .filter_map(|d| { let l = d.metadata().ok()?.len(); (l >= min).then(|| (l, d.path().to_string_lossy().into_owned())) })
        .collect();
    v.sort_by(|a, b| b.0.cmp(&a.0));
    v.truncate(n);
    v.iter().map(|(l, p)| format!("{}\t{}", l, p)).collect::<Vec<_>>().join("\n")
}

#[no_mangle]
pub extern "system" fn Java_com_atlas_fm_Native_search(mut e: JNIEnv, _: JClass, root: JString, q: JString, n: jint) -> jstring {
    let (root, q) = (jstr(&mut e, &root), jstr(&mut e, &q));
    let o = g(String::new(), move || {
        let qc: Vec<char> = q.to_lowercase().chars().collect();
        let mut v: Vec<(i32, String)> = WalkDir::new(root)
            .into_iter()
            .filter_entry(|d| d.file_name() != ".AtlasTrash")
            .filter_map(|x| x.ok())
            .take(400_000)
            .filter_map(|d| score(&qc, &d.file_name().to_string_lossy()).map(|s| (s, d.path().to_string_lossy().into_owned())))
            .collect();
        v.sort_by(|a, b| b.0.cmp(&a.0));
        v.truncate(n.max(0) as usize);
        v.into_iter().map(|x| x.1).collect::<Vec<_>>().join("\n")
    });
    rs(&mut e, o)
}

#[no_mangle]
pub extern "system" fn Java_com_atlas_fm_Native_archiveList(mut e: JNIEnv, _: JClass, p: JString) -> jstring {
    let p = jstr(&mut e, &p);
    let o = g(String::new(), move || list(&p).unwrap_or_default());
    rs(&mut e, o)
}

#[no_mangle]
pub extern "system" fn Java_com_atlas_fm_Native_extract(mut e: JNIEnv, _: JClass, p: JString, d: JString) -> jboolean {
    let (p, d) = (jstr(&mut e, &p), jstr(&mut e, &d));
    g(0, move || ext(&p, &d).is_ok() as jboolean)
}

#[no_mangle]
pub extern "system" fn Java_com_atlas_fm_Native_extractOne(mut e: JNIEnv, _: JClass, p: JString, n: JString, o: JString) -> jboolean {
    let (p, n, o) = (jstr(&mut e, &p), jstr(&mut e, &n), jstr(&mut e, &o));
    g(0, move || one(&p, &n, &o).is_ok() as jboolean)
}

#[no_mangle]
pub extern "system" fn Java_com_atlas_fm_Native_large(mut e: JNIEnv, _: JClass, root: JString, min: jlong, n: jint) -> jstring {
    let root = jstr(&mut e, &root);
    let o = g(String::new(), move || large(&root, min.max(0) as u64, n.max(0) as usize));
    rs(&mut e, o)
}

#[no_mangle]
pub extern "system" fn Java_com_atlas_fm_Native_dupes(mut e: JNIEnv, _: JClass, root: JString, min: jlong) -> jstring {
    let root = jstr(&mut e, &root);
    let o = g(String::new(), move || dupes(&root, min.max(0) as u64));
    rs(&mut e, o)
}

#[no_mangle]
pub extern "system" fn Java_com_atlas_fm_Native_dirSize(mut e: JNIEnv, _: JClass, p: JString) -> jlong {
    let p = jstr(&mut e, &p);
    g(-1, move || WalkDir::new(p).into_iter().filter_map(|x| x.ok()).filter_map(|d| d.metadata().ok()).filter(|m| m.is_file()).map(|m| m.len() as jlong).sum())
}

#[cfg(test)]
mod t {
    use super::*;
    #[test]
    fn fuzzy() {
        assert!(score(&['a', 'b'], "AxB").is_some());
        assert!(score(&['z'], "ab").is_none());
    }
}
