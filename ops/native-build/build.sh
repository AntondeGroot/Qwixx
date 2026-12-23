#!/bin/bash
set -e

# Builds Qwixx as a native image for the Pi: server/target/qwixx-native, a Linux ARM64 program that
# runs without Java. Built in a Linux container on this computer, never on the Pi: native-image
# needs several GB of RAM (more than 4GB). Needs Docker, and the Angular app built first (client/dist), as the
# WAR does.
# The tests don't run here: deploy.sh has run them by then.
#
# Usage: ./build.sh [maven arguments]
#   e.g. -Dspring-boot.aot.jvmArguments=-Dspring.profiles.active=e2e builds in the /test/ hooks
#   the E2E tests seed games with: for testing only, never to deploy.

ROOT=$(cd "$(dirname "$0")/../.." && pwd)
BUILDER=qwixx-native-build

if ! docker info > /dev/null 2>&1; then
  echo "❌ Docker isn't running. Start Docker Desktop and try again."
  exit 1
fi

docker build --quiet --platform linux/arm64 -t "$BUILDER" "$ROOT/ops/native-build" > /dev/null
# The laptop's Maven repository is shared, so the container doesn't download everything again.
docker run --rm --platform linux/arm64 \
  -v "$ROOT:/work" -v "$HOME/.m2:/root/.m2" -w /work "$BUILDER" \
  mvn -B -ntp -f server/pom.xml -Pclient-dist,native -DskipTests "$@" package