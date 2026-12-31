set -e
# A narrow 360 dp phone, so clipped controls show in the screenshots.
adb shell wm size 720x1612
adb shell wm density 320
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb shell am instrument -w com.fan.studio.test/androidx.test.runner.AndroidJUnitRunner | tee test.log
mkdir -p screens
adb pull /sdcard/Android/data/com.fan.studio/files/. screens/ || true
adb logcat -d | grep -E -A15 "AndroidRuntime|FATAL" | tail -60 > screens/logcat.txt || true
cp test.log screens/
