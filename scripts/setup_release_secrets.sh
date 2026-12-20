#!/usr/bin/env bash
# ask and ask_secret assign through printf -v, which shellcheck cannot follow.
# shellcheck disable=SC2154
# Sets up the `release` environment of the GitHub repository with the four secrets release.yml needs to publish to
# Maven Central: CENTRAL_USERNAME and CENTRAL_PASSWORD (a Central Portal user token) and SIGNING_KEY and SIGNING_PASSWORD
# (an ASCII-armored GPG private key and its passphrase). Run it yourself in a terminal: it asks for each value with the
# input hidden and hands it straight to `gh secret set`, so nothing lands in a file, the shell history or the process list.
#
#   scripts/setup_release_secrets.sh               # the repository is thanhhaidev/prebid-mobile-kmp
#   REPO=owner/name scripts/setup_release_secrets.sh
#
# Needs gh (signed in, with admin rights on the repository) and, for the signing key, gpg. Each part can be skipped.
set -euo pipefail

REPO=${REPO:-thanhhaidev/prebid-mobile-kmp}
ENV_NAME=release

bold() { printf '\n\033[1m%s\033[0m\n' "$*"; }
ok() { printf '  \033[32m✓\033[0m %s\n' "$*"; }
warn() { printf '  \033[33m!\033[0m %s\n' "$*"; }
die() { printf '  \033[31m✗\033[0m %s\n' "$*" >&2; exit 1; }

# ask VAR "prompt" [default]: a visible answer.
ask() {
  local answer
  read -r -p "  $2${3:+ [$3]}: " answer
  printf -v "$1" '%s' "${answer:-${3:-}}"
}
# ask_secret VAR "prompt": a hidden answer, never empty.
ask_secret() {
  local answer=""
  while [ -z "$answer" ]; do
    read -r -s -p "  $2: " answer
    echo
  done
  printf -v "$1" '%s' "$answer"
}
# confirm "question" [Y|N]: true for yes.
confirm() {
  local answer
  read -r -p "  $1 [$( [ "${2:-Y}" = Y ] && echo Y/n || echo y/N )]: " answer
  answer=${answer:-${2:-Y}}
  [[ $answer =~ ^[Yy] ]]
}
# put NAME VALUE: stores one secret in the environment, the value going through stdin.
put() {
  printf '%s' "$2" | gh secret set "$1" --env "$ENV_NAME" --repo "$REPO" >/dev/null
  ok "$1 saved"
}

bold "Repository $REPO, environment '$ENV_NAME'"
command -v gh >/dev/null || die "gh is not installed: brew install gh"
gh auth status >/dev/null 2>&1 || die "gh is not signed in: run gh auth login, then this script again"
gh api -X PUT "repos/$REPO/environments/$ENV_NAME" >/dev/null || die "could not create the environment (admin rights needed)"
ok "environment ready"

# ---------------------------------------------------------------------------------------------------------------------
bold "1/2  Maven Central user token (central.sonatype.com > Account > Generate User Token)"
echo "  Paste the token's username and password, not your Portal login. Input is hidden."
if confirm "Set CENTRAL_USERNAME and CENTRAL_PASSWORD now?"; then
  ask_secret central_user "Token username"
  ask_secret central_pass "Token password"
  put CENTRAL_USERNAME "$central_user"
  put CENTRAL_PASSWORD "$central_pass"
  unset central_user central_pass
else
  warn "skipped"
fi

# ---------------------------------------------------------------------------------------------------------------------
bold "2/2  GPG signing key"
if ! command -v gpg >/dev/null; then
  warn "gpg is not installed (brew install gnupg): skipped"
elif confirm "Set SIGNING_KEY and SIGNING_PASSWORD now?"; then
  echo "  1) make a new key for this project (recommended)"
  echo "  2) use a key already in your keyring"
  ask choice "Choice" 1
  # The passphrase goes to gpg through a pipe file descriptor, never on its command line.
  gpg_pp() { gpg --batch --yes --pinentry-mode loopback --passphrase-fd 3 "$@"; }

  if [ "$choice" = 1 ]; then
    ask name "Name on the key" "$(git config user.name 2>/dev/null || true)"
    ask email "Email on the key (shown publicly on the key servers)" "$(git config user.email 2>/dev/null || true)"
    [ -n "$name" ] && [ -n "$email" ] || die "a name and an email are needed"
    while :; do
      ask_secret passphrase "New passphrase"
      ask_secret again "Passphrase again"
      [ "$passphrase" = "$again" ] && break
      warn "they differ, try again"
    done
    unset again
    # RSA 4096 with signing on the primary key, which Gradle's in-memory signing uses; it expires in 3 years.
    fpr=$(gpg_pp --status-fd 1 --quick-generate-key "$name <$email>" rsa4096 sign 3y 3<<<"$passphrase" 2>/dev/null \
      | awk '/KEY_CREATED/ { print $NF }')
    [ -n "$fpr" ] || die "gpg could not make the key"
    ok "key $fpr made"
  else
    gpg --list-secret-keys --keyid-format long
    ask fpr "Key ID or fingerprint"
    gpg --list-secret-keys "$fpr" >/dev/null 2>&1 || die "no secret key $fpr in the keyring"
    fpr=$(gpg --list-secret-keys --with-colons "$fpr" | awk -F: '/^fpr/ { print $10; exit }')
    ask_secret passphrase "Its passphrase"
  fi

  key=$(gpg_pp --armor --export-secret-keys "$fpr" 3<<<"$passphrase")
  [[ $key == *"BEGIN PGP PRIVATE KEY BLOCK"* ]] || die "could not export the key"
  # Sign with the exported key in an empty keyring, as the release job will: gpg-agent's cache of the passphrase
  # cannot vouch for a wrong one there.
  check_home=$(mktemp -d)
  if GNUPGHOME=$check_home gpg --batch --import <<<"$key" >/dev/null 2>&1 \
    && echo test | GNUPGHOME=$check_home gpg_pp --local-user "$fpr" --clearsign 3<<<"$passphrase" >/dev/null 2>&1; then
    verified=1
  else
    verified=0
  fi
  GNUPGHOME=$check_home gpgconf --kill gpg-agent 2>/dev/null || true
  rm -rf "$check_home"
  [ "$verified" = 1 ] || die "that passphrase does not unlock key $fpr"
  ok "key $fpr signs with that passphrase"
  put SIGNING_KEY "$key"
  put SIGNING_PASSWORD "$passphrase"
  unset key passphrase

  echo "  Maven Central checks each signature against the public key on a key server."
  if confirm "Upload the public key $fpr to keyserver.ubuntu.com and keys.openpgp.org?"; then
    for server in keyserver.ubuntu.com keys.openpgp.org; do
      if gpg --keyserver "hkps://$server" --send-keys "$fpr" >/dev/null 2>&1; then ok "sent to $server"
      else warn "could not reach $server: run gpg --keyserver hkps://$server --send-keys $fpr later"; fi
    done
  else
    warn "public key not uploaded: Maven Central rejects signatures it cannot check"
  fi
  echo "  Keep a backup of the key: gpg --armor --export-secret-keys $fpr > somewhere-safe.asc"
else
  warn "skipped"
fi

# ---------------------------------------------------------------------------------------------------------------------
bold "Secrets in '$ENV_NAME' now"
gh secret list --env "$ENV_NAME" --repo "$REPO"
cat <<EOF

  Before releasing, the namespace io.github.thanhhaidev must show Verified at central.sonatype.com > Namespaces.
  Then start a release with:
    gh workflow run release.yml -R $REPO --ref main
EOF
