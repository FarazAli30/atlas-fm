//! JNI bridge to the vendored Atlas core (archives, vaults, content search, fuzzy ranking, syntax, conversions).
use atlas_engine::{convert, fs::archive, fs::preview::syntax, search::{content, fuzzy::FuzzyScorer}, vault};
use jni::{objects::{JClass, JString}, sys::{jboolean, jint, jlong, jstring}, JNIEnv};
use std::{collections::HashMap, path::{Path, PathBuf}, sync::{atomic::AtomicBool, Arc, Mutex}, time::Duration};

fn js(e: &mut JNIEnv, j: &JString) -> String { e.get_string(j).map(String::from).unwrap_or_default() }
fn rs(e: &mut JNIEnv, v: String) -> jstring { e.new_string(v).map(|x| x.into_raw()).unwrap_or(std::ptr::null_mut()) }
fn g<T>(d: T, f: impl FnOnce() -> T + std::panic::UnwindSafe) -> T { std::panic::catch_unwind(f).unwrap_or(d) }
fn err(e: impl std::fmt::Display) -> String { format!("!ERR\t{e}") }

pub fn init(home: &str, config: &str, data: &str, cache: &str, trash: &str) {
    for (k, v) in [("ATLAS_HOME", home), ("ATLAS_CONFIG", config), ("ATLAS_DATA", data), ("ATLAS_CACHE", cache), ("ATLAS_TRASH", trash)] { std::env::set_var(k, v); }
}

fn safe_inner(s: &str) -> PathBuf { Path::new(s).components().filter(|c| matches!(c, std::path::Component::Normal(_))).collect() }

pub fn arc_list(p: &str, inner: &str, pw: &str) -> String {
    let Some(a) = archive::open_with(Path::new(p), (!pw.is_empty()).then_some(pw)) else { return err("unsupported") };
    match a.list(&safe_inner(inner)) {
        Ok(v) => v.iter().map(|e| format!("{}\t{}\t{}\n", e.name, e.size().unwrap_or(0), e.kind() == atlas_model::file_entry::FileKind::Dir || e.kind() == atlas_model::file_entry::FileKind::Dir)).collect(),
        Err(e) => err(e),
    }
}
pub fn arc_extract(p: &str, inner: &str, dest: &str, pw: &str) -> String {
    let Some(a) = archive::open_with(Path::new(p), (!pw.is_empty()).then_some(pw)) else { return err("unsupported") };
    match a.extract_to(&safe_inner(inner), Path::new(dest)) { Ok(()) => String::new(), Err(e) => err(e) }
}
pub fn arc_extract_all(p: &str, dest: &str, pw: &str) -> String {
    let Some(a) = archive::open_with(Path::new(p), (!pw.is_empty()).then_some(pw)) else { return err("unsupported") };
    fn walk(a: &dyn archive::ArchiveProvider, dir: &Path, dest: &Path, n: &mut usize) -> anyhow::Result<()> {
        for e in a.list(dir)? {
            *n += 1; anyhow::ensure!(*n < 200_000, "too many entries");
            let inner = dir.join(e.name.as_str());
            if e.kind() == atlas_model::file_entry::FileKind::Dir { std::fs::create_dir_all(dest.join(&inner))?; walk(a, &inner, dest, n)?; }
            else { if let Some(par) = dest.join(&inner).parent() { std::fs::create_dir_all(par)?; } a.extract_to(&inner, &dest.join(&inner))?; }
        }
        Ok(())
    }
    let mut n = 0;
    match walk(&*a, Path::new(""), Path::new(dest), &mut n) { Ok(()) => String::new(), Err(e) => err(e) }
}

pub fn content_search(root: &str, q: &str, max: usize) -> String {
    let hits = Arc::new(Mutex::new(Vec::<String>::new())); let cancel = Arc::new(AtomicBool::new(false));
    let (tx, rx) = std::sync::mpsc::channel::<()>(); let h = hits.clone(); let c = cancel.clone();
    content::search_content_then(PathBuf::from(root), q.to_string(), cancel.clone(), move |p| { let mut v = h.lock().unwrap(); v.push(p.to_string_lossy().into_owned()); if v.len() >= max { c.store(true, std::sync::atomic::Ordering::Relaxed); } }, move || { let _ = tx.send(()); });
    let _ = rx.recv_timeout(Duration::from_secs(40));
    cancel.store(true, std::sync::atomic::Ordering::Relaxed);
    let v = hits.lock().unwrap(); v.join("\n")
}

