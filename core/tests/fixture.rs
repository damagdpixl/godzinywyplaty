//! Golden payslip fixture from docs/contracts.md, plus the edge cases the engine must survive.

use serde_json::{json, Value};

const FIXTURE: &str = r#"{
  "settings": {
    "rate": "31.50",
    "minimumRate": "27.3073",
    "nightBase": "minimum",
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
  },
  "days": [
    { "date": "2026-10-01", "dow": 4, "holiday": false, "segments": [ { "startMin": 420, "endMin": 900 } ] },
    { "date": "2026-10-02", "dow": 5, "holiday": false, "segments": [ { "startMin": 420, "endMin": 900 } ] },
    { "date": "2026-10-05", "dow": 1, "holiday": false, "segments": [ { "startMin": 1320, "endMin": 1440 } ] },
    { "date": "2026-10-06", "dow": 2, "holiday": false, "segments": [ { "startMin": 0, "endMin": 360 }, { "startMin": 1320, "endMin": 1440 } ] },
    { "date": "2026-10-07", "dow": 3, "holiday": false, "segments": [ { "startMin": 0, "endMin": 360 }, { "startMin": 1320, "endMin": 1440 } ] },
    { "date": "2026-10-08", "dow": 4, "holiday": false, "segments": [ { "startMin": 0, "endMin": 360 }, { "startMin": 1320, "endMin": 1440 } ] },
    { "date": "2026-10-09", "dow": 5, "holiday": false, "segments": [ { "startMin": 0, "endMin": 360 }, { "startMin": 1320, "endMin": 1440 } ] },
    { "date": "2026-10-10", "dow": 6, "holiday": false, "segments": [ { "startMin": 0, "endMin": 360 } ] },
    { "date": "2026-10-12", "dow": 1, "holiday": false, "segments": [ { "startMin": 1320, "endMin": 1440 } ] },
    { "date": "2026-10-13", "dow": 2, "holiday": false, "segments": [ { "startMin": 0, "endMin": 360 } ] },
    { "date": "2026-10-14", "dow": 3, "holiday": false, "segments": [ { "startMin": 420, "endMin": 900 } ] },
    { "date": "2026-10-15", "dow": 4, "holiday": false, "segments": [ { "startMin": 360, "endMin": 960 } ] },
    { "date": "2026-10-16", "dow": 5, "holiday": false, "segments": [ { "startMin": 420, "endMin": 900 } ] },
    { "date": "2026-10-17", "dow": 6, "holiday": false, "segments": [ { "startMin": 420, "endMin": 900 } ] },
    { "date": "2026-10-19", "dow": 1, "holiday": false, "segments": [ { "startMin": 420, "endMin": 900 } ] },
    { "date": "2026-10-20", "dow": 2, "holiday": false, "segments": [ { "startMin": 360, "endMin": 960 } ] },
    { "date": "2026-10-21", "dow": 3, "holiday": false, "segments": [ { "startMin": 420, "endMin": 900 } ] },
    { "date": "2026-10-22", "dow": 4, "holiday": false, "segments": [ { "startMin": 420, "endMin": 900 } ] },
    { "date": "2026-10-24", "dow": 6, "holiday": false, "segments": [ { "startMin": 420, "endMin": 900 } ] },
    { "date": "2026-10-31", "dow": 6, "holiday": false, "segments": [ { "startMin": 420, "endMin": 660 } ] }
  ],
  "bonuses": [
    { "name": "Premia jakościowa", "amount": "163.64" },
    { "name": "Premia frekwencyjna", "amount": "163.64" }
  ],
  "extras": [
    { "name": "Ekwiwalent za pranie", "amount": "25.00", "inBrutto": false, "inNetto": true }
  ],
  "deductions": [
    { "name": "MultiSport", "amount": "106.73" }
  ]
}"#;

fn run(request: &str) -> Value {
    serde_json::from_str(&godziny_core::summary(request)).expect("summary returns JSON")
}

