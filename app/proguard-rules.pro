# Proguard rules for Dutchman

# libtorrent4j JNI
-keep class org.libtorrent4j.swig.libtorrent_jni {*;}

# LibVLC JNI
-keep class org.videolan.libvlc.** { *; }
