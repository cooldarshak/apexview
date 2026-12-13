//! Isolated programme PCM seek probe. Times are media microseconds unless marked.
pub(crate) struct AudioSeek {
    duration_ms: i64,
    step: usize,
    dispatched_ms: i64,
    pub receipt: [i64; 4],
}

impl AudioSeek {
    pub fn new(duration_us: i64) -> Result<Self, i64> {
        if !(1_000_000..=6_000_000).contains(&duration_us) {
            return Err(-40);
        }
        Ok(Self {
            duration_ms: duration_us / 1000,
            step: 0,
            dispatched_ms: 0,
            receipt: [-1; 4],
        })
    }

    fn at(&self, percent: i64) -> i64 {
        self.duration_ms * percent / 100 * 1000
    }

    pub fn dispatch(&mut self, presented: i64, rate: i32, now_ms: i64) -> Option<(i64, i64)> {
        if self.step >= 2
            || rate <= 0
            || presented < i64::from(rate) / 10
            || (self.step > 0 && self.receipt[1] < 0)
        {
            return None;
        }
        self.step += 1;
        self.dispatched_ms = now_ms;
        Some((self.at(85), self.target()))
    }

    fn target(&self) -> i64 {
        self.at(match self.step {
            1 => 55,
            2 => 20,
            _ => 0,
        })
    }

    // Drop pre-roll in complete PCM frames before writing to a fresh sink.
    pub fn trim(&self, pts: i64, rate: i32, frames: i32) -> Result<i32, i64> {
        if !(0..=10_000_000).contains(&pts) || !(8_000..=48_000).contains(&rate) || frames < 0 {
            return Err(-41);
        }
        if self.step == 0 || self.receipt[2 * self.step - 2] >= 0 {
            return Ok(0);
        }
        let delta = self.target() - pts;
        if delta < -40_000 {
            return Err(-41);
        }
        Ok(((delta.max(0) * i64::from(rate) + 999_999) / 1_000_000).min(i64::from(frames)) as i32)
    }

    pub fn progressed(&mut self, first_pcm_pts: i64, now_ms: i64) -> Result<(), i64> {
        if self.step == 0 || self.receipt[2 * self.step - 2] >= 0 {
            return Ok(());
        }
        if !(self.target()..=self.target() + 40_000).contains(&first_pcm_pts)
            || now_ms < self.dispatched_ms
        {
            return Err(-41);
        }
        self.receipt[self.step * 2 - 2] = first_pcm_pts;
        self.receipt[self.step * 2 - 1] = now_ms - self.dispatched_ms;
        Ok(())
    }

    pub fn complete(&self) -> bool {
        self.receipt.iter().all(|n| *n >= 0)
    }
}

#[cfg(test)]
mod tests {
    use super::AudioSeek;

    #[test]
    fn audio_seek_requires_presented_progress_and_new_sink_for_each_rebase() {
        assert!(AudioSeek::new(999_999).is_err());
        let mut s = AudioSeek::new(2_000_000).unwrap();
        assert_eq!(s.dispatch(4799, 48000, 100), None);
        assert_eq!(s.dispatch(4800, 48000, 110), Some((1_700_000, 1_100_000)));
        assert_eq!(s.dispatch(5000, 48000, 111), None);
        assert!(s.trim(1_700_000, 48000, 1024).is_err());
        assert_eq!(s.trim(500_000, 48000, 1024), Ok(1024));
        assert_eq!(s.trim(1_099_999, 48000, 1024), Ok(1));
        assert!(s.progressed(1_099_999, 120).is_err());
        s.progressed(1_100_020, 180).unwrap();
        assert!(!s.complete());
        assert_eq!(s.dispatch(6000, 48000, 250), Some((1_700_000, 400_000)));
        assert!(s.progressed(1_100_020, 260).is_err());
        s.progressed(400_000, 300).unwrap();
        assert_eq!(s.receipt, [1_100_020, 70, 400_000, 50]);
        assert!(s.complete());
        assert_eq!(s.dispatch(6000, 48000, 400), None);
    }
}
