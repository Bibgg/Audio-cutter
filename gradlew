#!/usr/bin/env sh
# Small Gradle bootstrap for this project. Downloads a pinned, checksum-verified Gradle
# distribution when no system Gradle is available; then runs the requested task(s).
set -eu

GRADLE_VERSION="8.9"
GRADLE_SHA256="61ad310d3c7d3e5da131b76bbf22b5a4c0786e9d892dae8c1658d4b484de3caa"
GRADLE_USER_HOME="${GRADLE_USER_HOME:-$HOME/.gradle}"
GRADLE_HOME="${GRADLE_USER_HOME}/audio-cutter/gradle-${GRADLE_VERSION}"
GRADLE_BIN="${GRADLE_HOME}/bin/gradle"

if command -v gradle >/dev/null 2>&1; then
  exec gradle "$@"
fi

if [ ! -x "${GRADLE_BIN}" ]; then
  mkdir -p "${GRADLE_HOME}"
  ZIP_FILE="${GRADLE_HOME}/gradle-${GRADLE_VERSION}-bin.zip"
  URL="https://services.gradle.org/distributions/gradle-${GRADLE_VERSION}-bin.zip"

  if command -v curl >/dev/null 2>&1; then
    curl --fail --location --retry 3 --output "${ZIP_FILE}" "${URL}"
  elif command -v wget >/dev/null 2>&1; then
    wget --tries=3 --output-document="${ZIP_FILE}" "${URL}"
  else
    echo "Error: curl or wget is required to bootstrap Gradle." >&2
    exit 1
  fi

  if command -v sha256sum >/dev/null 2>&1; then
    ACTUAL_SHA256="$(sha256sum "${ZIP_FILE}" | awk '{print $1}')"
  elif command -v shasum >/dev/null 2>&1; then
    ACTUAL_SHA256="$(shasum -a 256 "${ZIP_FILE}" | awk '{print $1}')"
  else
    echo "Error: sha256sum or shasum is required to verify Gradle." >&2
    exit 1
  fi

  if [ "${ACTUAL_SHA256}" != "${GRADLE_SHA256}" ]; then
    echo "Error: Gradle distribution checksum mismatch; refusing to run." >&2
    rm -f "${ZIP_FILE}"
    exit 1
  fi

  if ! command -v unzip >/dev/null 2>&1; then
    echo "Error: unzip is required to bootstrap Gradle." >&2
    exit 1
  fi

  unzip -q -o "${ZIP_FILE}" -d "${GRADLE_HOME}"
  rm -f "${ZIP_FILE}"
  # Gradle archive extracts into gradle-8.9/, move its contents into our cache path.
  if [ -d "${GRADLE_HOME}/gradle-${GRADLE_VERSION}" ]; then
    mv "${GRADLE_HOME}/gradle-${GRADLE_VERSION}" "${GRADLE_HOME}.unpacked"
    rmdir "${GRADLE_HOME}" 2>/dev/null || true
    mv "${GRADLE_HOME}.unpacked" "${GRADLE_HOME}"
  fi
fi

if [ ! -x "${GRADLE_BIN}" ]; then
  echo "Error: Gradle bootstrap completed but gradle executable was not found." >&2
  exit 1
fi

exec "${GRADLE_BIN}" "$@"
