#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/../.."
local_dir=deploy/jenkins/.local
compose=(docker compose --env-file .env -f deploy/jenkins/compose.yml)

umask 077
mkdir -p "$local_dir"
if [[ ! -s "$local_dir/admin_password" ]]; then
    openssl rand -hex 24 > "$local_dir/admin_password"
fi
if [[ ! -f "$local_dir/github_key" ]]; then
    ssh-keygen -q -t ed25519 -N '' -C splitguard-jenkins-readonly -f "$local_dir/github_key"
fi

"${compose[@]}" up -d --build --wait jenkins

# The controller owns the agent identity; retrieve its secret after startup.
jnlp=$(printf 'user = "admin:%s"\n' "$(tr -d '\r\n' < "$local_dir/admin_password")" |
    curl -fsS --config - http://localhost:8090/computer/docker-agent/jenkins-agent.jnlp)
if [[ $jnlp =~ \<argument\>([a-f0-9]{64})\</argument\> ]]; then
    printf '%s' "${BASH_REMATCH[1]}" > "$local_dir/agent_secret"
else
    echo "Jenkins did not return the docker-agent connection secret." >&2
    exit 1
fi
"${compose[@]}" up -d --build --no-deps agent
