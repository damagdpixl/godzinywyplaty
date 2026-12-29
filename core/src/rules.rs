//! Payroll settings: the request shape plus the fixed-point rates the engine uses.

use crate::money;
use serde::Deserialize;

/// Normal day length; minutes above it are overtime.
pub const DAILY_NORM_MIN: i64 = 480;

// Employee ZUS/health rates for UoP, 2026, percent scaled by 10000 (9.76 % -> 976).
pub const ZUS_EMERYTALNA: i64 = 976;
pub const ZUS_RENTOWA: i64 = 150;
pub const ZUS_CHOROBOWA: i64 = 245;
pub const ZDROWOTNA: i64 = 900;

#[derive(Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct Settings {
    pub rate: String,
    pub minimum_rate: String,
    #[serde(default)]
    pub night_base: String,
    pub night_percent: String,
    pub night_from_min: i64,
    pub night_to_min: i64,
    /// 50 % — overtime on an ordinary working day (art. 151¹ §1 pkt 2).
    #[serde(rename = "overtimeDayPercent", alias = "overtimeFirst2hPercent")]
    pub overtime_day_percent: String,
    /// 100 % — overtime at night, on Sundays and on holidays (art. 151¹ §1 pkt 1).
    #[serde(rename = "overtimeNightPercent", alias = "overtimeBeyondPercent")]
    pub overtime_night_percent: String,
    pub sunday_percent: String,
    pub holiday_percent: String,
    pub saturday_flat: String,
    pub pit_under26: bool,
    pub pit_rate: String,
    pub pit_relief: String,
}

/// Settings already parsed into fixed point, so the loop never re-parses strings.
pub struct Rates {
    pub rate: i64,                       // 1/10000 zł per hour
    pub min_rate: i64,                   // 1/10000 zł per hour
    pub use_night_min_rate: bool,        // nightBase == "minimum" (default); "own" and legacy "rate" use the own rate
    pub night_pct: i64,                  // fraction × 10000
    pub ot_day_pct: i64,
    pub ot_night_pct: i64,
    pub sunday_pct: i64,
    pub holiday_pct: i64,
    pub saturday_flat_grosz: i64,
    pub pit_rate: i64,
    pub pit_relief_grosz: i64,
    pub pit_under26: bool,
}

impl Settings {
    pub fn fixed(&self) -> Result<Rates, String> {
        Ok(Rates {
            rate: money_amount("rate", &self.rate)?,
            min_rate: money_amount("minimumRate", &self.minimum_rate)?,
            // "own" is what the app sends; "rate" is the legacy wire name for the same choice.
            use_night_min_rate: !matches!(self.night_base.as_str(), "own" | "rate"),
            night_pct: percent("nightPercent", &self.night_percent)?,
            ot_day_pct: percent("overtimeDayPercent", &self.overtime_day_percent)?,
            ot_night_pct: percent("overtimeNightPercent", &self.overtime_night_percent)?,
            sunday_pct: percent("sundayPercent", &self.sunday_percent)?,
            holiday_pct: percent("holidayPercent", &self.holiday_percent)?,
            saturday_flat_grosz: money::to_grosz(money_amount("saturdayFlat", &self.saturday_flat)?)?,
            pit_rate: percent("pitRate", &self.pit_rate)?,
            pit_relief_grosz: money::to_grosz(money_amount("pitRelief", &self.pit_relief)?)?,
            pit_under26: self.pit_under26,
        })
    }
}

/// Money string (1/10000 zł) that must not be negative: rates, flats and reliefs are
/// never paid as minus amounts through the FFI.
fn money_amount(name: &str, s: &str) -> Result<i64, String> {
    let units = money::parse(s)?;
    if units < 0 {
        return Err(format!("negative {name}: {s}"));
    }
    Ok(units)
}

/// Percent string -> fraction × 10000, accepted only in 0..=100 %.
fn percent(name: &str, s: &str) -> Result<i64, String> {
    let pct = money::parse_percent(s)?;
    if pct < 0 {
        return Err(format!("negative {name}: {s}"));
    }
    if pct > 10_000 {
        return Err(format!("{name} above 100 %: {s}"));
    }
    Ok(pct)
}

#[cfg(test)]
mod tests {
    use super::*;

    fn settings(minimum_rate: &str, night_base: &str) -> Settings {
        serde_json::from_value(serde_json::json!({
            "rate": "31.50",
            "minimumRate": minimum_rate,
            "nightBase": night_base,
            "nightPercent": "20",
            "nightFromMin": 1320,
            "nightToMin": 360,
            "overtimeDayPercent": "50",
            "overtimeNightPercent": "100",
            "sundayPercent": "100",
            "holidayPercent": "100",
            "saturdayFlat": "250.00",
            "breakMinutes": 30,
            "breakPaid": true,
            "ppkPercent": "2",
            "pitUnder26": true,
            "pitRate": "12",
            "pitRelief": "300.00"
        }))
        .unwrap()
    }

    #[test]
    fn parses_rates_into_fixed_point() {
        let r = settings("27.3073", "minimum").fixed().unwrap();
        assert_eq!(r.rate, 315_000);
        assert_eq!(r.min_rate, 273_073);
        assert_eq!(r.night_pct, 2000);
        assert_eq!(r.ot_day_pct, 5000);
        assert_eq!(r.ot_night_pct, 10_000);
        assert_eq!(r.saturday_flat_grosz, 25_000);
        assert_eq!(r.pit_relief_grosz, 30_000);
        assert!(r.use_night_min_rate);
        assert!(r.pit_under26);
        assert!(!settings("27.3073", "rate").fixed().unwrap().use_night_min_rate);
        assert!(
            !settings("27.3073", "own").fixed().unwrap().use_night_min_rate,
            "\"own\" is the value the app sends for the own-rate night base"
        );
    }

    #[test]
    fn rejects_negative_and_over_100_percent_settings() {
        let mut s = settings("27.3073", "own");
        s.rate = "-31.50".to_string();
        assert!(s.fixed().err().unwrap().contains("negative rate"));

        let mut s = settings("27.3073", "own");
        s.minimum_rate = "-1".to_string();
        assert!(s.fixed().is_err());

        let mut s = settings("27.3073", "own");
        s.night_percent = "-5".to_string();
        assert!(s.fixed().err().unwrap().contains("negative nightPercent"));

        let mut s = settings("27.3073", "own");
        s.overtime_day_percent = "150".to_string();
        assert!(s.fixed().err().unwrap().contains("above 100 %"));

        let mut s = settings("27.3073", "own");
        s.saturday_flat = "-250.00".to_string();
        assert!(s.fixed().is_err());

        let mut s = settings("27.3073", "own");
        s.pit_relief = "-300.00".to_string();
        assert!(s.fixed().is_err());
    }
}
