//! Payroll: one JSON in, one JSON out. Lines are built in payslip order, each amount
//! rounded half-up once to grosz; brutto and every total are sums of rounded lines.

use crate::money::{self, round_div};
use crate::rules::{
    Settings, DAILY_NORM_MIN, ZDROWOTNA, ZUS_CHOROBOWA, ZUS_EMERYTALNA, ZUS_RENTOWA,
};
use crate::schedule::Day;
use serde::{Deserialize, Serialize};

const L_WAGE: &str = "Wynagrodzenie zasadnicze";
const L_SATURDAY: &str = "Dodatek DWS (sobota)";
const L_OT_BASE: &str = "Wyn. godziny nadliczbowe";
const L_NIGHT: &str = "Wyn. godziny nocne";
const L_OT_BONUS: &str = "Dodatek nadliczbowe 50 %";
const L_OT_BONUS_MIXED: &str = "Dodatek nadliczbowe";
const L_SUNDAY: &str = "Dodatek niedzielny";
const L_HOLIDAY: &str = "Dodatek świąteczny";

// Denominators for "minutes × 1/10000 zł × fraction" -> grosz.
const MIN_RATE_TO_GROSZ: i128 = 6_000; // 60 min/h × 100 grosz
const PERCENT_TO_GROSZ: i128 = 60_000_000; // 60 × 10000 (fraction) × 100 (grosz)

#[derive(Deserialize)]
pub struct Request {
    pub settings: Settings,
    #[serde(default)]
    pub days: Vec<Day>,
    #[serde(default)]
    pub bonuses: Vec<NamedInput>,
    #[serde(default)]
    pub extras: Vec<Extra>,
    #[serde(default)]
    pub deductions: Vec<NamedInput>,
}

#[derive(Deserialize)]
pub struct NamedInput {
    pub name: String,
    pub amount: String,
}

#[derive(Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct Extra {
    pub name: String,
    pub amount: String,
    #[serde(default)]
    pub in_brutto: bool,
    #[serde(default)]
    pub in_netto: bool,
}

#[derive(Serialize)]
#[serde(rename_all = "camelCase")]
pub struct Hours {
    pub worked: String,
    pub night: String,
    pub overtime50: String,
    pub overtime100: String,
    pub sunday: String,
    pub holiday: String,
    pub saturdays: i64,
}

#[derive(Serialize)]
pub struct Line {
    pub label: String,
    pub kind: &'static str,
    pub amount: String,
}

impl Line {
    fn new(label: &str, kind: &'static str, grosz: i64) -> Self {
        Line {
            label: label.to_string(),
            kind,
            amount: money::fmt_grosz(grosz),
        }
    }
}

#[derive(Serialize)]
pub struct Zus {
    pub emerytalna: String,
    pub rentowa: String,
    pub chorobowa: String,
    pub total: String,
}

#[derive(Serialize)]
pub struct Named {
    pub name: String,
    pub amount: String,
}

#[derive(Serialize)]
#[serde(rename_all = "camelCase")]
pub struct Response {
    pub hours: Hours,
    pub lines: Vec<Line>,
    pub brutto: String,
    pub zus: Zus,
    pub zdrowotna: String,
    pub pit: String,
    pub ppk: String,
    pub netto: String,
    pub extras: Vec<Named>,
    pub deductions: Vec<Named>,
    pub do_wyplaty: String,
    pub warnings: Vec<String>,
}

