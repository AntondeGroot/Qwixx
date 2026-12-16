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
(cd client && npm run lint)

echo "🔨 Running client unit tests..."
(cd client && npx ng test --watch=false)

echo "🔨 Running client e2e (Playwright)..."
(cd client && npx playwright install chromium >/dev/null && npm run e2e)

echo "🔨 Building frontend and running all tests..."
mvn clean verify -P frontend --file server/pom.xml

# Tomcat itself is provisioned by the GameRoom project (setup-tomcat.sh); this script only drops
# the WAR in. qwixx.war is served at /qwixx, the prefix the client is built for.
# Use whichever tomcat<N> is running, so a Tomcat upgrade there needs no change here.
TOMCAT=$($SSH "systemctl list-units 'tomcat*.service' --state=active --no-legend --plain \
  | awk '{print \$1}' | sed 's/\.service\$//' | grep -E '^tomcat[0-9]+\$' | sort -V | tail -1")
TOMCAT_PORT="${TOMCAT_PORT:-8090}"
WEBAPPS=/var/lib/$TOMCAT/webapps
TOMCAT_URL=http://127.0.0.1:$TOMCAT_PORT
LOG_FILE=/var/log/$TOMCAT/qwixx.log

if [ -z "$TOMCAT" ] || ! $SSH "test -d $WEBAPPS"; then
  echo "❌ No running Tomcat on $TARGET. Run ./setup-tomcat.sh in the GameRoom project first."
  exit 1
fi
echo "🐱 Deploying into $TOMCAT ($WEBAPPS)"

echo "⚙️  Ensuring application override config exists..."
# Tomcat's unit only lets the JVM write under /var/log/tomcat<N>, so the log lives there.
$SSH "
sudo mkdir -p /opt/qwixx
if [ ! -f /opt/qwixx/application-override.yaml ]; then
  sudo tee /opt/qwixx/application-override.yaml > /dev/null << 'EOF'
# Activates the rotation caps packaged in application.properties (10MB/file, 100MB total).
logging:
  file:
    name: $LOG_FILE
EOF
fi
# Migrate an override written for the old standalone service or an older Tomcat: neither log dir
# is writable from the current Tomcat.
sudo sed -i -E -e 's#(/opt/qwixx/logs|/var/log/tomcat[0-9]+)/qwixx\.log#$LOG_FILE#' \
  -e '/nginx strips \/qwixx\/ prefix/d' \
  /opt/qwixx/application-override.yaml"

echo "📦 Uploading..."
$SCP server/target/qwixx.war $TARGET:/home/ubuntu/qwixx.war

echo "🚀 Deploying to Tomcat..."
# Copy under a name Tomcat ignores, then rename: a same-filesystem mv is atomic, so Tomcat never
# picks up a half-written WAR. Its autodeployer notices the new file and redeploys the app.
$SSH "sudo install -o tomcat -g tomcat -m 644 /home/ubuntu/qwixx.war $WEBAPPS/.qwixx.war.tmp \
  && sudo mv $WEBAPPS/.qwixx.war.tmp $WEBAPPS/qwixx.war && rm /home/ubuntu/qwixx.war"

# The exploded dir is recreated on redeploy, so 'newer than the WAR' rules out the old version
# still answering; then wait until Spring has started and serves the app.
$SSH "for i in \$(seq 1 90); do
  if [ $WEBAPPS/qwixx -nt $WEBAPPS/qwixx.war ] && curl -sf -o /dev/null $TOMCAT_URL/qwixx/; then exit 0; fi
  sleep 2
done
echo '❌ Qwixx did not come up in Tomcat. See $LOG_FILE and journalctl -u $TOMCAT.'
exit 1"

echo "🔀 Installing nginx route..."
# The route is a file of its own in app-routes/, included from GameRoom's site, so GameRoom needs no
# change for a game and its setup-pi.sh can't wipe it. A config nginx rejects puts the previous route
# back. nginx also rejects the route while GameRoom's site still has a /qwixx/ block of its own: deploy
# GameRoom's nginx.conf (setup-pi.sh) first.
ROUTES_DIR=/etc/nginx/app-routes
ROUTE_CONF=$ROUTES_DIR/qwixx.conf
NGINX_SITE=/etc/nginx/sites-enabled/gameroom
$SCP ops/nginx-route.conf "$TARGET:/home/ubuntu/qwixx-route.conf"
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
sed "s|@TOMCAT_UNIT@|$TOMCAT.service|" ops/gameroom-entry.yaml | $SSH "sudo mkdir -p $GAMES_DIR \
  && sudo tee $GAMES_DIR/.qwixx.yaml.tmp > /dev/null && sudo mv $GAMES_DIR/.qwixx.yaml.tmp $GAMES_DIR/qwixx.yaml"

echo "🧹 Retiring the standalone service..."
# One-time migration. Only once nginx forwards /qwixx/ to Tomcat (the route above); stopping
# it earlier would take the game offline.
$SSH "
if [ -f /etc/systemd/system/qwixx.service ]; then
  if grep -rqs '127.0.0.1:8090/qwixx/' /etc/nginx/sites-enabled/gameroom /etc/nginx/app-routes/; then
    sudo systemctl disable --now qwixx
    sudo rm /etc/systemd/system/qwixx.service /opt/qwixx/qwixx.jar
    sudo rm -rf /opt/qwixx/logs
    sudo systemctl daemon-reload
  else
    echo '⚠️  nginx still forwards /qwixx/ to the standalone service; leaving it running.'
    echo '   Run this script again once the route above is installed to retire it.'
  fi
fi"

echo "✅ Done."
