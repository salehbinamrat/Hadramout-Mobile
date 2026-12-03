#!/usr/bin/env bash
set -euo pipefail
dir="${HADRAMOUT_SSH_LAB_DIR:-}"
if test -z "$dir"; then exit 0; fi
case "$dir" in "$HOME"/.hadramout-ssh-lab.*) ;; *) exit 1 ;; esac
if test -s "$dir/sshd.pid"; then
  pid="$(cat "$dir/sshd.pid")"
  if [[ "$pid" =~ ^[0-9]+$ ]]; then sudo kill "$pid" || true; else exit 1; fi
fi
sudo rm -rf -- "$dir"
