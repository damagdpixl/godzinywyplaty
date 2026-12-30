//! The month's days: worked minutes, night split against the night window, overtime.

use serde::Deserialize;

#[derive(Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct Segment {
    pub start_min: i64,
    pub end_min: i64,
}

#[derive(Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct Day {
    /// 1 = Monday … 7 = Sunday; Kotlin computes it, Rust never reads dates.
    pub dow: i64,
    #[serde(default)]
    pub holiday: bool,
    #[serde(default)]
    pub segments: Vec<Segment>,
    /// Unpaid break for this shift. Kotlin normally trims the last segment instead.
    #[serde(default)]
    pub break_min: i64,
}

impl Day {
    /// Validated segments with the unpaid break trimmed off the end of the last segment
    /// (spilling into earlier segments when it is longer), the same model Kotlin uses for
    /// `breakPaid == false` in docs/contracts.md. Worked minutes, night minutes and the
    /// overtime tail all come from this single normalized view.
    fn worked_segments(&self) -> Result<Vec<(i64, i64)>, String> {
        if !(1..=7).contains(&self.dow) {
            return Err(format!("bad dow {} (expected 1..=7)", self.dow));
        }
        if self.break_min < 0 {
            return Err(format!("bad breakMin {} (dow {})", self.break_min, self.dow));
        }
        let mut out = Vec::with_capacity(self.segments.len());
        let mut total: i64 = 0;
        for s in &self.segments {
            if s.start_min < 0 || s.end_min > 1440 || s.start_min > s.end_min {
                return Err(format!(
                    "bad segment {}..{} (dow {})",
                    s.start_min, s.end_min, self.dow
                ));
            }
            out.push((s.start_min, s.end_min));
            total = total.saturating_add(s.end_min - s.start_min);
        }
        // Segments can arrive with an overnight tail before the day's own segments. Sort
        // chronologically so the break trim and the overtime tail walk do not depend on list order.
        out.sort_unstable();
        let mut left = self.break_min.min(total);
        for (start, end) in out.iter_mut().rev() {
            if left == 0 {
                break;
            }
            let take = (*end - *start).min(left);
            *end -= take;
            left -= take;
        }
        Ok(out)
    }

    pub fn worked(&self) -> Result<i64, String> {
        Ok(self
            .worked_segments()?
            .iter()
            .map(|(start, end)| end - start)
            .sum())
    }

    /// Overtime is the tail of the day's worked minutes. Returns (total, minutes inside the night
    /// window) so art. 151¹ can pay 100 % for overtime at night and 50 % for the rest.
    pub fn overtime(&self, norm: i64, (from, to): (i64, i64)) -> (i64, i64) {
        let segments = match self.worked_segments() {
            Ok(v) => v,
            Err(_) => return (0, 0),
        };
        let worked: i64 = segments.iter().map(|(start, end)| end - start).sum();
        let ot = (worked - norm).max(0);
        if ot == 0 {
            return (0, 0);
        }
        let parts = if from <= to {
            [(from, to), (0, 0)]
        } else {
            [(from, 1440), (0, to)]
        };
        let mut left = ot;
        let mut night = 0;
        for &(start, end) in segments.iter().rev() {
            if left == 0 {
                break;
            }
            let take = (end - start).min(left);
            let a = end - take;
            for (w0, w1) in parts {
                night += (end.min(w1) - a.max(w0)).max(0);
            }
            left -= take;
        }
        (ot, night)
    }

