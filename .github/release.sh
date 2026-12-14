#!/usr/bin/env bash
set -euo pipefail

target_sha="${TARGET_SHA:-${GITHUB_SHA:?}}"
release_tag="${RELEASE_TAG:?RELEASE_TAG is required}"
release_mode="${RELEASE_MODE:-manual}"

if draft=$(gh release view "$release_tag" --repo "$GITHUB_REPOSITORY" --json isDraft --jq '.isDraft' 2>/dev/null); then
  if [[ "$draft" == "false" ]]; then
    echo "Release ${release_tag} is already published."
    exit 0
  fi
  echo "A draft release already exists for ${release_tag}." >&2
  exit 1
fi

tag_exists=$(gh api "repos/${GITHUB_REPOSITORY}/git/matching-refs/tags/${release_tag}" |
  jq -r --arg ref "refs/tags/${release_tag}" 'any(.[]; .ref == $ref)')
tag_options=(--target "$target_sha")
if [[ "$tag_exists" == "true" ]]; then
  tagged_commit=$(gh api "repos/${GITHUB_REPOSITORY}/commits/${release_tag}" --jq '.sha')
  if [[ "$tagged_commit" != "$target_sha" ]]; then
    echo "Tag ${release_tag} points to ${tagged_commit}, expected ${target_sha}." >&2
    exit 1
  fi
  tag_options=(--verify-tag)
fi

ver="${release_tag#v}"
appimage_asset="Planlet-x86_64.AppImage"
zsync_asset="Planlet-x86_64.AppImage.zsync"
flatpak_asset="Planlet-${ver}-x86_64.flatpak"
flatpakref_asset="Planlet.flatpakref"
flatpakrepo_asset="Planlet.flatpakrepo"
android_asset="Planlet-${ver}-android.apk"

mv Planlet-x86_64.flatpak "$flatpak_asset"
chmod +x "$appimage_asset"

release_assets=("$appimage_asset" "$zsync_asset" "$flatpak_asset")
if [[ -f Planlet-android.apk ]]; then
  mv Planlet-android.apk "$android_asset"
  release_assets+=("$android_asset")
fi
if [[ -f "$flatpakref_asset" ]]; then
  release_assets+=("$flatpakref_asset")
fi
if [[ -f "$flatpakrepo_asset" ]]; then
  release_assets+=("$flatpakrepo_asset")
fi
sha256sum "${release_assets[@]}" > SHA256SUMS

notes_options=(--generate-notes)
if [[ "$release_mode" == "manual" && -s docs/releases/next.md ]]; then
  notes_options=(--notes-file docs/releases/next.md)
fi

gh release create "$release_tag" "${tag_options[@]}" \
  --repo "$GITHUB_REPOSITORY" \
  --latest \
  --title "Planlet ${release_tag}" \
  "${notes_options[@]}" \
  "${release_assets[@]}" SHA256SUMS
