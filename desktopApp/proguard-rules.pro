# OkHttp ships optional GraalVM native-image hooks and alternate TLS providers.
# The desktop distribution uses HotSpot and the JDK TLS provider.
-dontwarn com.oracle.svm.core.annotate.**
-dontwarn org.graalvm.nativeimage.hosted.**
-dontwarn org.bouncycastle.jsse.**
-dontwarn org.conscrypt.**
-dontwarn org.openjsse.**

# ProGuard 7.7 narrows Okio.buffer(Source) to RealBufferedSource even though
# the method can return an existing BufferedSource. Preserve both overloads.
-keepclassmembers,allowshrinking class okio.Okio__OkioKt {
    public static *** buffer(...);
}
