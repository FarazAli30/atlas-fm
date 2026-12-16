mod arc;
mod bridge;
mod idx;
mod scan;
use jni::{objects::{JClass, JString}, sys::{jboolean, jint, jlong, jstring}, JNIEnv};

fn jstr(e: &mut JNIEnv, j: &JString) -> String { e.get_string(j).map(String::from).unwrap_or_default() }
fn rs(e: &mut JNIEnv, v: String) -> jstring { e.new_string(v).map(|x| x.into_raw()).unwrap_or(std::ptr::null_mut()) }
fn g<T>(d: T, f: impl FnOnce() -> T + std::panic::UnwindSafe) -> T { std::panic::catch_unwind(f).unwrap_or(d) }

macro_rules! jni_fn {
    ($n:ident, |$e:ident $(, $a:ident : $t:ty)*| $b:block) => {
        #[no_mangle]
        pub extern "system" fn $n(mut $e: JNIEnv, _: JClass $(, $a: $t)*) -> jstring { $b }
    };
}

jni_fn!(Java_com_atlas_fm_Native_search, |e, root: JString, q: JString, n: jint, hidden: jboolean, skip: JString| {
    let (root, q, skip) = (jstr(&mut e, &root), jstr(&mut e, &q), jstr(&mut e, &skip));
    let o = g(String::new(), move || {
        if idx::count() > 0 { return idx::query(&q, n.max(0) as usize, 0, &root, &skip); }
        let qs = q.to_lowercase();
        let qc: Vec<char> = qs.chars().collect();
        let mut v: Vec<(i32, String)> = walkdir::WalkDir::new(root).min_depth(1).into_iter()
            .filter_entry(|d| { let name = d.file_name().to_string_lossy(); name != ".AtlasTrash" && (hidden != 0 || !name.starts_with('.')) && !skip.lines().any(|s| d.path() == std::path::Path::new(s)) })
            .filter_map(|x| x.ok()).take(400_000)
            .filter_map(|d| idx::score(&qc, &qs, &d.file_name().to_string_lossy()).map(|s| (s, d.path().to_string_lossy().into_owned()))).collect();
        v.sort_by(|a, b| b.0.cmp(&a.0));
        v.truncate(n.max(0) as usize);
        v.into_iter().map(|x| x.1).collect::<Vec<_>>().join("\n")
    });
    rs(&mut e, o)
});
jni_fn!(Java_com_atlas_fm_Native_indexBuild, |e, root: JString, hidden: jboolean| {
    let root = jstr(&mut e, &root);
    let n = g(0, move || idx::build(&root, hidden != 0));
    rs(&mut e, n.to_string())
});
jni_fn!(Java_com_atlas_fm_Native_indexQuery, |e, q: JString, n: jint, mode: jint, under: JString, skip: JString| {
    let (q, u, s) = (jstr(&mut e, &q), jstr(&mut e, &under), jstr(&mut e, &skip));
    let o = g(String::new(), move || idx::query(&q, n.max(0) as usize, mode, &u, &s));
    rs(&mut e, o)
});
jni_fn!(Java_com_atlas_fm_Native_indexSave, |e, p: JString| { let p = jstr(&mut e, &p); let o = g(false, move || idx::save(&p)); rs(&mut e, (o as u8).to_string()) });
jni_fn!(Java_com_atlas_fm_Native_indexLoad, |e, p: JString| { let p = jstr(&mut e, &p); let o = g(0, move || idx::load(&p)); rs(&mut e, o.to_string()) });
jni_fn!(Java_com_atlas_fm_Native_indexCount, |e| { rs(&mut e, idx::count().to_string()) });
jni_fn!(Java_com_atlas_fm_Native_archiveList, |e, p: JString| { let p = jstr(&mut e, &p); let o = g(String::new(), move || arc::listing(&p).unwrap_or_default()); rs(&mut e, o) });
jni_fn!(Java_com_atlas_fm_Native_large, |e, root: JString, min: jlong, n: jint| {
    let root = jstr(&mut e, &root);
    let o = g(String::new(), move || scan::large(&root, min.max(0) as u64, n.max(0) as usize));
    rs(&mut e, o)
});
jni_fn!(Java_com_atlas_fm_Native_dupes, |e, root: JString, min: jlong| { let r = jstr(&mut e, &root); let o = g(String::new(), move || scan::dupes(&r, min.max(0) as u64)); rs(&mut e, o) });
jni_fn!(Java_com_atlas_fm_Native_junk, |e, root: JString| { let r = jstr(&mut e, &root); let o = g(String::new(), move || scan::junk(&r)); rs(&mut e, o) });
jni_fn!(Java_com_atlas_fm_Native_treemap, |e, p: JString| { let r = jstr(&mut e, &p); let o = g(String::new(), move || scan::treemap(&r)); rs(&mut e, o) });

