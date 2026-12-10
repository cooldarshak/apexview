//! A2 selection shadow reducer. No platform objects, media bytes, authorization,
//! JNI or side effects. The current Kotlin coordinator remains authoritative.
//! The adapter must assign opaque, nonzero identities to real owners and must
//! only submit Published after the incumbent's existing Media3 proof succeeds.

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
}

impl SessionCore {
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
                state.pending = Some(Pending { epoch, request });
                Ok(Effect::Began(epoch))
            }
            Event::Accept { epoch } | Event::Cancel { epoch } => {
                if state.pending.map(|pending| pending.epoch) != Some(epoch) {
                    return Ok(Effect::Ignored);
                }
                state.pending = None;
                Ok(if matches!(event, Event::Accept { .. }) {
                    Effect::Accepted
                } else {
                    Effect::Cancelled
                })
            }
            Event::PublishInstalled { actual } => {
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
