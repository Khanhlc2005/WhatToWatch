#!/bin/sh
# Creates .env from .env.example and fills empty or missing secrets with random values.
# Existing values are never changed.
set -eu
cd "$(dirname "$0")/.."
[ -f .env ] || cp .env.example .env
chmod 600 .env

random_hex() { od -An -N "$1" -tx1 /dev/urandom | tr -d ' \n'; }

set_secret() {
    name=$1
    bytes=$2
    if grep -q "^$name=..*" .env; then
        return
    fi
    value=$(random_hex "$bytes")
    if grep -q "^$name=$" .env; then
        sed -i.bak "s/^$name=$/$name=$value/" .env && rm -f .env.bak
    else
        # Guard against a last line without a newline.
        [ -z "$(tail -c 1 .env)" ] || printf '\n' >> .env
        printf '%s=%s\n' "$name" "$value" >> .env
    fi
    echo "Generated $name"
}

set_secret JWT_SIGNER_KEY 48
set_secret MYSQL_ROOT_PASSWORD 24
set_secret MYSQL_APP_PASSWORD 24