pub fn rank(q: &str, items: &str) -> String {
    let l: Vec<&str> = items.split('\n').collect();
    FuzzyScorer::new().rank(q, l.iter().copied()).iter().map(|i| i.to_string()).collect::<Vec<_>>().join(",")
}

pub fn highlight(text: &str, ext: &str) -> String {
    let (mut out, mut off, mut blk) = (String::new(), 0usize, false);
    for line in text.split('\n') {
        let body = line.strip_suffix('\r').unwrap_or(line);
        let u16 = |b: usize| body[..b.min(body.len())].encode_utf16().count();
        for t in syntax::tokenize_line(body, ext, &mut blk) {
            use syntax::TokenKind::*;
            let k = match t.kind { Keyword => 1, Type => 2, Number => 3, String => 4, Comment => 5, Preprocessor => 6, DiffAdd => 7, DiffRemove => 8, DiffHeader => 9, LogError => 10, LogWarn => 11, LogInfo => 12, _ => continue };
            out.push_str(&format!("{k},{},{};", off + u16(t.range.start), off + u16(t.range.end)));
        }
        off += line.encode_utf16().count() + 1;
    }
    out
}

pub fn conv_options(p: &str) -> String {
    convert::catalog::native_options(&[PathBuf::from(p)], &convert::tools::Tools::discover()).iter().filter(|o| o.available()).map(|o| format!("{}\t{}\n", o.target.extension, o.target.label)).collect()
}
pub fn conv_run(p: &str, ext: &str, out_dir: &str) -> String {
    let st = convert::Settings { output_dir: (!out_dir.is_empty()).then(|| PathBuf::from(out_dir)), ..convert::Settings::default() };
    let plan = match convert::Plan::build_native(&[PathBuf::from(p)], ext, st, convert::tools::Tools::discover()) { Ok(p) => p, Err(e) => return err(e) };
    let r = convert::execute(&plan, &Arc::new(AtomicBool::new(false)), |_, _, _| {});
    match r.outputs().first() { Some(o) => o.to_string_lossy().into_owned(), None => err(r.errors().join("; ")) }
}

static SESS: Mutex<Option<HashMap<u64, vault::Session>>> = Mutex::new(None);
static NEXT: std::sync::atomic::AtomicU64 = std::sync::atomic::AtomicU64::new(1);
fn put(s: vault::Session) -> u64 { let id = NEXT.fetch_add(1, std::sync::atomic::Ordering::Relaxed); SESS.lock().unwrap().get_or_insert_with(HashMap::new).insert(id, s); id }
pub fn vault_protect(src: &str, pw: &str, profile: &str) -> String {
    match vault::protect(Path::new(src), pw, vec![profile.to_string()], profile, &vault::Control::default()) { Ok(s) => { let r = s.root().to_string_lossy().into_owned(); drop(s); r } Err(e) => err(e) }
}
pub fn vault_open(root: &str, pw: &str, profile: &str) -> String {
    match vault::unlock(Path::new(root), pw, profile) { Ok(s) => put(s).to_string(), Err(e) => err(e) }
}
pub fn vault_name(root: &str, profile: &str) -> String { vault::display_name(Path::new(root), profile).unwrap_or_default() }
pub fn vault_list(sid: u64, parent: &str) -> String {
    let g = SESS.lock().unwrap(); let Some(s) = g.as_ref().and_then(|m| m.get(&sid)) else { return err("closed") };
    s.children((!parent.is_empty()).then_some(parent)).iter().map(|e| format!("{}\t{}\t{}\t{}\t{}\n", e.id, e.name, e.directory as u8, e.size, e.modified())).collect()
}
pub fn vault_export(sid: u64, id: &str, dest: &str) -> String {
    let g = SESS.lock().unwrap(); let Some(s) = g.as_ref().and_then(|m| m.get(&sid)) else { return err("closed") };
    match s.export((!id.is_empty()).then_some(id), Path::new(dest), &vault::Control::default()) { Ok(()) => String::new(), Err(e) => err(e) }
}
pub fn vault_import(sid: u64, paths: &str, parent: &str) -> String {
    let mut g = SESS.lock().unwrap(); let Some(s) = g.as_mut().and_then(|m| m.get_mut(&sid)) else { return err("closed") };
    let l: Vec<PathBuf> = paths.lines().filter(|x| !x.is_empty()).map(PathBuf::from).collect();
    match s.import(&l, (!parent.is_empty()).then_some(parent), &vault::Control::default()) { Ok(_) => String::new(), Err(e) => err(e) }
}
pub fn vault_restore(sid: u64) -> String {
    let s = SESS.lock().unwrap().as_mut().and_then(|m| m.remove(&sid)); let Some(s) = s else { return err("closed") };
    match s.restore(&vault::Control::default()) { Ok((p, _)) => p.to_string_lossy().into_owned(), Err(e) => err(e) }
}
pub fn vault_close(sid: u64) { if let Some(m) = SESS.lock().unwrap().as_mut() { m.remove(&sid); } }

