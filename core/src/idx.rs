use std::{fs, io::Write, path::Path, sync::Mutex};
use walkdir::WalkDir;

pub struct Ent { pub low: Box<str>, pub path: Box<str>, pub dir: bool }
static IDX: Mutex<Vec<Ent>> = Mutex::new(Vec::new());
const CAP: usize = 3_000_000;

pub fn score(q: &[char], qs: &str, n: &str) -> Option<i32> {
    let l = n.to_lowercase();
    let (mut i, mut sc, mut prev) = (0usize, 0i32, false);
    for (k, c) in l.chars().enumerate() {
        if i < q.len() && c == q[i] { sc += (if prev { 5 } else { 1 }) + (if k == 0 { 4 } else { 0 }); prev = true; i += 1; } else { prev = false; }
    }
    let rank = if l == qs { 30_000 } else if l.starts_with(qs) { 20_000 } else if l.contains(qs) { 10_000 } else { 0 };
    (i == q.len()).then(|| rank + sc * 10 - n.len() as i32)
}

pub fn build(root: &str, hidden: bool) -> usize {
    let v: Vec<Ent> = WalkDir::new(root).min_depth(1).into_iter()
        .filter_entry(|d| { let n = d.file_name().to_string_lossy(); n != ".AtlasTrash" && (hidden || !n.starts_with('.')) })
        .filter_map(|x| x.ok()).take(CAP)
        .map(|d| Ent { low: d.file_name().to_string_lossy().to_lowercase().into(), path: d.path().to_string_lossy().into(), dir: d.file_type().is_dir() })
        .collect();
    let n = v.len();
    *IDX.lock().unwrap() = v;
    n
}

pub fn count() -> usize { IDX.lock().unwrap().len() }

pub fn query(q: &str, n: usize, mode: i32, under: &str, skip: &str) -> String {
    let qs = q.to_lowercase();
    let qc: Vec<char> = qs.chars().collect();
    let sk: Vec<&str> = skip.lines().filter(|s| !s.is_empty()).collect();
    let g = IDX.lock().unwrap();
    let th = std::thread::available_parallelism().map(|x| x.get()).unwrap_or(2).min(8);
    let ch = (g.len() / th).max(1);
    let mut all: Vec<(i32, &str)> = std::thread::scope(|s| {
        let hs: Vec<_> = g.chunks(ch).map(|c| { let (qc, qs, sk) = (&qc, &qs, &sk); s.spawn(move || {
            let mut v = vec![];
            for e in c {
                if (mode == 1 && !e.dir) || (mode == 2 && e.dir) { continue; }
                if !under.is_empty() && !e.path.starts_with(under) { continue; }
                if sk.iter().any(|x| e.path.starts_with(x)) { continue; }
                let mut i = 0; for ch in e.low.chars() { if i < qc.len() && ch == qc[i] { i += 1; } }
                if i < qc.len() { continue; }
                if let Some(sc) = score(qc, qs, &e.low) { v.push((sc, &*e.path)); }
            }
            v
        }) }).collect();
        hs.into_iter().flat_map(|h| h.join().unwrap_or_default()).collect()
    });
    all.sort_by(|a, b| b.0.cmp(&a.0));
    all.truncate(n);
    all.into_iter().map(|x| x.1).collect::<Vec<_>>().join("\n")
}

pub fn save(p: &str) -> bool {
    let g = IDX.lock().unwrap();
    let Ok(f) = fs::File::create(p) else { return false };
    let mut w = std::io::BufWriter::new(f);
    g.iter().all(|e| writeln!(w, "{}{}", if e.dir { 'd' } else { 'f' }, e.path).is_ok()) && w.flush().is_ok()
}

pub fn load(p: &str) -> usize {
    let Ok(s) = fs::read_to_string(p) else { return 0 };
    let v: Vec<Ent> = s.lines().filter(|l| l.len() > 1).take(CAP).map(|l| {
        let path = &l[1..];
        Ent { low: Path::new(path).file_name().map(|n| n.to_string_lossy().to_lowercase()).unwrap_or_default().into(), path: path.into(), dir: l.starts_with('d') }
    }).collect();
    let n = v.len();
    *IDX.lock().unwrap() = v;
    n
}

