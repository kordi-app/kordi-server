#!/usr/bin/env bash
# From the VM's existing deploy directory: bash /path/to/install-auto-deploy.sh
set -euo pipefail

repo=https://github.com/kordi-app/kordi-server.git
image=ghcr.io/kordi-app/kordi-api
service=kordi-auto-deploy

die() { printf '%s\n' "ERROR: $*" >&2; exit 1; }

check_release() (
  cd "$(dirname "${BASH_SOURCE[0]}")"
  remote_ref=$(GIT_TERMINAL_PROMPT=0 timeout 25s git ls-remote --exit-code "$repo" refs/heads/main) ||
    die 'Could not read server main from GitHub.'
  read -r rev _ <<< "$remote_ref"
  [[ $rev =~ ^[0-9a-f]{40}$ ]] || die 'GitHub did not return a full commit SHA.'

  mkdir -p .state
  exec 9>.state/auto-deploy.lock
  flock -n 9 || exit 0

  cid=$(./dc ps -q api)
  [[ -n $cid ]] || die 'No running API container. Start the existing stack manually first.'
  current=$(docker inspect -f '{{index .Config.Labels "org.opencontainers.image.revision"}}' "$cid")
  if [[ $current == "$rev" ]]; then
    printf 'API already runs %s. No deployment needed.\n' "$rev"
    exit 0
  fi

  failed=$(cat .state/auto-deploy-failed 2>/dev/null || true)
  rolled_back=$(sed -n 's/^FAILED_TAG=//p' .state/release.env 2>/dev/null || true)
  if [[ $rev == "$failed" || $rev == "$rolled_back" ]]; then
    printf 'Skipping previous failed release %s.\n' "$rev"
    exit 0
  fi

  if [[ ${1:-} == --dry-run ]]; then
    printf 'API: %s. Target on main: %s. No changes applied.\n' "${current:-unknown}" "$rev"
    exit 0
  fi

  # Never deploy the moving latest tag. An earlier CI run may finish after a newer one.
  if ! docker image inspect "$image:$rev" >/dev/null 2>&1; then
    if ! docker pull "$image:$rev"; then
      printf 'Image %s is not available yet or the pull failed. Will check again.\n' "$rev"
      exit 0
    fi
  fi
  actual=$(docker image inspect -f '{{index .Config.Labels "org.opencontainers.image.revision"}}' "$image:$rev")
  [[ $actual == "$rev" ]] || die "Image revision label does not match $rev. Not deploying."

  # Avoid starting a deployment while an operator is already using deploy.sh.
  flock -n .state/deploy.lock true || exit 0
  if ./deploy.sh "$rev"; then
    rm -f .state/auto-deploy-failed
  else
    printf '%s\n' "$rev" > .state/auto-deploy-failed
    die "Deploy failed for $rev. Auto-deploy will wait for a different commit."
  fi
)

case ${1:-} in
  --run|--dry-run) check_release "$1"; exit ;;
  '') ;;
  *) die 'Run without arguments to install. Run the installed copy with --dry-run to preview.' ;;
esac

# This VM already has the Docker credentials and Compose project under the SSH user.
# Run the timer as that same user instead of copying credentials to root.
[[ $EUID != 0 ]] || die 'Run as the usual SSH user, without sudo. The installer uses sudo for systemd only.'
for cmd in git timeout flock docker systemctl sudo; do
  command -v "$cmd" >/dev/null || die "$cmd is required on the VM."
done
[[ -x ./deploy.sh && -x ./dc && -f .env ]] || die 'Run this from the directory containing deploy.sh, dc and .env.'
docker info --format '{{.ServerVersion}}' >/dev/null || die 'This user cannot access Docker.'
docker manifest inspect "$image:latest" >/dev/null ||
  die 'Cannot read the API image from GHCR as this user. Check registry access before enabling the timer.'

dir=$(pwd -P)
account=$(id -un)
[[ $dir =~ ^/[a-zA-Z0-9_./-]+$ && $account =~ ^[a-zA-Z0-9_.-]+$ ]] ||
  die 'The deployment path or account contains unsupported characters.'

if [[ ! ${BASH_SOURCE[0]} -ef ./auto-deploy.sh ]]; then
  install -m 0755 "${BASH_SOURCE[0]}" ./auto-deploy.sh
fi
./auto-deploy.sh --dry-run

units=$(mktemp -d)
trap 'rm -rf -- "$units"' EXIT
cat > "$units/$service.service" <<EOF
[Unit]
Description=Deploy the published Kordi API image for server main

[Service]
Type=oneshot
User=$account
WorkingDirectory=$dir
ExecStart=$dir/auto-deploy.sh --run
EOF
cat > "$units/$service.timer" <<'EOF'
[Unit]
Description=Check for a new Kordi API release every two minutes

[Timer]
OnActiveSec=2min
OnUnitInactiveSec=2min
AccuracySec=10s

[Install]
WantedBy=timers.target
EOF

sudo install -m 0644 "$units/$service.service" "$units/$service.timer" /etc/systemd/system/
sudo systemctl daemon-reload
sudo systemctl enable --now "$service.timer"
systemctl list-timers "$service.timer" --no-pager
