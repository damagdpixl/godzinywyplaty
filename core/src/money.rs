//! Fixed-point money. Requests carry decimal strings; we parse them to i64 units
//! of 1/10000 zł and never touch f64 anywhere in the money math.

pub const PER_ZL: i64 = 10_000; // units of 1/10000 zł per złoty
pub const GROSZ_PER_ZL: i64 = 100;

/// Parse a decimal string ("31.50", "27.3073", "-2") into 1/10000 zł, rounding
/// half-up on the 5th decimal (Kotlin sends scale 2 or 4, so this should not trigger).
pub fn parse(s: &str) -> Result<i64, String> {
    let t = s.trim();
    let (neg, t) = match t.strip_prefix('-') {
        Some(rest) => (true, rest),
        None => (false, t.strip_prefix('+').unwrap_or(t)),
    };
    let (int, frac) = t.split_once('.').unwrap_or((t, ""));
    if int.is_empty() && frac.is_empty() {
        return Err(format!("not a number: {s:?}"));
    }
    let mut units: i64 = 0;
    for c in int.chars() {
        let d = c.to_digit(10).ok_or_else(|| format!("not a number: {s:?}"))? as i64;
        units = units
            .checked_mul(10)
            .and_then(|v| v.checked_add(d))
            .ok_or("number too long")?;
    }
    units = units.checked_mul(PER_ZL).ok_or("number too long")?;
    let mut place = PER_ZL / 10;
    for (i, c) in frac.chars().enumerate() {
        let d = c.to_digit(10).ok_or_else(|| format!("not a number: {s:?}"))? as i64;
        if i < 4 {
            units = units
                .checked_add(d * place)
                .ok_or("number too long")?;
            place /= 10;
        } else if i == 4 && d >= 5 {
            units = units.checked_add(1).ok_or("number too long")?;
        }
    }
    Ok(if neg { -units } else { units })
}

/// Percent string ("9.76", "20", "100") -> fraction scaled by 10000 (976, 2000, 10000).
/// Rounds half-up once on the third decimal of the percent (the first digit below the
/// fraction's 4th decimal), so a long string cannot round twice.
pub fn parse_percent(s: &str) -> Result<i64, String> {
    let t = s.trim();
    let (neg, t) = match t.strip_prefix('-') {
        Some(rest) => (true, rest),
        None => (false, t.strip_prefix('+').unwrap_or(t)),
    };
    let (int, frac) = t.split_once('.').unwrap_or((t, ""));
    if int.is_empty() && frac.is_empty() {
        return Err(format!("not a number: {s:?}"));
    }
    let mut units: i128 = 0; // percent × 100 = fraction × 10000
    for c in int.chars() {
        let d = c.to_digit(10).ok_or_else(|| format!("not a number: {s:?}"))? as i128;
        units = units
            .checked_mul(10)
            .and_then(|v| v.checked_add(d))
            .ok_or("number too long")?;
    }
    units = units.checked_mul(100).ok_or("number too long")?;
    for (i, c) in frac.chars().enumerate() {
        let d = c.to_digit(10).ok_or_else(|| format!("not a number: {s:?}"))? as i128;
        match i {
            0 => units = units.checked_add(d * 10).ok_or("number too long")?,
            1 => units = units.checked_add(d).ok_or("number too long")?,
            2 => {
                if d >= 5 {
                    units = units.checked_add(1).ok_or("number too long")?;
                }
            }
            _ => {}
        }
    }
    let units = if neg { -units } else { units };
    i64::try_from(units).map_err(|_| "number too long".to_string())
}

/// Round n/d half-up, away from zero. `d` must be positive. An i128 quotient that
/// does not fit i64 is an error, never a truncated amount.
pub fn round_div(n: i128, d: i128) -> Result<i64, String> {
    debug_assert!(d > 0);
    let neg = n < 0;
    let n = n.abs();
    let mut q = n / d;
    if (n % d) * 2 >= d {
        q += 1;
    }
    let q = if neg { -q } else { q };
    i64::try_from(q).map_err(|_| "amount out of range".to_string())
}

/// 1/10000 zł -> grosz, rounded half-up once.
pub fn to_grosz(units: i64) -> Result<i64, String> {
    round_div(units as i128, GROSZ_PER_ZL as i128)
}

