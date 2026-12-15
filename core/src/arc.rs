use std::{fs::File, io::{self, Read, Seek, SeekFrom}, path::{Component, Path}};

pub type E = (String, u64, bool);
const MAX_BYTES: u64 = 8 << 30;
const MAX_ENTRIES: usize = 100_000;

pub fn is_tar(p: &str) -> bool { let l = p.to_lowercase(); l.ends_with(".tar") || l.ends_with(".tar.gz") || l.ends_with(".tgz") }
fn is7(p: &str) -> bool { p.to_lowercase().ends_with(".7z") }
fn isiso(p: &str) -> bool { p.to_lowercase().ends_with(".iso") }
fn bad() -> io::Error { io::Error::new(io::ErrorKind::InvalidData, "unsafe archive") }
fn oe<T: std::fmt::Display>(e: T) -> io::Error { io::Error::other(e.to_string()) }

fn tar_rd(p: &str) -> io::Result<tar::Archive<Box<dyn Read>>> {
    let f = File::open(p)?;
    let r: Box<dyn Read> = if p.to_lowercase().ends_with(".tar") { Box::new(f) } else { Box::new(flate2::read::GzDecoder::new(f)) };
    Ok(tar::Archive::new(r))
}

pub fn safe(n: &str) -> Option<std::path::PathBuf> {
    let p = Path::new(n);
    if p.components().any(|c| matches!(c, Component::ParentDir | Component::RootDir | Component::Prefix(_))) { return None; }
    Some(p.components().filter(|c| matches!(c, Component::Normal(_))).collect())
}

pub fn list(p: &str) -> io::Result<Vec<E>> {
    let mut o = vec![];
    if is_tar(p) {
        for en in tar_rd(p)?.entries()? {
            let en = en?;
            let n = en.path()?.to_string_lossy().trim_start_matches("./").to_string();
            o.push((n, en.size(), en.header().entry_type().is_dir()));
        }
    } else if is7(p) {
        let r = sevenz_rust::SevenZReader::open(p, sevenz_rust::Password::empty()).map_err(oe)?;
        for f in &r.archive().files { o.push((f.name().to_string(), f.size(), f.is_directory())); }
    } else if isiso(p) {
        for (n, s, d, _) in iso_list(p)? { o.push((n, s, d)); }
    } else {
        let mut z = zip::ZipArchive::new(File::open(p)?)?;
        for i in 0..z.len() { let f = z.by_index_raw(i)?; o.push((f.name().to_string(), f.size(), f.is_dir())); }
    }
    Ok(o)
}

pub fn listing(p: &str) -> io::Result<String> {
    Ok(list(p)?.into_iter().map(|(n, s, d)| format!("{}\t{}\t{}\n", n, s, d as u8)).collect())
}

pub fn check(p: &str) -> io::Result<()> {
    let (mut total, l) = (0u64, list(p)?);
    for (i, (n, s, _)) in l.iter().enumerate() {
        total = total.saturating_add(*s);
        if safe(n).is_none() || total > MAX_BYTES || i >= MAX_ENTRIES { return Err(bad()); }
    }
    if is_tar(p) {
        for en in tar_rd(p)?.entries()? {
            let t = en?.header().entry_type();
            if t.is_symlink() || t.is_hard_link() { return Err(bad()); }
        }
    }
    Ok(())
}

pub fn ext(p: &str, d: &str) -> io::Result<()> {
    check(p)?;
    if is_tar(p) { return tar_rd(p)?.unpack(d); }
    if is7(p) {
        let mut r = sevenz_rust::SevenZReader::open(p, sevenz_rust::Password::empty()).map_err(oe)?;
        return r.for_each_entries(|e, rd| {
            let t = Path::new(d).join(safe(e.name()).ok_or_else(|| sevenz_rust::Error::other("unsafe"))?);
            if e.is_directory() { std::fs::create_dir_all(&t)?; return Ok(true); }
            if let Some(x) = t.parent() { std::fs::create_dir_all(x)?; }
            io::copy(rd, &mut File::create(t)?)?;
            Ok(true)
        }).map_err(oe);
    }
    if isiso(p) {
        let mut f = File::open(p)?;
        for (n, s, dir, lba) in iso_list(p)? {
            let t = Path::new(d).join(safe(&n).ok_or_else(bad)?);
            if dir { std::fs::create_dir_all(&t)?; continue; }
            if let Some(x) = t.parent() { std::fs::create_dir_all(x)?; }
            f.seek(SeekFrom::Start(lba as u64 * 2048))?;
            io::copy(&mut (&mut f).take(s), &mut File::create(t)?)?;
        }
        return Ok(());
    }
    zip::ZipArchive::new(File::open(p)?)?.extract(d).map_err(io::Error::from)
}

