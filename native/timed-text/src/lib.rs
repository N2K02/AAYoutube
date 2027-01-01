//! Generic bounded timestamped UTF-16 text parser; no I/O or media decoding.
#![cfg_attr(feature = "lean", no_std)]
mod performance;
mod song;
mod player_state;
mod media_diagnostics;
mod media_policy;
mod app_engine;
pub const MAX_UNITS: usize = 512_000;
const FORMAT: i32 = 1;
const ASCII_SPACE: u16 = 32;

fn digit(c: u16) -> Option<i32> {
    if (48..=57).contains(&c) { Some((c - 48) as i32) } else { None }
}

// Exact legacy grammar: 1-2 minute digits, 2 second digits, optional
// 1-3 fractional digits. Seconds 60..99 are intentionally accepted.
fn stamp(text: &[u16], start: usize, open: u16, close: u16) -> Option<(usize, i32)> {
    if *text.get(start)? != open { return None; }
    let mut i = start + 1;
    let mut minutes = digit(*text.get(i)?)?;
    i += 1;
    if let Some(d) = text.get(i).and_then(|&c| digit(c)) {
        minutes = minutes * 10 + d;
        i += 1;
    }
    if *text.get(i)? != b':' as u16 { return None; }
    i += 1;
    let seconds = 10 * digit(*text.get(i)?)? + digit(*text.get(i + 1)?)?;
    i += 2;
    let mut fraction = 0;
    if text.get(i) == Some(&(b'.' as u16)) {
        i += 1;
        let mut scale = 100;
        let mut digits = 0;
        while scale != 0 {
            let Some(d) = text.get(i).and_then(|&c| digit(c)) else { break; };
            fraction += d * scale;
            scale /= 10;
            digits += 1;
            i += 1;
        }
        if digits == 0 { return None; }
    }
    if text.get(i) != Some(&close) { return None; }
    Some((i + 1, minutes * 60_000 + seconds * 1_000 + fraction))
}

// Host Java regex \s is ASCII; Android ICU uses Unicode White_Space. Kotlin String.trim's whitespace
// predicate includes Character.isWhitespace OR Character.isSpaceChar.
fn regex_space(c: u16, unicode: bool) -> bool {
    matches!(c, 9..=13 | 32) || (unicode &&
        matches!(c, 0x0085 | 0x00a0 | 0x1680 | 0x2000..=0x200a |
                    0x2028 | 0x2029 | 0x202f | 0x205f | 0x3000))
}
fn trim_space(c: u16) -> bool {
    matches!(c, 9..=13 | 28..=32 | 0x00a0 | 0x1680 | 0x2000..=0x200a |
                0x2028 | 0x2029 | 0x202f | 0x205f | 0x3000)
}

/// The C bridge owns all bounded scratch storage. The no_std release library
/// doesn't allocate, touch a file, start a thread, or depend on a Rust runtime.
#[repr(C)]
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub struct Pair {
    ms: i32,
    row: i32,
}

