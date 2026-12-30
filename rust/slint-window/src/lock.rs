//! Whether the core holds its folder's lock (`unichat.lock`): a link counts only while it does. A core killed leaves
//! `core-link.json` behind, and the port in it may be anyone's afterwards; the token never goes there.
//! The lock is the one Java's `FileChannel.tryLock` takes: a POSIX record lock (fcntl) on Unix, `LockFileEx` on
//! Windows. Probing it takes it for an instant when nobody holds it.

use std::fs::{File, OpenOptions};
use std::path::Path;

/// The lock file's name, as the Java core's `OneInstance.LOCK`.
pub const FILE: &str = "unichat.lock";

/// Whether another program holds `dir`'s lock. No lock file, or one that can't be opened, holds nothing.
#[must_use]
pub fn held(dir: &Path) -> bool {
    let Ok(file) = OpenOptions::new().write(true).open(dir.join(FILE)) else {
        return false;
    };
    taken_by_another(&file)
}

#[cfg(unix)]
fn taken_by_another(file: &File) -> bool {
    use rustix::fs::{FlockOperation, fcntl_lock};
    use rustix::io::Errno;
    match fcntl_lock(file, FlockOperation::NonBlockingLockExclusive) {
        Ok(()) => {
            let _ = fcntl_lock(file, FlockOperation::NonBlockingUnlock);
            false
        }
        Err(e) => e == Errno::AGAIN || e == Errno::ACCESS,
    }
}

#[cfg(windows)]
fn taken_by_another(file: &File) -> bool {
    match file.try_lock() {
        Ok(()) => {
            let _ = file.unlock();
            false
        }
        Err(std::fs::TryLockError::WouldBlock) => true,
        Err(std::fs::TryLockError::Error(_)) => false,
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn folder(name: &str) -> std::path::PathBuf {
        let dir = std::env::temp_dir().join(format!("unichat-slint-lock-{name}-{}", std::process::id()));
        std::fs::create_dir_all(&dir).unwrap();
        dir
    }

    #[test]
    fn no_lock_file_holds_nothing() {
        assert!(!held(&folder("none")));
    }

    #[test]
    fn a_lock_file_nobody_holds_holds_nothing() {
        let dir = folder("free");
        std::fs::write(dir.join(FILE), b"").unwrap();
        assert!(!held(&dir));
        assert!(!held(&dir), "the probe let it go");
    }
}
