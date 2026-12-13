//! Scalar session transition reducer. No platform objects, media bytes,
//! authorization, JNI or side effects. When explicitly activated for an
//! eligible clear session this is authoritative for epochs and pending state;
//! Kotlin retains request payloads and platform owner/authorization receipts.
//! The adapter assigns opaque, nonzero identities to real owners and submits
//! Published only after the incumbent's existing Media3 proof succeeds.

#[derive(Clone, Copy, Debug, Default, Eq, PartialEq)]
pub struct Snapshot {
    pub epoch: u64,
    /// Zero means that no scene is installed.
    pub installed: u64,
    pub pending: Option<Pending>,
}

#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub struct Pending {
    pub epoch: u64,
    pub request: u64,
}

#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub enum Event {
    Begin { actual: u64, request: u64 },
    Accept { epoch: u64 },
    Cancel { epoch: u64 },
    PublishInstalled { actual: u64 },
}

#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub enum Effect {
    Began(u64),
    Accepted,
    Ignored,
    Cancelled,
    Published,
}

#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub enum Error {
    InvalidIdentity,
    EpochExhausted,
}

/// O(1) memory and work per event. Pending selection and displayed scene
/// are independent: neither an offer receipt nor Accept proves a new picture.
#[derive(Default)]
pub struct SessionCore {
    state: Snapshot,
    seek_target:Option<i64>,
    control_sequence: i64,
    restore_available: bool,
}

impl SessionCore {
    /// Authorize a scalar pre-effect once on this exact selection epoch.
    /// The route check and Android platform effect stay with the caller.
    pub fn control(&mut self, epoch: i64, sequence: i64, input: [i32; 4]) -> Option<i32> {
        let [op, a, b, flags] = input;
        if epoch < 0 || self.state.epoch != epoch as u64
            || self.control_sequence.checked_add(1)? != sequence || !matches!(op, 1..=4 | 6 | 7)
        {
            return None;
        }
        let decision = if op == 7 {
            // Consume a single permission to tear down the incumbent. Invalid
            // commands never consume a sequence or the pending permission.
            if [a, b, flags] != [0; 3] { return None; }
            if self.state.pending.is_some() && std::mem::take(&mut self.restore_available) {
                1
            } else {
                3
            }
        } else {
            crate::control_policy::wire_decision(1, op, a, b, flags)?
        };
        self.control_sequence = sequence;
        Some(decision)
    }


    /// Mirrors the fixed-window latest-target reducer. Actual timer and
    /// platform route owner checks are deliberately not native effects.
    pub fn apply_seek(&mut self,op:i32,target:i64)->Option<[i64;3]>{
        let (effect,returned)=match op {
            1=>{
                let first=self.seek_target.is_none();
                self.seek_target=Some(target.max(0));
                (if first{1}else{2},None)
            },
            2 if target==0=>(3,self.seek_target.take()),
            3 if target==0=>{self.seek_target=None;(4,None)},
            _=>return None,
        };
        Some([effect,returned.unwrap_or(-1),self.seek_target.unwrap_or(-1)])
    }

    pub fn snapshot(&self) -> Snapshot {
        self.state
    }

