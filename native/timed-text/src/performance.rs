//! Pure bounded adaptive-performance decision. Android retains clock,
//! session ownership, resource controls and state mutation.
const NEVER: i64 = i64::MIN / 2;
/// Low bits encode action (0=same, 1=escalate, 2=wait, 3=recover);
/// next bits target level, remaining bits fixed diagnostic reason.
#[no_mangle]
pub extern "C" fn aay_perf_step(thermal: i32, battery: i32, charging: u8, memory: i32,
    cpu: u8, dropped: i32, buffering: i64, current: i32, changed: i64,
    calm: i64, now: i64, calm_window: i64, dwell: i64) -> i32 {
    if !(0..=2).contains(&memory) || !(0..=3).contains(&dropped) ||
        !(0..=3).contains(&current) || now < 0 || calm_window < 0 || dwell < 0 ||
        (changed != NEVER && !(0..=now).contains(&changed)) ||
        (calm != NEVER && !(0..=now).contains(&calm)) { return -1; }
    let temp = if battery == i32::MIN { None } else { Some(battery.wrapping_add(if charging != 0 {15} else {0})) };
    let hotter = |n: i32| temp.is_some_and(|v| v >= n);
    let (target, reason) = if thermal >= 3 {(3,1)}
        else if memory == 2 {(3,2)}
        else if hotter(460) {(3,3)}
        else if thermal >= 2 {(2,1)}
        else if hotter(430) {(2,3)}
        else if buffering >= 15000 {(2,4)}
        else if dropped >= 2 {(2,5)}
        else if thermal >= 1 {(1,1)}
        else if memory == 1 {(1,6)}
        else if hotter(400) {(1,3)}
        else if cpu != 0 {(1,7)}
        else if buffering >= 4000 {(1,4)}
        else if dropped >= 1 {(1,8)}
        else {(0,0)};
    let action = if target > current {1}
        else if target == current {0}
        else {
            let start = if calm == NEVER { now } else { calm };
            if now-start >= calm_window && now.saturating_sub(changed) >= dwell {3} else {2}
        };
    reason * 16 + target * 4 + action
}
#[cfg(test)]
mod tests {
    use super::*;
    fn args(thermal:i32,battery:i32,charging:u8,memory:i32,cpu:u8,drop:i32,buffer:i64,level:i32,changed:i64,calm:i64,now:i64)->i32 {
        aay_perf_step(thermal,battery,charging,memory,cpu,drop,buffer,level,changed,calm,now,20000,10000)
    }
    #[test] fn priority_and_temperature() {
        assert_eq!(args(1,500,1,2,1,3,15000,0,NEVER,NEVER,0),33+12);
        assert_eq!(args(3,500,1,2,1,3,15000,0,NEVER,NEVER,0),16+12+1);
        assert_eq!(args(0,415,1,0,0,0,0,0,NEVER,NEVER,0),48+8+1);
        assert_eq!(args(0,i32::MIN,1,0,0,0,0,0,NEVER,NEVER,0),0);
        assert_eq!(args(0,0,0,0,0,0,15000,0,NEVER,NEVER,0),64+8+1);
    }
    #[test] fn one_step_recovery_and_malformed() {
        assert_eq!(args(0,0,0,0,0,0,0,3,0,NEVER,20000),2);
        assert_eq!(args(0,0,0,0,0,0,0,3,1,0,19999),2);
        assert_eq!(args(0,0,0,0,0,0,0,3,1,0,20000),3);
        assert_eq!(args(0,0,0,0,0,0,0,2,20000,0,22000),2);
        assert_eq!(args(0,0,0,0,0,0,0,4,0,0,22000),-1);
        assert_eq!(args(0,0,0,0,0,0,0,2,23000,0,22000),-1);
    }
}