/// Grosz -> "5564.43".
pub fn fmt_grosz(g: i64) -> String {
    let a = g.unsigned_abs();
    let sign = if g < 0 { "-" } else { "" };
    format!("{sign}{}.{:02}", a / 100, a % 100)
}

/// Minutes -> hours string with 2 dp ("144.00", "1.50"). Display only; money uses exact minutes.
/// Formatted from i128 so even a huge minute count cannot overflow a cast.
pub fn fmt_hours(minutes: i64) -> String {
    let n = (minutes as i128).abs() * 100;
    let mut h = n / 60;
    if (n % 60) * 2 >= 60 {
        h += 1;
    }
    let sign = if minutes < 0 { "-" } else { "" };
    format!("{sign}{}.{:02}", h / 100, h % 100)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn parses_scale_2_and_4() {
        assert_eq!(parse("31.50").unwrap(), 315_000);
        assert_eq!(parse("27.3073").unwrap(), 273_073);
        assert_eq!(parse("27.31").unwrap(), 273_100);
        assert_eq!(parse("0").unwrap(), 0);
        assert_eq!(parse("300.00").unwrap(), 3_000_000);
        assert_eq!(parse("-106.73").unwrap(), -1_067_300);
    }

    #[test]
    fn fifth_decimal_rounds_half_up() {
        assert_eq!(parse("1.00004").unwrap(), 10_000);
        assert_eq!(parse("1.00005").unwrap(), 10_001);
    }

    #[test]
    fn rejects_amounts_that_overflow_i64() {
        // 922337203685477.5807 is the largest amount that fits i64 at 1/10000 zł.
        assert_eq!(parse("922337203685477.5807").unwrap(), i64::MAX);
        assert_eq!(parse("-922337203685477.5807").unwrap(), -i64::MAX);
        assert!(parse("922337203685477.5808").is_err());
        assert!(parse("922337203685477.9999").is_err());
        assert!(parse("-922337203685477.5808").is_err());
    }

    #[test]
    fn rejects_garbage() {
        assert!(parse("abc").is_err());
        assert!(parse("").is_err());
        assert!(parse("1,50").is_err());
        assert!(parse("1.2.3").is_err());
    }

    #[test]
    fn percent_fixed_point() {
        assert_eq!(parse_percent("9.76").unwrap(), 976);
        assert_eq!(parse_percent("20").unwrap(), 2000);
        assert_eq!(parse_percent("100").unwrap(), 10_000);
        assert_eq!(parse_percent("1.5").unwrap(), 150);
        assert_eq!(parse_percent("0.125").unwrap(), 13);
    }

    #[test]
    fn percent_rounds_at_most_once() {
        // 9.76495 % = 0.0976495 -> x10000 = 976.495 -> 976. Parsing to 1/10000 first and
        // dividing by 100 rounded twice and gave 977.
        assert_eq!(parse_percent("9.76495").unwrap(), 976);
        assert_eq!(parse_percent("9.765").unwrap(), 977);
        assert_eq!(parse_percent("-9.76495").unwrap(), -976);
        assert!(parse_percent("1.2.3").is_err());
    }

    #[test]
    fn rounding_is_half_up_away_from_zero() {
        assert_eq!(round_div(3, 2).unwrap(), 2);
        assert_eq!(round_div(-3, 2).unwrap(), -2);
        assert_eq!(round_div(1, 3).unwrap(), 0);
        assert_eq!(round_div(2, 3).unwrap(), 1);
        assert_eq!(to_grosz(262_150).unwrap(), 2622); // 26.2150 zł -> 26.22
        assert_eq!(format_grosz_case(), "5564.43");
    }

    #[test]
    fn round_div_rejects_a_quotient_beyond_i64() {
        assert_eq!(round_div(i64::MAX as i128, 1).unwrap(), i64::MAX);
        assert!(round_div(i64::MAX as i128 + 1, 1).is_err());
        assert!(round_div(i128::MAX, 1).is_err());
    }

    fn format_grosz_case() -> String {
        fmt_grosz(556_443)
    }

    #[test]
    fn formats_money_and_hours() {
        assert_eq!(fmt_grosz(-10_673), "-106.73");
        assert_eq!(fmt_grosz(5), "0.05");
        assert_eq!(fmt_grosz(0), "0.00");
        assert_eq!(fmt_hours(8_640), "144.00");
        assert_eq!(fmt_hours(240), "4.00");
        assert_eq!(fmt_hours(90), "1.50");
    }
}