fn fixture() -> Value {
    run(FIXTURE)
}

/// Fixture settings with a different day list and no bonuses/extras/deductions.
fn with_days(days: Value) -> Value {
    let mut v: Value = serde_json::from_str(FIXTURE).unwrap();
    v["days"] = days;
    v["bonuses"] = json!([]);
    v["extras"] = json!([]);
    v["deductions"] = json!([]);
    v
}

fn line_amounts(v: &Value) -> Vec<(String, String)> {
    v["lines"]
        .as_array()
        .unwrap()
        .iter()
        .map(|l| {
            (
                l["label"].as_str().unwrap().to_string(),
                l["amount"].as_str().unwrap().to_string(),
            )
        })
        .collect()
}

fn grosz(s: &str) -> i64 {
    let (zl, gr) = s.split_once('.').unwrap();
    zl.parse::<i64>().unwrap() * 100 + gr.parse::<i64>().unwrap()
}

#[test]
fn golden_fixture_matches_the_payslip() {
    let v = fixture();

    assert_eq!(
        line_amounts(&v),
        vec![
            ("Wynagrodzenie zasadnicze".to_string(), "4536.00".to_string()),
            ("Dodatek DWS (sobota)".to_string(), "250.00".to_string()),
            ("Premia jakościowa".to_string(), "163.64".to_string()),
            ("Premia frekwencyjna".to_string(), "163.64".to_string()),
            ("Wyn. godziny nadliczbowe".to_string(), "126.00".to_string()),
            ("Wyn. godziny nocne".to_string(), "262.15".to_string()),
            ("Dodatek nadliczbowe 50 %".to_string(), "63.00".to_string()),
        ]
    );
    let kinds: Vec<&str> = v["lines"]
        .as_array()
        .unwrap()
        .iter()
        .map(|l| l["kind"].as_str().unwrap())
        .collect();
    assert_eq!(
        kinds,
        ["wage", "saturday", "bonus", "bonus", "overtime", "night", "overtimeBonus"]
    );

    assert_eq!(v["hours"]["worked"], "144.00");
    assert_eq!(v["hours"]["night"], "48.00");
    assert_eq!(v["hours"]["overtime50"], "4.00");
    assert_eq!(v["hours"]["overtime100"], "0.00");
    assert_eq!(v["hours"]["sunday"], "0.00");
    assert_eq!(v["hours"]["holiday"], "0.00");
    assert_eq!(v["hours"]["saturdays"], 4);

    assert_eq!(v["brutto"], "5564.43");
    assert_eq!(v["zus"]["emerytalna"], "543.09");
    assert_eq!(v["zus"]["rentowa"], "83.47");
    assert_eq!(v["zus"]["chorobowa"], "136.33");
    assert_eq!(v["zus"]["total"], "762.89");
    assert_eq!(v["zdrowotna"], "432.14");
    assert_eq!(v["pit"], "0.00");
    assert_eq!(v["ppk"], "0.00");
    assert_eq!(v["netto"], "4394.40");
    assert_eq!(v["extras"][0]["name"], "Ekwiwalent za pranie");
    assert_eq!(v["extras"][0]["amount"], "25.00");
    assert_eq!(v["deductions"][0]["name"], "MultiSport");
    assert_eq!(v["deductions"][0]["amount"], "106.73");
    assert_eq!(v["doWyplaty"], "4287.67");
    assert_eq!(v["warnings"], json!([]));

    // brutto is a sum of rounded lines, not a rounded sum.
    let sum: i64 = line_amounts(&v).iter().map(|(_, a)| grosz(a)).sum();
    assert_eq!(sum, grosz("5564.43"));
    // netto = brutto - ZUS - zdrowotna - PIT + net-only extras; doWyplaty = netto - deductions.
    assert_eq!(grosz("4394.40"), grosz("5564.43") - grosz("762.89") - grosz("432.14") + grosz("25.00"));
    assert_eq!(grosz("4287.67"), grosz("4394.40") - grosz("106.73"));
}

