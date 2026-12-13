//! Diagnostic only. Track accepted compressed input and actual decoder output
//! in presentation time. Never infer playable duration from HTTP byte counts.
#[derive(Default)]
pub struct Queue {
    last: i64,
    active: Option<i64>,
    input: Option<i64>,
    first: Option<i64>,
    output: Option<i64>,
}

impl Queue {
    pub fn begin(&mut self) -> Option<i64> {
        if self.active.is_some() {
            return None;
        }
        let id = self.last.checked_add(1)?;
        *self = Self { last: id, active: Some(id), ..Self::default() };
        Some(id)
    }

    pub fn owner(&self) -> Option<i64> {
        self.active
    }

    pub fn end(&mut self, id: i64) -> bool {
        if self.active != Some(id) {
            return false;
        }
        self.active = None;
        true
    }

    pub fn sample(&mut self, id: i64, input: bool, pts: i64) {
        if self.active != Some(id) || pts < 0 {
            return;
        }
        if input {
            self.input = Some(self.input.unwrap_or(pts).max(pts));
        } else {
            self.first.get_or_insert(pts);
            self.output = Some(pts);
        }
    }

    pub fn snapshot(&self, id: i64) -> Option<[i64; 3]> {
        if self.active != Some(id) {
            return None;
        }
        Some([self.first?, self.output?, self.input?])
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn measured_high_water_ignores_reordered_input_and_retired_generations() {
        let mut queue = Queue::default();
        let id = queue.begin().unwrap();
        assert_eq!(queue.begin(), None);
        assert_eq!(queue.owner(), Some(id));
        queue.sample(id, true, 200);
        queue.sample(id, true, 120);
        assert_eq!(queue.snapshot(id), None);
        queue.sample(id, false, 50);
        queue.sample(id, false, 100);
        assert_eq!(queue.snapshot(id), Some([50, 100, 200]));
        assert!(queue.end(id));
        let next = queue.begin().unwrap();
        assert!(!queue.end(id));
        queue.sample(id, true, 300);
        queue.sample(next, false, 1);
        assert_eq!(queue.snapshot(id), None);
        assert_eq!(queue.snapshot(next), None);
    }
}
