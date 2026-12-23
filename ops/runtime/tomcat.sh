# shellcheck shell=bash disable=SC2034 # its settings are read by scripts/deploy.sh, which sources it
# Qwixx as qwixx.war in the shared Tomcat: how the Pi runs it when /opt/gameroom/runtime says jvm.
# Tomcat itself is provisioned by the GameRoom project (setup-tomcat.sh); this only drops the WAR in.
# Sourced by scripts/deploy.sh, which sets SSH, SCP and TARGET.

TOMCAT_PORT="${TOMCAT_PORT:-8090}"

# Whichever tomcat<N> is running, so a Tomcat upgrade there needs no change here. TOMCAT is empty
# when none is, as on a Pi that runs its games as native images.
find_tomcat() {
  TOMCAT=$($SSH "systemctl list-units 'tomcat*.service' --state=active --no-legend --plain \
    | awk '{print \$1}' | sed 's/\.service\$//' | grep -E '^tomcat[0-9]+\$' | sort -V | tail -1")
  TOMCAT_UNIT=$TOMCAT.service
  WEBAPPS=/var/lib/$TOMCAT/webapps
  # Tomcat's unit only lets the JVM write under /var/log/$TOMCAT.
  TOMCAT_LOG_FILE=/var/log/$TOMCAT/qwixx.log
}

tomcat_is_running() {
  [ -n "$TOMCAT" ] && $SSH "test -d $WEBAPPS"
}

install_in_tomcat() {
  echo "🐱 Deploying into $TOMCAT ($WEBAPPS)"
  echo "📦 Uploading the WAR..."
  $SCP server/target/qwixx.war "$TARGET:/home/ubuntu/qwixx.war"

  echo "🚀 Deploying to Tomcat..."
  # Copy under a name Tomcat ignores, then rename: a same-filesystem mv is atomic, so Tomcat never
  # picks up a half-written WAR. Its autodeployer notices the new file and redeploys the app.
  $SSH "sudo install -o tomcat -g tomcat -m 644 /home/ubuntu/qwixx.war $WEBAPPS/.qwixx.war.tmp \
    && sudo mv $WEBAPPS/.qwixx.war.tmp $WEBAPPS/qwixx.war && rm /home/ubuntu/qwixx.war"

  # The exploded dir is recreated on redeploy, so 'newer than the WAR' rules out the old version
  # still answering; then wait until Spring has started and serves the app.
  $SSH "for i in \$(seq 1 90); do
    if [ $WEBAPPS/qwixx -nt $WEBAPPS/qwixx.war ] && curl -sf -o /dev/null http://127.0.0.1:$TOMCAT_PORT/qwixx/; then exit 0; fi
    sleep 2
  done
  echo '❌ Qwixx did not come up in Tomcat. See $TOMCAT_LOG_FILE and journalctl -u $TOMCAT.'
  exit 1"
}

# Undeploys the game from Tomcat, when it now runs as a native image. Tomcat removes the exploded
# folder itself once the WAR is gone; with no Tomcat on the Pi there is nothing to remove.
remove_from_tomcat() {
  [ -n "$TOMCAT" ] || return 0
  $SSH "sudo rm -f $WEBAPPS/qwixx.war"
}
