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
