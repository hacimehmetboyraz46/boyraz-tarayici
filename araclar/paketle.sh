#!/bin/bash
# Kural dosyasını sıkıştırır ve uygulamanın anahtarıyla imzalar (Paket.kt açar):
# paketle.sh <engel.bin> <çıktı> — şifre IMZA_SIFRESI ortam değişkeninden okunur.
set -euo pipefail
P12=${P12:-$(dirname "$0")/../app/imza.p12}
G=$(mktemp -d)
trap 'rm -rf "$G"' EXIT
gzip -9n < "$1" > "$G/gz"
{ printf 'boyraz-engel-1\n'; cat "$G/gz"; } > "$G/veri"
openssl dgst -sha256 -sign "$P12" -keyform P12 -passin env:IMZA_SIFRESI -out "$G/imza" "$G/veri"
# Yayınlamadan önce sertifikadaki açık anahtarla sına: uygulama da böyle doğruluyor.
openssl pkcs12 -in "$P12" -passin env:IMZA_SIFRESI -nokeys -clcerts 2>/dev/null | openssl x509 -pubkey -noout > "$G/acik.pem"
openssl dgst -sha256 -verify "$G/acik.pem" -signature "$G/imza" "$G/veri"
node -e 'const fs=require("fs"),[i,g,o]=process.argv.slice(1),s=fs.readFileSync(i),n=Buffer.alloc(4);n.writeInt32LE(s.length);fs.writeFileSync(o,Buffer.concat([n,s,fs.readFileSync(g)]))' "$G/imza" "$G/gz" "$2"
ls -l "$2"
