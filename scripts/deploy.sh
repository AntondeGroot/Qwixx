#!/bin/bash
set -e
# Resolve the repo root from this script's location (it lives in scripts/) so the relative paths
# below work no matter where the script is invoked from.
REPO_ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$REPO_ROOT"

if [ -n "$1" ]; then
  TARGET="$1"
elif ssh -o ConnectTimeout=3 -o BatchMode=yes -o StrictHostKeyChecking=accept-new -o ConnectionAttempts=1 my-pi true 2>/dev/null; then
  TARGET=my-pi
else
  echo "⚠️  my-pi unreachable, falling back to my-pi-ext (Cloudflare Tunnel)..."
  TARGET=my-pi-ext
fi
SSH="ssh -i ~/.ssh/pi_deploy_key $TARGET"
SCP="scp -i ~/.ssh/pi_deploy_key"

# How the Pi runs its games, chosen with GWT_GameRoom/choose-runtime.sh: jvm puts the WAR in the
# shared Tomcat, native runs Qwixx as a native image of its own (ops/runtime/). Checked now, so a
# missing Docker for the native build stops the deploy before the long build and test run.
source ops/runtime/tomcat.sh
source ops/runtime/native.sh
find_tomcat
RUNTIME=$($SSH "cat /opt/gameroom/runtime 2>/dev/null || echo jvm")
case "$RUNTIME" in
  jvm)
    echo "☕ The Pi runs its games on Java: Qwixx goes into Tomcat."
    PORT=$TOMCAT_PORT UNIT=$TOMCAT_UNIT ;;
  native)
    echo "🪶 The Pi runs its games as native images: Qwixx is built as one."
    if ! docker info > /dev/null 2>&1; then
      echo "❌ The native image is built in Docker, which isn't running. Start Docker Desktop and deploy again."
      exit 1
    fi
    PORT=$NATIVE_PORT UNIT=$NATIVE_UNIT ;;
  *)
    echo "❌ /opt/gameroom/runtime on $TARGET says '$RUNTIME', not jvm or native. Run GWT_GameRoom/choose-runtime.sh."
    exit 1 ;;
esac

# Kill leftover test processes from a previous (possibly crashed) run: Selenium's
# chromedriver + its "Chrome for Testing" browser, and any stale ng serve on the
# Playwright port. Scoped to test-only names so a normal Chrome is never touched.
echo "🧹 Killing leftover test drivers/servers..."
pkill -f chromedriver 2>/dev/null || true
pkill -f "Chrome for Testing" 2>/dev/null || true
port_pids=$(lsof -ti:5300 2>/dev/null || true); [ -n "$port_pids" ] && kill -9 $port_pids 2>/dev/null || true
# Reap the unique per-instance profile dirs these tests create (chrome-user-data-<nanoTime>).
rm -rf /tmp/chrome-user-data-* 2>/dev/null || true

# The client's lint/test/e2e steps below read src/generated, which is gitignored and therefore only
# as fresh as the last local generate. The Maven build regenerates it too, but not until after those
# steps have already run — so a spec change would fail them against a stale tree. Lint the spec
# first: a structurally broken spec makes codegen emit wrong types rather than fail outright.
echo "🔨 Linting OpenAPI spec and regenerating the client API..."
(cd client && npm run lint:openapi && npm run generate)

echo "🔨 Linting client..."
(cd client && npm run lint && npm run lint:styles)

echo "🔨 Running client unit tests..."
(cd client && npx ng test --watch=false)

echo "🔨 Running client e2e (Playwright)..."
(cd client && npx playwright install chromium >/dev/null && npm run e2e)

echo "🔨 Building frontend and running all tests..."
mvn clean verify -P frontend,client-dist --file server/pom.xml

if [ "$RUNTIME" = native ]; then
  # The same code the tests just passed with on Java, compiled for the Pi, with the Angular app
  # built above. A few minutes.
  echo "🧱 Building the native image (in Docker)..."
  ./ops/native-build/build.sh
fi

if [ "$RUNTIME" = jvm ] && ! tomcat_is_running; then
  echo "❌ No running Tomcat on $TARGET. Run ./setup-tomcat.sh in the GameRoom project first."
  exit 1
fi

# Written every deploy. In Tomcat, Qwixx logs to a file of its own (see ops/runtime/tomcat.sh); as a
# native image it logs to its own journal, so no file.
echo "⚙️  Writing application override config..."
LOGGING="{}"
if [ "$RUNTIME" = jvm ]; then
  LOGGING="# Activates the rotation caps packaged in application.properties (10MB/file, 100MB total).
