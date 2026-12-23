#!/bin/sh
# run.sh: compile and run lambda programs with lambdac.
#
#   ./run.sh FILE.lmb [c|nasm|all]   compile FILE and run it (default target: c)
#   ./run.sh -e 'EXPR' [c|nasm|all]  compile and run an expression
#   ./run.sh -s FILE.lmb [c|nasm]    show the generated code instead of running it
#   ./run.sh examples                run every example with both targets and compare
#   ./run.sh gui                     open the GUI
#
# The jar is rebuilt automatically when a file in src/ is newer than lambdac.jar.

set -e
DIR="$(cd "$(dirname "$0")" && pwd)"
JAR="$DIR/lambdac.jar"

die() { echo "run.sh: $*" >&2; exit 1; }

usage() {
    sed -n '2,10s/^# \{0,1\}//p' "$0"
    exit "${1:-0}"
}

need() { command -v "$1" >/dev/null 2>&1 || die "'$1' not found; install it first ($2)"; }

check_target() {
    case "$1" in
        c)    need gcc "sudo apt install gcc" ;;
        nasm) need gcc "sudo apt install gcc"; need nasm "sudo apt install nasm" ;;
        all)  need gcc "sudo apt install gcc"; need nasm "sudo apt install nasm" ;;
        *)    die "unknown target '$1' (use c, nasm or all)" ;;
    esac
}

ensure_jar() {
    need java "sudo apt install openjdk-17-jdk"
    if [ ! -f "$JAR" ] || { [ -d "$DIR/src" ] && [ -n "$(find "$DIR/src" -name '*.java' -newer "$JAR" 2>/dev/null)" ]; }; then
        need javac "sudo apt install openjdk-17-jdk"
        echo "run.sh: building lambdac.jar..." >&2
        sh "$DIR/build.sh" >&2
    fi
}

lambdac() { java -jar "$JAR" "$@"; }

[ $# -gt 0 ] || usage 1

case "$1" in
    -h|--help)
        usage 0 ;;
    gui)
        ensure_jar
        lambdac --gui ;;
    examples|test)
        ensure_jar
        check_target all
        fail=0
        for f in "$DIR"/examples/*.lmb; do
            c=$(lambdac -T c -r "$f" 2>&1) || true
            a=$(lambdac -T nasm -r "$f" 2>&1) || true
            if [ "$c" = "$a" ]; then echo "ok    $(basename "$f")"
            else echo "FAIL  $(basename "$f")"; fail=1; fi
        done
        exit $fail ;;
    -e)
        [ $# -ge 2 ] || die "-e needs an expression, e.g. ./run.sh -e '(\\x. x * x) 7'"
        target="${3:-c}"
        check_target "$target"
        ensure_jar
        lambdac -T "$target" -e "$2" -r ;;
    -s)
        [ $# -ge 2 ] || die "-s needs a file"
        [ -f "$2" ] || die "file not found: $2"
        target="${3:-c}"
        case "$target" in c|nasm) ;; *) die "-s shows one target: c or nasm" ;; esac
        ensure_jar
        lambdac -T "$target" "$2" ;;
    -*)
        die "unknown option '$1' (see ./run.sh --help)" ;;
    *)
        [ -f "$1" ] || die "file not found: $1"
        target="${2:-c}"
        check_target "$target"
        ensure_jar
        lambdac -T "$target" -r "$1" ;;
esac
