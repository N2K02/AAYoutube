//! Bounded version validation for media compatibility diagnostics.
fn range(value: &[u16]) -> Option<(usize, usize)> {
    // Android-facing adapter passes pre-trimmed input; reject every non-ASCII
    // control or separator that could inject log fields.
    if value.is_empty() || value.len() > 80 { return None; }
    let alnum = |c: u16| matches!(c, 48..=57 | 65..=90 | 97..=122);
    if !alnum(value[0]) { return None; }
    if !value.iter().all(|&c| alnum(c) || matches!(c, 32 | 40 | 41 | 43 | 45 | 46 | 95)) {
        return None;
    }
    Some((0, value.len()))
}

/// JNI provides a valid, aligned slice for the duration of the call.
/// Returns 1 only for an accepted version label.
/// # Safety
/// Non-null input must be valid for len UTF-16 units.
#[no_mangle]
pub unsafe extern "C" fn aay_media_version_valid(input: *const u16, len: usize) -> i32 {
    if input.is_null() || len == 0 || len > 80 { return 0; }
    let value = unsafe { core::slice::from_raw_parts(input, len) };
    i32::from(range(value).is_some())
}

#[cfg(test)]
mod tests {
    use super::*;
    fn valid(s: &str) -> bool {
        let value: Vec<u16> = s.encode_utf16().collect();
        unsafe { aay_media_version_valid(value.as_ptr(), value.len()) == 1 }
    }
    #[test]
    fn valid_versions() {
        for s in ["16.1", "10.5-exp", "16.1 (release)", "a_1+2", "x"] { assert!(valid(s)); }
        assert!(valid(&"a".repeat(80)));
    }
    #[test]
    fn rejects_invalid_and_unbounded_values() {
        for s in ["", " ", "-1", "16.1\nsecret=x", "https://example.com", "16.é", "x\0", "x\t"] { assert!(!valid(s)); }
        assert!(!valid(&"x".repeat(81)));
        assert_eq!(unsafe { aay_media_version_valid(core::ptr::null(), 1) }, 0);
        assert_eq!(unsafe { aay_media_version_valid(core::ptr::null(), usize::MAX) }, 0);
    }
}
