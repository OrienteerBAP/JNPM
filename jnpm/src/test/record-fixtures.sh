#!/bin/sh
# Re-records the NPM registry fixtures replayed by offline tests (see TestRegistry.java).
# Needs: curl, jq, tar. Run from anywhere: sh jnpm/src/test/record-fixtures.sh
# Fixtures are trimmed on purpose - keep them small. Layout mirrors registry URLs:
#   GET /                  -> _root.json
#   GET /<pkg>             -> <pkg>.json
#   GET /<pkg>/<version>   -> <pkg>/<version>.json
#   GET /<pkg>/-/<file>.tgz -> <pkg>/-/<file>.tgz
# Anything else is answered with 404, exactly as for a package which does not exist.
set -eu

REG=https://registry.npmjs.org
cd "$(dirname "$0")"
OUT=resources/registry
MVN_OUT=../../../maven/src/test/resources/registry
TMP=$(mktemp -d)
trap 'rm -rf "$TMP"' EXIT

mkdir -p "$OUT/vue/-" "$OUT/@angular/common" "$MVN_OUT/a/-" "$MVN_OUT/b/-"

curl -fsS "$REG/" > "$OUT/_root.json"

# Whole documents (minus readme): they carry the odd shapes cornerCasesOfDeserialization is about
for p in semver socket.io merge-stream tmp fs-extra buffer-crc32 performance-now; do
	curl -fsS "$REG/$p" | jq -c 'del(.readme)' > "$OUT/$p.json"
done

# Keeps only the listed versions of a package document. Args: package, jq array of versions
trimmed() {
	curl -fsS "$REG/$1" | jq -c --argjson keep "$2" \
		'."dist-tags".latest as $l
		 | {_id, name, description, license, "dist-tags": {latest: $l},
		    versions: (.versions | with_entries(select(.key == $l or (.key as $k | $keep | index($k)))))}'
}

trimmed vue '["1.0.28","2.6.11","2.6.14"]' > "$OUT/vue.json"
curl -fsS "$REG/vue/2.6.11" > "$OUT/vue/2.6.11.json"
curl -fsS "$REG/@angular%2fcommon/11.2.14" > "$OUT/@angular/common/11.2.14.json"

# vue tarballs are ~850 KB each: repack only the files tests read.
# The shasum in vue.json therefore does not match these files (JNPM does not verify it).
# 2.6.14 is what "vue@~2.6.0" resolves to: CDN downloads the tarball before it redirects.
for v in 2.6.11 2.6.14; do
	mkdir "$TMP/$v"
	curl -fsS "$REG/vue/-/vue-$v.tgz" | tar xzf - -C "$TMP/$v" \
		package/package.json package/dist/vue.js package/README.md package/LICENSE
	tar czf "$OUT/vue/-/vue-$v.tgz" -C "$TMP/$v" package
done

# Maven plugin test installs a@2.1.2 and b@2.0.1
trimmed a '["2.1.2"]' > "$MVN_OUT/a.json"
trimmed b '["2.0.1"]' > "$MVN_OUT/b.json"
curl -fsS "$REG/a/-/a-2.1.2.tgz" > "$MVN_OUT/a/-/a-2.1.2.tgz"
curl -fsS "$REG/b/-/b-2.0.1.tgz" > "$MVN_OUT/b/-/b-2.0.1.tgz"

echo "Recorded:"
du -sh "$OUT" "$MVN_OUT"
