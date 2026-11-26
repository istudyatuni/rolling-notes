# Run JVM tests and instrumented tests on a connected Android device or emulator.
test:
    sh ./gradlew :app:testDebugUnitTest :app:connectedDebugAndroidTest

# Convert both SVG layers and update the Android launcher icon resources.
icon:
    sh ./gradlew :convertLauncherIcon