#[test]
fn minimum_rate_needs_four_decimals() {
    // 27.3073 x 20% x 48 h = 262.15008 -> 262.15; the 2 dp constant 27.31 gives 262.176 -> 262.18.
    let mut v: Value = serde_json::from_str(FIXTURE).unwrap();
    v["settings"]["minimumRate"] = json!("27.31");
    let rounded = run(&v.to_string());
    let night = line_amounts(&rounded)
        .into_iter()
        .find(|(label, _)| label == "Wyn. godziny nocne")
        .unwrap()
        .1;
    assert_eq!(night, "262.18");
    assert_eq!(rounded["brutto"], "5564.46");
    assert_ne!(night, "262.15");
}

#[test]
fn shift_across_midnight_splits_night_minutes() {
    let v = run(&with_days(json!([
        { "dow": 1, "segments": [ { "startMin": 1320, "endMin": 1440 } ] },
        { "dow": 2, "segments": [ { "startMin": 0, "endMin": 360 } ] }
    ]))
    .to_string());
    assert_eq!(v["hours"]["worked"], "8.00");
    assert_eq!(v["hours"]["night"], "8.00");
    assert_eq!(v["hours"]["overtime50"], "0.00");
    assert_eq!(
        line_amounts(&v),
        vec![
            ("Wynagrodzenie zasadnicze".to_string(), "252.00".to_string()),
            ("Wyn. godziny nocne".to_string(), "43.69".to_string()),
        ]
    );
}

#[test]
fn dst_day_segments_still_add_up() {
    // Kotlin decides how long the local day is; the engine only sums 0..=1440 minutes.
    let short = run(&with_days(json!([
        { "dow": 7, "segments": [ { "startMin": 0, "endMin": 1380 } ] }
    ]))
    .to_string());
    assert_eq!(short["hours"]["worked"], "23.00");
    assert_eq!(short["hours"]["night"], "7.00"); // 0-06:00 plus 22:00-23:00
    assert_eq!(short["hours"]["sunday"], "23.00");

    let long = run(&with_days(json!([
        { "dow": 1, "segments": [ { "startMin": 0, "endMin": 1440 } ] }
    ]))
    .to_string());
    assert_eq!(long["hours"]["worked"], "24.00");
    assert_eq!(long["hours"]["night"], "8.00");
    // The tail 08:00-24:00 is overtime: 22:00-24:00 is at night (100 %), the rest at 50 %.
    assert_eq!(long["hours"]["overtime50"], "14.00");
    assert_eq!(long["hours"]["overtime100"], "2.00");
}

#[test]
fn zero_shifts_are_all_zeros() {
    let v = run(&with_days(json!([])).to_string());
    assert_eq!(line_amounts(&v), vec![]);
    assert_eq!(v["hours"]["worked"], "0.00");
    assert_eq!(v["hours"]["saturdays"], 0);
    assert_eq!(v["brutto"], "0.00");
    assert_eq!(v["zus"]["total"], "0.00");
    assert_eq!(v["zdrowotna"], "0.00");
    assert_eq!(v["pit"], "0.00");
    assert_eq!(v["netto"], "0.00");
    assert_eq!(v["doWyplaty"], "0.00");
    assert_eq!(v["extras"], json!([]));
    assert_eq!(v["deductions"], json!([]));
}

#[test]
fn unpaid_break_comes_off_the_day() {
    let v = run(&with_days(json!([
        { "dow": 1, "segments": [ { "startMin": 360, "endMin": 960 } ], "breakMin": 30 }
    ]))
    .to_string());
    assert_eq!(v["hours"]["worked"], "9.50");
    assert_eq!(v["hours"]["overtime50"], "1.50");
    let amounts = line_amounts(&v);
    assert_eq!(amounts[0], ("Wynagrodzenie zasadnicze".to_string(), "299.25".to_string()));
    assert_eq!(amounts[1], ("Wyn. godziny nadliczbowe".to_string(), "47.25".to_string()));
    assert_eq!(amounts[2], ("Dodatek nadliczbowe 50 %".to_string(), "23.63".to_string()));
}