    pub fn apply(&mut self, event: Event) -> Result<Effect, Error> {
        let state = &mut self.state;
        match event {
            Event::Begin { actual, request } => {
                if request == 0 {
                    return Err(Error::InvalidIdentity);
                }
                // Signed long parity with the current Kotlin owner IDs.
                let epoch = state
                    .epoch
                    .checked_add(1)
                    .filter(|&epoch| epoch <= i64::MAX as u64)
                    .ok_or(Error::EpochExhausted)?;
                state.epoch = epoch;
                state.installed = actual;
                self.restore_available = true;
                state.pending = Some(Pending { epoch, request });
                Ok(Effect::Began(epoch))
            }
            Event::Accept { epoch } | Event::Cancel { epoch } => {
                if state.pending.map(|pending| pending.epoch) != Some(epoch) {
                    return Ok(Effect::Ignored);
                }
                self.restore_available = false;
                state.pending = None;
                Ok(if matches!(event, Event::Accept { .. }) {
                    Effect::Accepted
                } else {
                    Effect::Cancelled
                })
            }
            Event::PublishInstalled { actual } => {
                if state.installed != actual {
                    self.restore_available = false;
                }
                state.installed = actual;
                Ok(Effect::Published)
            }
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn shared_kotlin_vectors() {
        let data = include_str!("../../../app/src/test/resources/a2-session-core-v1.csv");
        let mut core = SessionCore::default();
        for line in data.lines().filter(|line| !line.starts_with('#')) {
            let v: Vec<_> = line.split(',').collect();
            assert_eq!(v.len(), 8, "{line}");
            let n = |i: usize| v[i].parse::<u64>().unwrap();
            let event = match v[0] {
                "begin" => Event::Begin {
                    actual: n(1),
                    request: n(2),
                },
                "accept" => Event::Accept { epoch: n(1) },
                "cancel" => Event::Cancel { epoch: n(1) },
                "publish" => Event::PublishInstalled { actual: n(1) },
                _ => panic!("unknown vector {line}"),
            };
            let expected = match v[3] {
                "began" => Effect::Began(n(4)),
                "accepted" => Effect::Accepted,
                "ignored" => Effect::Ignored,
                "cancelled" => Effect::Cancelled,
                "published" => Effect::Published,
                _ => panic!("unknown effect {line}"),
            };
            assert_eq!(core.apply(event), Ok(expected), "{line}");
            assert_eq!(
                core.snapshot(),
                Snapshot {
                    epoch: n(4),
                    installed: n(5),
                    pending: (n(6) != 0).then(|| Pending {
                        epoch: n(6),
                        request: n(7)
                    }),
                },
                "{line}"
            );
        }
    }

    #[test]
    fn generated_reordered_and_duplicate_completions_cannot_replace_scene() {
        let mut core = SessionCore::default();
        let mut seed = 41u64;
        for round in 1..=10_000 {
            let actual = round * 2;
            let Effect::Began(old) = core
                .apply(Event::Begin {
                    actual,
                    request: round,
                })
                .unwrap()
            else {
                unreachable!()
            };
            let Effect::Began(current) = core
                .apply(Event::Begin {
                    actual,
                    request: round + 1,
                })
                .unwrap()
            else {
                unreachable!()
            };
            seed = seed.wrapping_mul(6364136223846793005).wrapping_add(1);
            let earlier = if seed & 1 == 0 {
                Event::Accept { epoch: old }
            } else {
                Event::Cancel { epoch: old }
            };
            assert_eq!(core.apply(earlier), Ok(Effect::Ignored));
            assert_eq!(core.snapshot().pending.unwrap().epoch, current);
            let latest = if seed & 2 == 0 {
                Event::Accept { epoch: current }
            } else {
                Event::Cancel { epoch: current }
            };
            core.apply(latest).unwrap();
            assert_eq!(core.apply(latest), Ok(Effect::Ignored));
            assert_eq!(core.snapshot().installed, actual);
            assert!(core.snapshot().pending.is_none());
        }
    }

    #[test]
    fn invalid_and_exhausted_begin_do_not_mutate_state() {
        let mut core = SessionCore {
            state: Snapshot {
                epoch: i64::MAX as u64,
                installed: 3,
                pending: None,
            },
            seek_target:None,
            control_sequence: 0,
            restore_available: false,
        };
        let before = core.snapshot();
        assert_eq!(
            core.apply(Event::Begin {
                actual: 7,
                request: 0
            }),
            Err(Error::InvalidIdentity)
        );
        assert_eq!(
            core.apply(Event::Begin {
                actual: 7,
                request: 1
            }),
            Err(Error::EpochExhausted)
        );
        assert_eq!(core.snapshot(), before);
    }
}

#[cfg(test)]
#[test]
fn generated_latest_seek_events_keep_exact_pending_target(){
    let mut core=SessionCore::default();
    let mut expected=None;
    let mut rng=71u64;
    for _ in 0..10_000{
        rng=rng.wrapping_mul(6364136223846793005).wrapping_add(1);
        let op=1+((rng>>32)%3) as i32;
        let target=if op==1{(rng as i64)%1_000_000}else{0};
        let (effect,ret)=match op{
            1=>{let first=expected.is_none();expected=Some(target.max(0));(if first{1}else{2},None)},
            2=>(3,expected.take()),
            _=>{expected=None;(4,None)},
        };
        assert_eq!(core.apply_seek(op,target),Some([effect,ret.unwrap_or(-1),expected.unwrap_or(-1)]));
    }
    assert_eq!(core.apply_seek(4,0),None);
}

#[cfg(test)]
#[test]
fn restore_is_one_shot_and_bound_to_original_installation_and_epoch() {
    let mut core = SessionCore::default();
    let begin = Event::Begin { actual: 8, request: 9 };
    let claim = [7, 0, 0, 0];
    assert_eq!(core.control(0, 1, claim), Some(3));
    core.apply(begin).unwrap();
    assert_eq!(core.control(1, 2, [7, 0, 0, 1]), None);
    assert_eq!(core.control(1, 2, [6, 1, 1, 0]), Some(2));
    assert_eq!(core.control(1, 3, [6, 1, 1, 16]), None);
    assert_eq!(core.control(1, 3, [6, 1, 1, 4]), Some(1));
    assert_eq!(core.control(1, 4, claim), Some(1));
    assert_eq!(core.control(1, 4, claim), None);
    assert_eq!(core.control(1, 5, claim), Some(3));
    core.apply(begin).unwrap();
    core.apply(Event::PublishInstalled { actual: 42 }).unwrap();
    core.apply(Event::PublishInstalled { actual: 8 }).unwrap();
    assert_eq!(core.control(2, 6, claim), Some(3));
    core.apply(begin).unwrap();
    core.apply(Event::Cancel { epoch: 3 }).unwrap();
    assert_eq!(core.control(3, 7, claim), Some(3));
    core.apply(begin).unwrap();
    assert_eq!(core.control(3, 8, claim), None);
    assert_eq!(core.control(4, 8, claim), Some(1));
}