    /// Minutes inside [from, to) of the local clock; the window wraps midnight when from > to.
    pub fn night(&self, (from, to): (i64, i64)) -> i64 {
        let segments = match self.worked_segments() {
            Ok(v) => v,
            Err(_) => return 0,
        };
        let parts = if from <= to {
            [(from, to), (0, 0)]
        } else {
            [(from, 1440), (0, to)]
        };
        let mut total = 0;
        for &(start, end) in &segments {
            for (a, b) in parts {
                total += (end.min(b) - start.max(a)).max(0);
            }
        }
        total
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn day(segments: &[(i64, i64)]) -> Day {
        Day {
            dow: 1,
            holiday: false,
            segments: segments
                .iter()
                .map(|&(start_min, end_min)| Segment { start_min, end_min })
                .collect(),
            break_min: 0,
        }
    }

    #[test]
    fn worked_minutes_sum_segments() {
        assert_eq!(day(&[(360, 1080)]).worked().unwrap(), 720);
        assert_eq!(day(&[(1320, 1440), (0, 360)]).worked().unwrap(), 480);
        assert_eq!(day(&[]).worked().unwrap(), 0);
    }

    #[test]
    fn unpaid_break_is_subtracted_once_per_day() {
        let mut d = day(&[(360, 1080)]);
        d.break_min = 30;
        assert_eq!(d.worked().unwrap(), 690);
        let mut short = day(&[(360, 380)]);
        short.break_min = 60;
        assert_eq!(short.worked().unwrap(), 0, "break cannot drive minutes negative");
    }

    #[test]
    fn night_window_wraps_midnight() {
        let window = (1320, 360);
        assert_eq!(day(&[(1320, 1440)]).night(window), 120);
        assert_eq!(day(&[(0, 360)]).night(window), 360);
        assert_eq!(day(&[(0, 480)]).night(window), 360);
        assert_eq!(day(&[(1200, 1380)]).night(window), 60);
        assert_eq!(day(&[(360, 1080)]).night(window), 0);
        assert_eq!(day(&[(0, 1440)]).night(window), 480);
    }

    #[test]
    fn night_window_does_not_wrap() {
        let window = (120, 360); // 02:00-06:00
        assert_eq!(day(&[(0, 480)]).night(window), 240);
        assert_eq!(day(&[(1320, 1440)]).night(window), 0);
    }

    #[test]
    fn rejects_out_of_range_segments() {
        assert!(day(&[(360, 1441)]).worked().is_err());
        assert!(day(&[(-1, 360)]).worked().is_err());
        assert!(day(&[(600, 360)]).worked().is_err());
    }

    #[test]
    fn overtime_is_the_tail_and_counts_night() {
        let window = (1320, 360);
        let (ot, night) = day(&[(360, 840)]).overtime(480, window); // exactly 8 h
                assert_eq!((ot, night), (0, 0));
        let (ot, night) = day(&[(360, 1140)]).overtime(480, window); // 13 h
        assert_eq!((ot, night), (300, 0));
        let (ot, night) = day(&[(600, 1440)]).overtime(480, window); // 14 h, tail after 20:00
        assert_eq!((ot, night), (360, 120));
        let (ot, night) = day(&[(0, 540)]).overtime(480, window); // 09:00, night part 00:00-06:00
        assert_eq!((ot, night), (60, 0));
    }

    #[test]
    fn rejects_bad_dow() {
        let mut d = day(&[(360, 840)]);
        for bad in [0, 8, -1] {
            d.dow = bad;
            assert!(d.worked().is_err(), "dow {bad} must be rejected");
        }
        for dow in 1..=7 {
            d.dow = dow;
            assert_eq!(d.worked().unwrap(), 480);
        }
    }

    #[test]
    fn rejects_negative_break_and_survives_a_huge_break() {
        let mut d = day(&[(360, 840)]);
        d.break_min = -1;
        assert!(d.worked().is_err());
        d.break_min = i64::MIN;
        assert!(
            d.worked().is_err(),
            "i64::MIN must not overflow into extra paid minutes"
        );
        d.break_min = i64::MAX;
        assert_eq!(d.worked().unwrap(), 0, "a huge break clamps to zero, no overflow");
        assert_eq!(d.night((1320, 360)), 0);
        assert_eq!(d.overtime(480, (1320, 360)), (0, 0));
    }

    #[test]
    fn break_is_trimmed_from_the_end_for_night_and_overtime() {
        // Night shift with an unpaid break: the break comes off the tail of the last segment,
        // so night minutes can never exceed worked minutes.
        let mut night_shift = day(&[(0, 360)]);
        night_shift.dow = 2;
        night_shift.break_min = 60;
        assert_eq!(night_shift.worked().unwrap(), 300);
        assert_eq!(night_shift.night((1320, 360)), 300);

        // 11 h on the clock with a 30 min unpaid break -> 10.5 h worked; the overtime tail
        // is the last 150 min [1260, 1410), and 90 of those are inside the night window.
        let mut late = day(&[(780, 1440)]);
        late.break_min = 30;
        assert_eq!(late.worked().unwrap(), 630);
        assert_eq!(late.overtime(480, (1320, 360)), (150, 90));
        assert_eq!(late.night((1320, 360)), 90);
    }

    #[test]
    fn break_spills_into_earlier_segments() {
        // 120 min across two short segments minus a 100 min break: the last segment
        // disappears and the leftover 40 min come off the earlier segment.
        let mut d = day(&[(360, 420), (480, 540)]);
        d.break_min = 100;
        assert_eq!(d.worked().unwrap(), 20);
        assert_eq!(d.night((0, 1440)), 20);

        let mut night = day(&[(1320, 1380), (1380, 1440)]);
        night.break_min = 30;
        assert_eq!(night.worked().unwrap(), 90);
        assert_eq!(night.night((1320, 360)), 90);
    }

    #[test]
    fn segment_order_does_not_change_overtime_or_night() {
        // RD-3: a date can get an overnight tail appended before its own segments, so the
        // JSON list is not guaranteed chronological. Sorting in the normalised view must
        // give the same worked/night/overtime as the already-sorted list.
        let window = (120, 360); // 02:00-06:00
        let sorted = day(&[(0, 60), (0, 180), (0, 300), (600, 660)]);
        let shuffled = day(&[(0, 300), (0, 180), (0, 60), (600, 660)]);
        assert_eq!(sorted.worked().unwrap(), 600);
        assert_eq!(shuffled.worked().unwrap(), sorted.worked().unwrap());
        assert_eq!(shuffled.night(window), sorted.night(window));
        assert_eq!(sorted.overtime(480, window), (120, 60));
        assert_eq!(
            shuffled.overtime(480, window),
            sorted.overtime(480, window),
            "the overtime tail must be the same 120 min with 60 night minutes in any list order"
        );
    }
}
