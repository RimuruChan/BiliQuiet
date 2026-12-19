#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
mkdir -p build/local-tests
javac --release 17 -encoding UTF-8 -d build/local-tests app/src/main/java/dev/biliquiet/module/{Rules,Once,Routes,Targets,DexIndex,UpdateRelease}.java tests/LocalTest.java
java -cp build/local-tests dev.biliquiet.module.LocalTest
