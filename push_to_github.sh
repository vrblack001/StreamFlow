#!/usr/bin/env bash
# Push the current main branch to GitHub safely.
# Usage: GITHUB_TOKEN=... bash push_to_github.sh [owner/repo]
# The token is passed through a credential helper env var and is never written to .git/config.

set -euo pipefail

REPO="${1:-vrblack001/StreamFlow}"

if [ -z "${GITHUB_TOKEN:-}" ]; then
    echo "GITHUB_TOKEN is required (fine-grained PAT with contents:write)."
    echo "export GITHUB_TOKEN=... && bash push_to_github.sh"
    exit 1
fi

if ! git rev-parse --is-inside-work-tree >/dev/null 2>&1; then
    echo "Run this script from inside the git repository."
    exit 1
fi

if [ -n "$(git status --porcelain)" ]; then
    echo "Uncommitted changes detected. Commit them before pushing."
    exit 1
fi

REMOTE_URL="https://github.com/${REPO}.git"

# Use an ephemeral Authorization header instead of embedding the token in the remote URL.
git -c http.extraHeader="AUTHORIZATION: basic $(printf 'x-access-token:%s' "$GITHUB_TOKEN" | base64 | tr -d '\n')" \
    push "$REMOTE_URL" main:main

echo "Pushed main to https://github.com/${REPO}"
