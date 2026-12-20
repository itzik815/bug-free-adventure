#!/usr/bin/env bash
# Builds an installable APK (arm64 phones) at dist/relive-<version>.apk.
# Requires: Node 20+, JDK 17+, Android SDK (ANDROID_HOME) with platform 35.
set -euo pipefail
cd "$(dirname "$0")/.."
: "${ANDROID_HOME:?Set ANDROID_HOME to your Android SDK path}"
npm ci
npx jest
CI=1 npx expo prebuild -p android --no-install
echo "sdk.dir=$ANDROID_HOME" > android/local.properties
(cd android && ./gradlew assembleRelease -PreactNativeArchitectures=arm64-v8a)
VERSION=$(node -p "require('./app.json').expo.version")
mkdir -p dist
cp android/app/build/outputs/apk/release/app-release.apk "dist/relive-$VERSION.apk"
echo "APK: dist/relive-$VERSION.apk"
