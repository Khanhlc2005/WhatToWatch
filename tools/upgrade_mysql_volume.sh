#!/bin/sh
# For a MySQL volume created before passwords moved to .env: creates the application user and
# replaces the old root password. No data is changed. Safe to run again.
#
#   tools/upgrade_mysql_volume.sh                 # old root password was "root"
#   OLD_ROOT_PASSWORD=... tools/upgrade_mysql_volume.sh
set -eu
cd "$(dirname "$0")/.."

read_env() { sed -n "s/^$1=//p" .env | tail -n 1; }
new_root=$(read_env MYSQL_ROOT_PASSWORD)
app=$(read_env MYSQL_APP_PASSWORD)
if [ -z "$new_root" ] || [ -z "$app" ]; then
    echo "Run tools/setup_env.sh first." >&2
    exit 1
fi

docker compose up -d --wait mysql

# The new password already works when this script ran before.
current=${OLD_ROOT_PASSWORD:-root}
if docker compose exec -T -e MYSQL_PWD="$new_root" mysql mysql -uroot -e 'SELECT 1' >/dev/null 2>&1; then
    current=$new_root
fi

docker compose exec -T -e MYSQL_PWD="$current" mysql mysql -uroot <<SQL
CREATE USER IF NOT EXISTS 'whattowatch'@'%' IDENTIFIED BY '$app';
ALTER USER 'whattowatch'@'%' IDENTIFIED BY '$app';
GRANT ALL PRIVILEGES ON whattowatch_db.* TO 'whattowatch'@'%';
ALTER USER IF EXISTS 'root'@'localhost' IDENTIFIED BY '$new_root';
ALTER USER IF EXISTS 'root'@'%' IDENTIFIED BY '$new_root';
SQL
echo "Done. Start the application with: docker compose up -d --build mysql backend frontend"
