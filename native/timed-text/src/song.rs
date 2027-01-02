//! Pure bounded smart playback decision; it neither accesses media nor schedules work.
//! Bits 0..8 represent screen/visible/PiP/car/background/enabled/music/thermal/carMusic.
#[no_mangle]
pub extern "C" fn aay_song_decision(bits: i32, average_ms: i64) -> i64 {
    if !(0..512).contains(&bits) { return -1; }
    let on = |b| bits & (1 << b) != 0;
    let (reason, delay) = if !on(5) {(1,0)}
        else if !on(4) {(2,0)}
        else if on(3) {(3,0)}
        else if on(8) {(6,if on(6) {4000} else {8000})}
        else if on(2) {(4,0)}
        else if on(0) && on(1) {(5,0)}
        else {
            // Every remaining combination has at least screen-off or background weight.
            let phone_background = on(0) && !on(1);
            let mut delay = if on(0) {8000} else {3000};
            if on(6) {delay /= 2;}
            if phone_background {
                if (1..=15000).contains(&average_ms) {delay=delay.max(average_ms * 3 / 2);}
                delay=delay.clamp(4000,8000);
            } else {delay=delay.max(1500);}
            (7,delay)
        };
    delay * 16 + reason
}

#[no_mangle]
pub extern "C" fn aay_song_average(current: i64, new_ms: i64, alpha: f64) -> i64 {
    if new_ms <= 0 {return current;}
    let away = new_ms.min(60000);
    if current <= 0 {return away;}
    // Kotlin/JVM Double.toLong is saturating, including NaN -> zero.
    ((alpha * away as f64 + (1.0-alpha) * current as f64) as i64).max(0)
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test] fn precedence_and_delay() {
        let enabled=16|32;
        assert_eq!(aay_song_decision(0,0),1);
        assert_eq!(aay_song_decision(32,0),2);
        assert_eq!(aay_song_decision(enabled|8|256,0),3);
        assert_eq!(aay_song_decision(enabled|256|4|64,1),4000*16+6);
        assert_eq!(aay_song_decision(enabled|4,0),4);
        assert_eq!(aay_song_decision(enabled|3,0),5);
        assert_eq!(aay_song_decision(enabled|64,0),1500*16+7);
        assert_eq!(aay_song_decision(enabled|1|64,1000),4000*16+7);
        assert_eq!(aay_song_decision(enabled|1|64,12001),8000*16+7);
        assert_eq!(aay_song_decision(512,0),-1);
    }
    #[test] fn every_flag_combination_and_boundaries() {
        for bits in 0..512 {
            for avg in [i64::MIN,0,1,2667,5001,15000,15001,i64::MAX] {
                let p=aay_song_decision(bits,avg);
                assert!((1..=7).contains(&(p&15)));
                if p&15>=6 {assert!((1500..=8000).contains(&(p>>4)))} else {assert_eq!(p >> 4,0)}
            }
        }
    }
    #[test] fn return_average_preserves_legacy_float_and_limits() {
        assert_eq!(aay_song_average(10000,20000,0.3),13000);
        assert_eq!(aay_song_average(0,120000,0.3),60000);
        assert_eq!(aay_song_average(5,-1,0.3),5);
        assert_eq!(aay_song_average(5,1,f64::NAN),0);
    }
}