pub fn calculate(request_json: &str) -> Result<String, String> {
    let req: Request =
        serde_json::from_str(request_json).map_err(|e| format!("bad request: {e}"))?;
    let rates = req.settings.fixed()?;
    let window = (req.settings.night_from_min, req.settings.night_to_min);
    if !(0..=1440).contains(&window.0) || !(0..=1440).contains(&window.1) {
        return Err(format!("night window out of range: {}..{}", window.0, window.1));
    }

    let mut worked_min = 0i64;
    let mut night_min = 0i64;
    let mut sunday_min = 0i64;
    let mut holiday_min = 0i64;
    let mut ot50_min = 0i64;
    let mut ot100_min = 0i64;
    let mut saturdays = 0i64;
    let mut ot_bonus_num: i128 = 0; // Σ minutes × percent, rounded once after the loop

    for day in &req.days {
        let minutes = day.worked()?;
        if minutes == 0 {
            continue;
        }
        worked_min += minutes;
        night_min += day.night(window);
        if day.holiday {
            holiday_min += minutes;
        } else if day.dow == 7 {
            sunday_min += minutes;
        }
        if day.dow == 6 {
            saturdays += 1;
        }
        // art. 151¹ §1: 100 % for overtime at night, on Sundays and on holidays, 50 % otherwise.
        // Sunday/holiday hours already get the 100 % supplement below, so their overtime gets none.
        let (ot, ot_night) = day.overtime(DAILY_NORM_MIN, window);
        if day.holiday || day.dow == 7 {
            ot100_min += ot;
        } else {
            ot50_min += ot - ot_night;
            ot100_min += ot_night;
            ot_bonus_num += (ot - ot_night) as i128 * rates.ot_day_pct as i128
                + ot_night as i128 * rates.ot_night_pct as i128;
        }
    }

    let base = hour_pay(worked_min, rates.rate)?;
    let ot_min = ot50_min + ot100_min;
    let ot_base = hour_pay(ot_min, rates.rate)?;
    let night_rate = if rates.use_night_min_rate { rates.min_rate } else { rates.rate };
    let night_pay = round_div(
        night_min as i128 * night_rate as i128 * rates.night_pct as i128,
        PERCENT_TO_GROSZ,
    )?;
    let ot_bonus = round_div(ot_bonus_num * rates.rate as i128, PERCENT_TO_GROSZ)?;
    let sunday_pay = percent_of_minutes(sunday_min, rates.rate, rates.sunday_pct)?;
    let holiday_pay = percent_of_minutes(holiday_min, rates.rate, rates.holiday_pct)?;

    let mut lines = Vec::new();
    let mut brutto_sum: i128 = 0;
    let mut push = |label: &str, kind: &'static str, grosz: i64| {
        lines.push(Line::new(label, kind, grosz));
        brutto_sum += grosz as i128;
    };

    if worked_min > 0 {
        push(L_WAGE, "wage", base);
    }
    if saturdays > 0 {
        // Flat, paid once a month when a Saturday was worked: the fixture has 4 Saturdays
        // and 250.00, so 4 × flat cannot be right. See docs/engine.md.
        push(L_SATURDAY, "saturday", rates.saturday_flat_grosz);
    }
    for b in &req.bonuses {
        let grosz = amount(&b.name, &b.amount)?;
        push(&b.name, "bonus", grosz);
    }
    if ot_min > 0 {
        push(L_OT_BASE, "overtime", ot_base);
    }
    if night_min > 0 {
        push(L_NIGHT, "night", night_pay);
    }
    if ot_bonus > 0 {
        let label = if ot100_min == 0 { L_OT_BONUS } else { L_OT_BONUS_MIXED };
        push(label, "overtimeBonus", ot_bonus);
    }
    if sunday_min > 0 {
        push(L_SUNDAY, "sunday", sunday_pay);
    }
    if holiday_min > 0 {
        push(L_HOLIDAY, "holiday", holiday_pay);
    }
    for e in req.extras.iter().filter(|e| e.in_brutto) {
        let grosz = amount(&e.name, &e.amount)?;
        push(&e.name, "bonus", grosz);
    }

    let brutto = i64::try_from(brutto_sum).map_err(|_| "amount out of range".to_string())?;
    let zus_em = percent_of(brutto, ZUS_EMERYTALNA)?;
    let zus_ren = percent_of(brutto, ZUS_RENTOWA)?;
    let zus_cho = percent_of(brutto, ZUS_CHOROBOWA)?;
    let zus_total = zus_em + zus_ren + zus_cho;
    let zdrowotna = percent_of(brutto - zus_total, ZDROWOTNA)?;
    let pit = if rates.pit_under26 {
        0
    } else {
        percent_of((brutto - zus_total - rates.pit_relief_grosz).max(0), rates.pit_rate)?
    };

    let mut netto = brutto - zus_total - zdrowotna - pit;
    let mut extras = Vec::new();
    for e in req.extras.iter().filter(|e| e.in_netto && !e.in_brutto) {
        let grosz = amount(&e.name, &e.amount)?;
        netto = netto
            .checked_add(grosz)
            .ok_or_else(|| "amount out of range".to_string())?;
        extras.push(Named { name: e.name.clone(), amount: money::fmt_grosz(grosz) });
    }
    let mut deductions = Vec::new();
    let mut do_wyplaty = netto;
    for d in &req.deductions {
        let grosz = amount(&d.name, &d.amount)?;
        do_wyplaty = do_wyplaty
            .checked_sub(grosz)
            .ok_or_else(|| "amount out of range".to_string())?;
        deductions.push(Named { name: d.name.clone(), amount: money::fmt_grosz(grosz) });
    }

    let response = Response {
        hours: Hours {
            worked: money::fmt_hours(worked_min),
            night: money::fmt_hours(night_min),
            overtime50: money::fmt_hours(ot50_min),
            overtime100: money::fmt_hours(ot100_min),
            sunday: money::fmt_hours(sunday_min),
            holiday: money::fmt_hours(holiday_min),
            saturdays,
        },
        lines,
        brutto: money::fmt_grosz(brutto),
        zus: Zus {
            emerytalna: money::fmt_grosz(zus_em),
            rentowa: money::fmt_grosz(zus_ren),
            chorobowa: money::fmt_grosz(zus_cho),
            total: money::fmt_grosz(zus_total),
        },
        zdrowotna: money::fmt_grosz(zdrowotna),
        pit: money::fmt_grosz(pit),
        ppk: "0.00".to_string(), // PPK is not deducted in v1; see docs/engine.md
        netto: money::fmt_grosz(netto),
        extras,
        deductions,
        do_wyplaty: money::fmt_grosz(do_wyplaty),
        warnings: Vec::new(),
    };
    serde_json::to_string(&response).map_err(|e| e.to_string())
}

fn hour_pay(minutes: i64, rate: i64) -> Result<i64, String> {
    round_div(minutes as i128 * rate as i128, MIN_RATE_TO_GROSZ)
}

fn percent_of_minutes(minutes: i64, rate: i64, pct: i64) -> Result<i64, String> {
    round_div(minutes as i128 * rate as i128 * pct as i128, PERCENT_TO_GROSZ)
}

fn percent_of(grosz: i64, pct: i64) -> Result<i64, String> {
    round_div(grosz as i128 * pct as i128, money::PER_ZL as i128)
}

/// Bonus/extra/deduction amount: parsed from a decimal string, never negative.
fn amount(name: &str, s: &str) -> Result<i64, String> {
    let units = money::parse(s)?;
    if units < 0 {
        return Err(format!("negative amount for {name}: {s}"));
    }
    money::to_grosz(units)
}
