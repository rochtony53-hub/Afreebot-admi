#!/usr/bin/env bash
# Tests JVM du format de jeton (aucune dependance Android). Necessite un JDK 17+ (javac).
set -euo pipefail
cd "$(dirname "$0")/.."
OUT=$(mktemp -d)
JAVAC="javac"
command -v javac >/dev/null || JAVAC="java -m jdk.compiler/com.sun.tools.javac.Main"
$JAVAC -encoding UTF-8 -d "$OUT" app/src/main/java/mg/afreebot/admin/LicenseCodec.java tests/mg/afreebot/admin/LicenseCodecTest.java
java -cp "$OUT" mg.afreebot.admin.LicenseCodecTest
$JAVAC -encoding UTF-8 -d "$OUT" app/src/main/java/mg/afreebot/admin/LicenseCodec.java app/src/main/java/mg/afreebot/admin/TokenPlan.java tests/mg/afreebot/admin/TokenPlanTest.java
java -cp "$OUT" mg.afreebot.admin.TokenPlanTest
$JAVAC -encoding UTF-8 -d "$OUT" app/src/main/java/mg/afreebot/admin/LicenseCodec.java app/src/main/java/mg/afreebot/admin/UpdateLogic.java app/src/main/java/mg/afreebot/admin/UpdatePublisher.java tests/mg/afreebot/admin/UpdateLogicTest.java tests/mg/afreebot/admin/UpdatePublisherTest.java
java -cp "$OUT" mg.afreebot.admin.UpdateLogicTest
java -cp "$OUT" mg.afreebot.admin.UpdatePublisherTest
