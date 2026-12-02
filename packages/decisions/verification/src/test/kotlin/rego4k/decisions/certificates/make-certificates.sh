#!/bin/sh
# Makes the certificates of the tests with openssl: a root CA, an intermediate CA, and leaf certificates that sign
# decisions. Run it in this directory. The tests use fixed timestamps in 2026, so the certificates have fixed dates.
set -e

key() { openssl genpkey -algorithm EC -pkeyopt ec_paramgen_curve:P-256 -out "$1.key"; }

# cert <name> <issuer> <not before> <not after> <extensions>
cert() {
  key "$1"
  openssl req -new -key "$1.key" -subj "/CN=$1" -out "$1.csr"
  printf '%s\n' "$5" > "$1.ext"
  openssl x509 -req -in "$1.csr" -CA "$2.pem" -CAkey "$2.key" -set_serial "0x$(openssl rand -hex 8)" \
    -not_before "$3" -not_after "$4" -extfile "$1.ext" -out "$1.pem"
  rm "$1.csr" "$1.ext"
}

root() {
  key "$1"
  openssl req -new -x509 -key "$1.key" -subj "/CN=$1" -not_before 20260101000000Z -not_after 20460101000000Z \
    -addext "basicConstraints=critical,CA:TRUE" -addext "keyUsage=critical,keyCertSign,cRLSign" -out "$1.pem"
}

root root
root other-root
cert intermediate root 20260101000000Z 20410101000000Z \
  "$(printf 'basicConstraints=critical,CA:TRUE,pathlen:0\nkeyUsage=critical,keyCertSign,cRLSign')"
LEAF='basicConstraints=critical,CA:FALSE
subjectAltName=URI:https://decisions.example.com'
cert leaf intermediate 20260101000000Z 20360101000000Z \
  "$(printf '%s\nkeyUsage=critical,digitalSignature\nextendedKeyUsage=codeSigning' "$LEAF")"
cert expired-leaf intermediate 20250101000000Z 20251231000000Z \
  "$(printf '%s\nkeyUsage=critical,digitalSignature\nextendedKeyUsage=codeSigning' "$LEAF")"
cert tls-leaf intermediate 20260101000000Z 20360101000000Z \
  "$(printf '%s\nkeyUsage=critical,digitalSignature\nextendedKeyUsage=serverAuth' "$LEAF")"
cert key-agreement-leaf intermediate 20260101000000Z 20360101000000Z \
  "$(printf '%s\nkeyUsage=critical,keyAgreement\nextendedKeyUsage=codeSigning' "$LEAF")"
rm root.key other-root.key intermediate.key
