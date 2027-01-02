//! Generic audio/media recovery decisions; no Android state or rendering.
#[no_mangle]
pub extern "C" fn aay_media_policy(op: i32, flags: i32, a: i64, b: i64) -> i64 {
    let f = |n: u32| (flags & (1i32 << n)) != 0;
    match op {
        0 => 1000i64 << a.clamp(0, 5),
        1 => i64::from(a < 4 || f(0)),
        2 => i64::from(f(0) && !f(1) && !f(2) && f(3) && (!f(4) || f(5)) && !f(6)),
        3 => if a > 0 || !f(0) { a } else { b },
        4 => i64::from((f(0) || f(1)) && !f(2) && !f(3) && f(4)),
        // 0 retain, 1 clear without resuming, 2 clear and resume.
        5 => if !f(0) { 0 } else if !f(1) || f(2) || f(3) { 1 }
             else if f(4) { 0 } else if f(5) { 1 } else { 2 },
        // Framework-independent state code, mapped to MediaCompat by JNI client.
        6 => if f(0) && f(1) { 4 } else if f(0) { 3 } else if f(2) || f(3) { 2 }
             else if f(4) || f(5) || f(6) { 4 } else if f(7) { 1 }
             else if f(8) { 2 } else { 0 },
        7 => {
            if b <= 0 { 2 } else {
                // The managed caller supplies Int widths. Use an i64
                // denominator so no multiplication can wrap.
                let mut sample = 1i64;
                while a / (sample * 2) >= b && sample < (1 << 30) { sample *= 2; }
                sample
            }
        },
        8 => i64::from(!f(0) && a >= b),
        // Queue lookup has already resolved string identity on the JVM.
        // a = first matching index (-1 if absent), b = queue length.
        9 => {
            let candidate = if a >= 0 {
                if f(0) { a.wrapping_add(1) } else { a - 1 }
            } else if f(0) && !f(1) && f(2) { 0 } else { -1 };
            if candidate >= 0 && candidate < b { candidate } else { -1 }
        },
        // Account reset phases: 0 idle, 1 cookies, 2 home.
        // -1 means reject the event without any mutation.
        10 => match (a, b) {
            (0, 0) => 1,
            (1, 1) if f(0) => 2,
            (2, 2) => 0,
            (0 | 2, 3) => 0,
            _ => -1,
        },
        11 => if matches!(a, 5 | 10 | 15 | 30) { a } else { 10 },
        12 => {
            let v = f32::from_bits(a as u32);
            let speeds = [0.5f32, 0.75, 1.0, 1.25, 1.5, 1.75, 2.0];
            if !v.is_finite() { 2 } else {
                let mut best = 0;
                let mut distance = (speeds[0] - v).abs();
                for (i, &speed) in speeds.iter().enumerate().skip(1) {
                    let next = (speed - v).abs();
                    if next < distance { best = i; distance = next; }
                }
                best as i64
            }
        },
        // History ring eviction, line packing and elapsed tenths.
        13 => i64::from(a == b),
        14 => i64::from(a.wrapping_add(b) > 900),
        15 => a.wrapping_sub(b) / 100,
        // Audio interruption: CLEAR=0, DEFER=1, HOLD=2.
        16 => if a > 0 { 2 } else if f(0) && f(1) && f(2) { 0 }
              else if f(0) && f(3) { 1 } else if f(0) { 2 }
              else if !f(1) && f(4) { 1 } else { 0 },
        17 => a.wrapping_sub(b).clamp(0,12_000),
        18 => if f(0) { 0 } else if a <= 0 { b } else { a },
        19 => if f(0) { 2000 } else if a <= 0 { 1000 }
              else { (if f(1) { 750i64 } else { 2000i64 }).wrapping_sub(b.wrapping_sub(a)).clamp(100,1000) },
        // Foreground lifecycle: Android executes the service/wakelock action.
        20 => i64::from(!f(0) && !f(1) && !f(2) && !f(3) && !f(4) && f(5)),
        21 => i64::from(f(0) || ((f(1) || f(2)) && !f(3))),
        22 => if f(0) && f(2) && f(3) { 0 } else if f(0) && f(2) { 1 }
              else if f(1) { 2 } else { 3 },
        23 => if f(0) { 0 } else if f(1) { 1 } else if f(2) { 2 }
              else if !f(3) { 3 } else if !f(4) { 4 } else if f(5) { 5 } else { 6 },
        // WebView health status (same order as Kotlin enum).
        24 => if !f(0) || a <= 0 { 4 } else if a < (if f(1) {113} else {120}) { 2 }
              else if !f(2) { 3 } else if !f(1) && b > 45 { 1 } else { 0 },
        // Single-player quality restoration: 0=wait, 1=request.
        // f0=blocked (offline, ad, seek, or focus hold), f1=buffer known,
        // f2=ready, f3=playing, a=buffer ahead ms, b=elapsed ms.
        25 => if f(0) { 0 } else if !f(3) || !f(1) || (f(2) && a >= 750) || b >= 650 { 1 } else { 0 },
        // Early resume only for our observed reload, with playable data.
        // f0=eligible intent, f1=observed reload, f2=ready, f3=already tried.
        26 => i64::from(f(0) && f(1) && f(2) && !f(3) &&
            b >= 120 && b <= 12_000 && (a >= 250 || b >= 900)),
        // Request gate: 0 wait, 1 apply, 2 arm one settle timer, 3 duplicate.
        // f0=same player/range, f1=returning, f2=blocked, f3=buffer known,
        // f4=ready, f5=playing, f6=timer armed.
        27 => if f(0) { 3 } else if !f(1) { 1 } else if f(2) { 0 }
              else if !f(5) || !f(3) || (f(4) && a >= 750) || b >= 650 { 1 }
              else if f(6) { 0 } else { 2 },
        // Stateful transition reducer. The low three bits of the result are
        // an opaque state carried by the document: attempted, complete, cancelled.
        // Actions: 8 check focus, 16 play once, 32 measure completion.
        // a packs buffer-ms, decoded short-side, target short-side (14 bits each).
        // b packs elapsed-ms and positive media-clock advance (21 bits).
        28 => {
            let mut state = i64::from(flags & 7);
            let age = b >> 21;
            let advance = b & ((1 << 21) - 1);
            let ahead = a >> 28;
            let height = (a >> 14) & 16383;
            let target = a & 16383;
            if !f(4) || !(0..12_000).contains(&age) { return state; }
            // Explicit pause, held focus, end, ad or trusted seek permanently
            // cancel this transaction; buffering/seeking alone do not.
            if f(8) || f(9) || f(10) || f(12) || f(16) { return state | 4; }
            if state & 6 != 0 || f(11) || f(13) || !f(6) { return state; }
            if !f(5) && f(14) && target > 0 && height >= target && advance > 50 {
                return state | 2 | 32;
            }
            if state & 1 == 0 && f(3) && f(5) && f(7) && age >= 120 &&
                (ahead >= 250 || age >= 900) {
                if f(15) { state |= 1; return state | 16; }
                return state | 8;
            }
            state
        },
        // Suppress only the app's own source churn, not a later unrelated load.
        // f0=same active single-stream request; a=time since last request,
        // b=transaction age. Negative ages never create an extended grace.
        29 => i64::from((0..3000).contains(&a) || (f(0) && (0..12_000).contains(&b))),
        // Quality reload grace: same ID, paused, wanted, observed; not ended,
        // explicit pause, focus hold, or terminal single-stream state.
        30 => if f(0) && f(1) && f(5) && f(6) && !f(2) && !f(3) && !f(4) && !f(7) {
            a.clamp(0,12_000)
        } else { 0 },
        // Independent video-track selection: retain, suspend, or restore.
        31 => if f(1) { if !f(0) || !f(2) || !f(3) || !f(4) || f(5) { 2 } else { 0 } }
              else if f(0) && f(3) && f(4) && !f(5) && f(6) { 1 } else { 0 },
        // a = media clock progress in permille of expected wall-clock advance; b = frame delta.
        // Frame-counter observation is evidence, not hardware proof.
        32 => i64::from(a >= 500 && (0..=2).contains(&b)),
        // Gecko: consecutive valid stalled windows, visible and still wanted, once per session.
        33 => i64::from(flags == 31 && (2..=3).contains(&a) && b >= 30_000),
        // Gecko session bits: started, browser visible, playing, background allowed,
        // PiP supported, already in PiP. Result: active, high priority, pause, PiP eligible.
        34 if (0..=63).contains(&flags) && a == 0 && b == 0 => {
            let active = f(0) && f(1);
            let priority = f(0) || f(2);
            let pause = !f(0) && f(2) && !f(3);
            let pip = active && f(2) && f(4) && !f(5);
            i64::from(active) | (i64::from(priority)<<1) | (i64::from(pause)<<2) | (i64::from(pip)<<3)
        },
        // Gecko paused media notification: retain its original absolute deadline.
        35 if (0..=1).contains(&flags) && b >= 0 => if f(0) {-1} else if a >= 0 {a} else {b.saturating_add(300_000)},
        36 => if matches!(a, 0 | 1 | 2 | 3 | 5 | 10 | 15) {a} else {3},
        // Smart Song only when a valid hidden decoded-frame sample still shows progress.
        37 => i64::from(flags == 31 && a >= 8_000 && b == 0),
        _ => -1,
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn reconnect_bounds_and_active_work() {
        for (a, expected) in [(i64::MIN,1000),(-1,1000),(0,1000),(1,2000),(4,16000),(5,32000),(i64::MAX,32000)] {
            assert_eq!(aay_media_policy(0,0,a,0),expected);
        }
        assert_eq!(aay_media_policy(1,0,4,0),0);
        assert_eq!(aay_media_policy(1,1,4,0),1);
    }
    #[test]
    fn network_and_recovery_respect_pause_and_other_media() {
        assert_eq!(aay_media_policy(2,9,0,0),1);
        for block in [2,4,16,64] { assert_eq!(aay_media_policy(2,9|block,0,0),0); }
        assert_eq!(aay_media_policy(3,1,0,95000),95000);
        assert_eq!(aay_media_policy(3,0,0,95000),0);
        assert_eq!(aay_media_policy(4,17,0,0),1);
        assert_eq!(aay_media_policy(4,21,0,0),0);
        assert_eq!(aay_media_policy(5,0,0,0),0);
        assert_eq!(aay_media_policy(5,3,0,0),2);
        assert_eq!(aay_media_policy(5,19,0,0),0);
        assert_eq!(aay_media_policy(5,7,0,0),1);
        assert_eq!(aay_media_policy(5,35,0,0),1);
    }
    #[test]
    fn media_state_precedence() {
        assert_eq!(aay_media_policy(6,3,0,0),4);
        assert_eq!(aay_media_policy(6,5,0,0),3);
        assert_eq!(aay_media_policy(6,20,0,0),2);
        assert_eq!(aay_media_policy(6,128,0,0),1);
        assert_eq!(aay_media_policy(6,256,0,0),2);
        assert_eq!(aay_media_policy(6,0,0,0),0);
    }
}

/// Time arithmetic matches Kotlin Long wrapping and Float-to-Long conversion.
/// op 0: extrapolate a reported position (a=position,b=duration,c=now,d=reportedAt).
/// op 1: decide whether to publish a fresh sample (a=position,b=previousPosition,
/// c=now,d=previousAt). The adapter checks state/actions/speed equality first.
#[no_mangle]
pub extern "C" fn aay_media_clock(op:i32, a:i64,b:i64,c:i64,d:i64,rate:f32)->i64 {
    let age = c.wrapping_sub(d);
    match op {
        0 => {
            let moved = (age.clamp(0,20_000) as f32 * rate) as i64;
            let limit = if b > 0 { a.max(b - 1_000) } else { i64::MAX };
            a.wrapping_add(moved).min(limit)
        },
        1 => {
            let expected = b.wrapping_add((age.max(0) as f32 * rate) as i64);
            i64::from((rate == 0.0 && a != b) ||
                a.wrapping_sub(expected).wrapping_abs() > 1_500 ||
                (rate > 0.0 && age >= 60_000))
        },
        // Interruption hold: 0 keep, 1 resume, 2 give up.
        // a=heldSince,b=quietSince,c=now; d contains active/callback bits.
        2 => if c.wrapping_sub(a) >= 1_800_000 { 2 }
             else if d & 1 != 0 || b <= 0 { 0 }
             else if c.wrapping_sub(b) >= (if d & 2 != 0 {750} else {2000}) { 1 } else { 0 },
        _ => -1,
    }
}
#[cfg(test)]
mod clock_cache_tests {
    use super::*;
    #[test]
    fn bounded_clock_and_publish_thresholds() {
        assert_eq!(aay_media_clock(0,60000,200000,305000,5000,1.0),80000);
        assert_eq!(aay_media_clock(0,195000,200000,14000,5000,1.0),199000);
        assert_eq!(aay_media_clock(0,199500,200000,14000,5000,1.0),199500);
        assert_eq!(aay_media_clock(0,60000,200000,4000,5000,2.0),60000);
        assert_eq!(aay_media_clock(1,2500,1000,1000,1000,1.0),0);
        assert_eq!(aay_media_clock(1,2501,1000,1000,1000,1.0),1);
        assert_eq!(aay_media_clock(1,61000,1000,61000,1000,1.0),1);
        assert_eq!(aay_media_clock(1,1001,1000,1000,1000,0.0),1);
    }
    #[test]
    fn artwork_and_memory_boundaries() {
        for (width,wanted,sample) in [(0,0,2),(0,128,1),(512,128,4),(511,128,2),
            (i32::MAX,1,1<<30),(-1,1,1)] {
            assert_eq!(aay_media_policy(7,0,width as i64,wanted as i64),sample);
        }
        assert_eq!(aay_media_policy(8,0,20,20),1);
        assert_eq!(aay_media_policy(8,1,80,20),0);
        assert_eq!(aay_media_policy(8,0,19,20),0);
    }
}

/// Return stable first-occurrence indexes, ignoring zero (blank ID).
/// The adapter owns bounded scratch; no allocation or string encoding in Rust.
/// # Safety
/// The input and output must be valid, aligned and nonoverlapping for their lengths.
#[no_mangle]
pub unsafe extern "C" fn aay_queue_unique(input:*const i32,len:usize,output:*mut i32,cap:usize)->i32 {
    if len > 4096 || cap < 40 || input.is_null() || output.is_null() { return -1; }
    let ids = unsafe { core::slice::from_raw_parts(input,len) };
    let out = unsafe { core::slice::from_raw_parts_mut(output,40) };
    let mut seen = [0i32;40];
    let mut n = 0;
    for (i,&id) in ids.iter().enumerate() {
        if id <= 0 || seen[..n].contains(&id) { continue; }
        seen[n] = id;
        out[n] = i as i32;
        n += 1;
        if n == 40 { break; }
    }
    n as i32
}
#[cfg(test)]
mod app_state_tests {
    use super::*;
    #[test]
    fn queue_boundaries_and_transport_fallback() {
        assert_eq!(aay_media_policy(9,1,0,3),1);
        assert_eq!(aay_media_policy(9,1,2,3),-1);
        assert_eq!(aay_media_policy(9,5,-1,3),0);
        assert_eq!(aay_media_policy(9,7,-1,3),-1);
        assert_eq!(aay_media_policy(9,0,0,3),-1);
        assert_eq!(aay_media_policy(9,0,2,3),1);
        let ids = [0,5,5,6,0,1]; let mut out=[-1;40];
        assert_eq!(unsafe { aay_queue_unique(ids.as_ptr(),ids.len(),out.as_mut_ptr(),40) },3);
        assert_eq!(&out[..3], &[1,3,5]);
        let many: [i32;100] = core::array::from_fn(|i| i as i32 + 1);
        assert_eq!(unsafe { aay_queue_unique(many.as_ptr(),many.len(),out.as_mut_ptr(),40) },40);
        assert_eq!(out[39],39);
    }
    #[test]
    fn session_and_preferences() {
        assert_eq!(aay_media_policy(10,0,0,0),1);
        assert_eq!(aay_media_policy(10,0,1,1),-1);
        assert_eq!(aay_media_policy(10,1,1,1),2);
        assert_eq!(aay_media_policy(10,0,1,3),-1);
        assert_eq!(aay_media_policy(10,0,2,2),0);
        assert_eq!(aay_media_policy(11,0,7,0),10);
        assert_eq!(aay_media_policy(11,0,30,0),30);
        assert_eq!(aay_media_policy(12,0,1.125f32.to_bits() as i64,0),2);
        assert_eq!(aay_media_policy(12,0,f32::NAN.to_bits() as i64,0),2);
    }
}

/// Stable filtering of a library snapshot; nonzero marks the selected ID.
/// # Safety
/// Input and output must be aligned, nonoverlapping and valid for their lengths.
#[no_mangle]
pub unsafe extern "C" fn aay_library_keep(input:*const i32,len:usize,output:*mut i32,cap:usize)->i32 {
    if len > 4096 || cap > len || input.is_null() || output.is_null() {return -1;}
    let input=unsafe{core::slice::from_raw_parts(input,len)};
    let out=unsafe{core::slice::from_raw_parts_mut(output,cap)};
    let mut n=0;
    for (i,&matched) in input.iter().enumerate() {
        if n==cap {break;}
        if matched==0 {out[n]=i as i32;n+=1;}
    }
    n as i32
}
#[cfg(test)]
mod remaining_tests {
    use super::*;
    #[test] fn library_keeps_order_and_duplicate_unrelated_ids() {
        let v=[0,1,0,1,0];let mut out=[-1;5];
        assert_eq!(unsafe{aay_library_keep(v.as_ptr(),5,out.as_mut_ptr(),2)},2);
        assert_eq!(&out[..2],&[0,2]);
        assert_eq!(unsafe{aay_library_keep(v.as_ptr(),5,out.as_mut_ptr(),5)},3);
        assert_eq!(&out[..3],&[0,2,4]);
    }
    #[test] fn history_audio_and_navigation() {
        assert_eq!(aay_media_policy(13,0,96,96),1);
        assert_eq!(aay_media_policy(14,0,800,100),0);
        assert_eq!(aay_media_policy(15,0,1500,1000),5);
        assert_eq!(aay_media_policy(16,7,2,0),2);
        assert_eq!(aay_media_policy(16,9,0,0),1);
        assert_eq!(aay_media_policy(16,7,0,0),0);
        assert_eq!(aay_media_clock(2,1000,2000,2750,2,0.0),1);
        assert_eq!(aay_media_clock(2,1000,2000,2750,3,0.0),0);
        assert_eq!(aay_media_clock(2,1000,2000,1801000,0,0.0),2);
        assert_eq!(aay_media_policy(22,13,0,0),0);
        assert_eq!(aay_media_policy(23,0,0,0),3);
        assert_eq!(aay_media_policy(24,7,114,500),0);
        assert_eq!(aay_media_policy(24,5,114,0),2);
    }
}