#[no_mangle]
pub extern "system" fn Java_com_atlas_fm_Native_extract(mut e: JNIEnv, _: JClass, p: JString, d: JString) -> jboolean {
    let (p, d) = (jstr(&mut e, &p), jstr(&mut e, &d));
    g(0, move || arc::ext(&p, &d).is_ok() as jboolean)
}
#[no_mangle]
pub extern "system" fn Java_com_atlas_fm_Native_extractOne(mut e: JNIEnv, _: JClass, p: JString, n: JString, o: JString) -> jboolean {
    let (p, n, o) = (jstr(&mut e, &p), jstr(&mut e, &n), jstr(&mut e, &o));
    g(0, move || arc::one(&p, &n, &o).is_ok() as jboolean)
}
#[no_mangle]
pub extern "system" fn Java_com_atlas_fm_Native_pdel(mut e: JNIEnv, _: JClass, p: JString) -> jboolean {
    let p = jstr(&mut e, &p);
    g(0, move || scan::pdel(&p) as jboolean)
}
#[no_mangle]
pub extern "system" fn Java_com_atlas_fm_Native_dirSize(mut e: JNIEnv, _: JClass, p: JString) -> jlong {
    let p = jstr(&mut e, &p);
    g(-1, move || scan::dsize(std::path::Path::new(&p)) as jlong)
}

#[cfg(test)]
mod t {
    use super::*;
    use std::io::Write;
    fn tmp(n: &str) -> std::path::PathBuf { let d = std::env::temp_dir().join(format!("atlas-{}-{}", n, std::process::id())); let _ = std::fs::remove_dir_all(&d); std::fs::create_dir_all(&d).unwrap(); d }
    #[test] fn fuzzy() { assert!(idx::score(&['a', 'b'], "ab", "AxB").is_some()); assert!(idx::score(&['z'], "z", "ab").is_none()); }
    #[test] fn zip_tar_7z() {
        let d = tmp("a");
        let zp = d.join("a.zip");
        let mut z = zip::ZipWriter::new(std::fs::File::create(&zp).unwrap());
        z.start_file("x/y.txt", zip::write::SimpleFileOptions::default()).unwrap(); z.write_all(b"hello").unwrap(); z.finish().unwrap();
        let o = d.join("o"); arc::ext(zp.to_str().unwrap(), o.to_str().unwrap()).unwrap();
        assert_eq!(std::fs::read(o.join("x/y.txt")).unwrap(), b"hello");
        let src = d.join("src"); std::fs::create_dir_all(src.join("s")).unwrap(); std::fs::write(src.join("s/f.txt"), b"seven").unwrap();
        let sp = d.join("a.7z"); sevenz_rust::compress_to_path(&src, &sp).unwrap();
        let l = arc::list(sp.to_str().unwrap()).unwrap(); assert!(l.iter().any(|x| x.0.ends_with("f.txt") && x.1 == 5), "{:?}", l);
        let o7 = d.join("o7"); arc::ext(sp.to_str().unwrap(), o7.to_str().unwrap()).unwrap();
        let name = l.iter().find(|x| x.0.ends_with("f.txt")).unwrap().0.clone();
        assert_eq!(std::fs::read(o7.join(&name)).unwrap(), b"seven");
        let one = d.join("one.txt"); arc::one(sp.to_str().unwrap(), &name, one.to_str().unwrap()).unwrap();
        assert_eq!(std::fs::read(one).unwrap(), b"seven");
    }
    #[test] fn index_junk_del() {
        let d = tmp("b"); std::fs::create_dir_all(d.join("p/cache")).unwrap(); std::fs::create_dir_all(d.join("empty")).unwrap();
        std::fs::write(d.join("p/cache/c.bin"), vec![0u8; 100]).unwrap(); std::fs::write(d.join("p/Report Final.pdf"), b"x").unwrap(); std::fs::write(d.join("a.tmp"), b"1234").unwrap();
        assert!(idx::build(d.to_str().unwrap(), false) >= 5);
        assert!(idx::query("rpf", 5, 2, "", "").contains("Report Final.pdf"));
        assert!(idx::query("p", 5, 1, d.to_str().unwrap(), "").lines().any(|l| l.ends_with("/p")));
        let ip = d.join("i.idx"); assert!(idx::save(ip.to_str().unwrap())); assert!(idx::load(ip.to_str().unwrap()) >= 5);
        let j = scan::junk(d.to_str().unwrap());
        assert!(j.contains("Cache\t100") && j.contains("Temp files\t4") && j.contains("Empty folders"), "{}", j);
        assert!(scan::treemap(d.to_str().unwrap()).lines().any(|l| l.starts_with("101\t1\t")));
        assert!(scan::pdel(d.join("p").to_str().unwrap()) && !d.join("p").exists());
    }
    #[test] fn dup() {
        let d = tmp("c"); for n in ["1", "2"] { std::fs::write(d.join(n), vec![7u8; 2000]).unwrap(); } std::fs::write(d.join("3"), vec![8u8; 2000]).unwrap();
        assert_eq!(scan::dupes(d.to_str().unwrap(), 1).lines().count(), 2);
    }
}
#[cfg(test)]
mod iso { #[test] fn real_iso() { if let Ok(p) = std::env::var("ISO") { let l = crate::arc::list(&p).unwrap(); eprintln!("{:?}", l); assert!(l.iter().any(|x| x.0 == "Sub/b.txt")); let o = std::env::temp_dir().join("isoo"); let _ = std::fs::remove_dir_all(&o); crate::arc::ext(&p, o.to_str().unwrap()).unwrap(); assert_eq!(std::fs::read_to_string(o.join("A_long_Name.txt")).unwrap(), "isohello\n"); } } }