macro_rules! jf {
    ($n:ident, |$e:ident $(, $a:ident : $t:ty)*| $b:block) => {
        #[no_mangle]
        pub extern "system" fn $n(mut $e: JNIEnv, _: JClass $(, $a: $t)*) -> jstring { $b }
    };
}
jf!(Java_com_atlas_fm_Native_atlasInit, |e, a: JString, b: JString, c: JString, d: JString, t: JString| { let (a, b, c, d, t) = (js(&mut e, &a), js(&mut e, &b), js(&mut e, &c), js(&mut e, &d), js(&mut e, &t)); init(&a, &b, &c, &d, &t); rs(&mut e, String::new()) });
jf!(Java_com_atlas_fm_Native_aArcList, |e, p: JString, i: JString, w: JString| { let (p, i, w) = (js(&mut e, &p), js(&mut e, &i), js(&mut e, &w)); let o = g(err("panic"), move || arc_list(&p, &i, &w)); rs(&mut e, o) });
jf!(Java_com_atlas_fm_Native_aArcExtract, |e, p: JString, i: JString, d: JString, w: JString| { let (p, i, d, w) = (js(&mut e, &p), js(&mut e, &i), js(&mut e, &d), js(&mut e, &w)); let o = g(err("panic"), move || arc_extract(&p, &i, &d, &w)); rs(&mut e, o) });
jf!(Java_com_atlas_fm_Native_aArcExtractAll, |e, p: JString, d: JString, w: JString| { let (p, d, w) = (js(&mut e, &p), js(&mut e, &d), js(&mut e, &w)); let o = g(err("panic"), move || arc_extract_all(&p, &d, &w)); rs(&mut e, o) });
jf!(Java_com_atlas_fm_Native_contentSearch, |e, r: JString, q: JString, n: jint| { let (r, q) = (js(&mut e, &r), js(&mut e, &q)); let o = g(String::new(), move || content_search(&r, &q, n.max(1) as usize)); rs(&mut e, o) });
jf!(Java_com_atlas_fm_Native_rank, |e, q: JString, i: JString| { let (q, i) = (js(&mut e, &q), js(&mut e, &i)); let o = g(String::new(), move || rank(&q, &i)); rs(&mut e, o) });
jf!(Java_com_atlas_fm_Native_highlight, |e, t: JString, x: JString| { let (t, x) = (js(&mut e, &t), js(&mut e, &x)); let o = g(String::new(), move || highlight(&t, &x)); rs(&mut e, o) });
jf!(Java_com_atlas_fm_Native_convOptions, |e, p: JString| { let p = js(&mut e, &p); let o = g(String::new(), move || conv_options(&p)); rs(&mut e, o) });
jf!(Java_com_atlas_fm_Native_convRun, |e, p: JString, x: JString, d: JString| { let (p, x, d) = (js(&mut e, &p), js(&mut e, &x), js(&mut e, &d)); let o = g(err("panic"), move || conv_run(&p, &x, &d)); rs(&mut e, o) });
jf!(Java_com_atlas_fm_Native_vaultProtect, |e, s: JString, w: JString, pr: JString| { let (s, w, pr) = (js(&mut e, &s), js(&mut e, &w), js(&mut e, &pr)); let o = g(err("panic"), move || vault_protect(&s, &w, &pr)); rs(&mut e, o) });
jf!(Java_com_atlas_fm_Native_vaultOpen, |e, r: JString, w: JString, pr: JString| { let (r, w, pr) = (js(&mut e, &r), js(&mut e, &w), js(&mut e, &pr)); let o = g(err("panic"), move || vault_open(&r, &w, &pr)); rs(&mut e, o) });
jf!(Java_com_atlas_fm_Native_vaultName, |e, r: JString, pr: JString| { let (r, pr) = (js(&mut e, &r), js(&mut e, &pr)); let o = g(String::new(), move || vault_name(&r, &pr)); rs(&mut e, o) });
jf!(Java_com_atlas_fm_Native_vaultList, |e, s: jlong, p: JString| { let p = js(&mut e, &p); let o = g(err("panic"), move || vault_list(s as u64, &p)); rs(&mut e, o) });
jf!(Java_com_atlas_fm_Native_vaultExport, |e, s: jlong, i: JString, d: JString| { let (i, d) = (js(&mut e, &i), js(&mut e, &d)); let o = g(err("panic"), move || vault_export(s as u64, &i, &d)); rs(&mut e, o) });
jf!(Java_com_atlas_fm_Native_vaultImport, |e, s: jlong, p: JString, par: JString| { let (p, par) = (js(&mut e, &p), js(&mut e, &par)); let o = g(err("panic"), move || vault_import(s as u64, &p, &par)); rs(&mut e, o) });
jf!(Java_com_atlas_fm_Native_vaultRestore, |e, s: jlong| { let o = g(err("panic"), move || vault_restore(s as u64)); rs(&mut e, o) });
jf!(Java_com_atlas_fm_Native_vaultClose, |e, s: jlong| { vault_close(s as u64); rs(&mut e, String::new()) });
#[allow(dead_code)] fn _u(_: jboolean) {}

