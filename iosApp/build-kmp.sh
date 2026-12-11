#!/usr/bin/env bash
# Xcode build phase of the iosApp target: builds kmp.framework with Bazel for the SDK and
# architecture Xcode is building, and copies the Compose resources into the app bundle.
# Optional build settings: KMP_BAZEL (path to bazel), KMP_BAZEL_FLAGS (extra build flags).
set -euo pipefail

case "$PLATFORM_NAME/$ARCHS" in
  iphoneos/arm64) config=ios-device ;;
  iphonesimulator/arm64) config=ios-sim ;;
  iphonesimulator/x86_64) config=ios-x64 ;;
  *)
    echo "error: build one architecture at a time, got $PLATFORM_NAME '$ARCHS' (set ARCHS=arm64 or x86_64)"
    exit 1
    ;;
esac
mode=fastbuild
if [ "$CONFIGURATION" = Release ]; then mode=opt; fi

# Xcode's PATH lacks Homebrew, where bazelisk usually lives.
path="$PATH:/opt/homebrew/bin:/usr/local/bin"
bazel=${KMP_BAZEL:-$(PATH="$path" command -v bazel || PATH="$path" command -v bazelisk || true)}
if [ -z "$bazel" ]; then
  echo "error: bazel not found; install bazelisk or set KMP_BAZEL"
  exit 1
fi

# Xcode exports hundreds of build settings (SDKROOT among them) that must not reach Bazel.
clean_env=(env -i "PATH=$path")
for name in HOME USER TMPDIR JAVA_HOME ANDROID_HOME ANDROID_NDK_HOME DEVELOPER_DIR; do
  if [ -n "${!name:-}" ]; then clean_env+=("$name=${!name}"); fi
done

cd "$SRCROOT/.."
read -r -a extra <<<"${KMP_BAZEL_FLAGS:-}"
# The extra flags come last so that they can override the mode.
"${clean_env[@]}" "$bazel" build --config="$config" -c "$mode" ${extra[@]+"${extra[@]}"} \
  //kmp/ios:kmp_xcode_framework //kmp:jvm_compose_resources_jar

out="$SRCROOT/build/kmp/$PLATFORM_NAME"
rm -rf "$out"
mkdir -p "$out"
cp -R bazel-bin/kmp/ios/xcode/kmp.framework "$out/"
chmod -R u+w "$out"

# Where Compose Multiplatform's iOS resource reader looks; the jar holds composeResources/<package>/.
resources="$TARGET_BUILD_DIR/$UNLOCALIZED_RESOURCES_FOLDER_PATH/compose-resources"
rm -rf "$resources"
mkdir -p "$resources"
unzip -q bazel-bin/kmp/jvm_compose_resources.jar -d "$resources"
