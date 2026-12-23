#!/usr/bin/env bash
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
DEST="$ROOT/app/libs/apktool"
APKTOOL_TAG="v1.0.0"
APKTOOL_COMMIT="f0ed422f89f37276a55e464d208b0eeb91d1ca0b"
APKTOOL_AAR_NAME="apktool-android-1.0.0.aar"
APKTOOL_AAR_SHA256="2efdad9e46570c12db0228949f6ebb42ca25d546c0f2ffbdaa62ebf863e1d4be"
APKTOOL_REPOSITORY="https://github.com/anirudhmalik/apktool-android.git"
APKTOOL_AAR_URL="https://github.com/anirudhmalik/apktool-android/releases/download/${APKTOOL_TAG}/${APKTOOL_AAR_NAME}"

fail() {
  printf 'ERROR: %s\n' "$*" >&2
  exit 1
}

for tool in git curl unzip; do
  command -v "$tool" >/dev/null 2>&1 || fail "Required tool '$tool' was not found."
done

if command -v sha256sum >/dev/null 2>&1; then
  sha256() { sha256sum "$1" | awk '{print $1}'; }
elif command -v shasum >/dev/null 2>&1; then
  sha256() { shasum -a 256 "$1" | awk '{print $1}'; }
else
  fail "Neither sha256sum nor shasum is available to verify the APKTool AAR."
fi

WORK="$(mktemp -d "${TMPDIR:-/tmp}/apktool-android-build.XXXXXX")"
trap 'rm -rf "$WORK"' EXIT
SOURCE="$WORK/source"
STAGE="$WORK/stage"
mkdir -p "$STAGE/runtime"

AAR_DOWNLOAD="$WORK/$APKTOOL_AAR_NAME"
printf '==> Downloading APKTool %s AAR\n' "$APKTOOL_TAG"
curl --fail --location --retry 3 --silent --show-error "$APKTOOL_AAR_URL" --output "$AAR_DOWNLOAD"
[[ -s "$AAR_DOWNLOAD" ]] || fail "Downloaded APKTool AAR is missing or empty."
actual_sha256="$(sha256 "$AAR_DOWNLOAD")"
[[ "$actual_sha256" == "$APKTOOL_AAR_SHA256" ]] || fail "APKTool AAR SHA-256 mismatch."
unzip -tqq "$AAR_DOWNLOAD" || fail "Downloaded APKTool AAR is not a valid archive."

printf '==> Cloning APKTool %s at %s\n' "$APKTOOL_TAG" "$APKTOOL_COMMIT"
git clone --depth 1 --single-branch --branch "$APKTOOL_TAG" \
  "$APKTOOL_REPOSITORY" "$SOURCE"
actual_commit="$(git -C "$SOURCE" rev-parse HEAD)"
[[ "$actual_commit" == "$APKTOOL_COMMIT" ]] || \
  fail "APKTool tag resolved to unexpected commit $actual_commit."

printf '==> Building APKTool runtime JAR bundle\n'
(
  cd "$SOURCE"
  ./gradlew --no-daemon :brut.apktool:apktool-android:collectRuntimeJars
)

BUNDLE="$SOURCE/brut.apktool/apktool-android/build/libs-bundle"
[[ -d "$BUNDLE" ]] || fail "APKTool runtime JAR bundle was not created."
shopt -s nullglob
runtime_jars=("$BUNDLE"/*.jar)
((${#runtime_jars[@]} > 0)) || fail "APKTool produced no runtime JARs."

for jar in "${runtime_jars[@]}"; do
  [[ -s "$jar" ]] || fail "APKTool runtime JAR is missing or empty: $(basename "$jar")"
  unzip -tqq "$jar" || fail "APKTool runtime JAR is not a valid archive: $(basename "$jar")"
  if [[ "$(basename "$jar")" == slf4j-api*.jar ]]; then
    printf '==> Excluding %s (provided by jadx)\n' "$(basename "$jar")"
    continue
  fi
  cp "$jar" "$STAGE/runtime/"
done

staged_jars=("$STAGE"/runtime/*.jar)
((${#staged_jars[@]} > 0)) || fail "No usable APKTool runtime JARs remain after duplicate exclusions."
cp "$AAR_DOWNLOAD" "$STAGE/apktool-android.aar"
[[ -s "$STAGE/apktool-android.aar" ]] || fail "Staged APKTool AAR is missing or empty."

mkdir -p "$DEST/runtime"
cp "$STAGE/apktool-android.aar" "$DEST/apktool-android.aar"
find "$DEST/runtime" -maxdepth 1 -type f -name '*.jar' -delete
for jar in "${staged_jars[@]}"; do
  cp "$jar" "$DEST/runtime/"
done

[[ -s "$DEST/apktool-android.aar" ]] || fail "Required artifact is missing: $DEST/apktool-android.aar"
unzip -tqq "$DEST/apktool-android.aar" || fail "Installed APKTool AAR is not a valid archive."
installed_jars=("$DEST"/runtime/*.jar)
((${#installed_jars[@]} > 0)) || fail "No APKTool runtime JARs were installed."
[[ "${#installed_jars[@]}" -eq "${#staged_jars[@]}" ]] || \
  fail "Installed APKTool runtime JAR count does not match the generated bundle."
for jar in "${installed_jars[@]}"; do
  [[ -s "$jar" ]] || fail "Required runtime JAR is missing or empty: $jar"
  unzip -tqq "$jar" || fail "Installed runtime JAR is not a valid archive: $jar"
done

printf '==> Installed APKTool %s (%s)\n' "$APKTOOL_TAG" "$APKTOOL_COMMIT"
printf '==> AAR: %s\n' "$DEST/apktool-android.aar"
printf '==> Runtime JARs: %s\n' "${#installed_jars[@]}"
