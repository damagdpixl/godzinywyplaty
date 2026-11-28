package pl.godzinywyplaty

/** JNI bridge to the Rust payroll core. Keep this surface tiny: JSON in, JSON out. */
object NativeCalc {
    init {
        System.loadLibrary("godziny_core")
    }

    external fun add(a: Long, b: Long): Long
    external fun summary(requestJson: String): String
}
