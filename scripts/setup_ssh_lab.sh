#!/usr/bin/env bash
set -euo pipefail
# GitHub-hosted isolated runner only. No real credentials or external listener.
test "${CI:-}" = true
test "${GITHUB_ACTIONS:-}" = true
if ! test -x /usr/sbin/sshd; then
  sudo apt-get update
  sudo apt-get install -y --no-install-recommends openssh-server
fi
umask 077
dir="$(mktemp -d "$HOME/.hadramout-ssh-lab.XXXXXX")"
cleanup_failure() {
  if test -f "$dir/sshd.pid"; then sudo kill "$(cat "$dir/sshd.pid")" || true; fi
  rm -rf -- "$dir"
}
trap cleanup_failure ERR
mkdir "$dir/portal"
ssh-keygen -q -t rsa -b 3072 -N '' -f "$dir/host"
ssh-keygen -q -t rsa -b 3072 -N '' -f "$dir/client"
cp "$dir/client.pub" "$dir/authorized_keys"
ssh-keygen -lf "$dir/host.pub" -E sha256 | awk '{print $2}' > "$dir/host.pin"
port="$(python3 -c 'import socket; s=socket.socket(); s.bind(("127.0.0.1",0)); print(s.getsockname()[1]); s.close()')"
user="$(id -un)"
cat > "$dir/sshd_config" <<EOF
Port $port
ListenAddress 127.0.0.1
AddressFamily inet
HostKey $dir/host
PidFile $dir/sshd.pid
AuthorizedKeysFile $dir/authorized_keys
AllowUsers $user
AuthenticationMethods publickey
PubkeyAuthentication yes
PasswordAuthentication no
KbdInteractiveAuthentication no
PermitRootLogin no
UsePAM yes
StrictModes yes
DisableForwarding yes
PermitTTY no
PermitUserRC no
X11Forwarding no
Subsystem sftp internal-sftp
ForceCommand internal-sftp -d $dir
LogLevel ERROR
EOF
sudo mkdir -p /run/sshd
sudo /usr/sbin/sshd -t -f "$dir/sshd_config"
sudo /usr/sbin/sshd -f "$dir/sshd_config" -E "$dir/sshd.log"
test -s "$dir/sshd.pid"
{
  echo "HADRAMOUT_SSH_LAB_DIR=$dir"
  echo "HADRAMOUT_SSH_LAB_PORT=$port"
  echo "HADRAMOUT_SSH_LAB_USER=$user"
} >> "$GITHUB_ENV"
trap - ERR
