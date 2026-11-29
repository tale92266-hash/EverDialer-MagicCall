package com.coolappstore.everdialer.by.svhp

val APP_NAME = "SmartDialer Pro"
// Sourced from app/build.gradle's defaultConfig.versionName — never hardcode it here,
// BuildConfig.VERSION_NAME is regenerated from Gradle on every build.
val APP_VERSION = BuildConfig.VERSION_NAME
val BUILD_NUMBER = "20261103"
// v14.2.2: local-only privacy audit — every server-going URL constant was
// removed (Patreon/Discord/GitHub/Telegram/Everlasting Tweak/donate/sponsors/
// ratings/more-apps/Play Store/update-check API). No in-app surface opens a
// website any more, except the GPL attribution rows in About, which link to
// the upstream projects' public repositories.
