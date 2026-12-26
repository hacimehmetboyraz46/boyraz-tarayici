#!/bin/bash
# Güncel uBlock listelerini indirir ve TV'nin kural dosyasını üretir: kurallar.sh <çıktı klasörü>
set -euo pipefail
G=$(mktemp -d)
trap 'rm -rf "$G"' EXIT
for i in 1 2 3; do
  rm -rf "$G/ubol"
  git clone -q --depth 1 --filter=blob:none --sparse https://github.com/uBlockOrigin/uBOL-home "$G/ubol" &&
    git -C "$G/ubol" sparse-checkout set chromium && break
  [ "$i" = 3 ] && exit 1
  sleep $((i * 20))
done
curl -fsSL --retry 5 --retry-all-errors -o "$G/psl.dat" https://raw.githubusercontent.com/uBlockOrigin/uAssets/master/thirdparties/publicsuffix.org/list/effective_tld_names.dat
PSL="$G/psl.dat" node "$(dirname "$0")/kurallar.mjs" "$G/ubol/chromium" "$1"
