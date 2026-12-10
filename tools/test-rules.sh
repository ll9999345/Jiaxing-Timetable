#!/bin/bash
set -eu
cd "$(dirname "$0")/.."
dir=androidApp/src/main/java/cn/local/jxda/assistant
tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT
mkdir "$tmp/unit" "$tmp/testcwd"
ln -s "$PWD/erke-tests" "$tmp/testcwd/tests"
"$JAVA_HOME/bin/javac" -d "$tmp/unit" "$dir"/{Rules,ReadGate,EnrollmentEngine,OcrGate,GrabPolicy,CasProtocol,CasCookies}.java erke-tests/*.java
cd "$tmp/testcwd"
for n in Rules EnrollmentEngine OcrGate GrabPolicy CasProtocol CasCookies;do "$JAVA_HOME/bin/java" -cp ../unit "cn.local.jxda.assistant.${n}Test";done