logging:
  file:
    name: $TOMCAT_LOG_FILE"
fi
$SSH "sudo mkdir -p /opt/qwixx && sudo tee /opt/qwixx/application-override.yaml > /dev/null << 'EOF'
$LOGGING
EOF"

if [ "$RUNTIME" = native ]; then
  install_native
else
  install_in_tomcat
fi

echo "🔀 Installing nginx route..."
# The route is a file of its own in app-routes/, included from GameRoom's site, so GameRoom needs no
# change for a game and its setup-pi.sh can't wipe it. A config nginx rejects puts the previous route
# back. nginx also rejects the route while GameRoom's site still has a /qwixx/ block of its own: deploy
# GameRoom's nginx.conf (setup-pi.sh) first.
ROUTES_DIR=/etc/nginx/app-routes
ROUTE_CONF=$ROUTES_DIR/qwixx.conf
NGINX_SITE=/etc/nginx/sites-enabled/gameroom
sed "s|@UPSTREAM@|http://127.0.0.1:$PORT|" ops/nginx-route.conf | $SSH "cat > /home/ubuntu/qwixx-route.conf"
$SSH "
set -e
if ! grep -q 'include $ROUTES_DIR/\*.conf;' $NGINX_SITE; then
  echo '❌ $NGINX_SITE does not include $ROUTES_DIR/*.conf. Run GWT_GameRoom/setup-pi.sh first.'
  exit 1
fi
sudo mkdir -p $ROUTES_DIR
[ -f $ROUTE_CONF ] && sudo cp $ROUTE_CONF $ROUTE_CONF.prev
sudo mv /home/ubuntu/qwixx-route.conf $ROUTE_CONF
if ! sudo nginx -t; then
  echo '❌ nginx rejected the Qwixx route — restoring the previous one. If GameRoom'\''s site still has a block of its own for this game, run GWT_GameRoom/setup-pi.sh first.'
  if [ -f $ROUTE_CONF.prev ]; then sudo mv $ROUTE_CONF.prev $ROUTE_CONF; else sudo rm -f $ROUTE_CONF; fi
  exit 1
fi
sudo rm -f $ROUTE_CONF.prev
sudo systemctl reload nginx"

echo "🎲 Listing the game in the game room..."
# The game room lists the games in /opt/gameroom/games.d, one file each, and reads the folder again
# on its next request: no deploy or restart of the game room. Only now that the game answers through
# its route, so the room never offers a game that isn't there. Written under a name the game room
# ignores and then renamed, so it never reads half a file.
GAMES_DIR=/opt/gameroom/games.d
sed -e "s|@PORT@|$PORT|" -e "s|@UNIT@|$UNIT|" ops/gameroom-entry.yaml | $SSH "sudo mkdir -p $GAMES_DIR \
  && sudo tee $GAMES_DIR/.qwixx.yaml.tmp > /dev/null && sudo mv $GAMES_DIR/.qwixx.yaml.tmp $GAMES_DIR/qwixx.yaml"

# Only now that the route and the game room point at the new one: switching never leaves the game
# unreachable. Does nothing when the game already ran this way.
if [ "$RUNTIME" = native ]; then
  echo "🧹 Undeploying Qwixx from Tomcat, if it is there..."
  remove_from_tomcat
else
  echo "🧹 Removing Qwixx's native image, if there is one..."
  remove_native
fi

echo "🧹 Retiring the standalone service..."
# One-time migration from before the shared Tomcat, when qwixx.service ran /opt/qwixx/qwixx.jar.
# The native image's unit has that name too, so only the jar tells the old service apart. Only once
# nginx forwards /qwixx/ to Tomcat (the route above); stopping it earlier would take the game offline.
$SSH "
if [ -f /opt/qwixx/qwixx.jar ]; then
  if grep -rqs '127.0.0.1:$TOMCAT_PORT/qwixx/' /etc/nginx/app-routes/; then
    sudo systemctl disable --now qwixx
    sudo rm -f /etc/systemd/system/qwixx.service /opt/qwixx/qwixx.jar
    sudo rm -rf /opt/qwixx/logs
    sudo systemctl daemon-reload
  else
    echo '⚠️  nginx still forwards /qwixx/ to the standalone service; leaving it running.'
    echo '   Run this script again once the route above is installed to retire it.'
  fi
fi"

echo "✅ Done."
