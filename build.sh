#!/bin/sh
# Builds lambdac.jar (needs a JDK 17 or newer).
set -e
cd "$(dirname "$0")"
rm -rf build
mkdir -p build/classes/examples
javac --release 17 -Xlint:all,-serial -d build/classes $(find src -name '*.java')
cp examples/*.lmb build/classes/examples/
printf 'Main-Class: lambdac.Main\n' > build/manifest.txt
jar cfm lambdac.jar build/manifest.txt -C build/classes .
echo "built lambdac.jar"
