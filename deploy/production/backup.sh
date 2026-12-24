#!/usr/bin/env bash
set -euo pipefail
umask 077
out="${1:?backup directory required}"
mkdir -p "$out"
out=$(realpath "$out")
cd /root/TCMSeeK
tar -czf "$out/runtime.tar.gz" */*.jar */application*.y*ml /usr/local/nginx/conf /opt/tcmseek/production/*.env /opt/tcmseek/production/*.sh /opt/tcmseek/production/compose.yml
echo runtime-ok
python3 - <<'PY' | gzip > "$out/mysql.sql.gz"
import yaml,subprocess,os,urllib.parse
s=yaml.safe_load(open('tcmseek-web-server/application-druid.yml'))['spring']['datasource']['druid']['master']
u=urllib.parse.urlsplit(s['url'][5:])
assert u.hostname in ['localhost','127.0.0.1']
subprocess.run(['/usr/local/mysql/bin/mysqldump','--single-transaction','--quick','--no-tablespaces','--set-gtid-purged=OFF','--hex-blob','-h','127.0.0.1','-P',str(u.port or 3306),'-u',str(s['username']),'--databases',u.path.strip('/')],env=dict(os.environ,MYSQL_PWD=str(s['password'])),check=True)
PY
echo mysql-ok
docker exec rdkit-db pg_dumpall -U postgres | gzip > "$out/postgres.sql.gz"
echo postgres-ok
# Online logical export, avoiding a shutdown of the existing Neo4j instance.
graph() {
  docker exec -i neo4j sh -c 'export NEO4J_USERNAME="${NEO4J_AUTH%%/*}" NEO4J_PASSWORD="${NEO4J_AUTH#*/}"; exec cypher-shell --format plain' <<< "$1;"
}
graph 'SHOW CONSTRAINTS YIELD createStatement RETURN createStatement' | gzip > "$out/constraints.csv.gz"
graph 'SHOW INDEXES YIELD createStatement, owningConstraint WHERE owningConstraint IS NULL RETURN createStatement' | gzip > "$out/indexes.csv.gz"
graph 'MATCH (n) RETURN elementId(n) AS nodeId, labels(n) AS labels, properties(n) AS props' | gzip > "$out/nodes.csv.gz"
graph 'MATCH (a)-[r]->(b) RETURN elementId(a) AS source, type(r) AS rel, elementId(b) AS target, properties(r) AS props' | gzip > "$out/relationships.csv.gz"
gzip -t "$out"/*.gz
echo graph-ok
du -h "$out"/*.gz
