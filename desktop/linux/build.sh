#!/usr/bin/env bash
set -euo pipefail
root="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/../.." && pwd)"
cd "$root"
if [[ "$(uname -s)" != Linux || "$(uname -m)" != x86_64 ]]; then
  echo "This Linux preview currently targets x86-64." >&2; exit 1
fi
command -v java >/dev/null && command -v javac >/dev/null || { echo "Install a JDK 21 (not only a JRE) in your build environment."; exit 1; }
jdk="${PRISM_JDK:-21}"
./gradlew -p desktop "-Pprism.jdk=$jdk" --no-daemon createDistributable
image="$root/desktop/build/compose/binaries/main/app/Prism"
[[ -x "$image/bin/Prism" ]] || { echo "Build completed but expected launcher was not found: $image/bin/Prism"; exit 1; }
echo "Native Linux app image: $image"
echo "Run bash desktop/linux/install.sh \"$image\" to install for your user."