#[test]
fn overtime_on_a_working_day_is_paid_at_50_percent() {
    let v = run(&with_days(json!([
        { "dow": 1, "segments": [ { "startMin": 360, "endMin": 1080 } ] }
    ]))
    .to_string());
    assert_eq!(v["hours"]["worked"], "12.00");
    // art. 151¹: 06:00-18:00 is an ordinary day, so all 4 h get 50 %.
    assert_eq!(v["hours"]["overtime50"], "4.00");
    assert_eq!(v["hours"]["overtime100"], "0.00");
    let amounts = line_amounts(&v);
    assert_eq!(amounts[1], ("Wyn. godziny nadliczbowe".to_string(), "126.00".to_string()));
    assert_eq!(amounts[2], ("Dodatek nadliczbowe 50 %".to_string(), "63.00".to_string()));
}

#[test]
fn saturday_flat_with_zero_saturdays() {
    let v = run(&with_days(json!([
        { "dow": 4, "segments": [ { "startMin": 420, "endMin": 900 } ] }
    ]))
    .to_string());
    assert_eq!(v["hours"]["saturdays"], 0);
    assert_eq!(
        line_amounts(&v),
        vec![("Wynagrodzenie zasadnicze".to_string(), "252.00".to_string())]
    );
    assert_eq!(v["brutto"], "252.00");
}

#[test]
fn saturday_flat_is_paid_once_a_month() {
    let one = run(&with_days(json!([
        { "dow": 6, "segments": [ { "startMin": 420, "endMin": 900 } ] }
    ]))
    .to_string());
    let four = run(&with_days(json!([
        { "dow": 6, "segments": [ { "startMin": 420, "endMin": 900 } ] },
        { "dow": 6, "segments": [ { "startMin": 420, "endMin": 900 } ] },
        { "dow": 6, "segments": [ { "startMin": 420, "endMin": 900 } ] },
        { "dow": 6, "segments": [ { "startMin": 420, "endMin": 900 } ] }
    ]))
    .to_string());
    assert_eq!(one["hours"]["saturdays"], 1);
    assert_eq!(four["hours"]["saturdays"], 4);
    assert_eq!(one["brutto"], "502.00"); // 8 h x 31.50 + 250.00
    assert_eq!(four["brutto"], "1258.00"); // 32 h x 31.50 + 250.00
}

#[test]
fn pit_without_under_26_relief() {
    let mut v: Value = serde_json::from_str(FIXTURE).unwrap();
    v["settings"]["pitUnder26"] = json!(false);
    let r = run(&v.to_string());
    assert_eq!(r["pit"], "540.18"); // 12% x (5564.43 - 762.89 - 300.00)
    assert_eq!(r["netto"], "3854.22");
    assert_eq!(r["doWyplaty"], "3747.49");
}

#[test]
fn holiday_minutes_are_counted_once_and_paid() {
    let v = run(&with_days(json!([
        { "dow": 7, "holiday": true, "segments": [ { "startMin": 480, "endMin": 960 } ] }
    ]))
    .to_string());
    assert_eq!(v["hours"]["sunday"], "0.00");
    assert_eq!(v["hours"]["holiday"], "8.00");
    let amounts = line_amounts(&v);
    assert_eq!(amounts[1], ("Dodatek świąteczny".to_string(), "252.00".to_string()));
}

#[test]
fn bad_requests_come_back_as_json_errors() {
    let broken = run("not json at all");
    assert!(broken["error"].is_string());
    let negative = run(&json!({
        "settings": serde_json::from_str::<Value>(FIXTURE).unwrap()["settings"],
        "days": [ { "dow": 1, "segments": [ { "startMin": 600, "endMin": 300 } ] } ]
    })
    .to_string());
    assert!(negative["error"].as_str().unwrap().contains("bad segment"));
}
