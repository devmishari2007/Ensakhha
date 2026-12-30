#!/usr/bin/env bash
# Fetch the binary libraries/data this app builds against, from their
# official sources, pinned by SHA-256. They are not stored in this
# repository (text-only snapshot); build.sh runs this automatically
# when a file is missing. Re-running is safe: files whose hash already
# matches are skipped. Requires: curl, sha256sum, python3.
set -euo pipefail
cd "$(dirname "$0")"
mkdir -p build/fetch

fetch() {  # dest url sha256
  if [ -f "$1" ] && echo "$3  $1" | sha256sum -c - >/dev/null 2>&1; then
    echo "ok (cached) $1"; return
  fi
  echo "==> $1"
  mkdir -p "$(dirname "$1")"
  curl -fL --retry 3 -o "$1.part" "$2"
  echo "$3  $1.part" | sha256sum -c -
  mv "$1.part" "$1"
}

fetch "libs/mlkit/annotation-1.2.0.jar" \
  "https://dl.google.com/dl/android/maven2/androidx/annotation/annotation/1.2.0/annotation-1.2.0.jar" \
  "9029262bddce116e6d02be499e4afdba21f24c239087b76b3b57d7e98b490a36"
fetch "libs/mlkit/annotation-experimental-1.3.0.aar" \
  "https://dl.google.com/dl/android/maven2/androidx/annotation/annotation-experimental/1.3.0/annotation-experimental-1.3.0.aar" \
  "abfd29c8556e5bd0325a9f769ab9e9d154ff4a5515c476cdd5a2a8285b1b19dc"
fetch "libs/mlkit/collection-1.0.0.jar" \
  "https://dl.google.com/dl/android/maven2/androidx/collection/collection/1.0.0/collection-1.0.0.jar" \
  "9c8d117b5c2bc120a1cdfeb857e05b495b16c36013570372a708f7827e3ac9f9"
fetch "libs/mlkit/common-18.11.0.aar" \
  "https://dl.google.com/dl/android/maven2/com/google/mlkit/common/18.11.0/common-18.11.0.aar" \
  "66408a08dbb2465687ff5dd0c8f6410b56549ce3ecf449d9096f3712282131d0"
fetch "libs/mlkit/concurrent-futures-1.0.0.jar" \
  "https://dl.google.com/dl/android/maven2/androidx/concurrent/concurrent-futures/1.0.0/concurrent-futures-1.0.0.jar" \
  "5595a40e278a7b39fa78a09490e3d7f3faa95c7b01447148bd38b5ade0605c35"
fetch "libs/mlkit/core-1.9.0.aar" \
  "https://dl.google.com/dl/android/maven2/androidx/core/core/1.9.0/core-1.9.0.aar" \
  "8bda3ee3a88887d54f6679fb6b6cd788629f73234ac91c8bbed924e721ec85b8"
fetch "libs/mlkit/core-common-2.1.0.jar" \
  "https://dl.google.com/dl/android/maven2/androidx/arch/core/core-common/2.1.0/core-common-2.1.0.jar" \
  "fe1237bf029d063e7f29fe39aeaf73ef74c8b0a3658486fc29d3c54326653889"
fetch "libs/mlkit/core-runtime-2.1.0.aar" \
  "https://dl.google.com/dl/android/maven2/androidx/arch/core/core-runtime/2.1.0/core-runtime-2.1.0.aar" \
  "dd77615bd3dd275afb11b62df25bae46b10b4a117cd37943af45bdcbf8755852"
fetch "libs/mlkit/firebase-annotations-16.0.0.jar" \
  "https://dl.google.com/dl/android/maven2/com/google/firebase/firebase-annotations/16.0.0/firebase-annotations-16.0.0.jar" \
  "8830f2e8a5e434cbc5e4bd18133073b6e8518a8ce8ec2ce6f3b273c91d9664c2"
fetch "libs/mlkit/firebase-components-16.1.0.aar" \
  "https://dl.google.com/dl/android/maven2/com/google/firebase/firebase-components/16.1.0/firebase-components-16.1.0.aar" \
  "82e91aa5ed186eedaf1f2210f5d241ba6e4456cf0c32949d5cdbe152b0e2e88b"
fetch "libs/mlkit/firebase-encoders-16.1.0.jar" \
  "https://dl.google.com/dl/android/maven2/com/google/firebase/firebase-encoders/16.1.0/firebase-encoders-16.1.0.jar" \
  "8f89a74298bbccc2c543385208a2f0c67f603ce67e6ec21cc772e98e688f7cf5"
fetch "libs/mlkit/firebase-encoders-json-17.1.0.aar" \
  "https://dl.google.com/dl/android/maven2/com/google/firebase/firebase-encoders-json/17.1.0/firebase-encoders-json-17.1.0.aar" \
  "8295c755bcadc87a2aaee5b9e568f27fd138fd45ff1159a8ee747cf4c3a38d85"
fetch "libs/mlkit/javax.inject-1.jar" \
  "https://repo1.maven.org/maven2/javax/inject/javax.inject/1/javax.inject-1.jar" \
  "91c77044a50c481636c32d916fd89c9118a72195390452c81065080f957de7ff"
