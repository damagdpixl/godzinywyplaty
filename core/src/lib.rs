//! Rust core for GodzinyWyplaty: payroll rules, night-hour math, ZUS/PIT.
//! Pure functions only; money is i64 fixed-point (1/10000 zł in, grosz out).

mod money;
mod payroll;
mod rules;
mod schedule;

#[cfg(target_os = "android")]
mod jni_bridge {
    use jni::objects::{JClass, JString};
    use jni::sys::{jlong, jstring};
    use jni::JNIEnv;

    #[no_mangle]
    pub extern "system" fn Java_pl_godzinywyplaty_NativeCalc_add(
        _env: JNIEnv,
        _class: JClass,
        a: jlong,
        b: jlong,
    ) -> jlong {
        a + b
    }

    #[no_mangle]
    pub extern "system" fn Java_pl_godzinywyplaty_NativeCalc_summary(
        mut env: JNIEnv,
        _class: JClass,
        req: JString,
    ) -> jstring {
        let input: String = match env.get_string(&req) {
            Ok(s) => s.into(),
            Err(_) => return std::ptr::null_mut(),
        };
        let out = crate::summary(&input);
        match env.new_string(out) {
            Ok(s) => s.into_raw(),
            Err(_) => std::ptr::null_mut(),
        }
    }
}

/// JSON in -> JSON out. Never panics (release builds abort on panic):
/// a bad request comes back as `{"error": "..."}`.
pub fn summary(request_json: &str) -> String {
    match payroll::calculate(request_json) {
        Ok(json) => json,
        Err(e) => serde_json::json!({ "error": e }).to_string(),
    }
}