fn parse_into(
    text: &[u16],
    unicode_space: bool,
    out: &mut [i32],
    visible: &mut [u16],
    pairs: &mut [Pair],
) -> Option<usize> {
    if text.len() > MAX_UNITS || visible.len() < text.len() ||
        out.len() < text.len().checked_mul(2)?.checked_add(3)? ||
        pairs.len() < text.len() / 6 { return None; }
    let mut cursor = 2;
    let mut row_count = 0;
    let mut pair_count = 0;
    for line in text.split(|&c| c == 10 || c == 13) {
        let mut i = 0;
        let mut visible_len = 0;
        let first_pair = pair_count;
        while i < line.len() {
            if let Some((next, ms)) = stamp(line, i, b'[' as u16, b']' as u16) {
                *pairs.get_mut(pair_count)? = Pair { ms, row: row_count };
                pair_count += 1;
                i = next;
            } else {
                *visible.get_mut(visible_len)? = *line.get(i)?;
                visible_len += 1;
                i += 1;
            }
        }
        if first_pair == pair_count { continue; }

        // The old parser removes line stamps FIRST, so word timestamps formed
        // by removing bracket timestamps are recognized on the second pass.
        let visible = visible.get(..visible_len)?;
        let text_start = cursor + 1;
        let mut write = text_start;
        let mut end = text_start;
        let mut was_space = false;
        i = 0;
        while i < visible.len() {
            let mut c;
            if let Some((next, _)) = stamp(visible, i, b'<' as u16, b'>' as u16) {
                c = ASCII_SPACE;
                i = next;
            } else {
                c = *visible.get(i)?;
                i += 1;
            }
            if regex_space(c, unicode_space) {
                if was_space { continue; }
                was_space = true;
                c = ASCII_SPACE;
            } else {
                was_space = false;
            }
            // Trim by skipping leading Java/Kotlin whitespace and tracking
            // the last non-trim character. Internal non-ASCII spacing is
            // retained on the ASCII JVM, collapsed with Android ICU.
            if write == text_start && trim_space(c) { continue; }
            *out.get_mut(write)? = i32::from(c);
            write += 1;
            if !trim_space(c) { end = write; }
        }
        if end == text_start {
            pair_count = first_pair;
            continue;
        }
        *out.get_mut(cursor)? = i32::try_from(end - text_start).ok()?;
        cursor = end;
        row_count += 1;
    }

    // Order by timestamp then original row. Copies of the same timestamp
    // on one row are identical; this yields the old stable ordering without
    // allocating for a stable sort.
    let pairs = pairs.get_mut(..pair_count)?;
    pairs.sort_unstable_by_key(|p| (p.ms, p.row));
    *out.get_mut(0)? = FORMAT;
    *out.get_mut(1)? = row_count;
    *out.get_mut(cursor)? = i32::try_from(pair_count).ok()?;
    cursor += 1;
    for p in pairs {
        *out.get_mut(cursor)? = p.ms;
        *out.get_mut(cursor+1)? = p.row;
        cursor += 2;
    }
    Some(cursor)
}

/// FFI never allocates or transfers ownership. Return 0 on invalid capacity
/// or source, otherwise the number of output integers written.
/// # Safety
/// Each pointer must be aligned and valid for the corresponding slice length;
/// the slices must not overlap and must stay alive for this call.
#[no_mangle]
pub unsafe extern "C" fn aay_timed_text_parse(
    input: *const u16, len: usize, unicode_space: u8,
    out: *mut i32, out_len: usize, visible: *mut u16,
    visible_len: usize, pairs: *mut Pair, pair_len: usize,
) -> usize {
    if len > MAX_UNITS || input.is_null() || out.is_null() ||
        visible.is_null() || pairs.is_null() ||
        out_len > 2*MAX_UNITS+3 || visible_len > MAX_UNITS ||
        pair_len > MAX_UNITS/6+1 { return 0; }
    // The JNI adapter allocates zero-initialized slabs at checked lengths.
    let input = unsafe { core::slice::from_raw_parts(input, len) };
    let out = unsafe { core::slice::from_raw_parts_mut(out, out_len) };
    let visible = unsafe { core::slice::from_raw_parts_mut(visible, visible_len) };
    let pairs = unsafe { core::slice::from_raw_parts_mut(pairs, pair_len) };
    parse_into(input, unicode_space != 0, out, visible, pairs).unwrap_or(0)
}

// No panicking input path: source grammar lookups, every buffer access and
// all capacities are checked; the tuple comparator is total. On a genuine
// impossible invariant failure abort rather than unwinding across JNI.
#[cfg(feature = "lean")]
extern "C" { fn abort() -> !; }

#[cfg(feature = "lean")]
#[panic_handler]
fn panic(_info: &core::panic::PanicInfo<'_>) -> ! {
    unsafe { abort() }
}

