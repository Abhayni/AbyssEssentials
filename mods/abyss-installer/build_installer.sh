#!/usr/bin/env bash
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO="$(cd "$ROOT/../.." && pwd)"
MOD_JAR="$REPO/mods/abyss-essentials/build/remapped/abyss-essentials-1.21.4-0.1.0.jar"
LOADER_JAR="$(find /home/antigravity/.gradle/caches -name 'fabric-loader-0.20.1.jar' | head -n 1)"
OUT_DIR="$ROOT/build"
CLASSES="$OUT_DIR/classes"
STAGE="$OUT_DIR/stage"
INST_JAR="$OUT_DIR/abyss-essentials-installer-1.21.4-0.1.0.jar"

rm -rf "$OUT_DIR"
mkdir -p "$CLASSES" "$STAGE/payload"

echo "[1/4] Compiling Abyss Installer JAR (Java 21, zero AWT/Swing)..."
javac --release 21 -encoding UTF-8 -cp "$LOADER_JAR" -d "$CLASSES" \
  "$ROOT/src/main/java/com/abysslauncher/installer/AbyssBootstrapCore.java" \
  "$ROOT/src/main/java/com/abysslauncher/installer/AbyssFabricPreLaunch.java"

echo "[2/4] Staging resources & verified mod payload..."
cp -r "$CLASSES"/* "$STAGE/"
cp "$ROOT/src/main/resources/fabric.mod.json" "$STAGE/fabric.mod.json"
cp "$MOD_JAR" "$STAGE/payload/abyss-essentials-1.21.4-0.1.0.jar"

cat > "$OUT_DIR/MANIFEST.MF" <<'EOF'
Manifest-Version: 1.0
Main-Class: com.abysslauncher.installer.AbyssBootstrapCore
Implementation-Title: Abyss Essentials Installer
Implementation-Version: 0.1.0
EOF

echo "[3/4] Packaging $INST_JAR ..."
jar cfm "$INST_JAR" "$OUT_DIR/MANIFEST.MF" -C "$STAGE" .

echo "[4/4] Verifying built installer JAR end-to-end in temp .minecraft..."
TMP_MC="$(mktemp -d)"
trap 'rm -rf "$TMP_MC"' EXIT
java -jar "$INST_JAR" --mc-dir "$TMP_MC" --skip-fabric-loader --skip-fabric-api
test -f "$TMP_MC/mods/abyss-essentials-1.21.4-0.1.0.jar"
test -f "$TMP_MC/abyss_essentials/bootstrap_state.json"
test -f "$TMP_MC/abyss_essentials/assets/abyss/catalog/cosmetics_catalog.json"
test -f "$TMP_MC/config/abyss-essentials.json"
ASSET_COUNT="$(find "$TMP_MC/abyss_essentials/assets/abyss" -type f | wc -l)"
echo "Verified extracted assets: $ASSET_COUNT files"
test "$ASSET_COUNT" -ge 421

echo "--- Re-running to verify fast-path idempotency ---"
java -jar "$INST_JAR" --mc-dir "$TMP_MC" --skip-fabric-loader --skip-fabric-api

echo "--- Installer JAR Checksum & Size ---"
ls -lh "$INST_JAR"
sha256sum "$INST_JAR"
