# Keep the JNI bridge: R8 must not rename the class that declares native methods.
-keep class pl.godzinywyplaty.NativeCalc { *; }
-keepclasseswithmembernames class * {
    native <methods>;
}
