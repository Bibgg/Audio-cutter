#!/usr/bin/env sh
# Lightweight repository wrapper: CI installs Gradle via gradle/actions/setup-gradle.
# For local builds install Gradle 8.9+ or open the project in Android Studio.
exec gradle "$@"
