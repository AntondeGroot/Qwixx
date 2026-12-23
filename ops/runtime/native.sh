# shellcheck shell=bash disable=SC2034 # its settings are read by scripts/deploy.sh, which sources it
# Qwixx as a native image: a program of its own on the Pi, run by systemd as qwixx.service, without
# Java or Tomcat. How the Pi runs it when /opt/gameroom/runtime says native, which fits the games on
# a Pi with 1 GB of RAM. The image is built on this computer (ops/native-build/build.sh).
# Sourced by scripts/deploy.sh, which sets SSH, SCP and TARGET.

# The port the app uses on its own (application.properties); Tock's image has 4200.
NATIVE_PORT=4300
NATIVE_UNIT=qwixx.service
NATIVE_UNIT_FILE=/etc/systemd/system/$NATIVE_UNIT
NATIVE_PROGRAM=/opt/qwixx/qwixx-native
# Tock's cap, where it measured about 100 MB of the program's own memory after 500 games. Not yet
# measured for Qwixx.
NATIVE_HEAP=128m

install_native() {
  echo "📦 Uploading the native image..."
  $SCP server/target/qwixx-native "$TARGET:/home/ubuntu/qwixx-native"

  echo "🚀 Starting Qwixx as $NATIVE_UNIT..."
  sed -e "s|@HEAP@|$NATIVE_HEAP|" -e "s|@PORT@|$NATIVE_PORT|" ops/runtime/qwixx.service \
    | $SSH "sudo tee $NATIVE_UNIT_FILE > /dev/null"
  # Installed under another name and then renamed: the running program keeps its old file until it
  # stops, so the restart swaps one for the other.
  $SSH "
set -e
sudo mkdir -p /opt/qwixx
sudo install -m 755 /home/ubuntu/qwixx-native $NATIVE_PROGRAM.new
sudo mv $NATIVE_PROGRAM.new $NATIVE_PROGRAM
rm /home/ubuntu/qwixx-native
sudo systemctl daemon-reload
sudo systemctl enable --quiet $NATIVE_UNIT
sudo systemctl restart $NATIVE_UNIT"

  # Waits for the game options to come back with their fields: a native image that misses
  # reflection hints for a type still answers, but with empty objects ({}).
  $SSH "for i in \$(seq 1 30); do
    curl -sf http://127.0.0.1:$NATIVE_PORT/qwixx/game-options | grep -q '\"key\"' && exit 0
    sleep 1
  done
  echo '❌ Qwixx did not come up as $NATIVE_UNIT, or its game options came back empty. See journalctl -u $NATIVE_UNIT.'
  exit 1"
}

# Stops and removes the native image, when the game now runs in Tomcat again.
remove_native() {
  $SSH "
set -e
if [ -f $NATIVE_UNIT_FILE ]; then
  sudo systemctl disable --now --quiet $NATIVE_UNIT
  sudo rm $NATIVE_UNIT_FILE
  sudo systemctl daemon-reload
fi
sudo rm -f $NATIVE_PROGRAM"
}