// The prebuilt core can contain unwind-table references even when our crate
// uses panic=abort. Android's loader resolves them eagerly. No unwinding
// through our JNI boundary is supported (including ARM EHABI), so if the
// personality were ever invoked, abort rather than reading ABI-specific
// unwind arguments or pretending an exception had been handled.
#[cfg(feature = "lean")]
#[no_mangle]
pub extern "C" fn rust_eh_personality() -> ! {
    unsafe { abort() }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn packed(data: &[u16], unicode: bool) -> Option<Vec<i32>> {
        let mut out = vec![0; data.len()*2+3];
        let mut visible = vec![0; data.len()];
        let mut pairs = vec![Pair {ms:0,row:0}; data.len()/6+1];
        let n = parse_into(data, unicode, &mut out, &mut visible, &mut pairs)?;
        out.truncate(n);
        Some(out)
    }
    fn parse_text(text: &str, unicode: bool) -> Vec<(i32, String)> {
        let data = packed(&text.encode_utf16().collect::<Vec<_>>(), unicode).unwrap();
        let mut i=2;
        let mut rows=Vec::new();
        for _ in 0..data[1] {
            let len=data[i] as usize; i+=1;
            rows.push(String::from_utf16(&data[i..i+len].iter().map(|&v| v as u16).collect::<Vec<_>>()).unwrap());
            i+=len;
        }
        let count=data[i] as usize; i+=1;
        (0..count).map(|n| (data[i+2*n], rows[data[i+2*n+1] as usize].clone())).collect()
    }
    #[test]
    fn sorted_chronology_and_duplicates() {
        assert_eq!(parse_text("[1:02.4][00:01.003]A\r\n[00:01.003]B\r[00:99]C",false),
            vec![(1003,"A".into()), (1003,"B".into()), (62400,"A".into()), (99000,"C".into())]);
    }
    #[test]
    fn malformed_and_word_stamps() {
        assert_eq!(parse_text("[123:01]ignored\n[00:01.]ignored\n[00:01.1234]ignored\n[00:01]<00:[00:02]12>  test\t<00:13> text <00:99.1234> [ar:x]",false),
            vec![(1000,"test text <00:99.1234> [ar:x]".into()), (2000,"test text <00:99.1234> [ar:x]".into())]);
    }
    #[test]
    fn unicode_and_whitespace() {
        assert_eq!(parse_text("[00:01]\u{2000} X\u{00a0}Y  🧪\u{3000}\n[00:02]\u{00a0}",false), vec![(1000,"X\u{00a0}Y 🧪".into())]);
        let data=[91,48,58,48,49,93,0xd800];
        assert_eq!(&packed(&data,false).unwrap()[..4], &[1,1,1,0xd800]);
    }
    #[test]
    fn android_icu_unicode_spaces() {
        assert_eq!(parse_text("[00:01] A\u{0085}B\u{00a0}C\u{2028}D ",true), vec![(1000,"A B C D".into())]);
        assert_eq!(parse_text("[00:01] A\u{0085}B\u{00a0}C\u{2028}D ",false), vec![(1000,"A\u{0085}B\u{00a0}C\u{2028}D".into())]);
    }
    #[test]
    fn bounded_and_deduplicated_packing() {
        assert!(packed(&vec![42; MAX_UNITS+1], false).is_none());
        let input=("[00:01]".repeat(10_000)+&"x".repeat(200_000)).encode_utf16().collect::<Vec<_>>();
        let result=packed(&input,false).unwrap();
        assert_eq!(result[1],1);
        assert_eq!(result[2],200_000);
        assert!(result.len()<input.len()*2);
    }
    #[test]
    fn arbitrary_utf16_always_bounded() {
        let mut state=777u64;
        for n in 0..1024 {
            let mut data=Vec::new();
            for _ in 0..n {
                state=state.wrapping_mul(6364136223846793005).wrapping_add(1);
                data.push((state>>32) as u16);
            }
            let result=packed(&data,false).unwrap();
            assert!(result.len()<=2*n+3);
        }
    }
    #[test]
    fn invalid_scratch_returns_failure() {
        let input=[91,48,58,48,49,93,65];
        let mut scratch=[0u16;7];
        let mut pairs=[Pair{ms:0,row:0};2];
        let mut out=[0i32;17];
        assert!(parse_into(&input,false,&mut out[..5],&mut scratch,&mut pairs).is_none());
        assert!(parse_into(&input,false,&mut out,&mut scratch[..1],&mut pairs).is_none());
        assert!(parse_into(&input,false,&mut out,&mut scratch,&mut pairs[..0]).is_none());
        assert_eq!(parse_into(&input,false,&mut out,&mut scratch,&mut pairs), Some(7));
        assert_eq!(&out[..7], &[1,1,1,65,1,1000,0]);
        assert_eq!(packed(&[],false), Some(vec![1,0,0]));
    }
}
