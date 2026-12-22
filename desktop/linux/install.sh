#!/usr/bin/env bash
set -euo pipefail
here="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)"
image="${1:-$here/Prism}"
[[ -x "$image/bin/Prism" ]] || { echo "Pass the built Prism application image directory (containing bin/Prism)."; exit 1; }
command -v python3 >/dev/null || { echo "Python 3 is required to create the desktop menu entry."; exit 1; }
base="$HOME/.local/opt"
dest="$base/prism-desktop"
apps="${XDG_DATA_HOME:-$HOME/.local/share}/applications"
mkdir -p "$base" "$apps"
staged="$(mktemp -d "$base/.prism-install.XXXXXXXX")"
trap 'rm -rf -- "$staged"' EXIT
cp -a "$image/." "$staged/"
[[ -x "$staged/bin/Prism" ]]
icon="$here/prism.png"
[[ -f "$icon" ]] || icon="$here/../icons/prism.png"
if [[ -f "$icon" ]]; then cp "$icon" "$staged/prism.png"; fi
if [[ -e "$dest" ]]; then
  backup="$(mktemp -d "$base/prism-desktop.previous.XXXXXXXX")"
  rmdir "$backup"
  mv -- "$dest" "$backup"
  echo "Previous installation preserved: $backup"
fi
if ! mv -- "$staged" "$dest"; then
  [[ -z "${backup:-}" ]] || mv -- "$backup" "$dest"
  exit 1
fi
# Keep only the newest backup: the one just made. Only folders of that name pattern, never a link's target.
if [[ -n "${backup:-}" ]]; then
  for old in "$base"/prism-desktop.previous.????????; do
    if [[ -d "$old" && ! -L "$old" && "$old" != "$backup" ]]; then rm -rf -- "$old"; fi
  done
fi
python3 - "$dest" "$apps" <<'PY'
import sys
from pathlib import Path
dest, apps = map(Path, sys.argv[1:])
def quote(s):
    s = str(s).replace('\\','\\\\').replace('"','\\"').replace('$','\\$').replace('`','\\`').replace('%','%%')
    return '"' + s + '"'
(apps/'prism-desktop-preview.desktop').write_text(
    '[Desktop Entry]\nType=Application\nName=Prism (Linux preview)\n'
    'GenericName=Music player\nExec='+quote(dest/'bin/Prism')+' %U\n'
    'Icon='+str(dest/'prism.png')+'\nTerminal=false\nCategories=AudioVideo;Audio;Player;\nStartupNotify=true\n'
)
PY
echo "Installed Prism (Linux preview) to $dest. Launch from the desktop application menu."
echo "Your music library and settings remain in ${XDG_DATA_HOME:-$HOME/.local/share}/prism."
