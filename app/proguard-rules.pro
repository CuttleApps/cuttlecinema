# R8 only removes what nothing uses. Names stay as written, so crash reports can be read.
-dontobfuscate
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod,Exceptions,SourceFile,LineNumberTable

-keep class io.github.shoalapps.cuttlecinema.** { *; }

# mpv calls these from native code.
-keep class dev.jdtech.mpv.** { *; }

# So does libtorrent.
-keep class org.libtorrent4j.** { *; }

-dontwarn org.bouncycastle.**
-dontwarn org.conscrypt.**
-dontwarn org.openjsse.**
