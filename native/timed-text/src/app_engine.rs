//! Per-instance Android application state. The JNI adapter owns a direct
//! buffer; only this engine mutates it in native mode. No global mutable state,
//! allocation, JNI references, or callbacks are retained by Rust.
const SLOTS: usize = 8;
const ABI: i64 = 0x41415901;

fn dispatch(s: &mut [i64; SLOTS], op: i32, a: i64, b: i64) -> i64 {
    match op {
        0 => ABI,
        1 if (0..SLOTS as i64).contains(&a) => s[a as usize],
        2 if (0..SLOTS as i64).contains(&a) => { s[a as usize] = b; b },
        // Terminal transport: pending command, pending serial, last issued serial.
        10 => {
            match a {
                5 | 10 => { s[2] = s[2].wrapping_add(1); s[0] = a; s[1] = s[2]; }
                2 | 3 | 4 | 7 | 8 | 12 => { s[0] = 0; s[1] = 0; }
                _ => {}
            }
            s[1]
        },
        11 => { if s[0] == a && s[1] == b { s[0] = 0; s[1] = 0; } 0 },
        12 => { s[0] = 0; s[1] = 0; 0 },
        // Cookie reset: 0 idle, 1 waiting for cookie callback, 2 waiting for home.
        20 => if s[0] != 0 { 0 } else { s[0] = 1; s[1] = s[1].wrapping_add(1); s[1] },
        21 => if s[0] == 1 && s[1] == a { s[0] = 2; 1 } else { 0 },
        22 => if s[0] == 2 { s[0] = 0; 1 } else { 0 },
        23 => if s[0] == 1 { 0 } else { s[1] = s[1].wrapping_add(1); s[0] = 0; 1 },
        // Web playback: slot 0 wanted, 1 retries, 2 window, 3 recovery deadline.
        // Return the actual attempt number, or zero when exhausted.
        30 => {
            if a.wrapping_sub(s[2]) > 60_000 { s[2] = a; s[1] = 0; }
            if s[1] >= 2 { 0 } else { s[1] += 1; s[1] }
        },
        31 => { s[1] = 0; s[2] = 0; s[3] = 0; 0 },
        // Audio focus callback state; platform still owns the real request.
        40 => { s[0] = 1; s[1] = 0; 0 },
        41 => { s[0] = 0; 0 },
        _ => i64::MIN,
    }
}

/// # Safety
/// The caller must provide writable, exclusive storage of at least 64 bytes.
/// Unaligned access is supported, so there is no ABI alignment dependency.
#[no_mangle]
pub unsafe extern "C" fn aay_app_dispatch(ptr: *mut u8, len: usize, op:i32, a:i64,b:i64)->i64 {
    if ptr.is_null() || len != SLOTS * 8 { return i64::MIN; }
    let ptr = ptr.cast::<[i64; SLOTS]>();
    let mut state = unsafe { ptr.read_unaligned() };
    let result = dispatch(&mut state,op,a,b);
    unsafe { ptr.write_unaligned(state); }
    result
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test] fn transport_acknowledgements_are_instance_local() {
        let mut s=[0;SLOTS];let mut other=[0;SLOTS];
        assert_eq!(dispatch(&mut s,10,5,0),1);
        assert_eq!(dispatch(&mut s,10,5,0),2);
        dispatch(&mut s,11,5,1);
        assert_eq!(s[1],2);
        dispatch(&mut s,11,5,2);
        assert_eq!(s[0],0);
        assert_eq!(dispatch(&mut other,10,10,0),1);
        assert_eq!(dispatch(&mut s,10,10,0),3);
        dispatch(&mut s,10,4,0);
        assert_eq!(s[1],0);
        assert_eq!(other[0],10);
    }
    #[test] fn reset_rejects_late_callbacks_and_unsafe_cancel() {
        let mut s=[0;SLOTS];
        assert_eq!(dispatch(&mut s,20,0,0),1);
        assert_eq!(dispatch(&mut s,20,0,0),0);
        assert_eq!(dispatch(&mut s,23,0,0),0);
        assert_eq!(dispatch(&mut s,21,2,0),0);
        assert_eq!(dispatch(&mut s,21,1,0),1);
        assert_eq!(dispatch(&mut s,23,0,0),1);
        assert_eq!(dispatch(&mut s,20,0,0),3);
        assert_eq!(dispatch(&mut s,21,1,0),0);
        assert_eq!(dispatch(&mut s,21,3,0),1);
        assert_eq!(dispatch(&mut s,22,0,0),1);
    }
    #[test] fn retry_budget_and_focus_state() {
        let mut s=[0;SLOTS];
        dispatch(&mut s,2,0,1);
        assert_eq!(dispatch(&mut s,30,1,0),1);
        assert_eq!(dispatch(&mut s,30,60_000,0),2);
        assert_eq!(dispatch(&mut s,30,60_000,0),0);
        assert_eq!(dispatch(&mut s,30,60_001,0),1);
        dispatch(&mut s,31,0,0);
        assert_eq!(s[0],1);
        assert_eq!(s[1],0);
        assert_eq!(s[2],0);
        assert_eq!(s[3],0);
        dispatch(&mut s,2,1,1);
        dispatch(&mut s,40,0,0);
        assert_eq!(&s[..2],&[1,0]);
        dispatch(&mut s,41,0,0);
        assert_eq!(s[0],0);
    }
    #[test] fn ffi_validates_buffer_and_handles_unaligned_storage() {
        let mut b=[0u8;65];
        unsafe {
            assert_eq!(aay_app_dispatch(b.as_mut_ptr(),63,0,0,0),i64::MIN);
            let p=b.as_mut_ptr().add(1);
            assert_eq!(aay_app_dispatch(p,64,0,0,0),ABI);
            assert_eq!(aay_app_dispatch(p,64,2,3,123),123);
            assert_eq!(aay_app_dispatch(p,64,1,3,0),123);
        }
    }
}
