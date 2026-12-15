use std::{collections::HashMap, fs::{self, File}, io, path::{Path, PathBuf}, sync::atomic::{AtomicBool, Ordering}};
use walkdir::WalkDir;

pub fn files(root: &str) -> impl Iterator<Item = walkdir::DirEntry> {
    WalkDir::new(root).into_iter().filter_map(|x| x.ok()).filter(|d| d.file_type().is_file())
}

fn hash(p: &Path, limit: u64) -> io::Result<String> {
    let mut f = io::Read::take(File::open(p)?, limit);
    let mut h = blake3::Hasher::new();
    io::copy(&mut f, &mut h)?;
    Ok(h.finalize().to_hex().to_string())
}

fn par<T: Send, R: Send>(v: Vec<T>, f: impl Fn(T) -> R + Sync) -> Vec<R> {
    let th = std::thread::available_parallelism().map(|x| x.get()).unwrap_or(2).min(8);
    let q = std::sync::Mutex::new(v.into_iter());
    std::thread::scope(|s| {
        let hs: Vec<_> = (0..th).map(|_| s.spawn(|| { let mut o = vec![]; loop { let x = q.lock().unwrap().next(); match x { Some(x) => o.push(f(x)), None => break } } o })).collect();
        hs.into_iter().flat_map(|h| h.join().unwrap_or_default()).collect()
    })
}

pub fn dupes(root: &str, min: u64) -> String {
    let mut by: HashMap<u64, Vec<PathBuf>> = HashMap::new();
    for d in files(root) {
        if d.path().components().any(|c| c.as_os_str() == ".AtlasTrash") { continue; }
        if let Ok(m) = d.metadata() { if m.len() >= min { by.entry(m.len()).or_default().push(d.into_path()); } }
    }
    let cand: Vec<(u64, PathBuf)> = by.into_iter().filter(|x| x.1.len() > 1).flat_map(|(s, v)| v.into_iter().map(move |p| (s, p))).collect();
    let part = par(cand, |(s, p)| hash(&p, 65536).ok().map(|h| ((s, h), p)));
    let mut g: HashMap<(u64, String), Vec<PathBuf>> = HashMap::new();
    for x in part.into_iter().flatten() { g.entry(x.0).or_default().push(x.1); }
    let cand: Vec<(u64, PathBuf)> = g.into_iter().filter(|x| x.1.len() > 1).flat_map(|((s, _), v)| v.into_iter().map(move |p| (s, p))).collect();
    let full = par(cand, |(s, p)| hash(&p, u64::MAX).ok().map(|h| ((s, h), p)));
    let mut h: HashMap<(u64, String), Vec<PathBuf>> = HashMap::new();
    for x in full.into_iter().flatten() { h.entry(x.0).or_default().push(x.1); }
    let mut o = String::new();
    for ((sz, k), gs) in h.into_iter().filter(|x| x.1.len() > 1) { for p in gs { o += &format!("{}\t{}\t{}\n", k, sz, p.display()); } }
    o
}

pub fn large(root: &str, min: u64, n: usize) -> String {
    let mut v: Vec<(u64, String)> = files(root).filter_map(|d| { let l = d.metadata().ok()?.len(); (l >= min).then(|| (l, d.path().to_string_lossy().into_owned())) }).collect();
    v.sort_by(|a, b| b.0.cmp(&a.0));
    v.truncate(n);
    v.iter().map(|(l, p)| format!("{}\t{}", l, p)).collect::<Vec<_>>().join("\n")
}

pub fn dsize(p: &Path) -> u64 {
    match fs::symlink_metadata(p) {
        Ok(m) if m.is_dir() => fs::read_dir(p).map(|r| r.filter_map(|e| e.ok()).map(|e| dsize(&e.path())).sum()).unwrap_or(0),
        Ok(m) => m.len(),
        _ => 0,
    }
}

pub fn treemap(p: &str) -> String {
    let ch: Vec<PathBuf> = fs::read_dir(p).map(|r| r.filter_map(|e| e.ok()).map(|e| e.path()).collect()).unwrap_or_default();
    let mut v = par(ch, |c| { let d = fs::symlink_metadata(&c).map(|m| m.is_dir()).unwrap_or(false); (dsize(&c), d, c) });
    v.sort_by(|a, b| b.0.cmp(&a.0));
    v.iter().filter(|x| x.0 > 0).map(|(s, d, c)| format!("{}\t{}\t{}", s, *d as u8, c.display())).collect::<Vec<_>>().join("\n")
}

const TMP: [&str; 9] = ["tmp", "temp", "bak", "old", "crdownload", "part", "partial", "dmp", "chk"];
const NAMES: [&str; 4] = [".ds_store", "thumbs.db", "desktop.ini", ".nomedia~"];

fn cdir(n: &str) -> Option<&'static str> {
    match n {
        "cache" | "code_cache" | ".cache" | "gpucache" => Some("Cache"),
        ".thumbnails" | ".thumbcache" | "thumbnails" => Some("Thumbnails"),
        ".atlastrash" | "lost.dir" | ".trash" | ".trashed" => Some("Trash"),
        _ => None,
    }
}

fn jwalk(d: &Path, o: &mut Vec<(&'static str, u64, PathBuf)>, depth: u8) -> bool {
    let Ok(r) = fs::read_dir(d) else { return false };
    let mut any = false;
    for e in r.filter_map(|e| e.ok()) {
        any = true;
        let p = e.path();
        let n = e.file_name().to_string_lossy().to_lowercase();
        let Ok(t) = e.file_type() else { continue };
        if t.is_symlink() { continue; }
        if t.is_dir() {
            if let Some(c) = cdir(&n).or_else(|| n.starts_with(".trashed-").then_some("Trash")) { o.push((c, dsize(&p), p)); continue; }
            if depth < 24 && !jwalk(&p, o, depth + 1) && fs::read_dir(&p).map(|mut x| x.next().is_none()).unwrap_or(false) { o.push(("Empty folders", 0, p)); }
        } else {
            let ex = p.extension().map(|x| x.to_string_lossy().to_lowercase()).unwrap_or_default();
            let sz = e.metadata().map(|m| m.len()).unwrap_or(0);
            let c = if TMP.contains(&ex.as_str()) || NAMES.contains(&n.as_str()) || n.starts_with('~') { Some("Temp files") }
                else if ex == "log" && sz > 0 { Some("Logs") } else if ex == "apk" { Some("APK installers") } else { None };
            if let Some(c) = c { o.push((c, sz, p)); }
        }
    }
    any
}

pub fn junk(root: &str) -> String {
    let mut o = vec![];
    jwalk(Path::new(root), &mut o, 0);
    o.iter().map(|(c, s, p)| format!("{}\t{}\t{}", c, s, p.display())).collect::<Vec<_>>().join("\n")
}

pub fn pdel(p: &str) -> bool {
    let p = Path::new(p);
    let Ok(m) = fs::symlink_metadata(p) else { return false };
    if !m.is_dir() { return fs::remove_file(p).is_ok(); }
    let ch: Vec<PathBuf> = fs::read_dir(p).map(|r| r.filter_map(|e| e.ok()).map(|e| e.path()).collect()).unwrap_or_default();
    let bad = AtomicBool::new(false);
    par(ch, |c| { let ok = match fs::symlink_metadata(&c) { Ok(m) if m.is_dir() => fs::remove_dir_all(&c).is_ok(), Ok(_) => fs::remove_file(&c).is_ok(), _ => true }; if !ok { bad.store(true, Ordering::Relaxed); } });
    !bad.load(Ordering::Relaxed) && fs::remove_dir(p).is_ok()
}
