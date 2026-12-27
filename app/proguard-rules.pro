# WorldTV uses no serialization or JNI of its own, and reflection in one place only (below), so R8's
# defaults and the libraries' bundled rules are enough otherwise. Crash reports are read on the companion website, so their
# stack traces keep the real names.
-dontobfuscate
-keepattributes SourceFile,LineNumberTable

# WholePictures.forgetTextError clears this field of Media3 1.6.1's text renderer by its name.
-keepclassmembers class androidx.media3.exoplayer.text.TextRenderer {
    java.io.IOException streamError;
}
