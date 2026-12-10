//! A2 pure control decision parity. The current Android effect owner retains
//! all actual seek, decoder, audio, Cast and preference operations.
#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub enum Decision {
    Apply,
    NoChange,
    Stale,
    Invalid,
}

pub fn quality(previous: i32, target: i32, failed: bool) -> Decision {
    if previous == target && !failed {
        Decision::NoChange
    } else {
        Decision::Apply
    }
}
pub fn audio(still_owned: bool) -> Decision {
    if still_owned {
        Decision::Apply
    } else {
        Decision::Stale
    }
}
pub fn speed(previous: f32, target: f32, remote: bool, strain_held: bool) -> Decision {
    if !target.is_finite() || target <= 0.0 {
        Decision::Invalid
    } else if previous == target && !remote && !strain_held {
        Decision::NoChange
    } else {
        Decision::Apply
    }
}
pub fn decoder(same_mode: bool, installed_exact: bool, force: bool, failed: bool) -> Decision {
    if same_mode && installed_exact && !force && !failed {
        Decision::NoChange
    } else {
        Decision::Apply
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn shared_kotlin_control_decision_vectors() {
        let data = include_str!("../../../app/src/test/resources/a2-control-decisions.csv");
        for line in data.lines().filter(|line| !line.starts_with('#')) {
            let v: Vec<_> = line.split(',').collect();
            let b = |i: usize| v[i] == "true";
            let actual = match v[0] {
                "quality" => quality(v[1].parse().unwrap(), v[2].parse().unwrap(), b(3)),
                "audio" => audio(b(1)),
                "speed" => speed(v[1].parse().unwrap(), v[2].parse().unwrap(), b(3), b(4)),
                "decoder" => decoder(b(1), b(2), b(3), b(4)),
                _ => panic!("unknown vector {line}"),
            };
            let expected = match v[5] {
                "APPLY" => Decision::Apply,
                "NO_CHANGE" => Decision::NoChange,
                "STALE" => Decision::Stale,
                "INVALID" => Decision::Invalid,
                _ => panic!("unknown expected {line}"),
            };
            assert_eq!(actual, expected, "{line}");
        }
    }
}
