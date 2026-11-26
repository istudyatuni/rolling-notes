# Run JVM tests and instrumented tests on a connected Android device or emulator.
test:
    sh ./gradlew :app:testDebugUnitTest :app:connectedDebugAndroidTest
