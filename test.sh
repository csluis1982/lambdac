#!/bin/sh
# Runs every example with both back ends and checks that the outputs are identical.
cd "$(dirname "$0")"
[ -f lambdac.jar ] || sh build.sh || exit 1
fail=0
for f in examples/*.lmb; do
    c=$(java -jar lambdac.jar -T c -r "$f" 2>&1)
    a=$(java -jar lambdac.jar -T nasm -r "$f" 2>&1)
    if [ "$c" = "$a" ]; then echo "ok    $f"; else echo "FAIL  $f"; fail=1; fi
done
exit $fail
