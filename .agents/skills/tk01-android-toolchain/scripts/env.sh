#!/usr/bin/env bash
# Environment setup for TREKKOVA TK-01 Android builds on this host.
export JAVA_HOME="${JAVA_HOME:-/home/rafi/.sdkman/candidates/java/current}"
export GRADLE_HOME="${GRADLE_HOME:-/home/rafi/.sdkman/candidates/gradle/current}"
export ANDROID_HOME="${ANDROID_HOME:-/home/rafi/Android/Sdk}"
export ANDROID_SDK_ROOT="$ANDROID_HOME"

# If running in a sandbox where ~/.gradle or ~/.android is read-only, redirect writable dirs.
if [ ! -w "${HOME}/.gradle" ] 2>/dev/null; then
  export GRADLE_USER_HOME="/tmp/trekkova-gradle-home"
  mkdir -p "$GRADLE_USER_HOME"
fi

if [ ! -w "${HOME}/.android" ] 2>/dev/null; then
  export ANDROID_USER_HOME="/tmp/trekkova-android-home"
  mkdir -p "$ANDROID_USER_HOME"
fi

export PATH="${JAVA_HOME}/bin:${GRADLE_HOME}/bin:${ANDROID_HOME}/platform-tools:${ANDROID_HOME}/cmdline-tools/latest/bin:${PATH}"
