//! Startup cache (JDK AOT cache `fxt.aot`) of the installed application.
//!
//! The JVM uses the cache only when every class-path JAR has the modification time it was
//! trained with (2000-01-01T00:00:00Z, `AotCacheStamps.JAR_TIME` on the Java side). The copy
//! keeps the times of the payload, which only an updater of 3.12.0 or later has set, and a JAR
//! skipped as identical keeps the time of the installed file. This helper runs from the new
//! payload, so stamping here also fixes updates started by an older version.

use std::fs;
use std::path::{Path, PathBuf};
use std::time::{Duration, SystemTime, UNIX_EPOCH};

use crate::logger::Logger;

/// The cache file next to the main JAR.
pub const CACHE_FILE: &str = "fxt.aot";

/// The time every class-path JAR is trained with: 2000-01-01T00:00:00Z.
pub const JAR_TIME_SECS: u64 = 946_684_800;

/// How deep [`find_app_dirs`] looks below the installation folder (as `AotCacheStamps.SEARCH_DEPTH`).
const SEARCH_DEPTH: usize = 5;

/// The trained JAR time.
pub fn jar_time() -> SystemTime {
    UNIX_EPOCH + Duration::from_secs(JAR_TIME_SECS)
}

/// Sets the JARs of every application folder below `install_dir` (a folder holding
/// [`CACHE_FILE`]: its `*.jar` and `lib/*.jar`) to [`jar_time`]. Never fails: a JAR that cannot
/// be changed is logged and the application starts without the cache, as before.
///
/// Returns the number of JARs changed.
pub fn stamp_install(install_dir: &Path, log: &Logger) -> usize {
    let mut changed = 0;
    let mut failed = 0;
    for app_dir in find_app_dirs(install_dir) {
        for jar in jars(&app_dir) {
            match stamp_file(&jar) {
                Ok(true) => changed += 1,
                Ok(false) => {}
                Err(e) => {
                    failed += 1;
                    log.warn(&format!("Startup cache: cannot set the time of {}: {}", jar.display(), e));
                }
            }
        }
    }
    log.info(&format!(
        "Startup cache: set the time of {} JAR files ({} failed)",
        changed, failed
    ));
    changed
}

/// Sets `jar` to [`jar_time`]; `Ok(false)` when it already had it.
fn stamp_file(jar: &Path) -> std::io::Result<bool> {
    let target = jar_time();
    if fs::metadata(jar)?.modified()? == target {
        return Ok(false);
    }
    let file = fs::OpenOptions::new().write(true).open(jar)?;
    file.set_modified(target)?;
    Ok(true)
}

/// The folders below `root` (inclusive, up to [`SEARCH_DEPTH`]) that hold [`CACHE_FILE`].
pub fn find_app_dirs(root: &Path) -> Vec<PathBuf> {
    let mut found = Vec::new();
    collect_app_dirs(root, 0, &mut found);
    found
}

fn collect_app_dirs(dir: &Path, depth: usize, into: &mut Vec<PathBuf>) {
    if dir.join(CACHE_FILE).is_file() {
        into.push(dir.to_path_buf());
    }
    if depth >= SEARCH_DEPTH {
        return;
    }
    let Ok(entries) = fs::read_dir(dir) else {
        return;
    };
    let mut subdirs: Vec<PathBuf> = entries
        .filter_map(|e| e.ok())
        .filter(|e| e.file_type().map(|t| t.is_dir()).unwrap_or(false))
        .map(|e| e.path())
        .collect();
    subdirs.sort();
    for sub in subdirs {
        collect_app_dirs(&sub, depth + 1, into);
    }
}

/// The class path jpackage builds: the folder's `*.jar` and its `lib/*.jar`.
fn jars(app_dir: &Path) -> Vec<PathBuf> {
    let mut jars = Vec::new();
    add_jars(app_dir, &mut jars);
    add_jars(&app_dir.join("lib"), &mut jars);
    jars
}

fn add_jars(dir: &Path, into: &mut Vec<PathBuf>) {
    let Ok(entries) = fs::read_dir(dir) else {
        return;
    };
    let mut found: Vec<PathBuf> = entries
        .filter_map(|e| e.ok())
        .map(|e| e.path())
        .filter(|p| p.is_file() && p.extension().map(|x| x == "jar").unwrap_or(false))
        .collect();
    found.sort();
    into.extend(found);
}

#[cfg(test)]
mod tests {
    use super::*;

    fn tempdir(name: &str) -> PathBuf {
        let dir = std::env::temp_dir().join(format!(
            "fxt-aot-test-{}-{}-{}",
            name,
            std::process::id(),
            SystemTime::now().duration_since(UNIX_EPOCH).unwrap().as_nanos()
        ));
        fs::create_dir_all(&dir).unwrap();
        dir
    }

    fn null_logger() -> Logger {
        Logger::open(&std::env::temp_dir().join("fxt-aot-test-helper.log"))
    }

    fn touch(path: &Path) {
        fs::create_dir_all(path.parent().unwrap()).unwrap();
        fs::write(path, b"x").unwrap();
    }

    fn mtime(path: &Path) -> SystemTime {
        fs::metadata(path).unwrap().modified().unwrap()
    }

    #[test]
    fn stamps_jars_of_the_folder_with_the_cache() {
        let root = tempdir("stamp");
        let app = root.join("app");
        touch(&app.join(CACHE_FILE));
        touch(&app.join("FreeXmlToolkit.jar"));
        touch(&app.join("lib").join("saxon.jar"));
        touch(&app.join("FreeXmlToolkit.cfg"));
        touch(&root.join("runtime").join("lib").join("other.jar"));

        assert_eq!(stamp_install(&root, &null_logger()), 2);
        assert_eq!(mtime(&app.join("FreeXmlToolkit.jar")), jar_time());
        assert_eq!(mtime(&app.join("lib").join("saxon.jar")), jar_time());
        assert_ne!(mtime(&app.join("FreeXmlToolkit.cfg")), jar_time());
        assert_ne!(mtime(&root.join("runtime").join("lib").join("other.jar")), jar_time());

        // a second run changes nothing
        assert_eq!(stamp_install(&root, &null_logger()), 0);
        fs::remove_dir_all(&root).unwrap();
    }

    #[test]
    fn leaves_an_installation_without_cache_alone() {
        let root = tempdir("nocache");
        let app = root.join("app");
        touch(&app.join("FreeXmlToolkit.jar"));
        assert_eq!(stamp_install(&root, &null_logger()), 0);
        assert_ne!(mtime(&app.join("FreeXmlToolkit.jar")), jar_time());
        fs::remove_dir_all(&root).unwrap();
    }

    #[test]
    fn finds_the_cache_below_the_installation_folder() {
        let root = tempdir("find");
        touch(&root.join("lib").join("app").join(CACHE_FILE));
        assert_eq!(find_app_dirs(&root), vec![root.join("lib").join("app")]);
        fs::remove_dir_all(&root).unwrap();
    }

    #[test]
    fn jar_time_matches_the_java_side() {
        // AotCacheStamps.JAR_TIME = FileTime.fromMillis(946_684_800_000L)
        assert_eq!(jar_time(), UNIX_EPOCH + Duration::from_millis(946_684_800_000));
    }
}
