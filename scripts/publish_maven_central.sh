#!/usr/bin/env bash
# Uploads build/staging-deploy (`./gradlew publishAllPublicationsToStagingRepository`, signed) to the Maven Central
# Portal as one deployment, then waits until it is published or has failed. A version whose modules are all on Maven
# Central already is not uploaded again (it can't be replaced), so a release that stopped after this step can be rerun.
#
# Environment: CENTRAL_USERNAME and CENTRAL_PASSWORD, a Central Portal user token (central.sonatype.com, Account,
# Generate User Token). PUBLISHING_TYPE: AUTOMATIC (default: published once validated) or USER_MANAGED (published
# from the Portal by hand).
set -euo pipefail
cd "$(dirname "$0")/.."
: "${CENTRAL_USERNAME:?}" "${CENTRAL_PASSWORD:?}"
API=https://central.sonatype.com/api/v1/publisher
STAGING=build/staging-deploy
VERSION=$(sed -n 's/^VERSION_NAME=//p' gradle.properties)
BUNDLE=build/central-bundle-$VERSION.zip
REPO=https://repo1.maven.org/maven2

[ -d "$STAGING" ] || { echo "$STAGING missing: publish to the staging repository first" >&2; exit 1; }
if [ "$(find "$STAGING" -name '*.asc' | wc -l)" -eq 0 ]; then
  echo "No signatures in $STAGING: set SIGNING_KEY and SIGNING_PASSWORD when publishing" >&2; exit 1
fi

# Whether every module in the staging repository is on Maven Central.
on_central() {
  local pom found=false
  while IFS= read -r pom; do
    curl -fsI --retry 3 -o /dev/null "$REPO/${pom#"$STAGING"/}" 2>/dev/null || return 1
    found=true
  done < <(find "$STAGING" -name '*.pom')
  $found
}
if on_central; then
  echo "::notice::$VERSION is on Maven Central already: not uploaded again."
  exit 0
fi

# The bundle holds the artifacts, their signatures and checksums; Gradle's maven-metadata files are left out.
rm -f "$BUNDLE"
(cd "$STAGING" && zip -qr "../../$BUNDLE" . -x '*maven-metadata*')

AUTH="Authorization: Bearer $(printf '%s:%s' "$CENTRAL_USERNAME" "$CENTRAL_PASSWORD" | base64 | tr -d '\n')"
ID=$(curl -fsS -X POST -H "$AUTH" \
  -F "bundle=@$BUNDLE" "$API/upload?name=prebid-mobile-kmp-$VERSION&publishingType=${PUBLISHING_TYPE:-AUTOMATIC}")
echo "Deployment $ID"

for _ in $(seq 1 120); do
  STATE=$(curl -fsS --retry 5 -X POST -H "$AUTH" "$API/status?id=$ID" | python3 -c 'import json,sys; print(json.load(sys.stdin)["deploymentState"])')
  echo "State: $STATE"
  case $STATE in
    PUBLISHED) exit 0 ;;
    # The Portal can say PUBLISHING long after the files are on Maven Central.
    PUBLISHING) if on_central; then echo "Every module is on Maven Central"; exit 0; fi ;;
    VALIDATED) [ "${PUBLISHING_TYPE:-AUTOMATIC}" = USER_MANAGED ] && exit 0 ;;
    FAILED) curl -fsS -X POST -H "$AUTH" "$API/status?id=$ID"; echo; exit 1 ;;
  esac
  sleep 15
done
echo "Still not published after 30 minutes: see https://central.sonatype.com/publishing/deployments" >&2
exit 1
