[private]
@default:
    just --list --unsorted

# run all tests
test:
    cargo test
    ./gradlew :app:testDebugUnitTest :app:connectedDebugAndroidTest

# build release and copy artifact to ./build/rolling-notes-${version-suffix}.apk
release version-suffix:
    ./gradlew assembleRelease
    mv 'app/build/outputs/apk/release/app-release.apk' 'build/rolling-notes-{{ version-suffix }}.apk'

# convert svg and update icon resources
convert-icon:
    ./gradlew :convertLauncherIcon
