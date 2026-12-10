//! Checked extents shared by JNI direct-buffer contracts. The native slices
//! use only the returned prefix; unused bounded capacity remains untouched.
pub const MAX_PLACEMENTS: usize = 1024;

pub fn texture_presence_extents(
    count: i32,
    ids_capacity: usize,
    output_capacity: usize,
) -> Option<(usize, usize)> {
    let n = usize::try_from(count).ok()?;
    if n > MAX_PLACEMENTS {
        return None;
    }
    let ids = n.checked_mul(8)?;
    let output = n.checked_mul(4)?;
    (ids_capacity >= ids && output_capacity >= output).then_some((ids, output))
}

pub fn ranges_disjoint(a_start: usize, a_len: usize, b_start: usize, b_len: usize) -> bool {
    let Some(a_end) = a_start.checked_add(a_len) else {
        return false;
    };
    let Some(b_end) = b_start.checked_add(b_len) else {
        return false;
    };
    a_end <= b_start || b_end <= a_start
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn bounded_presence_extents_cover_single_normal_and_max_batches() {
        let ids_capacity = MAX_PLACEMENTS * 8;
        let output_capacity = MAX_PLACEMENTS * 4;
        assert_eq!(
            texture_presence_extents(1, ids_capacity, output_capacity),
            Some((8, 4))
        );
        assert_eq!(
            texture_presence_extents(17, ids_capacity, output_capacity),
            Some((136, 68))
        );
        assert_eq!(
            texture_presence_extents(1024, ids_capacity, output_capacity),
            Some((8192, 4096))
        );
        assert_eq!(
            texture_presence_extents(1025, ids_capacity, output_capacity),
            None
        );
        assert_eq!(texture_presence_extents(1, 7, output_capacity), None);
        assert_eq!(texture_presence_extents(1, ids_capacity, 3), None);
    }

    #[test]
    fn direct_buffer_aliases_are_rejected_before_mutable_slices() {
        assert!(!ranges_disjoint(0x1000, 384, 0x1000, 256));
        assert!(!ranges_disjoint(0x1000, 384, 0x1080, 256));
        assert!(ranges_disjoint(0x1000, 384, 0x2000, 256));
        assert!(!ranges_disjoint(usize::MAX - 2, 8, 0x1000, 8));
    }
}
