#!/usr/bin/env bash
set -euo pipefail

releases_url="https://github.com/bpm-crafters/process-engine-adapters-cib-seven/releases/tag"

pom_property() {
  sed -n "s:.*<$1>\(.*\)</$1>.*:\1:p" pom.xml | grep . || { echo "::error file=pom.xml::Property $1 not found" >&2; return 1; }
}

project_version() {
  sed '/<parent>/,/<\/parent>/d' pom.xml | sed -n 's:.*<version>\(.*\)</version>.*:\1:p' | head -n 1 | grep .
}

table_rows() {
  sed -n '/^## Compatibility/,/^##* /p' README.md | grep '^|' | tr -s ' ' || { echo "::error file=README.md::No table found under ## Compatibility" >&2; return 1; }
}

release_tags() {
  git ls-remote --tags --refs origin | sed -n 's:.*refs/tags/\(20[0-9.]*\)$:\1:p'
}

failed=false
report() {
  echo "::error file=README.md::$1"
  failed=true
}

version=$(project_version)
engine=$(pom_property cibseven.version)
api=$(pom_property process-engine-api.version)
spring_boot=$(pom_property spring-boot.version | cut -d. -f1,2)
rows=$(table_rows)
tags=$(release_tags)

if [[ "$version" != *-SNAPSHOT ]]; then
  expected="| [$version]($releases_url/$version) | $engine | $api | $spring_boot |"
  grep -qxF -- "$expected" <<<"$rows" || report "Compatibility table has no row matching the poms. Expected: $expected"
fi

for tag in $tags; do
  grep -qF -- "| [$tag]($releases_url/$tag) |" <<<"$rows" || report "Compatibility table has no correctly linked row for release $tag"
done

if $failed; then exit 1; fi
echo "Compatibility table is up to date for $version"