#[cfg(test)]
mod quality_transition_tests {
    use super::*;
    #[test] fn hd_request_is_immediate_when_healthy_and_bounded_when_buffer_is_thin() {
        assert_eq!(aay_media_policy(25,14,750,0),1);
        assert_eq!(aay_media_policy(25,14,749,0),0);
        assert_eq!(aay_media_policy(25,14,0,649),0);
        assert_eq!(aay_media_policy(25,14,0,650),1);
        assert_eq!(aay_media_policy(25,15,5000,650),0);
        assert_eq!(aay_media_policy(25,8,0,0),1);
        assert_eq!(aay_media_policy(25,6,0,0),1);
    }
    #[test] fn resume_is_once_only_ready_and_bounded() {
        assert_eq!(aay_media_policy(26,7,250,119),0);
        assert_eq!(aay_media_policy(26,7,250,120),1);
        assert_eq!(aay_media_policy(26,7,0,899),0);
        assert_eq!(aay_media_policy(26,7,0,900),1);
        assert_eq!(aay_media_policy(26,7,5000,12001),0);
        for bits in [6,5,3,15] { assert_eq!(aay_media_policy(26,bits,5000,1000),0); }
    }
}

#[cfg(test)]
mod single_stream_reducer_tests {
    use super::*;
    const ACTIVE: i32 = 16;
    const OBSERVED: i32 = 8;
    const PAUSED: i32 = 32;
    const READY: i32 = 64;
    const WANTED: i32 = 128;
    const MEASURE: i32 = 16384;
    const CLEAR: i32 = 32768;
    fn sample(flags:i32, ahead:i64, height:i64, target:i64, age:i64, delta:i64)->i64 {
        aay_media_policy(28,flags,(ahead<<28)|(height<<14)|target,(age<<21)|delta)
    }
    #[test] fn request_gate_deduplicates_and_arms_once() {
        assert_eq!(aay_media_policy(27,1,0,0),3);
        assert_eq!(aay_media_policy(27,0,0,0),1);
        let thin=2|8|16|32;
        assert_eq!(aay_media_policy(27,thin,749,0),2);
        assert_eq!(aay_media_policy(27,thin|64,749,0),0);
        assert_eq!(aay_media_policy(27,thin,750,0),1);
        assert_eq!(aay_media_policy(27,thin,0,650),1);
        assert_eq!(aay_media_policy(27,thin|4,5000,650),0);
    }
    #[test] fn focus_check_and_resume_are_two_phase_and_one_shot() {
        let flags=ACTIVE|OBSERVED|PAUSED|READY|WANTED;
        assert_eq!(sample(flags,500,144,720,119,0),0);
        assert_eq!(sample(flags,500,144,720,120,0),8);
        assert_eq!(sample(flags|CLEAR,500,144,720,120,0),17);
        assert_eq!(sample(flags|CLEAR|1,500,144,720,900,0),1);
        for block in [256,512,1024,4096,65536] {
            assert_eq!(sample(flags|CLEAR|block,500,144,720,900,0),4);
        }
        for block in [2048,8192] {
            assert_eq!(sample(flags|CLEAR|block,500,144,720,900,0),0);
        }
        assert_eq!(sample(flags|CLEAR,500,144,720,12000,0),0);
    }
    #[test] fn completion_requires_dimensions_clock_and_active_video() {
        let flags=ACTIVE|READY|MEASURE|WANTED;
        assert_eq!(sample(flags,500,360,720,200,100),0);
        assert_eq!(sample(flags,500,720,720,200,50),0);
        assert_eq!(sample(flags,500,720,720,200,51),34);
        assert_eq!(sample(flags|2,500,720,720,300,100),2);
        assert_eq!(sample(flags & !ACTIVE,500,720,720,200,100),0);
        assert_eq!(sample(flags|PAUSED,500,720,720,200,100),0);
    }
    #[test] fn reload_suppression_and_grace_are_bounded() {
        assert_eq!(aay_media_policy(29,0,2999,12000),1);
        assert_eq!(aay_media_policy(29,0,3000,5000),0);
        assert_eq!(aay_media_policy(29,1,5000,11999),1);
        assert_eq!(aay_media_policy(29,1,5000,12000),0);
        assert_eq!(aay_media_policy(30,99,20000,0),12000);
        assert_eq!(aay_media_policy(30,99|128,1000,0),0);
        assert_eq!(aay_media_policy(30,99|16,1000,0),0);
    }
}