fetch "libs/mlkit/lifecycle-common-2.3.1.jar" \
  "https://dl.google.com/dl/android/maven2/androidx/lifecycle/lifecycle-common/2.3.1/lifecycle-common-2.3.1.jar" \
  "15848fb56db32f4c7cdc72b324003183d52a4884d6bf09be708ac7f587d139b5"
fetch "libs/mlkit/lifecycle-runtime-2.3.1.aar" \
  "https://dl.google.com/dl/android/maven2/androidx/lifecycle/lifecycle-runtime/2.3.1/lifecycle-runtime-2.3.1.aar" \
  "dd294f4a689c71ff877fd41f3b67a3a62f7760d44ce420e6130f1fc3569d8f00"
fetch "libs/mlkit/listenablefuture-1.0.jar" \
  "https://repo1.maven.org/maven2/com/google/guava/listenablefuture/1.0/listenablefuture-1.0.jar" \
  "e4ad7607e5c0477c6f890ef26a49cb8d1bb4dffb650bab4502afee64644e3069"
fetch "libs/mlkit/okhttp-3.0.0.jar" \
  "https://repo1.maven.org/maven2/com/squareup/okhttp3/okhttp/3.0.0/okhttp-3.0.0.jar" \
  "8f25394193dffd55b11d70eede78086afef736174ccdf74a1e3f6f51b1a2e4aa"
fetch "libs/mlkit/okio-1.6.0.jar" \
  "https://repo1.maven.org/maven2/com/squareup/okio/okio/1.6.0/okio-1.6.0.jar" \
  "114bdc1f47338a68bcbc95abf2f5cdc72beeec91812f2fcd7b521c1937876266"
fetch "libs/mlkit/play-services-base-18.5.0.aar" \
  "https://dl.google.com/dl/android/maven2/com/google/android/gms/play-services-base/18.5.0/play-services-base-18.5.0.aar" \
  "59a5c0c2da12311d75d965ce1f419498536b1a167fb28ff7dfc2dfd9cefa4157"
fetch "libs/mlkit/play-services-basement-18.4.0.aar" \
  "https://dl.google.com/dl/android/maven2/com/google/android/gms/play-services-basement/18.4.0/play-services-basement-18.4.0.aar" \
  "ce5c936fd66814b3602f5c6a5e929911ff973d4b05f6de9996da596bef97cad2"
fetch "libs/mlkit/play-services-tasks-18.2.0.aar" \
  "https://dl.google.com/dl/android/maven2/com/google/android/gms/play-services-tasks/18.2.0/play-services-tasks-18.2.0.aar" \
  "7f2aaa8f502068eaf54356ca92aec04271d6e7c416c52c45c0d23440fcbd1654"
fetch "libs/mlkit/translate-17.0.3.aar" \
  "https://dl.google.com/dl/android/maven2/com/google/mlkit/translate/17.0.3/translate-17.0.3.aar" \
  "b6194f7b42034309cf8299784b2d5d70a82a2e9287fbe1650dea4d1f3ad1fe55"
fetch "libs/mlkit/transport-api-2.2.1.aar" \
  "https://dl.google.com/dl/android/maven2/com/google/android/datatransport/transport-api/2.2.1/transport-api-2.2.1.aar" \
  "e62f73ba1c7f5d15f5d86d8e9a298c42ccd0648e7ce60b9e312f2ecd123b5ed0"
fetch "libs/mlkit/transport-backend-cct-2.3.3.aar" \
  "https://dl.google.com/dl/android/maven2/com/google/android/datatransport/transport-backend-cct/2.3.3/transport-backend-cct-2.3.3.aar" \
  "b22a14d560a590dc875e902424b29a13a02d1faf297b7c39a9007967ffadccbd"
fetch "libs/mlkit/transport-runtime-2.2.6.aar" \
  "https://dl.google.com/dl/android/maven2/com/google/android/datatransport/transport-runtime/2.2.6/transport-runtime-2.2.6.aar" \
  "d83ad23c134429691161c92476a3c83df236cd1f8badbfd4f00723b4eccd741c"
fetch "libs/mlkit/versionedparcelable-1.1.1.aar" \
  "https://dl.google.com/dl/android/maven2/androidx/versionedparcelable/versionedparcelable/1.1.1/versionedparcelable-1.1.1.aar" \
  "57e8d93260d18d5b9007c9eed3c64ad159de90c8609ebfc74a347cbd514535a4"
fetch "libs/tesseract4android-4.9.0.aar" \
  "https://jitpack.io/cz/adaptech/tesseract4android/tesseract4android/4.9.0/tesseract4android-4.9.0.aar" \
  "bce5d6413a1a5ae3d7240033fbbc851ba3217d0a08d9769400e17a077f42cb2a"
fetch "assets/tessdata/ara.traineddata" \
  "https://raw.githubusercontent.com/tesseract-ocr/tessdata_best/main/ara.traineddata" \
  "ab9d157d8e38ca00e7e39c7d5363a5239e053f5b0dbdb3167dde9d8124335896"
fetch "assets/tessdata/eng.traineddata" \
  "https://raw.githubusercontent.com/tesseract-ocr/tessdata_fast/main/eng.traineddata" \
  "7d4322bd2a7749724879683fc3912cb542f19906c83bcc1a52132556427170b2"

echo "All dependencies present and verified."