#[cfg(test)]
mod t {
    use super::*;
    use std::io::Write;
    #[test] fn atlas_paths() {
        let d = tempfile::tempdir().unwrap(); let r = d.path();
        init(r.to_str().unwrap(), r.to_str().unwrap(), r.to_str().unwrap(), r.to_str().unwrap(), r.join("trash").to_str().unwrap());
        // archive
        let zp = r.join("a.zip"); let mut z = zip::ZipWriter::new(std::fs::File::create(&zp).unwrap());
        z.start_file("x/y.txt", zip::write::SimpleFileOptions::default()).unwrap(); z.write_all(b"hello").unwrap(); z.finish().unwrap();
        assert!(arc_list(zp.to_str().unwrap(), "", "").contains("x\t0\ttrue"), "{}", arc_list(zp.to_str().unwrap(), "", ""));
        assert!(arc_list(zp.to_str().unwrap(), "x", "").contains("y.txt\t5\tfalse"));
        let o = r.join("out"); assert_eq!(arc_extract_all(zp.to_str().unwrap(), o.to_str().unwrap(), ""), "");
        assert_eq!(std::fs::read(o.join("x/y.txt")).unwrap(), b"hello");
        // content search + rank + highlight
        let s = r.join("s"); std::fs::create_dir_all(&s).unwrap(); std::fs::write(s.join("n.txt"), "needle in haystack").unwrap(); std::fs::write(s.join("m.txt"), "nothing").unwrap();
        assert!(content_search(s.to_str().unwrap(), "needle", 10).ends_with("n.txt"));
        assert_eq!(rank("fb", "foo bar\nxx\nfoobar"), "0,2");
        assert!(highlight("fn main() { let x = 1; } // c", "rs").contains(";"));
        // vault
        let v = r.join("v"); std::fs::create_dir_all(&v).unwrap(); std::fs::write(v.join("secret.txt"), "top secret").unwrap();
        let prof = "6f1f6c1e-3b6e-4a53-9d3a-2c2f2d6b9a10";
        let root = vault_protect(v.to_str().unwrap(), "correct horse battery", prof); assert!(!root.starts_with("!ERR"), "{root}");
        assert!(vault_open(&root, "wrong password here", prof).starts_with("!ERR"));
        let sid: u64 = vault_open(&root, "correct horse battery", prof).parse().unwrap();
        let l = vault_list(sid, ""); assert!(l.contains("secret.txt"), "{l}");
        let id = l.split('\t').next().unwrap().to_string(); let ex = r.join("ex.txt");
        assert_eq!(vault_export(sid, &id, ex.to_str().unwrap()), ""); assert_eq!(std::fs::read(ex).unwrap(), b"top secret");
        vault_close(sid);
        // conversion
        let md = r.join("d.md"); std::fs::write(&md, "# Hi\ntext").unwrap();
        let opts = conv_options(md.to_str().unwrap()); assert!(!opts.is_empty(), "no md options");
    }
}
