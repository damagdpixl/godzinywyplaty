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
    pub fn worked(&self) -> Result<i64, String> {
        let mut total = 0;
        for s in &self.segments {
            if s.start_min < 0 || s.end_min > 1440 || s.start_min > s.end_min {
                return Err(format!(
                    "bad segment {}..{} (dow {})",
                    s.start_min, s.end_min, self.dow
                ));
            }
            total += s.end_min - s.start_min;
        }
        Ok((total - self.break_min).max(0))
    }

    /// Overtime is the tail of the day's worked minutes. Returns (total, minutes inside the night
    /// window) so art. 151¹ can pay 100 % for overtime at night and 50 % for the rest.
    pub fn overtime(&self, norm: i64, (from, to): (i64, i64)) -> (i64, i64) {
        let worked = match self.worked() {
            Ok(v) => v,
            Err(_) => return (0, 0),
        };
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
        for s in self.segments.iter().rev() {
            if left == 0 {
                break;
            }
            let take = (s.end_min - s.start_min).min(left);
            let a = s.end_min - take;
            for (w0, w1) in parts {
                night += (s.end_min.min(w1) - a.max(w0)).max(0);
            }
            left -= take;
        }
        (ot, night)
    }

    /// Minutes inside [from, to) of the local clock; the window wraps midnight when from > to.
    pub fn night(&self, (from, to): (i64, i64)) -> i64 {
        let parts = if from <= to {
            [(from, to), (0, 0)]
        } else {
            [(from, 1440), (0, to)]
        };
        let mut total = 0;
        for s in &self.segments {
            for (a, b) in parts {
                total += (s.end_min.min(b) - s.start_min.max(a)).max(0);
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
}
