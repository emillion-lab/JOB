#!/usr/bin/env bash
# One signing key for every build, so Android accepts a new version over the old one and keeps the data.
# signing.enc is the keystore encrypted with a repository secret (SIGNING_PASS); only CI can open it.
# The key itself never leaves the runner. If signing.enc exists but cannot be opened, the build stops:
# making a new key silently would force everyone to uninstall the app.
set -euo pipefail
cd "$(dirname "$0")"
OUT="$1"; ENC=signing.enc
[ "${#SIGNING_PASS}" -ge 16 ] || { echo "::error::The secret that opens the signing key is missing or too short."; exit 1; }
crypt() { openssl enc -aes-256-cbc -pbkdf2 -iter 600000 -md sha256 -pass env:SIGNING_PASS "$@"; }
umask 077
if [ -f "$ENC" ]; then
  crypt -d -in "$ENC" -out "$OUT" || { rm -f "$OUT"; echo "::error::signing.enc does not open: was the secret changed? See README."; exit 1; }
else
  [ "${ALLOW_NEW_KEY:-no}" = yes ] || { echo "::error::No signing key and not allowed to make one here."; exit 1; }
  keytool -genkeypair -keystore "$OUT" -storetype PKCS12 -storepass android -alias job -keyalg RSA -keysize 3072 -validity 20000 -dname "CN=JOB Browser, O=emillion-lab" 2>/dev/null
  crypt -salt -in "$OUT" -out "$ENC"
  echo "new signing key made"
fi
keytool -list -keystore "$OUT" -storepass android -alias job 2>/dev/null | grep -i 'SHA-256'