#[cfg(test)]
mod independent_track_tests {
    use super::*;
    #[test]
    fn independent_track_guard() {
        assert_eq!(aay_media_policy(31, 89, 0, 0), 1);
        for mask in [1, 8, 16, 64] { assert_eq!(aay_media_policy(31, 89 & !mask, 0, 0), 0); }
        assert_eq!(aay_media_policy(31, 89 | 32, 0, 0), 0);
        assert_eq!(aay_media_policy(31, 31, 0, 0), 0);
        for mask in [1, 4, 8, 16] { assert_eq!(aay_media_policy(31, 31 & !mask, 0, 0), 2); }
        assert_eq!(aay_media_policy(31, 31 | 32, 0, 0), 2);
        for (a,b,expected) in [(499,0,0),(500,0,1),(500,2,1),(500,3,0),(500,-1,0)] {
            assert_eq!(aay_media_policy(32,0,a,b),expected);
        }
    }
}

#[cfg(test)]
mod gecko_recovery_tests {
    use super::*;
    #[test] fn bounded_visible_recovery(){
        assert_eq!(aay_media_policy(33,31,2,30000),1);
        for bit in 0..5 {assert_eq!(aay_media_policy(33,31^(1<<bit),2,30000),0);}
        assert_eq!(aay_media_policy(33,31,1,30000),0);
        assert_eq!(aay_media_policy(33,31,2,29999),0);
        assert_eq!(aay_media_policy(33,31,4,30000),0);
    }
}

