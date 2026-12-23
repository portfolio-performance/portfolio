#!/bin/sh

set -eu

SCRIPT_DIR=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)

"$SCRIPT_DIR/../mvnw" -f "$SCRIPT_DIR/../portfolio-app/pom.xml" -pl :portfolio-build-tools-check -am verify -Dportfolio.build.command=write "$@"
