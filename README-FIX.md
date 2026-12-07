# FIXED VERSION - READ THIS FIRST

This zip contains all fixes that can be shipped as files. What was changed:

1. **app/src/main/AndroidManifest.xml**
   Removed `android:showOnLockScreen="true"` from the AlarmActivity declaration.
   That attribute does not exist in Android -> aapt2 failed the build with exit code 1.

2. **.github/workflows/build-apk.yml**
   Complete rewrite. The old one:
     * called ./gradlew, but your gradlew is a 2-line stub (`exec gradle`) and no
       gradle-wrapper.jar exists in the repo, and Gradle is NOT preinstalled on
       GitHub's ubuntu-latest runners -> build died instantly.
     * ran `sdkmanager --licenses` BEFORE installing packages (accepts nothing),
       then installed packages non-interactively -> aborts on the license prompt.
   The new workflow uses the Android SDK already installed on the runner,
   installs platforms;android-35 + build-tools;35.0.0, accepts licenses in the
   correct order, and provisions Gradle 8.10.2 via gradle/actions/setup-gradle.

## >>> ONE STEP YOU MUST DO ON YOUR OWN MACHINE <<<

The Gradle **wrapper JAR is a compiled binary and cannot be shipped inside this
zip. To make `./gradlew` work locally (and let you switch the workflow back to
./gradlew later), run this once in the project root:

    gradle wrapper --gradle-version 8.10.2

then commit the generated files (gradlew, gradlew.bat,
gradle/wrapper/gradle-wrapper.jar) and push. The .gitignore in this repo does
NOT ignore the jar, so it will be committed fine.

After that, you can optionally simplify the workflow step
`gradle assembleDebug --no-daemon --stacktrace`
to
`./gradlew assembleDebug --no-daemon --stacktrace`
(both work; ./gradlew is the conventional choice).
