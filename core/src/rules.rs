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
    pub use_night_min_rate: bool,        // nightBase == "minimum" (default) or "rate"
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
            rate: money::parse(&self.rate)?,
            min_rate: money::parse(&self.minimum_rate)?,
            use_night_min_rate: self.night_base != "rate",
            night_pct: money::parse_percent(&self.night_percent)?,
            ot_day_pct: money::parse_percent(&self.overtime_day_percent)?,
            ot_night_pct: money::parse_percent(&self.overtime_night_percent)?,
            sunday_pct: money::parse_percent(&self.sunday_percent)?,
            holiday_pct: money::parse_percent(&self.holiday_percent)?,
            saturday_flat_grosz: money::to_grosz(money::parse(&self.saturday_flat)?),
            pit_rate: money::parse_percent(&self.pit_rate)?,
            pit_relief_grosz: money::to_grosz(money::parse(&self.pit_relief)?),
            pit_under26: self.pit_under26,
        })
    }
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
    }
}
