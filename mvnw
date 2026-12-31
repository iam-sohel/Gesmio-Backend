#!/usr/bin/env sh
set -eu

MAVEN_VERSION="3.9.9"
BASE_DIR="$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)"
MAVEN_USER_HOME="${MAVEN_USER_HOME:-${HOME}/.m2}"
DIST_DIR="${MAVEN_USER_HOME}/wrapper/dists/apache-maven-${MAVEN_VERSION}"
MAVEN_HOME="${DIST_DIR}/apache-maven-${MAVEN_VERSION}"
MAVEN_BIN="${MAVEN_HOME}/bin/mvn"
ARCHIVE="${DIST_DIR}/apache-maven-${MAVEN_VERSION}-bin.zip"

if [ ! -x "$MAVEN_BIN" ]; then
    mkdir -p "$DIST_DIR"
    if [ ! -f "$ARCHIVE" ]; then
        URL="https://archive.apache.org/dist/maven/maven-3/${MAVEN_VERSION}/binaries/apache-maven-${MAVEN_VERSION}-bin.zip"
        if command -v curl >/dev/null 2>&1; then
            curl -fL "$URL" -o "$ARCHIVE"
        elif command -v wget >/dev/null 2>&1; then
            wget -O "$ARCHIVE" "$URL"
        else
            echo "curl or wget is required to download Maven ${MAVEN_VERSION}." >&2
            exit 1
        fi
    fi
    if ! command -v unzip >/dev/null 2>&1; then
        echo "unzip is required to install Maven ${MAVEN_VERSION}." >&2
        exit 1
    fi
    unzip -q -o "$ARCHIVE" -d "$DIST_DIR"
fi

exec "$MAVEN_BIN" -f "$BASE_DIR/pom.xml" "$@"
