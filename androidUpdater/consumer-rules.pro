# Keep libtorrent4j SWIG JNI bindings intact in Android sideload release APKs
-keep class org.libtorrent4j.** { *; }
-dontwarn org.libtorrent4j.**
