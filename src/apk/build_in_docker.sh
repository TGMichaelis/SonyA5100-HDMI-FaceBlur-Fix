#!/bin/bash
# Builds release/A5100-NoFaceSmooth.apk inside Ubuntu 24.04 Docker container:
#   docker run --rm -v "$(pwd):/work" ubuntu:24.04 bash /work/src/apk/build_in_docker.sh
set -euo pipefail

export DEBIAN_FRONTEND=noninteractive
apt-get update -qq
apt-get install -y -qq --no-install-recommends \
    binutils-arm-linux-gnueabi \
    openjdk-17-jdk-headless \
    aapt \
    zipalign \
    apksigner \
    dalvik-exchange \
    android-framework-res \
    python3

ROOT="/work"
APK_DIR="${ROOT}/src/apk"
STUBS_DIR="${APK_DIR}/stubs"
REL_DIR="${ROOT}/release"
OUT_APK="${REL_DIR}/A5100-NoFaceSmooth.apk"
BUILD_DIR="/tmp/a5100_apk_build"
KEYSTORE="${APK_DIR}/a5100_hdmi.keystore"
KS_PASS="${A5100_KS_PASS:-a5100hdmifix}"
KEY_ALIAS="${A5100_KEY_ALIAS:-a5100hdmifix}"

FW_RES="${FW_RES:-/usr/share/android-framework-res/framework-res.apk}"
if [ ! -f "${FW_RES}" ]; then
    echo "ERROR: Missing framework-res.apk at ${FW_RES}" >&2
    exit 1
fi

echo "[0/6] Building kernel module release/a5100_nofacesmooth.ko..."
python3 "${ROOT}/src/ko/build_ko.py"

rm -rf "${BUILD_DIR}"
mkdir -p \
    "${BUILD_DIR}/native" \
    "${BUILD_DIR}/stubs_classes" \
    "${BUILD_DIR}/app_classes" \
    "${BUILD_DIR}/dex" \
    "${BUILD_DIR}/assets/mods" \
    "${BUILD_DIR}/lib/armeabi"

echo "[1/6] Building native JNI helper lib/armeabi/liba5100_ipc.so..."
arm-linux-gnueabi-as -march=armv7-a -mfloat-abi=soft -o "${BUILD_DIR}/native/osal_uipc_stub.o" "${APK_DIR}/osal_uipc_stub.S"
arm-linux-gnueabi-ld -shared --hash-style=sysv -soname libosal_uipc.so \
    -o "${BUILD_DIR}/native/libosal_uipc.so" "${BUILD_DIR}/native/osal_uipc_stub.o"

arm-linux-gnueabi-as -march=armv7-a -mfloat-abi=soft -o "${BUILD_DIR}/native/liba5100_ipc.o" "${APK_DIR}/liba5100_ipc.S"
arm-linux-gnueabi-ld -shared --hash-style=sysv -soname liba5100_ipc.so \
    -z noexecstack -z now -z norelro -Bsymbolic -s \
    -L "${BUILD_DIR}/native" -losal_uipc \
    -o "${BUILD_DIR}/lib/armeabi/liba5100_ipc.so" "${BUILD_DIR}/native/liba5100_ipc.o"

echo "[2/6] Compiling Android API 10 stubs & Java sources..."
STUB_SRCS=$(find "${STUBS_DIR}" -name '*.java' | sort)
APP_SRCS=$(find "${APK_DIR}/java" -name '*.java' | sort)

javac -source 1.7 -target 1.7 -encoding UTF-8 -Xlint:none \
    -d "${BUILD_DIR}/stubs_classes" ${STUB_SRCS}

javac -source 1.7 -target 1.7 -encoding UTF-8 -Xlint:all,-serial,-options \
    -cp "${BUILD_DIR}/stubs_classes" \
    -d "${BUILD_DIR}/app_classes" ${APP_SRCS}

echo "[3/6] Converting app classes to DEX 035 via dalvik-exchange..."
dalvik-exchange --dex --min-sdk-version=10 --output="${BUILD_DIR}/dex/classes.dex" "${BUILD_DIR}/app_classes"

echo "[4/6] Staging bundled mod payloads..."
cp "${REL_DIR}/a5100_nofacesmooth.ko" "${BUILD_DIR}/assets/mods/a5100_nofacesmooth.ko"
tr -d '\r' < "${APK_DIR}/autorun.sh" > "${BUILD_DIR}/assets/mods/autorun.sh"

python3 - "${BUILD_DIR}/assets/mods" <<'PYEOF'
import hashlib, os, sys
d = sys.argv[1]
h = hashlib.sha256()
for name in ["a5100_nofacesmooth.ko", "autorun.sh"]:
    data = open(os.path.join(d, name), "rb").read()
    h.update(name.encode("ascii") + b"\0" + data)
ver = "v3.10-" + h.hexdigest()[:12]
open(os.path.join(d, "version.txt"), "wb").write((ver + "\n").encode("ascii"))
print("  Bundled payload version:", ver)
PYEOF

echo "[5/6] Packaging, zipaligning, and v1-signing APK..."
aapt package -f \
    -M "${APK_DIR}/AndroidManifest.xml" \
    -S "${APK_DIR}/res" \
    -A "${BUILD_DIR}/assets" \
    -I "${FW_RES}" \
    --version-code 1 \
    --version-name "1.0.0" \
    -F "${BUILD_DIR}/unsigned.apk"

python3 - "${BUILD_DIR}/unsigned.apk" "${BUILD_DIR}/dex/classes.dex" "${BUILD_DIR}/lib/armeabi/liba5100_ipc.so" <<'PYEOF'
import sys, zipfile
apk_path, dex_path, so_path = sys.argv[1], sys.argv[2], sys.argv[3]
with zipfile.ZipFile(apk_path, "a", compression=zipfile.ZIP_DEFLATED) as z:
    for src, arcname, mode in [
        (dex_path, "classes.dex", 0o100644),
        (so_path, "lib/armeabi/liba5100_ipc.so", 0o100755),
    ]:
        zi = zipfile.ZipInfo(arcname, date_time=(1980, 1, 1, 0, 0, 0))
        zi.compress_type = zipfile.ZIP_DEFLATED
        zi.external_attr = mode << 16
        z.writestr(zi, open(src, "rb").read())
PYEOF

zipalign -f 4 "${BUILD_DIR}/unsigned.apk" "${BUILD_DIR}/aligned.apk"

if [ ! -f "${KEYSTORE}" ]; then
    keytool -genkeypair -noprompt \
        -keystore "${KEYSTORE}" \
        -storetype PKCS12 \
        -storepass "${KS_PASS}" \
        -keypass "${KS_PASS}" \
        -alias "${KEY_ALIAS}" \
        -dname "CN=A5100 HDMI Fix, OU=RAMMod, O=Community, C=US" \
        -keyalg RSA \
        -keysize 2048 \
        -sigalg SHA256withRSA \
        -validity 10000
fi

apksigner sign \
    --min-sdk-version 10 \
    --v1-signing-enabled true \
    --v2-signing-enabled false \
    --v3-signing-enabled false \
    --v1-signer-name CERT \
    --ks "${KEYSTORE}" \
    --ks-key-alias "${KEY_ALIAS}" \
    --ks-pass "pass:${KS_PASS}" \
    --key-pass "pass:${KS_PASS}" \
    --out "${OUT_APK}" \
    "${BUILD_DIR}/aligned.apk"

echo "[6/6] Verifying v1 signature with apksigner..."
apksigner verify --verbose --min-sdk-version 10 "${OUT_APK}"
ls -lh "${OUT_APK}"
