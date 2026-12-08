[private]
@default:
    just --list --unsorted

# run all tests
test:
    cargo test
    ./gradlew :app:testDebugUnitTest :app:connectedDebugAndroidTest

# build release and copy artifacts to ./build/rolling-notes-${version}-{arch}.apk
release version:
    RUSTFLAGS="--remap-path-prefix=$HOME=/build" \
    ./gradlew assembleRelease
    mkdir -p build
    for apk in app/build/outputs/apk/release/app-*-release*.apk; do \
        name=${apk##*/app-}; \
        abi=${name%%-release*}; \
        cp "$apk" build/rolling-notes-{{ quote(version) }}-"$abi.apk" || exit 1; \
    done

# convert svg and update icon resources
convert-icon:
    ./gradlew :convertLauncherIcon
