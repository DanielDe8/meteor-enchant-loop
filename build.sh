#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")"
prism="${PRISM_HOME:-$HOME/Library/Application Support/PrismLauncher}"
jdk="${JAVA_HOME:-$prism/java/temurin-25.0.5.1.jdk/Contents/Home}"
mc="${MC_JAR:-$prism/libraries/com/mojang/minecraft/26.2/minecraft-26.2-client.jar}"
meteor="${METEOR_JAR:-$prism/instances/Enchant Loop 26.2/minecraft/mods/meteor-client-26.2-35.jar}"
build="${BUILD_DIR:-$PWD/build}"
version=${RELEASE_VERSION:-$(jq -er '.version' resources/fabric.mod.json)}
if [[ ! "$version" =~ ^[0-9][0-9A-Za-z.+-]*$ ]]; then
    echo "Invalid build version" >&2
    exit 1
fi
mkdir -p "$build"
classes=$(mktemp -d "$build/classes.XXXXXX")
orbit=$(unzip -Z1 "$meteor" | grep '^META-INF/jars/orbit-.*jar$')
unzip -p "$meteor" "$orbit" > "$build/orbit.jar"
libs=$(find "${LIB_DIR:-$prism/libraries}" -name '*.jar' ! -path '*/com/mojang/minecraft/*' | paste -sd : -)
cp="$mc:$meteor:$build/orbit.jar:$libs"
"$jdk/bin/javac" --release 25 -proc:none -cp "$cp" -d "$classes" src/dev/enchantloop/*.java
tests=$(mktemp -d "$build/tests.XXXXXX")
"$jdk/bin/javac" --release 25 -cp "$classes" -d "$tests" test/PlannerTest.java
"$jdk/bin/java" -ea -cp "$classes:$tests" dev.enchantloop.PlannerTest
cp -R resources/. "$classes/"
jq --arg v "$version" '.version = $v' resources/fabric.mod.json > "$classes/fabric.mod.json"
"$jdk/bin/jar" --create --file "$build/enchant-loop-$version.jar" -C "$classes" .
