#!/usr/bin/env bash
# Makes app/libs/media3-decoder-ffmpeg-mp2.aar: Media3's FFmpeg audio decoder (libraries/decoder_ffmpeg of
# androidx/media 1.6.1, the Media3 WorldTV uses), with FFmpeg 6.0 (LGPL 2.1) built with its MPEG audio decoder only.
# Some TVs (Google TV, Fire TV) have no MP2 decoder of their own, and streams with MP2 sound play silent there.
# WorldTV puts it after the TV's own decoders, so it plays only what the TV itself can't.
#
#     tools/build_ffmpeg_decoder.sh <work folder>
#
# Needs git, the Android SDK in ANDROID_HOME (default ~/Android/Sdk) with NDK 26.1.10909125 and CMake 3.22.1
# (sdkmanager --install "ndk;26.1.10909125" "cmake;3.22.1"), and JAVA_HOME set to a JDK 17.
set -euo pipefail

MEDIA3=1.6.1
FFMPEG_COMMIT=573f2b81ebd97da81def2ba762e81b0328547004 # FFmpeg's release/6.0 branch, as Media3's README asks
NDK_VERSION=26.1.10909125
# Media3 asks FFmpeg's "mp3" decoder for all MPEG audio (FfmpegLibrary.getCodecName): it plays layers I, II
# (MP2) and III alike. The TVs' own MP3 decoders come first, so it is only used for what they can't play.
DECODERS=(mp3)

work="$(mkdir -p "$1" && cd "$1" && pwd)"
repo="$(cd "$(dirname "$0")/.." && pwd)"
sdk="${ANDROID_HOME:-$HOME/Android/Sdk}"
ndk="$sdk/ndk/$NDK_VERSION"
[[ -d "$ndk" ]] || { echo "NDK $NDK_VERSION isn't in $sdk/ndk" >&2; exit 1; }

cd "$work"
if [[ ! -d media ]]; then
    git clone -q --depth 1 --branch "$MEDIA3" --filter=blob:none --sparse https://github.com/androidx/media.git media
    git -C media sparse-checkout set libraries/decoder_ffmpeg
fi
if [[ ! -d ffmpeg ]]; then
    git init -q ffmpeg
    git -C ffmpeg fetch -q --depth 1 https://git.ffmpeg.org/ffmpeg.git "$FFMPEG_COMMIT"
    git -C ffmpeg checkout -q FETCH_HEAD
fi
module="$work/media/libraries/decoder_ffmpeg/src/main"
ln -sfn "$work/ffmpeg" "$module/jni/ffmpeg"
# 24: WorldTV's minSdk.
bash "$module/jni/build_ffmpeg.sh" "$module" "$ndk" linux-x86_64 24 "${DECODERS[@]}"

# A small library project around Media3's module: its classes (sound only) and the JNI library for each ABI.
mkdir -p aar
cat > aar/settings.gradle <<'EOF'
pluginManagement { repositories { google(); mavenCentral(); gradlePluginPortal() } }
dependencyResolutionManagement { repositories { google(); mavenCentral() } }
rootProject.name = 'decoder-ffmpeg-mp2'
EOF
cat > aar/build.gradle <<EOF
plugins { id 'com.android.library' version '8.9.1' }
def media = file('../media/libraries/decoder_ffmpeg')
android {
    namespace 'androidx.media3.decoder.ffmpeg'
    compileSdk 35
    ndkVersion '$NDK_VERSION'
    defaultConfig {
        minSdk 24
        consumerProguardFiles "\$media/proguard-rules.txt"
    }
    sourceSets.main.java.srcDirs = ["\$media/src/main/java"]
    sourceSets.main.java.excludes = ['**/ExperimentalFfmpegVideoRenderer.java']
    externalNativeBuild { cmake { path "\$media/src/main/jni/CMakeLists.txt"; version '3.22.1' } }
    compileOptions { sourceCompatibility JavaVersion.VERSION_1_8; targetCompatibility JavaVersion.VERSION_1_8 }
}
dependencies {
    compileOnly 'androidx.media3:media3-exoplayer:$MEDIA3'
    compileOnly 'androidx.annotation:annotation:1.6.0'
    compileOnly 'org.checkerframework:checker-qual:3.13.0'
    compileOnly 'org.jetbrains.kotlin:kotlin-annotations-jvm:1.9.20'
}
EOF
echo 'android.useAndroidX=true' > aar/gradle.properties
ANDROID_HOME="$sdk" "$repo/gradlew" -p aar assembleRelease -q
mkdir -p "$repo/app/libs"
cp aar/build/outputs/aar/decoder-ffmpeg-mp2-release.aar "$repo/app/libs/media3-decoder-ffmpeg-mp2.aar"
echo "Made app/libs/media3-decoder-ffmpeg-mp2.aar"
