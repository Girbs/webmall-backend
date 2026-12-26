#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")"
umask 077
if [ -x /usr/libexec/java_home ]; then export JAVA_HOME=$(/usr/libexec/java_home -v 17); fi
dir=secrets/local-platform
mkdir -p "$dir"
portal="$(cd ../webmall-marchant/build && pwd)"
test -f "$portal/index.html" || exit 1
jar=target/webmall-0.0.1-SNAPSHOT.jar
test -f "$jar" || ./mvnw -DskipTests package
export WEBMALL_PLATFORM_OWNER_EMAIL=platform@demo.webmall.test
unset WEBMALL_PLATFORM_BOOTSTRAP_PASSWORD WEBMALL_PLATFORM_OWNER_ID
export SPRING_DATASOURCE_URL="jdbc:h2:file:./$dir/store;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH"
export SERVER_SSL_ENABLED=true SERVER_SSL_KEY_STORE="file:./$dir/local.p12"
if [ ! -f "$dir/local.p12" ]; then
  openssl rand -hex 24 > "$dir/key-password"
  keytool -genkeypair -alias local -keyalg RSA -storetype PKCS12 -keystore "$dir/local.p12" \
    -storepass:file "$dir/key-password" -validity 365 -dname CN=localhost -ext SAN=dns:localhost,ip:127.0.0.1
fi
export SERVER_SSL_KEY_STORE_PASSWORD="$(cat "$dir/key-password")"
args=(-jar "$jar" --spring.profiles.active=dev,local-platform --server.address=127.0.0.1 --spring.jpa.show-sql=false "--spring.web.resources.static-locations=file:$portal/")
if [ ! -s "$dir/owner-id" ]; then
  test -s "$dir/password" || openssl rand -hex 16 > "$dir/password"
  : > "$dir/setup.log"
  WEBMALL_PLATFORM_BOOTSTRAP_PASSWORD="$(cat "$dir/password")" java "${args[@]}" --server.port=0 --webmall.seed.enabled=false > "$dir/setup.log" 2>&1 &
  pid=$!
  trap 'kill "$pid" 2>/dev/null || true' EXIT
  for i in {1..60}; do
    grep -qE 'Created platform user ID|Owner setup' "$dir/setup.log" && break
    kill -0 "$pid" || break
    sleep 1
  done
  sed -nE 's/.*Created platform user ID ([0-9]+)\..*/\1/p' "$dir/setup.log" > "$dir/owner-id"
  kill "$pid" 2>/dev/null || true
  wait "$pid" || true
  trap - EXIT
  test -s "$dir/owner-id" || { echo "Check $dir/setup.log"; exit 1; }
fi
export WEBMALL_PLATFORM_OWNER_ID="$(cat "$dir/owner-id")"
echo "https://localhost:18904/platform  $WEBMALL_PLATFORM_OWNER_EMAIL  Password in $dir/password"
exec java "${args[@]}" --server.port=18904