#[cfg(test)]
mod gecko_visibility_tests {
    use super::*;
    #[test] fn all_session_policy_combinations() {
        for flags in 0..64 {
            let bit = |n| flags & (1<<n) != 0;
            let actual = aay_media_policy(34,flags,0,0);
            assert_eq!(actual&1 != 0,bit(0)&&bit(1));
            assert_eq!(actual&2 != 0,bit(0)||bit(2));
            assert_eq!(actual&4 != 0,!bit(0)&&bit(2)&&!bit(3));
            assert_eq!(actual&8 != 0,bit(0)&&bit(1)&&bit(2)&&bit(4)&&!bit(5));
        }
        assert_eq!(aay_media_policy(34,64,0,0),-1);
        assert_eq!(aay_media_policy(34,0,1,0),-1);
    }
}

#[cfg(test)]
mod gecko_notification_tests {
    use super::*;
    #[test] fn repeated_metadata_never_extends_paused_controls(){
        assert_eq!(aay_media_policy(35,0,-1,100),300100);
        assert_eq!(aay_media_policy(35,0,300100,300101),300100);
        assert_eq!(aay_media_policy(35,1,300100,301000),-1);
        assert_eq!(aay_media_policy(35,0,-1,i64::MAX),i64::MAX);
        assert_eq!(aay_media_policy(35,0,-1,-1),-1);
    }
}

#[cfg(test)]
mod gecko_rail_tests {
    use super::*;
    #[test] fn allowed_menu_timeouts(){for v in [0,1,2,3,5,10,15]{assert_eq!(aay_media_policy(36,0,v,0),v);}for v in [-1,4,60,i64::MAX]{assert_eq!(aay_media_policy(36,0,v,0),3);}}
}

#[cfg(test)]
mod gecko_song_tests {
    use super::*;
    #[test] fn evidence_gates_song_reduction(){for flags in 0..32{assert_eq!(aay_media_policy(37,flags,8000,0),i64::from(flags==31));}assert_eq!(aay_media_policy(37,31,7999,0),0);assert_eq!(aay_media_policy(37,31,-1,0),0);assert_eq!(aay_media_policy(37,31,8000,1),0);}
}
