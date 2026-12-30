#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
if [ -x "$HOME/workspace/android-toolchain/jdk/bin/java" ]; then
  export JAVA_HOME="$HOME/workspace/android-toolchain/jdk"
  export PATH="$JAVA_HOME/bin:$PATH"
fi
mkdir -p build/test-classes
javac -encoding UTF-8 -d build/test-classes src/com/defha/ensakhha/TextTools.java src/com/defha/ensakhha/LensLogic.java src/com/defha/ensakhha/PackLogic.java src/com/defha/ensakhha/TranslateLogic.java tests/TestMain.java
java -cp build/test-classes TestMain
