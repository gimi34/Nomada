#!/bin/bash
# Compila Nómada nativo (Kotlin) dentro de WSL. Lo llama build.ps1; no hace falta usarlo a mano.
# Variables: REPO (carpeta del proyecto vista desde WSL) y WIN_SDK (SDK de Android de Windows).
set -euo pipefail

WORK=/opt/nomada-android/kotlin  # copia de trabajo: Gradle va mucho más rápido fuera de /mnt/c
SDK=/opt/nomada-android/sdk
OUT="$REPO/dist_android"

mkdir -p "$WORK" "$OUT"
rsync -a --delete --exclude build --exclude .gradle --exclude local.properties "$REPO/android_kotlin/" "$WORK/"

# Compose y Media3 piden la plataforma 36: se copia la del SDK de Windows si aquí no está
if [ ! -d "$SDK/platforms/android-36" ]; then
    cp -r "$WIN_SDK/platforms/android-36" "$SDK/platforms/"
fi
echo "sdk.dir=$SDK" > "$WORK/local.properties"

GRADLE=$(ls -d "$HOME"/.gradle/wrapper/dists/gradle-8.14.3-all/*/gradle-8.14.3/bin/gradle | head -1)
cd "$WORK"
"$GRADLE" --console=plain assembleRelease

VERSION=$(sed -n 's/.*versionName = "\(.*\)".*/\1/p' app/build.gradle.kts)
cp app/build/outputs/apk/release/app-release.apk "$OUT/Nomada-nativo-$VERSION.apk"
echo "APK: dist_android/Nomada-nativo-$VERSION.apk"
