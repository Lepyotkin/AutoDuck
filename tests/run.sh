#!/bin/sh
# Проверка ядра на имитации игры: обычные javac и java, Android не нужен.
set -e
cd "$(dirname "$0")/.."
OUT="${TMPDIR:-/tmp}/duckauto-core-test"
rm -rf "$OUT"
mkdir -p "$OUT"
javac -encoding UTF-8 -d "$OUT" app/src/main/java/ru/duckauto/core/*.java app/src/test/java/ru/duckauto/core/*.java
java -Dfile.encoding=UTF-8 -cp "$OUT" ru.duckauto.core.CoreTests