pub fn one(p: &str, n: &str, o: &str) -> io::Result<()> {
    let mut w = File::create(o)?;
    if is_tar(p) {
        for en in tar_rd(p)?.entries()? {
            let mut en = en?;
            if en.path()?.to_string_lossy().trim_start_matches("./") == n { io::copy(&mut en, &mut w)?; return Ok(()); }
        }
        Err(io::ErrorKind::NotFound.into())
    } else if is7(p) {
        let mut r = sevenz_rust::SevenZReader::open(p, sevenz_rust::Password::empty()).map_err(oe)?;
        let mut hit = false;
        r.for_each_entries(|e, rd| {
            if e.name() == n { io::copy(rd, &mut w)?; hit = true; return Ok(false); }
            Ok(true)
        }).map_err(oe)?;
        if hit { Ok(()) } else { Err(io::ErrorKind::NotFound.into()) }
    } else if isiso(p) {
        let mut f = File::open(p)?;
        let (_, s, _, lba) = iso_list(p)?.into_iter().find(|x| x.0 == n && !x.2).ok_or(io::ErrorKind::NotFound)?;
        f.seek(SeekFrom::Start(lba as u64 * 2048))?;
        io::copy(&mut (&mut f).take(s), &mut w)?;
        Ok(())
    } else {
        let mut z = zip::ZipArchive::new(File::open(p)?)?;
        io::copy(&mut z.by_name(n)?, &mut w)?;
        Ok(())
    }
}

fn rd(f: &mut File, off: u64, n: usize) -> io::Result<Vec<u8>> {
    f.seek(SeekFrom::Start(off))?;
    let mut b = vec![0; n];
    f.read_exact(&mut b)?;
    Ok(b)
}
fn le32(b: &[u8]) -> u32 { u32::from_le_bytes([b[0], b[1], b[2], b[3]]) }

fn walk(f: &mut File, lba: u32, len: u32, pre: &str, jol: bool, out: &mut Vec<(String, u64, bool, u32)>, depth: u8) -> io::Result<()> {
    if depth > 32 || len > (256 << 20) { return Ok(()); }
    let d = rd(f, lba as u64 * 2048, len as usize)?;
    let mut o = 0usize;
    while o < d.len() {
        let l = d[o] as usize;
        if l == 0 { o = (o / 2048 + 1) * 2048; continue; }
        if l < 34 || o + l > d.len() { break; }
        let r = &d[o..o + l];
        o += l;
        let nl = r[32] as usize;
        if 33 + nl > r.len() { continue; }
        let nb = &r[33..33 + nl];
        if nl == 1 && (nb[0] == 0 || nb[0] == 1) { continue; }
        let mut n = if jol {
            let u: Vec<u16> = nb.chunks_exact(2).map(|c| u16::from_be_bytes([c[0], c[1]])).collect();
            String::from_utf16_lossy(&u)
        } else { String::from_utf8_lossy(nb).into_owned() };
        if let Some(i) = n.rfind(';') { n.truncate(i); }
        if n.ends_with('.') { n.pop(); }
        if n.is_empty() { continue; }
        let dir = r[25] & 2 != 0;
        let full = format!("{}{}", pre, n);
        let (el, sz) = (le32(&r[2..6]), le32(&r[10..14]));
        out.push((if dir { format!("{}/", full) } else { full.clone() }, if dir { 0 } else { sz as u64 }, dir, el));
        if out.len() > 100_000 { return Err(bad()); }
        if dir { walk(f, el, sz, &format!("{}/", full), jol, out, depth + 1)?; }
    }
    Ok(())
}

pub fn iso_list(p: &str) -> io::Result<Vec<(String, u64, bool, u32)>> {
    let mut f = File::open(p)?;
    let (mut root, mut jol) = (None, false);
    for s in 16..48u64 {
        let d = rd(&mut f, s * 2048, 2048)?;
        if &d[1..6] != b"CD001" { break; }
        match d[0] {
            1 if root.is_none() => root = Some(d[156..190].to_vec()),
            2 if d[88] == 0x25 && d[89] == 0x2f && matches!(d[90], 0x40 | 0x43 | 0x45) => { root = Some(d[156..190].to_vec()); jol = true; }
            255 => break,
            _ => {}
        }
    }
    let r = root.ok_or_else(|| io::Error::new(io::ErrorKind::InvalidData, "not iso"))?;
    let mut o = vec![];
    walk(&mut f, le32(&r[2..6]), le32(&r[10..14]), "", jol, &mut o, 0)?;
    Ok(o)
}
